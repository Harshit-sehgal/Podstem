/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.presentation.viewmodel

import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import me.kavishdevar.librepods.services.LibrePodsService
import me.kavishdevar.librepods.core.devices.ConnectionState
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.billing.BillingManager
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.att.ATTHandle
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.recording.Recording
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.data.xposed.XposedRemotePrefProvider
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.database.app.AppStateEntity
import me.kavishdevar.librepods.repository.AppDataRepository
import me.kavishdevar.librepods.repository.HeartRateHistory
import me.kavishdevar.librepods.repository.HeartRateRange
import me.kavishdevar.librepods.repository.HeartRateRepository
import me.kavishdevar.librepods.repository.RecordingRepository
import kotlin.time.Duration

data class AppleUiState(
    val state: AppleState = AppleState(),
    val settings: AppleSettings = AppleSettings(),
    val metadata: AppleMetadata = AppleMetadata(),

    val appState: AppStateEntity = AppStateEntity(),
    val appSettings: AppSettingsEntity = AppSettingsEntity(),

    val connected: Boolean = true,
    val minutesLeft: Int? = null,

    val isPremium: Boolean = false,
    val vendorIdHook: Boolean = false,
    val recordings: List<Recording> = emptyList(),
)

class AppleViewModel(
    private val device: AppleDevice,
    private val appDataRepository: AppDataRepository,
    private val recordingRepository: RecordingRepository,
    private val heartRateRepository: HeartRateRepository
) : ViewModel(), DeviceViewModel {
    val billingManager = BillingManager

    val events = device.events

    private var attObserveJob: Job? = null

    private val _heartRateRange = MutableStateFlow(HeartRateRange.DAY)
    val heartRateRange = _heartRateRange.asStateFlow()

    /** Read again now and then while someone is looking; new samples are saved once a minute. */
    val heartRateHistory: Flow<HeartRateHistory> = _heartRateRange.transformLatest { range ->
        while (true) {
            emit(heartRateRepository.history(range))
            delay(20.seconds)
        }
    }

    /** How loud the microphone is, apart from [uiState] because it changes with every frame. */
    val microphoneLevel: Flow<Float> = device.microphoneState.map { it.level }.distinctUntilChanged()

    private val deviceDetails = combine(
        device.state,
        device.settings,
        device.metadata,
        device.connectionState
    ) { state, settings, metadata, connection ->
        AppleUiState(
            state = state,
            settings = settings,
            metadata = metadata,
            connected = connection == ConnectionState.CONNECTED
        )
    }

    private val appData = combine(
        appDataRepository.state,
        appDataRepository.settings
    ) { appState, appSettings ->
        Pair(appState, appSettings)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val minutesLeft = LibrePodsService.instance
        .flatMapLatest { it?.minutesLeft ?: flowOf(emptyMap()) }
        .map { it[device.macAddress] }

    val uiState = combine(
        deviceDetails,
        appData,
        billingManager.provider.isPremium,
        minutesLeft
    ) { details, (appState, appSettings), isPremium, minutesLeft ->
        details.copy(
            minutesLeft = minutesLeft,
            isPremium = isPremium,
            vendorIdHook = XposedRemotePrefProvider.create().getBoolean(
                "vendor_id_hook",
                false
            ), // TODO: make this a Flow (even if it means polling every few seconds?)
            appState = appState,
            appSettings = appSettings
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        AppleUiState(
            state = device.state.value,
            settings = device.settings.value,
            metadata = device.metadata.value,
            connected = device.connectionState.value == ConnectionState.CONNECTED,
            isPremium = billingManager.provider.isPremium.value,
            vendorIdHook = XposedRemotePrefProvider.create()
                .getBoolean("vendor_id_hook", false)
        )
    )

    val macAddress get() = device.macAddress

    /** What the phone plays to these AirPods through, or null while they aren't connected. */
    fun audioOutput() = LibrePodsService.instance.value?.findAudioOutput(device)

    /** How strongly the AirPods were last heard, if within the last seconds. */
    val signal: Flow<Int?> = flow {
        while (true) {
            val sighting = LibrePodsService.instance.value?.sightings?.value?.get(device.macAddress)
            emit(sighting?.takeIf { SystemClock.elapsedRealtime() - it.at < 6_000 }?.rssi)
            delay(500.milliseconds)
        }
    }

    fun connect() {
        LibrePodsService.instance.value?.connect(device)
    }

    fun linkCompanion() {
        LibrePodsService.instance.value?.linkCompanion(device)
    }

    fun disconnect() {
        viewModelScope.launch(Dispatchers.IO) { device.disconnect() }
    }

    suspend fun recordings(): List<Recording> = recordingRepository.recordings()

    fun setControlCommand(identifier: ControlCommandIdentifier, value: ByteArray): Boolean =
        device.setControlCommand(identifier, value)

    fun setControlCommand(identifier: ControlCommandIdentifier, value: Byte): Boolean =
        device.setControlCommand(identifier, value)

    fun setControlCommand(identifier: ControlCommandIdentifier, value: Int): Boolean =
        device.setControlCommand(identifier, value)

    fun setControlCommand(identifier: ControlCommandIdentifier, value: Boolean): Boolean =
        device.setControlCommand(identifier, value)

    fun writeATTCharacteristic(handle: ATTHandle, value: ByteArray) {
        viewModelScope.launch {
            device.writeATTCharacteristic(handle, value)
        }
    }

    fun observeATTCharacteristic(handle: ATTHandle) {
            attObserveJob = device.observeATTCharacteristic(handle)
    }
    fun stopObservingATTCharacteristic() {
        attObserveJob?.cancel()
        attObserveJob = null
    }

    fun startRecording() = device.startRecording(recordingRepository.createRecording())
    fun stopRecording() = device.stopRecording()

    fun toggleListeningMode(modeBit: Int) = device.toggleListeningMode(modeBit)

    fun setLongPressAction(side: String, action: StemAction) = device.setLongPressAction(side, action)

    fun renameDevice(newName: String) = device.renameDevice(newName)


    fun startHeadTracking() = device.startHeadTracking()
    fun stopHeadTracking() = device.stopHeadTracking()

    fun setHeadGesturesEnabled(enabled: Boolean) = device.setHeadGesturesEnabled(enabled)

    fun setCustomEqEnabled(enabled: Boolean) = device.setCustomEqEnabled(enabled)
    fun setCustomEq(low: Int, mid: Int, high: Int) = device.setCustomEq(low, mid, high)

    fun detectHeadGestures(callback: (Boolean) -> Unit) = device.detectHeadGestures(callback = callback)
    fun setHeadTrackingInterval(interval: Duration) = device.setHeadTrackingInterval(interval)

    fun setPostureAlertEnabled(enabled: Boolean) = device.setPostureAlertEnabled(enabled)
    fun setPostureAlertThreshold(threshold: Int) = device.setPostureAlertThreshold(threshold)

    fun startHr() = device.startHr()
    fun stopHr() = device.stopHr()
    fun setHeartRateRange(range: HeartRateRange) {
        _heartRateRange.value = range
    }

    fun updateSettings( transform : (AppleSettings) -> AppleSettings) {
        device.updateSettings(transform)
    }

    fun sendRawPacket(data: ByteArray): Boolean = device.sendRawPacket(data)
}
