package me.kavishdevar.librepods.core.bluetooth.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.verifyRPA
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.ComponentStatus
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.core.devices.DeviceComponentState
import me.kavishdevar.librepods.core.devices.format
import me.kavishdevar.librepods.core.devices.hasSameState
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@SuppressLint("MissingPermission")
class BLEManager(
    private val context: Context,
    private val scope: CoroutineScope,

    private var scanMode: Int,
    private var reportDelay: Long,

    private val getDevices: () -> Map<MacAddress, Device<*, *, *>>,

    private var irkMap: Map<MacAddress, ByteArray>,
    private var encKeyMap: Map<MacAddress, ByteArray>,
) {
    companion object {
        private const val TAG = "BLEManager"
    }

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        context.getSystemService(BluetoothManager::class.java)?.adapter
    }

    private val rpasByPublicMac = ConcurrentHashMap<MacAddress, MutableSet<MacAddress>>()
    private val rejectedRandomMac = ConcurrentHashMap.newKeySet<MacAddress>()

    private val nearestAdvertiser = NearestAdvertiser()

    private var flushJob: Job? = null
    private var timeoutJob: Job? = null
    private var restartJob: Job? = null

    private var screenOn = true
    private var batching = true

    /** [at] is elapsedRealtime. */
    data class Sighting(val rssi: Int, val at: Long)

    private val _sightings = MutableStateFlow<Map<MacAddress, Sighting>>(emptyMap())

    /** When and how strongly each device was last heard. */
    val sightings = _sightings.asStateFlow()

    private val timeoutDuration = 5.seconds

    private fun startTimeoutChecker() {
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            while (isActive) {
                delay(if (savePower) timeoutDuration * 2 else timeoutDuration / 2)
                getDevices().values.filterIsInstance<AppleDevice>().forEach { device ->
                    if (device.connectionState.value == ConnectionState.AVAILABLE && !isFresh(device)) {
                        Log.i(TAG, "Device ${device.macAddress.toRedactedString()} timed out (no packets received). setting to DISCONNECTED")
                        device.updateConnectionState(ConnectionState.DISCONNECTED)
                    }
                }
            }
        }
    }

    private fun isFresh(device: Device<*, *, *>): Boolean {
        val lastSeen = _sightings.value[device.macAddress]?.at ?: return false
        // the power saving scan listens a tenth of the time, so allow longer gaps
        val limit = if (savePower) timeoutDuration * 4 else timeoutDuration
        return SystemClock.elapsedRealtime() - lastSeen <= limit.inWholeMilliseconds
    }

    /** The bonded AirPods we have no key for, if there is exactly one pair of them. */
    private val keylessDevice: AppleDevice?
        get() = getDevices().values.filterIsInstance<AppleDevice>().singleOrNull { it.macAddress !in irkMap }

    // With the accessory protocol connected, adverts only matter for popups, which need the screen.
    // Without it they are how we know a bud left the ear, so keep listening properly.
    private val savePower: Boolean
        get() = !screenOn && keylessDevice == null

    fun setScreenOn(on: Boolean) {
        if (screenOn == on) return
        screenOn = on
        // Android allows five scan starts in thirty seconds; don't follow a screen being toggled
        restartJob?.cancel()
        restartJob = scope.launch {
            delay(if (on) 300.milliseconds else 10.seconds)
            stop()
            start()
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            processScanResult(result)
        }

        override fun onBatchScanResults(results: List<ScanResult?>?) {
            results?.filterNotNull()?.forEach { processScanResult(it) }
        }

        override fun onScanFailed(errorCode: Int) {
            Log.e(TAG, "BLE scan failed: $errorCode")
            if (errorCode == SCAN_FAILED_FEATURE_UNSUPPORTED && batching) {
                // not every phone can collect results in batches
                batching = false
                stop()
                start()
            } else if (errorCode == SCAN_FAILED_SCANNING_TOO_FREQUENTLY) {
                scope.launch {
                    delay(30.seconds)
                    stop()
                    start()
                }
            }
        }
    }

    fun start() {
        val bleScanner = bluetoothAdapter?.bluetoothLeScanner
        if (bleScanner == null) {
            Log.w(TAG, "error starting BLE scanner: not available")
            return
        }

        val scanSettings = ScanSettings.Builder()
            .setScanMode(if (savePower) ScanSettings.SCAN_MODE_LOW_POWER else scanMode)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            .setReportDelay(if (!batching) 0L else if (savePower) 5_000L else reportDelay)
            .build()

        val budsFilter = ScanFilter.Builder()
            .setManufacturerData(
                0x004C,
                byteArrayOf(0x07, 0x00, 0x01),
                byteArrayOf(0xFF.toByte(), 0x00, 0xFF.toByte())
            )
            .build()

        val chargingCaseFilter = ScanFilter.Builder()
            .setManufacturerData(
                0x004C,
                byteArrayOf(0x07, 0x00, 0x06),
                byteArrayOf(0xFF.toByte(), 0x00, 0xFF.toByte())
            )
            .build()

        try {
            bleScanner.startScan(listOf(budsFilter, chargingCaseFilter), scanSettings, scanCallback)
            Log.i(TAG, "started BLE scan: savePower=$savePower, mode=$scanMode, delay=$reportDelay")
        } catch (e: Exception) {
            Log.e(TAG, "error starting BLE scan", e)
            return
        }

        startTimeoutChecker()

        flushJob?.cancel()
        // batches are delivered lazily unless asked for
        if (batching && !savePower && reportDelay > 0) flushJob = scope.launch {
            while (isActive) {
                delay(reportDelay.milliseconds)
                try {
                    bleScanner.flushPendingScanResults(scanCallback)
                } catch (e: Exception) {
                    Log.e(TAG, "error flushing pending scan results", e)
                }
            }
        }
    }

    fun stop() {
        flushJob?.cancel()
        timeoutJob?.cancel()
        val bleScanner = bluetoothAdapter?.bluetoothLeScanner ?: return
        try {
            bleScanner.stopScan(scanCallback)
            Log.i(TAG, "stopped BLE scan")
        } catch (e: Exception) {
            Log.e(TAG, "error stopping BLE scan", e)
        }
    }

    fun updateIrkMap(irkMap: Map<MacAddress, ByteArray>) {
        this.irkMap = irkMap
        rejectedRandomMac.clear()
    }

    fun updateEncKeyMap(encKeyMap: Map<MacAddress, ByteArray>) {
        this.encKeyMap = encKeyMap
        rejectedRandomMac.clear()
    }

    fun updateScanMode(scanMode: Int) {
        stop()
        this.scanMode = scanMode
        start()
    }

    fun updateReportDelay(reportDelay: Long) {
        stop()
        this.reportDelay = reportDelay
        start()
    }

    private fun processScanResult(result: ScanResult) {
        val macAddress = MacAddress(result.device.address)
        val manufacturerData = result.scanRecord?.getManufacturerSpecificData(0x004C) ?: return

        if (macAddress !in rejectedRandomMac) {
            if (handleAppleCaseAdvertisement(manufacturerData)) return

            val deviceMac = resolveDeviceMac(macAddress)
            if (deviceMac != null) {
                val device = getDevices()[deviceMac] as? AppleDevice ?: return
                val advert = ProximityAdvert.parse(manufacturerData, encKeyMap[deviceMac]) ?: return
                handleAdvert(device, advert, result.rssi)
                return
            }

            // addresses are random and short-lived, so forget old ones
            if (rejectedRandomMac.size >= 512) rejectedRandomMac.clear()
            rejectedRandomMac.add(macAddress)
        }

        val device = keylessDevice ?: return
        val advert = ProximityAdvert.parse(manufacturerData) ?: return
        val knownModel = device.metadata.value.model
        if (knownModel != AirPodsModel.UNKNOWN && knownModel != advert.model) return
        if (nearestAdvertiser.accept(macAddress, result.rssi, SystemClock.elapsedRealtime())) handleAdvert(device, advert, result.rssi)
    }

    private fun resolveDeviceMac(bleMac: MacAddress): MacAddress? {
        val devices = getDevices()
        if (bleMac in devices) return bleMac

        rpasByPublicMac.entries.find { bleMac in it.value }?.let { return it.key }

        val owner = irkMap.entries.find { (_, irk) -> verifyRPA(bleMac.value, irk) }?.key ?: return null
        Log.i(TAG, "new RPA verified for device ${owner.toRedactedString()}")
        rpasByPublicMac.getOrPut(owner) { ConcurrentHashMap.newKeySet() }.run {
            if (size >= 32) clear()
            add(bleMac)
        }
        return owner
    }

    private fun handleAdvert(device: AppleDevice, advert: ProximityAdvert, rssi: Int) {
        _sightings.update { it + (device.macAddress to Sighting(rssi, SystemClock.elapsedRealtime())) }

        val connected = device.connectionState.value == ConnectionState.CONNECTED
        val before = device.state.value

        device.updateState { state ->
            // the protocol reports exact levels itself; don't let a coarse one overwrite them
            val updates = if (connected && device.macAddress !in encKeyMap) emptyMap() else advert.batteries.associateBy { it.component }
            state.copy(
                battery = (state.battery.filterNot { it.component in updates } + updates.values).toSet(),
                // the protocol announces role changes itself, and while a bud is in the case the sender is that bud
                primaryComponent = if (connected || advert.anyInCase) state.primaryComponent else if (advert.primaryLeft) DeviceComponent.LEFT else DeviceComponent.RIGHT,
                state = advert.state,
                sourceCount = advert.sourceCount,
                // unknown while the sender is outside the case; with no bud inside there is nothing to show
                caseLidOpen = advert.lidOpen ?: (state.caseLidOpen && advert.anyInCase),
                componentState = if (connected) state.componentState else setOf(
                    DeviceComponentState(DeviceComponent.LEFT, advert.left),
                    DeviceComponentState(DeviceComponent.RIGHT, advert.right)
                )
            )
        }

        val after = device.state.value
        if (!before.battery.hasSameState(after.battery)) Log.d(TAG, "battery changed for ${device.macAddress.toRedactedString()}: ${after.battery.format()}")
        if (before.state != after.state) Log.d(TAG, "state changed for ${device.macAddress.toRedactedString()}: ${after.state}, sources: ${after.sourceCount}")
        if (before.caseLidOpen != after.caseLidOpen) Log.d(TAG, "case lid open changed for ${device.macAddress.toRedactedString()}: ${after.caseLidOpen}")

        if (device.metadata.value.color != advert.color || device.metadata.value.model == AirPodsModel.UNKNOWN) {
            device.updateMetadata {
                it.copy(color = advert.color, model = if (it.model == AirPodsModel.UNKNOWN) advert.model else it.model)
            }
        }

        if (device.connectionState.value == ConnectionState.DISCONNECTED) device.updateConnectionState(ConnectionState.AVAILABLE)
    }

    private fun handleAppleCaseAdvertisement(data: ByteArray): Boolean {
        var offset = 0
        while (offset + 2 <= data.size) {
            val kind = data[offset].toInt() and 0xFF
            val rawLength = data[offset + 1].toInt() and 0xFF
            val length = rawLength and 0x1F
            val payloadStart = offset + 2
            val payloadEnd = payloadStart + length

            if (payloadEnd > data.size) break

            if (kind == 0x07 && length >= 17 && data[payloadStart] == 0x06.toByte()) {
                val encrypted = data.copyOfRange(payloadStart + 1, payloadStart + 17)

                for ((publicMac, key) in encKeyMap.toMap()) {
                    val plaintext = try {
                        @SuppressLint("GetInstance")
                        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
                        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
                        cipher.doFinal(encrypted)
                    } catch (_: Exception) {
                        continue
                    }

                    if (!isValidCasePlaintext(plaintext)) continue

                    val batteries = buildSet {
                        for ((component, index) in listOf(
                            BatteryComponent.CASE to 3,
                            BatteryComponent.LEFT to 4,
                            BatteryComponent.RIGHT to 5
                        )) {
                            val raw = plaintext[index].toInt() and 0xFF
                            if (raw == 0xFF) continue
                            val charging = raw and 0x80 != 0
                            add(
                                Battery(
                                    component,
                                    raw and 0x7F,
                                    if (charging) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING,
                                    BatterySource.CASE_ADVERT,
                                    System.currentTimeMillis()
                                )
                            )
                        }
                    }

                    if (batteries.isNotEmpty()) {
                        val device = (getDevices()[publicMac] as? AppleDevice) ?: continue
                        val previousState = device.state.value

                        val updates = batteries.associateBy { it.component }
                        val merged = (previousState.battery.filterNot { it.component in updates } + updates.values).toSet()

                        device.updateState { state ->
                            state.copy(
                                battery = merged
                            )
                        }

                        if (!previousState.battery.hasSameState(merged)) {
                            Log.d(
                                TAG,
                                "battery changed for ${device.macAddress.toRedactedString()} from case: ${device.state.value.battery.format()}"
                            )
                        }
                    }

                    return true
                }
            }
            offset = payloadEnd
        }
        return false
    }

    private fun isValidCasePlaintext(pt: ByteArray): Boolean {
        if (pt.size != 16) return false
        if (pt[1] != 0x20.toByte() || pt[15] != 0.toByte()) return false
        return (3..5).all { index ->
            val battery = pt[index].toInt() and 0xFF
            battery == 0xFF || (battery and 0x7F) <= 100
        }
    }

    fun getCandidateDevicesForProxConnect(): List<Pair<AppleDevice, AccessoryState>> {
        return getDevices().values
            .filterIsInstance<AppleDevice>()
            .filter { device ->
                isFresh(device) &&
                    device.connectionState.value != ConnectionState.CONNECTED &&
                    device.connectionState.value != ConnectionState.CONNECTING &&
                    device.state.value.componentState.any { it.status == ComponentStatus.IN_EAR }
            }
            .map { it to it.state.value.state }
    }
}
