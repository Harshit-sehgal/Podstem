package me.kavishdevar.librepods.core.devices

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.AACPManager
import me.kavishdevar.librepods.core.bluetooth.aacp.rtbuddy.proto.SensorServiceType
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AppleEvent
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.att.ATTHandle
import me.kavishdevar.librepods.core.bluetooth.att.ATTManager
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.apple.BuddyState
import me.kavishdevar.librepods.core.data.audio.MicrophoneFrame
import me.kavishdevar.librepods.core.data.audio.MicrophoneState
import me.kavishdevar.librepods.core.data.recording.Recording
import me.kavishdevar.librepods.core.data.recording.RecordingState
import me.kavishdevar.librepods.core.utils.GestureDetector
import me.kavishdevar.librepods.core.utils.HeadTracking
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val TAG = "AppleDevice"
private val POSTURE_INTERVAL = 200.milliseconds

/**
 * While a call rings the AirPods Pro 3 slow down to a report every 200 ms, too few to follow a nod.
 * Only when asked for 5 ms or less do they still send one every 110 ms.
 */
private val CALL_INTERVAL = 5.milliseconds

@SuppressLint("MissingPermission")
class AppleDevice(
    override val context: Context,
    override val bluetoothAdapter: BluetoothAdapter,
    override val bluetoothDevice: BluetoothDevice,
) : Device<AppleState, AppleSettings, AppleMetadata> {
    override val macAddress = MacAddress(bluetoothDevice.address)
    private val _state = MutableStateFlow(AppleState())
    override val state = _state.asStateFlow()

    private val _microphoneState = MutableStateFlow(MicrophoneState())

    /**
     * Not a part of [state]: while the microphone is on it changes with every frame, more than a
     * hundred times a second, and everything that shows or watches [state] would run each time.
     */
    val microphoneState = _microphoneState.asStateFlow()

    private val _settings = MutableStateFlow(AppleSettings())
    override val settings = _settings.asStateFlow()

    private val _metadata = MutableStateFlow(AppleMetadata())
    override val metadata = _metadata.asStateFlow()

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _events = MutableSharedFlow<AppleEvent>()
    val events = _events.asSharedFlow()

    private val _microphoneFrames = MutableSharedFlow<MicrophoneFrame>(
        extraBufferCapacity = 64
    )
    val microphoneFrames = _microphoneFrames.asSharedFlow()

    private val _connectionNumber = MutableStateFlow(0)
    override val connectionNumber = _connectionNumber.asStateFlow()

    fun loadInitialState(state: AppleState, settings: AppleSettings, metadata: AppleMetadata) {
        _state.value = state
        _settings.value = settings
        _metadata.value = metadata
    }

    // exists because audio processing is done by Service and other parts use Device as source of truth for microphone state and I didn't want to make whole updateState public
    fun updateMicrophoneState(
        transform: (MicrophoneState) -> MicrophoneState
    ) {
        _microphoneState.update(transform)
    }

    // should use applestate.state which gives the actual state from proximity instead of creating our own ConnectionSTate.AVAILABLE... well
    internal fun updateConnectionState(
        connectionState: ConnectionState
    ) = _connectionState.update { connectionState }

    internal inline fun updateState(
        transform: (AppleState) -> AppleState
    ) {
        _state.update(transform)
    }

    internal inline fun updateMetadata(
        transform: (AppleMetadata) -> AppleMetadata
    ) {
        _metadata.update(transform)
    }

    fun updateSettings(
        transform: (AppleSettings) -> AppleSettings
    ) {
        _settings.update(transform)
    }

    internal suspend fun emitEvent(event: AppleEvent) {
        _events.emit(event)
    }

    internal fun emitMicrophoneFrame(frame: MicrophoneFrame) {
        if (!_microphoneFrames.tryEmit(frame)) Log.w("AppleDevice", "mic frame buffer full, dropped ts=${frame.timestamp}")
    }

    val aacp = AACPManager(this)
    val att = ATTManager(this)


    // ik, probably wrong place. TODO
    private val gestureDetector by lazy {
        GestureDetector()
    }

    init {
        updateMetadata {
            it.copy(
                name = bluetoothDevice.alias ?: bluetoothDevice.name ?: "Unknown"
            )
        }
    }

    /** Opens the accessory protocol channel. Blocks for seconds, so never call it on the main thread. */
    @Synchronized
    override fun connect(): Boolean {
        if (connectionState.value == ConnectionState.CONNECTED) return true

        _connectionState.update {
            ConnectionState.CONNECTING
        }

        val success = aacp.connect()

        _connectionState.update {
            if (success) ConnectionState.CONNECTED else ConnectionState.DISCONNECTED
        }
        _connectionNumber.update {
            it + 1
        }

        return success
    }

    /** The AirPods closed the protocol channel; the audio connection may well still be there. */
    internal fun onChannelLost() {
        aacp.disconnect()
        att.stop()
        postureMonitoring = false
        _state.update {
            it.copy(
                headTrackingState = BuddyState.INACTIVE,
                hrmState = BuddyState.INACTIVE,
                currentHeartRate = null,
                conversationAwarenessState = 0,
                recordingState = RecordingState()
            )
        }
        _microphoneState.value = MicrophoneState()
        _connectionState.update { ConnectionState.DISCONNECTED }
    }

    /** The Bluetooth link itself went away. */
    fun onLinkLost() {
        _state.update { it.copy(lastDisconnected = System.currentTimeMillis()) }
        onChannelLost()
    }

    override fun disconnect() {
        _state.update {
            it.copy(
                lastDisconnected = System.currentTimeMillis()
            )
        }
        _connectionState.update {
            ConnectionState.DISCONNECTING
        }

        onChannelLost()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            try {
                if (bluetoothDevice.disconnect() == BluetoothStatusCodes.SUCCESS) return
            } catch (e: Exception) {
                Log.w(TAG, "couldn't disconnect the device, trying its profiles", e)
            }
        }
        disconnectAudio()
    }

    fun setControlCommand(identifier: ControlCommandIdentifier, value: ByteArray): Boolean = aacp.sendControlCommand(identifier.value, value)
    fun setControlCommand(identifier: ControlCommandIdentifier, value: Byte): Boolean = aacp.sendControlCommand(identifier.value, value)
    fun setControlCommand(identifier: ControlCommandIdentifier, value: Int): Boolean = aacp.sendControlCommand(identifier.value, value)
    fun setControlCommand(identifier: ControlCommandIdentifier, value: Boolean): Boolean = aacp.sendControlCommand(identifier.value, value)

    suspend fun writeATTCharacteristic(handle: ATTHandle, value: ByteArray): Boolean {
        val success = att.writeCharacteristic(handle, value)
        if (success) {
            when (handle) {
                ATTHandle.LOUD_SOUND_REDUCTION -> _state.update { it.copy(loudSoundReductionEnabled = value.getOrNull(0)?.toInt() == 1) }
                ATTHandle.TRANSPARENCY -> _state.update { it.copy(transparencyData = value) }
                ATTHandle.HEARING_AID -> _state.update { it.copy(hearingAidData = value) }
            }
        }
        return success
    }

    /**
     * Makes the ATT characteristics (transparency, hearing aid, loud sound reduction) available and
     * reads their current values. The AirPods only serve ATT over BR/EDR to a host that presents
     * Apple's vendor ID, so call this only with the vendor ID hook enabled.
     */
    fun startATT() {
        att.start()
        CoroutineScope(Dispatchers.IO).launch {
            val loudSoundReduction = readATTCharacteristic(ATTHandle.LOUD_SOUND_REDUCTION)
            val transparency = readATTCharacteristic(ATTHandle.TRANSPARENCY)
            val hearingAid = readATTCharacteristic(ATTHandle.HEARING_AID)
            _state.update {
                it.copy(
                    loudSoundReductionEnabled = loudSoundReduction?.getOrNull(0)?.toInt() == 1,
                    transparencyData = transparency ?: it.transparencyData,
                    hearingAidData = hearingAid ?: it.hearingAidData
                )
            }
        }
    }

    // polls instead of subscribing to notifications: ATTManager only keeps a bearer open when the
    // AirPods opened it, see there.
    fun observeATTCharacteristic(handle: ATTHandle): Job = CoroutineScope(Dispatchers.IO).launch {
        while (true) {
            val value = readATTCharacteristic(handle)
            if (value != null) {
                when (handle) {
                    ATTHandle.LOUD_SOUND_REDUCTION -> _state.update { it.copy(loudSoundReductionEnabled = value.getOrNull(0)?.toInt() == 1) }
                    ATTHandle.TRANSPARENCY -> _state.update { it.copy(transparencyData = value) }
                    ATTHandle.HEARING_AID -> _state.update { it.copy(hearingAidData = value) }
                }
            }
            delay(1000.milliseconds)
        }
    }

    suspend fun readATTCharacteristic(handle: ATTHandle): ByteArray? = att.readCharacteristic(handle)

    fun requestMicrophoneStream() = aacp.requestMicrophoneStream()
    fun endMicrophoneStream() {
        aacp.endMicrophoneStream()
        reconnectA2dp()
    }

    fun startRecording(recording: Recording) {
        requestMicrophoneStream()
        updateState {
            it.copy(
                recordingState = RecordingState(
                    isRecording = true,
                    recording = recording
                )
            )
        }
    }
    fun stopRecording() {
        endMicrophoneStream()
        updateState {
            it.copy(
                recordingState = RecordingState(
                    isRecording = false,
                    recording = null
                )
            )
        }
        _microphoneState.value = MicrophoneState()
    }

    fun toggleListeningMode(modeBit: Int) {
        val modes = toggleStemMode(stemModes(state.value, metadata.value.model), modeBit)
        setControlCommand(ControlCommandIdentifier.LISTENING_MODE_CONFIGS, modes)
    }

    fun setLongPressAction(side: String, action: StemAction) {
        _settings.update {
            if (side.lowercase() == "left") it.copy(leftLongPressAction = action) else it.copy(rightLongPressAction = action)
        }
    }

    fun renameDevice(input: String) {
        val newName = input.trim().take(60)
        if (newName.isEmpty() || newName == metadata.value.name) return
        if (!aacp.sendRename(newName)) return
        _metadata.update {
            it.copy(name = newName)
        }
    }

    private val motionServiceType: SensorServiceType
        get() = when (metadata.value.model) {
            AirPodsModel.AIRPODS_5, AirPodsModel.AIRPODS_5_WCC -> SensorServiceType.CMA_COMMAND
            else -> if (firmwareMajor >= 8) SensorServiceType.DEVMOTION6 else SensorServiceType.ACTIVITY
        }

    private val firmwareMajor: Int
        get() = metadata.value.firmwareMajor ?: 8

    /**
     * Keeps the motion sensors running slowly in the background, across [startHeadTracking] and
     * [stopHeadTracking] calls of gestures and screens.
     */
    @Volatile
    private var postureMonitoring = false

    fun setPostureMonitoring(enabled: Boolean) {
        if (postureMonitoring == enabled) return
        postureMonitoring = enabled
        if (!enabled) stopHeadTracking()
        else if (state.value.headTrackingState == BuddyState.INACTIVE) startHeadTracking(POSTURE_INTERVAL)
    }

    fun startHeadTracking() = startHeadTracking(_settings.value.headTrackingInterval)

    private var requestedInterval = POSTURE_INTERVAL

    private fun startHeadTracking(interval: Duration) {
        requestedInterval = interval
        val sent = aacp.setSensorServiceReportInterval(motionServiceType, interval)
        if (sent) _state.update { it.copy(headTrackingState = BuddyState.WAITING) }
    }

    /**
     * The model and the firmware decide which sensor service to ask for. What was requested before
     * they were known, or right after an update, may have gone to one that never answers. The
     * AirPods also ignore what is requested before the connection is initialized.
     */
    internal fun retrySensors() {
        if (state.value.hrmState == BuddyState.WAITING) startHr()
        if (state.value.headTrackingState == BuddyState.WAITING) {
            startHeadTracking(requestedInterval)
        }
    }

    fun stopHeadTracking() {
        gestureDetector.stopDetection()
        if (postureMonitoring) {
            startHeadTracking(POSTURE_INTERVAL)
            return
        }
        aacp.setSensorServiceReportInterval(motionServiceType, Duration.ZERO)
        _state.update { it.copy(headTrackingState = BuddyState.INACTIVE) }
    }

    // TODO: multiple callbacks
    fun detectHeadGestures(duringCall: Boolean = false, callback: (Boolean) -> Unit) {
        if (duringCall) startHeadTracking(CALL_INTERVAL)
        else if (postureMonitoring || state.value.headTrackingState != BuddyState.ACTIVE) startHeadTracking()
        val started = gestureDetector.startDetection(HeadTracking.motionReport, callback)
        if (!started) {
            Log.w(TAG, "Failed to start gesture detection, probably because already running.")
        }
    }

    fun setHeadGesturesEnabled(enabled: Boolean) {
        _settings.update {
            it.copy(headGesturesEnabled = enabled)
        }
    }

    fun setHeadTrackingInterval(interval: Duration) {
        _settings.update {
            it.copy(headTrackingInterval = interval)
        }
        startHeadTracking()
    }

    fun setPostureAlertEnabled(enabled: Boolean) {
        _settings.update {
            it.copy(postureAlertEnabled = enabled)
        }
    }

    fun setPostureAlertThreshold(threshold: Int) {
        _settings.update {
            it.copy(postureAlertThreshold = threshold)
        }
    }

    fun setCustomEqEnabled(enabled: Boolean) {
        aacp.setCustomEq(_state.value.customEq.copy(state = if(enabled) 2 else 1))
    }

    fun setCustomEq(low: Int, mid: Int, high: Int) {
        require(low in 0..100)
        require(mid in 0..100)
        require(high in 0..100)
        aacp.setCustomEq(_state.value.customEq.copy(low = low, mid = mid, high = high))
    }

    // AACPManager sets hrmActive true when a valid reading is received
    fun startHr(): Boolean {
        val success = aacp.setSensorServiceReportInterval(
            sensorServiceType = if (firmwareMajor >= 9) SensorServiceType.HEARTRATE_COMMAND else SensorServiceType.HEARTRATE,
            interval = 1.seconds
        )
        if (success) {
            _state.update {
                it.copy(
                    hrmState = BuddyState.WAITING
                )
            }
        }
        return success
    }
    fun stopHr(): Boolean {
        val success = aacp.setSensorServiceReportInterval(
            sensorServiceType = if (firmwareMajor >= 9) SensorServiceType.HEARTRATE_COMMAND else SensorServiceType.HEARTRATE,
            interval = Duration.ZERO
        )
        if (state.value.hrmState != BuddyState.INACTIVE && success) _state.update {
            it.copy(
                hrmState = BuddyState.INACTIVE,
                currentHeartRate = null
            )
        }
        return success
    }

    fun sendRawPacket(data: ByteArray): Boolean = aacp.sendRawPacket(data)
}
