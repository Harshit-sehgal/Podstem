package me.kavishdevar.librepods.services

import kotlinx.coroutines.flow.filterNotNull
import androidx.core.content.edit
import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.ParcelUuid
import android.os.SystemClock
import android.os.ext.SdkExtensions
import android.provider.Settings
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.metadata.Device as HealthConnectDevice
import androidx.health.connect.client.records.HeartRateRecord
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import kotlin.collections.getOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaInstant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.audio.EldDecoder
import me.kavishdevar.librepods.audio.RecordingWriter
import me.kavishdevar.librepods.audio.VoiceIsolationSettings
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AppleEvent
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MagicKeyType
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.core.data.recording.Recording
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.BaseCapability
import me.kavishdevar.librepods.core.devices.ComponentStatus
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.core.devices.DeviceComponentState
import me.kavishdevar.librepods.core.devices.format
import me.kavishdevar.librepods.core.devices.hasSameState
import me.kavishdevar.librepods.core.devices.stemModes
import me.kavishdevar.librepods.core.utils.PostureTracker
import me.kavishdevar.librepods.core.utils.redactMac
import me.kavishdevar.librepods.data.app.LibrePodsIntents
import me.kavishdevar.librepods.data.xposed.XposedRemotePrefProvider
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.activities.MainActivity
import me.kavishdevar.librepods.presentation.overlays.IslandType
import me.kavishdevar.librepods.presentation.overlays.IslandWindow
import me.kavishdevar.librepods.presentation.overlays.ProximityCardWindow
import me.kavishdevar.librepods.presentation.widgets.BatteryWidget
import me.kavishdevar.librepods.presentation.widgets.NoiseControlWidget
import me.kavishdevar.librepods.utils.MediaController
import me.kavishdevar.librepods.utils.XposedState
import me.kavishdevar.librepods.utils.calculateLevel
import me.kavishdevar.librepods.utils.isSupported

private const val TAG = "LibrePodsService"
private const val TIPI_COOLDOWN_MS = 10_000L

@SuppressLint("MissingPermission")
class LibrePodsService: Service() {
    companion object {
        /** For the tile and the notification listener, which the system starts by itself. */
        val instance = MutableStateFlow<LibrePodsService?>(null)
    }

    inner class LocalBinder : Binder() {
        fun getService(): LibrePodsService = this@LibrePodsService
    }

    private val binder = LocalBinder()

    private val _devices = MutableStateFlow<Map<MacAddress, Device<*, *, *>>>(emptyMap())
    val devices = _devices.asStateFlow()

    /** False while Bluetooth is off, when the system doesn't tell which devices are paired. */
    private val _bluetoothOn = MutableStateFlow(false)
    val bluetoothOn = _bluetoothOn.asStateFlow()

    private val serviceCoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val irkMap = ConcurrentHashMap<MacAddress, ByteArray>()
    private val encKeyMap = ConcurrentHashMap<MacAddress, ByteArray>()

    private val decoder = lazy { EldDecoder() }
    private val eldDecoder by decoder

    private val heartRateBatch = HeartRateBatch()
    private var heartRateAlertShown = false
    private val wavWriters = ConcurrentHashMap<Recording, RecordingWriter>()

    private val appleRepository by lazy {
        (application as LibrePodsApplication).appleRepository
    }

    private val appDataRepository by lazy {
        (application as LibrePodsApplication).appDataRepository
    }

    private val widgetConfigRepository by lazy {
        (application as LibrePodsApplication).widgetConfigRepository
    }

    private val heartRateRepository by lazy {
        (application as LibrePodsApplication).heartRateRepository
    }


    private val bleManager by lazy {
        BLEManager(
            context = this,
            scope = serviceCoroutineScope,

            scanMode = ScanSettings.SCAN_MODE_BALANCED,
            reportDelay = 500L,

            getDevices = { devices.value },

            irkMap = irkMap,
            encKeyMap = encKeyMap
        )
    }

    @Suppress("unused")
    private val recordingRepository by lazy {
        (application as LibrePodsApplication).recordingRepository
    }


    private val islandWindow: IslandWindow by lazy {
        (application as LibrePodsApplication).islandWindow
    }

    private val proximityCardWindow: ProximityCardWindow by lazy {
        (application as LibrePodsApplication).proximityCardWindow
    }

    private val companionLink by lazy { CompanionLink(this) }
    private val alerts by lazy { AlertNotifier(this) }
    private val lastSeen by lazy { LastSeenStore(this) }

    private val batteryLives by lazy { getSharedPreferences("battery_life", MODE_PRIVATE) }
    private val _minutesLeft = MutableStateFlow<Map<MacAddress, Int>>(emptyMap())

    /** For pairs being worn, once we know how fast they drain. */
    val minutesLeft = _minutesLeft.asStateFlow()

    private val connectBackoff = ConnectBackoff(minGapMs = 30_000)

    /** Opening the channel blocks for seconds and must not happen on the main thread. */
    private fun connect(device: Device<*, *, *>, automatic: Boolean, withAudio: Boolean = false) {
        val key = device.macAddress.value
        val now = SystemClock.elapsedRealtime()
        if (automatic && !connectBackoff.tryStart(key, now)) return
        serviceCoroutineScope.launch {
            if (withAudio) device.connectAudio()
            if (protocolSupported) {
                var connected = device.connect()
                if (!connected && isLinked(device.bluetoothDevice)) {
                    // just linked AirPods can need a moment before they accept the channel
                    delay(3.seconds)
                    connected = device.connect()
                }
                if (connected) connectBackoff.reset(key)
                else Log.w(TAG, "couldn't open the accessory protocol for ${device.macAddress.toRedactedString()}")
            }
        }
    }

    fun connect(device: AppleDevice) = companionLink.ensure(device.bluetoothDevice) {
        connect(device, automatic = false, withAudio = true)
    }

    /** Asks once, while the user looks at the device, for the right to connect it later on. */
    fun linkCompanion(device: AppleDevice) = companionLink.ensure(device.bluetoothDevice)

    // without it we live off the advertisements: battery, ear detection, popups and automatic connection
    private val protocolSupported: Boolean
        get() = isSupported(getSharedPreferences("settings", MODE_PRIVATE)) || XposedState.bluetoothScopeEnabled

    /** The AirPods in someone's ears right now, if this phone plays through them. */
    fun wornDevice(): AppleDevice? = _devices.value.values
        .filterIsInstance<AppleDevice>()
        .firstOrNull { device ->
            device.state.value.componentState.any { it.status == ComponentStatus.IN_EAR } &&
                (device.connectionState.value == ConnectionState.CONNECTED || isAudioOutput(device))
        }

    private fun isAudioOutput(device: Device<*, *, *>) = getSystemService(AudioManager::class.java)
        .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .any { it.address == device.macAddress.value }

    fun findAudioOutput(device: Device<*, *, *>): AudioDeviceInfo? = getSystemService(AudioManager::class.java)
        .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && it.address == device.macAddress.value }

    val sightings get() = bleManager.sightings

    private var gestureDevice: AppleDevice? = null

    /** Lets the wearer nod or shake their head; ends with [stopCallGestures] or the first answer. */
    fun startCallGestures(onAnswer: (accept: Boolean) -> Unit) {
        val device = wornDevice() ?: return
        if (!device.settings.value.headGesturesEnabled || device.connectionState.value != ConnectionState.CONNECTED) return
        gestureDevice = device
        device.detectHeadGestures(duringCall = true) { accept ->
            stopCallGestures()
            onAnswer(accept)
        }
    }

    fun stopCallGestures() {
        gestureDevice?.stopHeadTracking()
        gestureDevice = null
    }

    @Volatile
    var isCallRinging = false
        private set
    private var telephonyRegistered = false

    private val telephonyCallback = object: TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) {
            val ringing = state == TelephonyManager.CALL_STATE_RINGING
            if (ringing == isCallRinging) return
            isCallRinging = ringing

            if (!ringing) {
                stopCallGestures()
                return
            }

            attemptConnect("phone")
            startRingingCallGestures()
        }
    }

    /** Also for AirPods that connect, or are put in, while the phone is already ringing. */
    private fun startRingingCallGestures() {
        if (isCallRinging && gestureDevice == null) startCallGestures { accept -> if (isCallRinging) answerCall(accept) }
    }

    private fun answerCall(accept: Boolean) {
        try {
            val telecomManager = getSystemService(TelecomManager::class.java)
            @Suppress("DEPRECATION")
            if (accept) telecomManager?.acceptRingingCall(VideoProfile.STATE_AUDIO_ONLY)
            else telecomManager?.endCall()
            Toast.makeText(this, getString(if (accept) R.string.call_accepted else R.string.call_rejected), Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Log.e(TAG, "Error answering call", e)
        }
    }

    /** The permissions may be granted long after the service started, so this is retried. */
    private fun registerTelephonyCallback() {
        if (
            telephonyRegistered ||
            checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED
        ) return
        try {
            getSystemService(TelephonyManager::class.java)?.registerTelephonyCallback(mainExecutor, telephonyCallback)
            telephonyRegistered = true
        } catch (e: Exception) {
            Log.w(TAG, "can't listen for calls", e)
        }
    }

    private fun attemptConnect(trigger: String) {
        val candidates = bleManager.getCandidateDevicesForProxConnect()
        if (candidates.isEmpty()) {
            Log.d(TAG, "No valid BLE candidates found for $trigger takeover")
            return
        }

        for ((device, accessoryState) in candidates) {
            val settings = device.settings.value

            val shouldConnect = when (trigger) {
                "phone" -> when (accessoryState) {
                    AccessoryState.Disconnected -> settings.connectOnPhoneWhenAccessoryDisconnected
                    AccessoryState.Idle -> settings.connectOnPhoneWhenAccessoryIdle
                    AccessoryState.Music -> settings.connectOnPhoneWhenAccessoryMusic
                    else -> false
                }
                "media" -> when (accessoryState) {
                    AccessoryState.Disconnected -> settings.connectOnMediaWhenAccessoryDisconnected
                    AccessoryState.Idle -> settings.connectOnMediaWhenAccessoryIdle
                    AccessoryState.Music -> settings.connectOnMediaWhenAccessoryMusic
                    else -> false
                } else -> false
            }

            if (shouldConnect) {
                Log.i(
                    TAG,
                    "Connecting to ${device.macAddress.toRedactedString()} (state state: $accessoryState) for $trigger"
                )
                connect(device, automatic = true, withAudio = true)
                break
            }
        }
    }

    override fun onCreate() {
        super.onCreate()

        // Android can restart this sticky service after Nearby devices is revoked.
        // Wait for MainActivity to start a fresh service once the user restores access.
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return
        }

        // the system allows only seconds for this after startForegroundService
        startForegroundNotification()

        instance.value = this

        observeAppSettings()

        registerBluetoothReceivers()

        loadDevices()

        bleManager.start()

        MediaController.initialize(
            context = applicationContext,
            audioManager = getSystemService(AudioManager::class.java),
            musicPlayed = {
                attemptConnect("media")
            }
        )

        registerTelephonyCallback()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (instance.value !== this) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        registerTelephonyCallback()
        if (devices.value.isEmpty()) loadDevices()

        if (intent != null) {
            when (intent.action) {
                LibrePodsIntents.ACTION_CONNECT -> {
                    val macAddress = intent.getStringExtra(LibrePodsIntents.Extras.MAC_ADDRESS)?.let { MacAddress(it) }
                    devices.value[macAddress]?.let { connect(it, automatic = false, withAudio = true) }
                }
                LibrePodsIntents.ACTION_SET_ANC_MODE -> {
                    val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                    val macAddress = intent.getStringExtra(LibrePodsIntents.Extras.MAC_ADDRESS)?.let { MacAddress(it) }

                    val ancMode = intent.getIntExtra(LibrePodsIntents.Extras.ANC_MODE, -1)
                    val device = devices.value[macAddress] ?: deviceForWidget(appWidgetId)

                    if (device != null && ancMode != -1) {
                        Log.i(
                            TAG,
                            "Setting ANC mode to $ancMode for device ${device.macAddress.toRedactedString()}"
                        )
                        when (device) {
                            is AppleDevice -> device.setControlCommand(
                                ControlCommandIdentifier.LISTENING_MODE,
                                ancMode
                            )
                        }
                    } else {
                        Log.w(TAG, "No connected Apple device found or invalid ANC mode: $ancMode")
                    }
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        if (instance.value !== this) {
            serviceCoroutineScope.cancel("Service stopped before initialization")
            super.onDestroy()
            return
        }
        instance.value = null
        saveHeartRate(heartRateBatch.take(), 1.seconds)
        unregisterBluetoothReceivers()
        bleManager.stop()
        if (telephonyRegistered) getSystemService(TelephonyManager::class.java)?.unregisterTelephonyCallback(telephonyCallback)
        serviceCoroutineScope.cancel("Service stopped")
        wavWriters.values.forEach { it.close() }
        if (decoder.isInitialized()) eldDecoder.close()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private fun onDeviceConnected(bluetoothDevice: BluetoothDevice) {
        val known = devices.value[MacAddress(bluetoothDevice.address)]
        if (known == null) addDevice(bluetoothDevice) // connects once its settings are loaded
        else if (known.connectionState.value != ConnectionState.CONNECTED) connect(known, automatic = true)
    }

    private fun onDeviceDisconnected(mac: MacAddress) {
        val device = devices.value[mac] as? AppleDevice ?: return
        Log.i(TAG, "Device disconnected: ${mac.toRedactedString()}")
        val components = device.state.value.componentState
        serviceCoroutineScope.launch {
            device.onLinkLost()
            updateDeviceNotification(device = device)
            val place = lastSeen.record(mac)
            if (device.settings.value.leftBehindAlerts && couldBeLeftBehind(components)) {
                // adverts keep coming while the AirPods are near, whoever they are connected to
                delay(60.seconds)
                val heardAt = bleManager.sightings.value[mac]?.at ?: 0L
                val silent = SystemClock.elapsedRealtime() - heardAt > 45_000
                if (silent && device.connectionState.value == ConnectionState.DISCONNECTED && getSystemService(BluetoothManager::class.java).adapter?.isEnabled == true) {
                    alerts.leftBehind(device, place)
                }
            }
        }
    }

    private fun loadDevices() {
        val bluetoothAdapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return
        val bonded = try {
            bluetoothAdapter.bondedDevices.orEmpty()
        } catch (e: SecurityException) {
            Log.w(TAG, "no Bluetooth permission yet", e)
            _bluetoothOn.value = bluetoothAdapter.isEnabled
            return
        }
        bonded.filter { MacAddress(it.address) !in devices.value }.forEach { addDevice(it) }
        _bluetoothOn.value = bluetoothAdapter.isEnabled
    }

    @Synchronized
    private fun addDevice(bluetoothDevice: BluetoothDevice) {
        if (MacAddress(bluetoothDevice.address) in devices.value) return
        val device = createDevice(bluetoothDevice) ?: return
        createDeviceChannel(device)
        _devices.update { it + (device.macAddress to device) }
    }

    private fun createDeviceChannel(device: Device<*, *, *>) {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                "device_${device.macAddress}",
                device.metadata.value.name,
                NotificationManager.IMPORTANCE_LOW
            )
        )
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context?, intent: Intent) {
            val bluetoothDevice = intent.getParcelableExtra(
                "android.bluetooth.device.extra.DEVICE",
                BluetoothDevice::class.java
            )
            val action = intent.action

            when (action) {
                Intent.ACTION_SCREEN_ON -> bleManager.setScreenOn(true)
                Intent.ACTION_SCREEN_OFF -> bleManager.setScreenOn(false)
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    if (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1) == BluetoothAdapter.STATE_ON) {
                        loadDevices()
                        bleManager.stop()
                        bleManager.start()
                    } else {
                        _bluetoothOn.value = false
                    }
                }
            }

            if (bluetoothDevice != null) {
                val lowEnergy = intent.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.TRANSPORT_BREDR) == BluetoothDevice.TRANSPORT_LE
                when (action) {
                    // the AirPods also hold short low energy links, which come and go on their own
                    BluetoothDevice.ACTION_ACL_CONNECTED -> if (!lowEnergy) {
                        if (bluetoothDevice.uuids == null) {
                            bluetoothDevice.fetchUuidsWithSdp()
                        } else {
                            onDeviceConnected(bluetoothDevice)
                        }
                    }

                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> if (!lowEnergy) onDeviceDisconnected(MacAddress(bluetoothDevice.address))

                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> if (
                        intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1) == BluetoothDevice.BOND_NONE
                    ) forgetDevice(MacAddress(bluetoothDevice.address))

                    BluetoothDevice.ACTION_UUID -> if (isLinked(bluetoothDevice)) onDeviceConnected(bluetoothDevice)
                }
            }
        }
    }

    fun registerBluetoothReceivers() {
        val intentFilter = IntentFilter().apply {
            addAction("android.bluetooth.device.action.ACL_CONNECTED")
            addAction("android.bluetooth.device.action.ACL_DISCONNECTED")
            addAction("android.bluetooth.device.action.UUID")
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }

        registerReceiver(bluetoothReceiver, intentFilter, RECEIVER_EXPORTED)
    }

    fun unregisterBluetoothReceivers() {
        unregisterReceiver(bluetoothReceiver)
    }

    private fun forgetDevice(mac: MacAddress) {
        val device = devices.value[mac] ?: return
        _devices.update { it - mac }
        observers.remove(mac)?.cancel()
        irkMap.remove(mac)
        encKeyMap.remove(mac)
        bleManager.updateIrkMap(irkMap.toMap())
        bleManager.updateEncKeyMap(encKeyMap.toMap())
        lastSeen.forget(mac)
        batteryLives.edit { remove(mac.value) }
        serviceCoroutineScope.launch { device.disconnect() }
        getSystemService(NotificationManager::class.java).cancel(mac.toNotificationId())
    }

    // hidden, but on the allowed list of non-SDK interfaces
    private fun isLinked(bluetoothDevice: BluetoothDevice): Boolean = try {
        BluetoothDevice::class.java.getMethod("isConnected").invoke(bluetoothDevice) as Boolean
    } catch (e: Exception) {
        Log.w(TAG, "can't ask for the link state", e)
        false
    }

    private fun createDevice(
        bluetoothDevice: BluetoothDevice
    ): AppleDevice? {

        val aacpUuid = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")

        val bluetoothManager = getSystemService(BluetoothManager::class.java)
        val bluetoothAdapter = bluetoothManager.adapter

        val device = when {
            bluetoothDevice.uuids?.contains(aacpUuid) == true -> {
                Log.i(TAG, "Apple device detected: ${bluetoothDevice.address.redactMac()}")
                AppleDevice(
                    context = this,
                    bluetoothAdapter = bluetoothAdapter,
                    bluetoothDevice = bluetoothDevice,
                )
            }

            else -> null
        }

        if (device != null) {
            val scope = CoroutineScope(serviceCoroutineScope.coroutineContext + SupervisorJob(serviceCoroutineScope.coroutineContext[Job]))
            observers[device.macAddress] = scope
            scope.launch {
                appleRepository.load(device.macAddress)?.let { entity ->
                    device.loadInitialState(
                        state = AppleState(
                            capabilities = entity.cache.capabilities,
                            magicKeys = entity.cache.magicKeys,
                            controlStates = entity.cache.controlStates,
                        ),
                        settings = entity.settings,
                        metadata = entity.metadata
                    )
                }

                scope.observeMagicKeys(device)
                scope.observeAppleState(device)
                scope.saveControlStates(device)
                scope.observeAppleSettings(device)
                scope.observeAppleMetadata(device)
                scope.observeAppleMicrophoneFrames(device)
                scope.observeTipiAutoConnect(device)
                scope.observeAppleEvents(device)
                scope.observeStemConfig(device)
                scope.observePosture(device)
                scope.observeBatteryLife(device)
                scope.observeShortcuts(device)
                scope.observeConnectionState(device)

                if (isLinked(bluetoothDevice)) connect(device, automatic = true)
            }
        }

        return device
    }

    private val observers: MutableMap<MacAddress, CoroutineScope> = ConcurrentHashMap<MacAddress, CoroutineScope>()

    /** The AirPods hand out the keys to their advertisements when first connected; use them at once. */
    private fun CoroutineScope.observeMagicKeys(device: AppleDevice) = launch {
        var saved = device.state.value.magicKeys
        device.state.map { it.magicKeys }.distinctUntilChanged().collect { keys ->
            keys[MagicKeyType.IRK]?.let { irkMap[device.macAddress] = it }
            keys[MagicKeyType.ENC_KEY]?.let { encKeyMap[device.macAddress] = it }
            bleManager.updateIrkMap(irkMap.toMap())
            bleManager.updateEncKeyMap(encKeyMap.toMap())
            if (keys.isNotEmpty() && keys !== saved) {
                appleRepository.updateCache(device.macAddress) { cache ->
                    cache.copy(magicKeys = cache.magicKeys + keys)
                }
            }
            saved = keys
        }
    }

    /** Saves the control states once they settle, or immediately if disconnect clears them. */
    private fun CoroutineScope.saveControlStates(device: AppleDevice) {
        var previous = device.state.value.controlStates
        launch {
            var pending = emptyMap<ControlCommandIdentifier, ByteArray>()

            suspend fun savePending() {
                if (pending.isEmpty()) return
                withContext(NonCancellable) {
                    appleRepository.updateCache(device.macAddress) { cache ->
                        cache.copy(controlStates = cache.controlStates + pending)
                    }
                    pending = emptyMap()
                }
            }

            try {
                device.state.map { it.controlStates }.distinctUntilChanged().collectLatest { controls ->
                    if (controls == previous) return@collectLatest
                    previous = controls
                    if (controls.isNotEmpty()) {
                        pending = pending + controls
                        delay(500.milliseconds)
                    }
                    savePending()
                }
            } finally {
                savePending()
            }
        }
    }

    private fun CoroutineScope.observeConnectionState(device: Device<*, *, *>) {
        launch {
            var previousConnectionState = ConnectionState.DISCONNECTED
            device.connectionState.collect { state ->
                if (proximityCardWindow.isVisible) proximityCardWindow.updateConnectionState(
                    airPodsConnected = state == ConnectionState.CONNECTED,
                    connecting = state == ConnectionState.CONNECTING
                )

                if (previousConnectionState == ConnectionState.DISCONNECTED && state == ConnectionState.AVAILABLE) {
                    when (device) {
                        is AppleDevice -> {
                            val settings = device.settings.value
                            val state = device.state.value
                            if (
                                settings.alwaysConnectWhenAccessoryDisconnected &&
                                state.state == AccessoryState.Disconnected &&
                                state.componentState.any { it.status == ComponentStatus.IN_EAR || it.status == ComponentStatus.OUT_OF_EAR } &&
                                System.currentTimeMillis() - state.lastDisconnected > 5_000
                            ) {
                                Log.i(TAG, "device ${device.macAddress.toRedactedString()} is nearby and disconnected, connecting")
                                connect(device, automatic = true, withAudio = true)
                            }
                        }
                    }
                }

                if (
                    device is AppleDevice &&
                    previousConnectionState != ConnectionState.CONNECTED &&
                    state == ConnectionState.CONNECTED &&
                    XposedRemotePrefProvider.create().getBoolean("vendor_id_hook", false)
                ) {
                    device.startATT()
                }

                if (previousConnectionState != ConnectionState.CONNECTED && state == ConnectionState.CONNECTED) {
                    launch { lastSeen.record(device.macAddress) }
                    if (device is AppleDevice && device.settings.value.hrmAlertEnabled) device.startHr()
                }

                if (previousConnectionState != state) updateDeviceNotification(device)

                if (state == ConnectionState.CONNECTED) startRingingCallGestures()

                previousConnectionState = state
            }
        }
    }

    /**
     * Pauses local playback when another device takes the AirPods, either by telling us so over
     * smart routing (SetOwnershipToFalse) or by the AirPods withdrawing ownership. Only a real
     * 1 -> 0 transition counts: the first OWNS_CONNECTION after connecting is often 0 because
     * the other host owns the AirPods, and pausing for that would be spurious.
     */
    private fun CoroutineScope.observeAppleEvents(device: AppleDevice) {
        launch {
            device.events.collect { event ->
                when (event) {
                    is AppleEvent.OwnershipToFalseRequest -> {
                        Log.i(TAG, "ownership of ${device.macAddress.toRedactedString()} handed to another device (reverse: ${event.reverseTapped})")
                        MediaController.onOwnershipLost()
                    }
                    is AppleEvent.StemPress -> onStemPress(device, event)
                    is AppleEvent.ShowNearbyUi -> {}
                }
            }
        }
        launch {
            var previous: Byte? = null
            device.state
                .map { it.controlStates[ControlCommandIdentifier.OWNS_CONNECTION]?.firstOrNull() }
                .distinctUntilChanged()
                .collect { owns ->
                    if (previous == 0x01.toByte() && owns == 0x00.toByte()) {
                        Log.i(TAG, "lost ownership of ${device.macAddress.toRedactedString()}")
                        MediaController.onOwnershipLost()
                    }
                    previous = owns
                }
        }
    }

    private suspend fun onStemPress(device: AppleDevice, event: AppleEvent.StemPress) {
        val effect = stemEffect(
            press = event.pressType,
            bud = event.bud,
            settings = device.settings.value,
            cameraOpen = LibrePodsAccessibilityService.isCameraOpen.value
        )
        Log.i(TAG, "stem press ${event.pressType} on ${event.bud}: $effect")
        when (effect) {
            StemEffect.PLAY_PAUSE -> MediaController.togglePlayback()
            StemEffect.NEXT_TRACK -> MediaController.sendNextTrack()
            StemEffect.PREVIOUS_TRACK -> MediaController.sendPreviousTrack()
            StemEffect.CYCLE_LISTENING_MODE -> cycleListeningMode(device)
            StemEffect.SHUTTER -> withContext(Dispatchers.Main) {
                if (LibrePodsAccessibilityService.instance.value?.pressShutter() != true) Log.w(TAG, "no shutter button found")
            }
            StemEffect.BACKGROUND_SOUND -> findAudioOutput(device)?.let { ListenService.toggleSound(this, it) }
            StemEffect.ASSISTANT -> openAssistant()
        }
    }

    fun openAssistant() {
        fun handlers(action: String) = packageManager
            .queryIntentActivities(Intent(action), PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.packageName }

        val default = try {
            Settings.Secure.getString(contentResolver, "assistant")?.substringBefore('/')
        } catch (e: SecurityException) {
            Log.w(TAG, "can't read which assistant is chosen", e)
            null
        }
        val launch = assistantLaunch(default, handlers(Intent.ACTION_VOICE_COMMAND), handlers(Intent.ACTION_ASSIST))
        Log.i(TAG, "opening the assistant: $launch (default: $default)")
        when {
            launch == null -> {}
            launch.byVoice -> MediaController.holdHeadsetButton()
            else -> try {
                startActivity(Intent(Intent.ACTION_ASSIST).setPackage(launch.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                Log.e(TAG, "can't start the assistant", e)
            }
        }
    }

    fun cycleListeningMode(device: AppleDevice) {
        val states = device.state.value.controlStates
        val offered = listeningModes(device).fold(0) { bits, mode -> bits or (1 shl (mode - 1)) }
        val enabled = stemModes(device.state.value, device.metadata.value.model) and offered
        val current = states[ControlCommandIdentifier.LISTENING_MODE]?.getOrNull(0)?.toInt() ?: 0
        device.setControlCommand(ControlCommandIdentifier.LISTENING_MODE, nextListeningMode(current, enabled))
    }

    /** Asks for the presses we handle ourselves, again after each connection as the AirPods forget. */
    private fun CoroutineScope.observeStemConfig(device: AppleDevice) = launch {
        combine(device.settings, LibrePodsAccessibilityService.isCameraOpen, device.connectionState) { settings, camera, connection ->
            if (connection == ConnectionState.CONNECTED) rawGesturesConfig(settings, camera) else null
        }.distinctUntilChanged().collectLatest { config ->
            if (config == null) return@collectLatest
            device.setControlCommand(ControlCommandIdentifier.RAW_GESTURES_CONFIG, config)
        }
    }

    private fun CoroutineScope.observeBatteryLife(device: AppleDevice) = launch {
        val key = device.macAddress.value
        val life = BatteryLife(batteryLives.getFloat(key, 0f).takeIf { it > 0 })
        combine(device.state, device.connectionState) { state, connection ->
            val worn = if (connection != ConnectionState.CONNECTED) emptySet()
            else state.componentState.filter { it.status == ComponentStatus.IN_EAR }.map { BatteryComponent.valueOf(it.component.name) }.toSet()
            state.battery to worn
        }.distinctUntilChanged().collect { (battery, worn) ->
            val known = life.minutesPerPercent
            val minutes = life.update(battery, worn, SystemClock.elapsedRealtime())
            life.minutesPerPercent?.takeIf { it != known }?.let { batteryLives.edit { putFloat(key, it) } }
            if (minutes == _minutesLeft.value[device.macAddress]) return@collect
            _minutesLeft.update { if (minutes == null) it - device.macAddress else it + (device.macAddress to minutes) }
            updateDeviceNotification(device)
        }
    }

    private fun CoroutineScope.observeShortcuts(device: AppleDevice) = launch {
        combine(device.state, device.metadata, device.connectionState) { _, _, connection ->
            if (connection == ConnectionState.CONNECTED) listeningModes(device) else null
        }.filterNotNull().distinctUntilChanged().collect { publishShortcuts(it) }
    }

    /** False when no AirPods could play it. */
    fun toggleSound(context: Context): Boolean {
        if (ListenService.active.value is Listening.Sound) ListenService.stop(context)
        else ListenService.toggleSound(context, devices.value.values.firstNotNullOfOrNull { findAudioOutput(it) } ?: return false)
        return true
    }

    private fun CoroutineScope.observePosture(device: AppleDevice) {
        launch {
            combine(device.settings, device.state, device.connectionState) { settings, state, connection ->
                settings.postureAlertEnabled && connection == ConnectionState.CONNECTED &&
                    state.componentState.any { it.status == ComponentStatus.IN_EAR }
            }.distinctUntilChanged().collectLatest { active ->
                device.setPostureMonitoring(active)
                if (!active) return@collectLatest

                PostureTracker.neckPosture.map { it.isSlouching }.distinctUntilChanged().collectLatest { slouching ->
                    if (slouching) {
                        delay(30.seconds)
                        alerts.posture(device)
                    }
                }
            }
        }
        launch {
            device.settings.collect {
                PostureTracker.slouchThresholdDeg = it.postureAlertThreshold
                PostureTracker.restoreUpright(it.postureUprightPitch)
            }
        }
    }

    private val tipiAttemptedWhileWorn = ConcurrentHashMap.newKeySet<MacAddress>()
    private val lastTipiAttempt = ConcurrentHashMap<MacAddress, Long>()

    /**
     * When the AirPods are in ear but connected to only one other host (e.g. a Mac that took them
     * out of the case first), join as the second multipoint ("TiPi") host without claiming
     * ownership, so that audio can be handed to this device later. Needs the vendor ID hook: the
     * AirPods only treat Apple hosts as multipoint peers. Once per wear session.
     */
    private fun CoroutineScope.observeTipiAutoConnect(device: AppleDevice) {
        launch {
            val retries = MutableStateFlow(0)
            var retryTimer: Job? = null
            var lastRetry = 0
            val earAndSourceState = device.state.map { state ->
                state.componentState.any { it.status == ComponentStatus.IN_EAR } to state.sourceCount
            }.distinctUntilChanged()
            val mac = device.macAddress
            combine(earAndSourceState, device.connectionState, retries, ::Triple)
                .collect { (eligibility, connection, retry) ->
                    if (retry != lastRetry) {
                        retryTimer?.cancel()
                        retryTimer = null
                        lastRetry = retry
                    }
                    val (inEar, sourceCount) = eligibility
                    if (!inEar) tipiAttemptedWhileWorn.remove(mac)
                    if (!inEar || sourceCount != 1 || connection != ConnectionState.AVAILABLE) {
                        retryTimer?.cancel()
                        retryTimer = null
                        return@collect
                    }
                    if (mac in tipiAttemptedWhileWorn) return@collect
                    val now = SystemClock.elapsedRealtime()
                    val wait = lastTipiAttempt[mac]?.let { it + TIPI_COOLDOWN_MS - now } ?: 0L
                    if (wait > 0) {
                        if (retryTimer == null) {
                            retryTimer = launch {
                                delay(wait)
                                retries.update { it + 1 }
                            }
                        }
                        return@collect
                    }
                    retryTimer?.cancel()
                    retryTimer = null
                    if (!XposedRemotePrefProvider.create().getBoolean("vendor_id_hook", false)) return@collect
                    if (!tipiAttemptedWhileWorn.add(mac)) return@collect

                    lastTipiAttempt[mac] = now
                    Log.i(TAG, "device ${mac.toRedactedString()} is in ear with one other host, joining as second host")
                    launch {
                        if (device.connect()) {
                            device.connectAudio()
                        } else {
                            // The AirPods may still have been waking up. Retry after the cooldown.
                            tipiAttemptedWhileWorn.remove(mac)
                            retries.update { it + 1 }
                        }
                    }
                }
        }
    }

    fun observeAppSettings(): Job {
        var oldAppSettings: AppSettingsEntity = appDataRepository.settings.value

        return serviceCoroutineScope.launch {
            appDataRepository.settings.collect { settings ->
                if (oldAppSettings.bleReportDelay != settings.bleReportDelay) {
                    bleManager.updateReportDelay(settings.bleReportDelay)
                }
                if (oldAppSettings.bleScanMode != settings.bleScanMode) {
                    bleManager.updateScanMode(settings.bleScanMode)
                }

                islandWindow.updateSettings(settings)
                oldAppSettings = settings
            }
        }
    }

    private fun CoroutineScope.observeAppleState(device: AppleDevice) {
        launch {
            var previousState = device.state.value

            device.state.collect { state ->
                val deviceSettings = device.settings.value

                if (state.aacpPackets != previousState.aacpPackets) {
                    if (!appDataRepository.state.value.hasConnectedToAACP) {
                        appDataRepository.updateState { it.copy(hasConnectedToAACP = true) }
                    }
                    if (appDataRepository.state.value.firstSuccessfulConnectionTime == null) {
                        appDataRepository.updateState { it.copy(firstSuccessfulConnectionTime = System.currentTimeMillis()) }
                    }
                }

                if (state.state != previousState.state) {
                    if (MediaController.getMusicActive()) {
                        attemptConnect("media")
                    }
                }

                if (state.caseLidOpen != previousState.caseLidOpen) {
                    if (state.caseLidOpen && deviceSettings.showBottomSheetPopup) {
                        fun inCase(component: DeviceComponent, battery: BatteryComponent) =
                            state.componentState.find { it.component == component }?.status == ComponentStatus.IN_CASE ||
                                state.battery.find { it.component == battery }?.status in setOf(BatteryStatus.CHARGING, BatteryStatus.OPTIMIZED_CHARGING)

                        val bothInCase = state.componentState.all { it.status == ComponentStatus.IN_CASE } ||
                            (inCase(DeviceComponent.LEFT, BatteryComponent.LEFT) && inCase(DeviceComponent.RIGHT, BatteryComponent.RIGHT))

                        if (bothInCase || !appDataRepository.settings.value.proximityCardSettings.requireBothBudsInCase) {
                            proximityCardWindow.show(
                                name = device.metadata.value.name,
                                batteries = state.battery,
                                spec = AirPodsSpecs.getSpec(device.metadata.value.model),
                                onConnect = {
                                    connect(device, automatic = false, withAudio = true)
                                    // without the accessory protocol nothing would tell the card about the connection
                                    if (!protocolSupported) proximityCardWindow.close()
                                },
                                airPodsConnected = device.connectionState.value == ConnectionState.CONNECTED || isAudioOutput(device)
                            )
                        } else proximityCardWindow.close()
                    } else proximityCardWindow.close()
                }
                if (state.capabilities != previousState.capabilities) {
                    Log.i(
                        TAG,
                        "capabilities changed for device ${device.macAddress.toRedactedString()}"
                    )
                    Log.d(TAG, "capabilities: ${state.capabilities}")

                    if (state.capabilities.isNotEmpty()) {
                        appleRepository.updateCache(device.macAddress) { cache ->
                            cache.copy(capabilities = state.capabilities)
                        }
                    }
                }

                if (!state.battery.hasSameState(previousState.battery)) {
                    Log.i(
                        TAG,
                        "battery state changed for device ${device.macAddress.toRedactedString()}"
                    )
                    Log.d(TAG, "battery state: ${state.battery.format()}. prev: ${previousState.battery.format()}")

                    Log.d(TAG, "updating widgets")
                    updateWidgets()

                    if (islandWindow.isVisible) {
                        Log.d(TAG, "updating island window")
                        val leftBattery = state.battery.find { it.component == BatteryComponent.LEFT }
                        val rightBattery = state.battery.find { it.component == BatteryComponent.RIGHT }

                        val leftLevel = leftBattery?.level ?: 0
                        val rightLevel = rightBattery?.level ?: 0

                        val displayBatteryLevel = when {
                            leftLevel > 0 && rightLevel > 0 -> minOf(leftLevel, rightLevel)
                            leftLevel > 0 -> leftLevel
                            rightLevel > 0 -> rightLevel
                            else -> 0
                        }

                        islandWindow.updateBattery(displayBatteryLevel)
                    }

                    if (proximityCardWindow.isVisible) proximityCardWindow.updateBatteries(state.battery)

                    updateDeviceNotification(device = device)

                    batteryAlerts(previousState.battery, state.battery).forEach { alert ->
                        when (alert) {
                            is BatteryAlert.Low -> if (deviceSettings.lowBatteryAlerts) alerts.battery(device, alert)
                            is BatteryAlert.Full -> if (deviceSettings.fullyChargedAlerts) alerts.battery(device, alert)
                        }
                    }
                }

                if (state.componentState != previousState.componentState) {
                    Log.i(
                        TAG,
                        "component state changed for device ${device.macAddress.toRedactedString()}"
                    )
                    Log.d(TAG, "component state: ${state.componentState}")
                    startRingingCallGestures()

                    if (deviceSettings.earDetectionEnabled) {
                        processComponentStateChange(
                            device = device,
                            previousComponentState = previousState.componentState,
                            newComponentState = state.componentState,
                            disconnectWhenNotWearing = deviceSettings.disconnectWhenNotWearing
                        )
                    }

                    Log.d(TAG, "updating notification")
                    updateDeviceNotification(device = device)
                }

                if (state.listeningMode != previousState.listeningMode || state.allowOff != previousState.allowOff) {
                    updateListeningModeWidgets()
                    updateDeviceNotification(device = device)
                }

                if (state.conversationAwarenessState != previousState.conversationAwarenessState) {
                    Log.i(
                        TAG,
                        "conversation awareness state changed for device ${device.macAddress.toRedactedString()}"
                    )
                    Log.d(
                        TAG,
                        "conversation awareness state: ${state.conversationAwarenessState}"
                    )

                    val relative = deviceSettings.relativeConversationAwarenessVolumeEnabled
                    when (state.conversationAwarenessState) {
                        // 1 and 2 both mean "started speaking"; only the first one records the volume
                        // to come back to, so a sequence starting at 2 still restores
                        1, 2, 3 -> {
                            if (state.conversationAwarenessState != 3) {
                                MediaController.startSpeaking(pause = deviceSettings.conversationAwarenessPauseMusicEnabled)
                            }
                            val percent = if (state.conversationAwarenessState == 2) deviceSettings.conversationAwarenessReducedVolume
                            else deviceSettings.conversationAwarenessVolume
                            if (!deviceSettings.conversationAwarenessPauseMusicEnabled) MediaController.duckVolume(percent.toInt(), relative)
                        }

                        // 0: the channel closed in the middle of a conversation
                        0, 6, 7, 8, 9 -> MediaController.stopSpeaking()
                    }
                }

                if (state.currentHeartRate?.timestamp != previousState.currentHeartRate?.timestamp) {
                    if (state.currentHeartRate == null) {
                        getSystemService(NotificationManager::class.java).cancel(999)
                        saveHeartRate(heartRateBatch.take(), previousState.heartRateInterval)
                    }
                    state.currentHeartRate?.let { heartRateSample ->
                        Log.i(
                            TAG,
                            "current heart rate changed from device ${device.macAddress.toRedactedString()}"
                        )
                        Log.d(
                            TAG,
                            "current heart rate: ${heartRateSample.bpm} bpm, timestamp: ${heartRateSample.timestamp.toJavaInstant()}. processing."
                        )

                        processHeartRateSample(
                            heartRateSample = heartRateSample,
                            interval = state.heartRateInterval,
                            alertThreshold = deviceSettings.hrmAlertThreshold.takeIf { deviceSettings.hrmAlertEnabled }
                        )
                    }
                }

                if (state.recordingState != previousState.recordingState) {
                    Log.i(
                        TAG,
                        "recording state changed for device ${device.macAddress.toRedactedString()}"
                    )
                    Log.d(TAG, "recording state: ${state.recordingState}")
                    if (previousState.recordingState.isRecording && !state.recordingState.isRecording) {
                        previousState.recordingState.recording?.let { recording ->
                            wavWriters.remove(recording)?.close()
                        }
                    } else if (!previousState.recordingState.isRecording && state.recordingState.isRecording) {
                        state.recordingState.recording?.let { recording ->
                            try {
                                val wavWriter = RecordingWriter(this@LibrePodsService, recording.file, isolate = VoiceIsolationSettings.recorder.value)
                                wavWriters[recording] = wavWriter
                            } catch (e: Exception) {
                                Log.e(TAG, "Failed to create a writer for recording: ${recording.file}", e)
                            }
                        }
                    } else {
                        Log.w(TAG, "Recording state changed but no action taken. previous: ${previousState.recordingState}, current: ${state.recordingState}")
                    }
                }

                previousState = state
            }
        }
    }

    private fun CoroutineScope.observeAppleSettings(device: AppleDevice) {
        launch {
            var previousSettings = device.settings.value

            device.settings.collect { settings ->
                if (settings != previousSettings) {
                    Log.i(TAG, "settings changed for device ${device.macAddress.toRedactedString()}")
                    appleRepository.saveSettings(device.macAddress, settings)
                }
                previousSettings = settings
            }
        }
    }

    private fun CoroutineScope.observeAppleMetadata(device: AppleDevice) {
        launch {
            var previousMetadata = device.metadata.value

            device.metadata.collect { metadata ->
                if (metadata != previousMetadata) {
                    Log.i(TAG, "metadata changed for device ${device.macAddress.toRedactedString()}")
                    appleRepository.saveMetadata(device.macAddress, metadata)

                    createDeviceChannel(device) // renames an existing one
                    updateDeviceNotification(device)
                }
                previousMetadata = metadata
            }
        }
    }

    private fun CoroutineScope.observeAppleMicrophoneFrames(device: AppleDevice) {
        launch {
            device.microphoneFrames.collect { frame ->
                val state = device.state.value

                if (state.recordingState.isRecording) try {
                    eldDecoder.decode(
                        accessUnit = frame.accessUnit
                    ) { pcm ->
                        state.recordingState.recording?.let { wavWriters[it] }?.write(pcm)

                        device.updateMicrophoneState {
                            it.copy(
                                isActive = true,
                                packetsReceived = it.packetsReceived + 1,
                                durationMs = it.durationMs + 30,
                                level = calculateLevel(pcm)
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) { // a bad frame, or one that arrives just after the file was closed
                    Log.w(TAG, "skipped a microphone frame", e)
                }
            }
        }
    }

    fun showIsland(
        device: Device<*, *, *>,
        type: IslandType = IslandType.CONNECTED,
        reversed: Boolean = false,
        otherDeviceName: String? = null
    ) {
        Log.d(TAG, "Showing island window")

        val state = device.state.value
        val settings = device.settings.value

        when (state) {
            is AppleState -> {
                val device = device as AppleDevice
                val state = device.state.value
                val settings = settings as AppleSettings
                val metadata = device.metadata.value

                if (state.componentState.isEmpty()) {
                    Log.w(TAG, "No component state available, can't show island")
                    return
                }

                if (settings.showIslandPopup) {
                    if (!Settings.canDrawOverlays(this)) {
                        Log.w(TAG, "No permission for SYSTEM_ALERT_WINDOW")
                        return
                    }

                    Log.i(TAG, "Showing island for device ${device.macAddress.toRedactedString()}")

                    val leftBattery = state.battery.find { it.component == BatteryComponent.LEFT }?.level ?: 0
                    val rightBattery = state.battery.find { it.component == BatteryComponent.RIGHT }?.level ?: 0
                    val batteryPercentage = leftBattery.coerceAtMost(rightBattery)

                    islandWindow.show(
                        name = metadata.name,
                        batteryLevel = batteryPercentage,
                        type = type,
                        reversed = reversed,
                        otherDeviceName = otherDeviceName,

                        openApp = {
                            val intent = Intent(
                                this,
                                MainActivity::class.java,
                            ).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            startActivity(intent)
                        },

                        showOffListeningMode = 1 in listeningModes(device),
                        showAdaptive = AirPodsSpecs.getSpec(device.metadata.value.model).baseCapabilities.contains(BaseCapability.ADAPTIVE_AUDIO),
                        noiseControlModeValue = state.controlStates[ControlCommandIdentifier.LISTENING_MODE]?.getOrNull(0)?.toInt() ?: 0,
                        onNoiseControlModeChanged = {
                            device.setControlCommand(
                                ControlCommandIdentifier.LISTENING_MODE, it
                            )
                        },
                        adaptiveStrength = state.controlStates[ControlCommandIdentifier.AUTO_ANC_STRENGTH]?.getOrNull(0)?.toInt() ?: 50,
                        onAdaptiveStrengthChanged = {
                            device.setControlCommand(
                                ControlCommandIdentifier.AUTO_ANC_STRENGTH, it
                            )
                        }
                    )
                }
            }

            else -> {
                Log.d(
                    TAG,
                    "Unsupported device state: ${device.state.value.javaClass.simpleName}, not showing island"
                )
                return
            }
        }
    }

    fun updateDeviceNotification(
        device: Device<*, *, *>
    ) {
        val notificationManager = getSystemService(NotificationManager::class.java)

        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            notificationIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notificationId = device.macAddress.toNotificationId()

        if (device.connectionState.value == ConnectionState.CONNECTED || device.connectionState.value == ConnectionState.AVAILABLE) {
            when (device) {
                is AppleDevice -> {
                    Log.d(
                        TAG,
                        "Updating notification for Apple device ${device.macAddress.toRedactedString()}"
                    )

                    val updatedNotificationBuilder =
                        NotificationCompat.Builder(this, "device_${device.macAddress}")
                            .setSmallIcon(R.drawable.ic_airpods)
                            .setContentTitle(device.metadata.value.name)
                            .setContentText(batteryText(device.state.value.battery))
                            .setSubText(minutesLeft.value[device.macAddress]?.let(::timeLeftText))
                            .setOnlyAlertOnce(true)
                            .setContentIntent(pendingIntent)
                            .setCategory(Notification.CATEGORY_STATUS)
                            .setPriority(NotificationCompat.PRIORITY_LOW)
                            .setOngoing(true)
                    if (device.connectionState.value == ConnectionState.CONNECTED) {
                        // Android shows three actions, so leave out the mode that is on already
                        val current = device.state.value.listeningMode
                        listeningModes(device).filter { it != current }.forEach { mode ->
                            updatedNotificationBuilder.addAction(
                                listeningModeIcon(mode),
                                getString(listeningModeLabel(mode)),
                                PendingIntent.getService(
                                    this,
                                    notificationId + mode,
                                    Intent(this, LibrePodsService::class.java).apply {
                                        action = LibrePodsIntents.ACTION_SET_ANC_MODE
                                        putExtra(LibrePodsIntents.Extras.MAC_ADDRESS, device.macAddress.toString())
                                        putExtra(LibrePodsIntents.Extras.ANC_MODE, mode)
                                    },
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                                ),
                            )
                        }
                    } else {
                        updatedNotificationBuilder.addAction(
                            R.drawable.ic_power,
                            getString(R.string.connect),
                            PendingIntent.getService(
                                this,
                                notificationId + 5,
                                Intent(this, LibrePodsService::class.java).apply {
                                    action = LibrePodsIntents.ACTION_CONNECT
                                    putExtra(LibrePodsIntents.Extras.MAC_ADDRESS, device.macAddress.toString())
                                },
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                            )
                        )
                    }

                    val updatedNotification = updatedNotificationBuilder.build()

                    notificationManager.notify(notificationId, updatedNotification)
                }
            }

        } else {
            notificationManager.cancel(notificationId)
        }
    }

    private fun batteryText(battery: Set<Battery>) = battery
        .filter { it.status != BatteryStatus.DISCONNECTED }
        .sortedBy { it.component }
        .joinToString("  ") { "${getString(batteryComponentLabel(it.component))} ${it.level}%" }
        .ifEmpty { getString(R.string.battery_not_available) }

    private fun updateListeningModeWidgets() {
        val manager = AppWidgetManager.getInstance(this)
        NoiseControlWidget.update(this, manager, manager.getAppWidgetIds(ComponentName(this, NoiseControlWidget::class.java)))
    }

    /** The device a listening mode widget controls: its own if configured, else the connected one. */
    fun deviceForWidget(appWidgetId: Int): Device<*, *, *>? =
        widgetConfigRepository.widgetConfigs.value.find { it.appWidgetId == appWidgetId }?.let { devices.value[it.macAddress] }
            ?: devices.value.values.firstOrNull { it.connectionState.value == ConnectionState.CONNECTED }

    fun startForegroundNotification() {
        val disconnectedNotificationChannel = NotificationChannel(
            "foreground_service_status",
            getString(R.string.foreground_service_status),
            NotificationManager.IMPORTANCE_NONE
        )

        val hrmAlertChannel = NotificationChannel(
            "hrm_alert",
            getString(R.string.heart_rate_alert),
            NotificationManager.IMPORTANCE_HIGH
        )

        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(disconnectedNotificationChannel)
        notificationManager.createNotificationChannel(hrmAlertChannel)

        val notificationSettingsIntent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, "foreground_service_status")
        }

        val pendingIntentNotifDisable = PendingIntent.getActivity(
            this,
            0,
            notificationSettingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, "foreground_service_status")
            .setSmallIcon(R.drawable.ic_airpods).setContentTitle(getString(R.string.service_running))
            .setContentText(getString(R.string.foreground_notification_description))
            .setContentIntent(pendingIntentNotifDisable).setCategory(Notification.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW).setOngoing(true).build()

        try {
            startForeground(1, notification)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun updateWidgets() {
        // TODO: Room
        val widgetMobileBatteryEnabled = getSharedPreferences(
            "settings",
            MODE_PRIVATE
        ).getBoolean("show_phone_battery_in_widget", false)

        val appWidgetManager = AppWidgetManager.getInstance(this)
        val componentName = ComponentName(this, BatteryWidget::class.java)
        val widgetIds = appWidgetManager.getAppWidgetIds(componentName)

        val remoteViews = RemoteViews(packageName, R.layout.battery_widget).also { it ->
            val openActivityIntent = PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            it.setOnClickPendingIntent(R.id.battery_widget, openActivityIntent)

            // TODO: device-specific widgets
            val device =
                devices.value.values.firstOrNull { it is AppleDevice && it.state.value.battery.any { it.level > 0 } } as? AppleDevice

            Log.d(TAG, "picked device: ${device?.macAddress?.toRedactedString()} for widget update")

            val battery = device?.state?.value?.battery.orEmpty().filter { it.status != BatteryStatus.DISCONNECTED }
            val leftBattery =
                battery.find { it.component == BatteryComponent.LEFT }
            val rightBattery =
                battery.find { it.component == BatteryComponent.RIGHT }
            val caseBattery =
                battery.find { it.component == BatteryComponent.CASE }

            it.setTextViewText(R.id.left_battery_widget, leftBattery?.let {
                "${it.level}%"
            } ?: "")
            it.setProgressBar(
                R.id.left_battery_progress, 100, leftBattery?.level ?: 0, false
            )
            it.setViewVisibility(
                R.id.left_charging_icon,
                if (leftBattery?.status == BatteryStatus.CHARGING || leftBattery?.status == BatteryStatus.OPTIMIZED_CHARGING) View.VISIBLE else View.GONE
            )

            it.setTextViewText(R.id.right_battery_widget, rightBattery?.let {
                "${it.level}%"
            } ?: "")
            it.setProgressBar(
                R.id.right_battery_progress, 100, rightBattery?.level ?: 0, false
            )
            it.setViewVisibility(
                R.id.right_charging_icon,
                if (rightBattery?.status == BatteryStatus.CHARGING || rightBattery?.status == BatteryStatus.OPTIMIZED_CHARGING) View.VISIBLE else View.GONE
            )

            it.setTextViewText(R.id.case_battery_widget, caseBattery?.let {
                "${it.level}%"
            } ?: "")
            it.setProgressBar(
                R.id.case_battery_progress, 100, caseBattery?.level ?: 0, false
            )
            it.setViewVisibility(
                R.id.case_charging_icon,
                if (caseBattery?.status == BatteryStatus.CHARGING || caseBattery?.status == BatteryStatus.OPTIMIZED_CHARGING) View.VISIBLE else View.GONE
            )

            it.setViewVisibility(
                R.id.phone_battery_widget_container,
                if (widgetMobileBatteryEnabled) View.VISIBLE else View.GONE
            )
            if (widgetMobileBatteryEnabled) {
                val batteryManager = getSystemService(BatteryManager::class.java)
                val batteryLevel =
                    batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                val charging =
                    batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS) == BatteryManager.BATTERY_STATUS_CHARGING
                it.setTextViewText(
                    R.id.phone_battery_widget, "$batteryLevel%"
                )
                it.setViewVisibility(
                    R.id.phone_charging_icon, if (charging) View.VISIBLE else View.GONE
                )
                it.setProgressBar(
                    R.id.phone_battery_progress, 100, batteryLevel, false
                )
            }
        }
        appWidgetManager.updateAppWidget(widgetIds, remoteViews)
    }

    private var a2dpReceiver: BroadcastReceiver? = null

    private fun processComponentStateChange(
        device: Device<*, *, *>,
        previousComponentState: Set<DeviceComponentState>,
        newComponentState: Set<DeviceComponentState>,
        disconnectWhenNotWearing: Boolean
    ) {
        val old = earPresenceOf(previousComponentState)
        val new = earPresenceOf(newComponentState)
        if (old == new) return

        Log.d(TAG, "earPresence: $old -> $new")

        // new != NONE because old!=new
        if (old == EarPresence.NONE) {
            showIsland(
                device = device,
                type = IslandType.CONNECTED
            )
            Log.i(TAG, "User put in at least one component, showing island.")
        }

        // like media: taking a bud out pauses it, putting one back goes on
        ListenService.paused.value = new == EarPresence.NONE || old == EarPresence.FULL

        if (new == EarPresence.NONE && appDataRepository.settings.value.islandSettings.keepCompactVisible) {
            islandWindow.close()
        }

        var justEnabledA2dp = false

        when {
            old == EarPresence.NONE -> {
                Log.d(
                    TAG,
                    "User put in at least one component, enabling audio for device ${device.macAddress.toRedactedString()}"
                )
                device.enableAudio()
                device.connectA2dp()
                justEnabledA2dp = true

                a2dpReceiver?.let { runCatching { unregisterReceiver(it) } }
                a2dpReceiver = device.waitForA2dpConnection(this) {
                    a2dpReceiver = null
                    MediaController.sendPlay()
                    MediaController.iPausedTheMedia = false
                }

                if (MediaController.getMusicActive()) {
                    MediaController.userPlayedTheMedia = true
                }
                // with the audio still connected there is no connection to wait for
                if (new == EarPresence.PARTIAL || isAudioOutput(device)) {
                    MediaController.sendPlay()
                    MediaController.iPausedTheMedia = false
                }
            }

            new == EarPresence.NONE -> {
                MediaController.sendPause(force = true)
                if (disconnectWhenNotWearing) {
                    Log.d(
                        TAG,
                        "Disconnecting audio for device ${device.macAddress.toRedactedString()} because user took out all components and disconnectWhenNotWearing is true"
                    )
                    device.disableAudio()
                    device.disconnectAudio()
                }
            }
        }

        when {
            new == EarPresence.FULL -> {
                Log.d("AirPodsParser", "User put in all components.")
                MediaController.userPlayedTheMedia = false
                if (!justEnabledA2dp) {
                    MediaController.sendPlay()
                    MediaController.iPausedTheMedia = false
                }
            }

            old == EarPresence.FULL -> {
                Log.d("AirPodsParser", "User took one out.")
                MediaController.userPlayedTheMedia = false
                if (new == EarPresence.PARTIAL) {
                    MediaController.sendPause()
                }
            }
        }
    }

    private fun processHeartRateSample(heartRateSample: HeartRateSample, interval: Duration, alertThreshold: Int?) {
        val notificationManager = getSystemService(NotificationManager::class.java)
        if (alertThreshold != null && heartRateSample.bpm > alertThreshold) {
            val notification = NotificationCompat.Builder(this@LibrePodsService, "hrm_alert")
                .setSmallIcon(R.drawable.ic_pulse_alert)
                .setContentTitle(getString(R.string.high_heart_rate))
                .setContentText(
                    getString(
                        R.string.high_heart_rate_notification_text,
                        heartRateSample.bpm
                    )
                )
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setOnlyAlertOnce(true)
                .build()

            notificationManager.notify(999, notification)
            heartRateAlertShown = true
        } else if (heartRateAlertShown) {
            notificationManager.cancel(999)
            heartRateAlertShown = false
        }

        saveHeartRate(heartRateBatch.add(heartRateSample), interval)
    }

    /** Saves a whole batch at once: a database write for each second would keep the storage busy. */
    private fun saveHeartRate(samples: List<HeartRateSample>, interval: Duration) {
        if (samples.isEmpty()) return
        // not the service's scope: the last batch is written while the service stops
        CoroutineScope(Dispatchers.IO).launch { heartRateRepository.insert(samples) }
        saveToHealthConnect(samples, interval)
    }

    private fun saveToHealthConnect(samples: List<HeartRateSample>, interval: Duration) {
        val deviceType = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) >= 7
        ) HealthConnectDevice.TYPE_HEARABLE else HealthConnectDevice.TYPE_UNKNOWN

        val start = (samples.first().timestamp - interval).toJavaInstant()
        val end = samples.last().timestamp.toJavaInstant()
        val record = HeartRateRecord(
            startTime = start,
            endTime = end,
            startZoneOffset = ZoneOffset.systemDefault().rules.getOffset(start),
            endZoneOffset = ZoneOffset.systemDefault().rules.getOffset(end),
            samples = samples.map { HeartRateRecord.Sample(time = it.timestamp.toJavaInstant(), beatsPerMinute = it.bpm.toLong()) },
            metadata = androidx.health.connect.client.records.metadata.Metadata.autoRecorded(
                device = HealthConnectDevice(type = deviceType)
            )
        )

        // not the service's scope: the last batch is written while the service stops
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val client = (application as LibrePodsApplication).getHealthConnectClient() ?: return@launch
                val permission = HealthPermission.getWritePermission(HeartRateRecord::class)
                if (permission in client.permissionController.getGrantedPermissions()) {
                    client.insertRecords(listOf(record))
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error inserting heart rate record", e)
            }
        }
    }

}

private enum class EarPresence { NONE, PARTIAL, FULL }

private fun earPresenceOf(components: Set<DeviceComponentState>): EarPresence {
    if (components.isEmpty()) return EarPresence.NONE
    val inEarCount = components.count { it.status == ComponentStatus.IN_EAR }
    return when (inEarCount) {
        0 -> EarPresence.NONE
        components.size -> EarPresence.FULL
        else -> EarPresence.PARTIAL
    }
}
