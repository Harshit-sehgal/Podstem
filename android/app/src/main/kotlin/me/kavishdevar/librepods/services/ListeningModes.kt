package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.BaseCapability
import me.kavishdevar.librepods.core.devices.BatteryComponent

/** The modes this pair has, in the order the AirPods cycle through them. */
fun listeningModes(device: AppleDevice): List<Int> =
    listeningModes(device.metadata.value.model, device.state.value.allowOff)

val AppleState.listeningMode: Int? get() = controlStates[ControlCommandIdentifier.LISTENING_MODE]?.getOrNull(0)?.toInt()

val AppleState.allowOff: Int? get() = controlStates[ControlCommandIdentifier.ALLOW_OFF_OPTION]?.getOrNull(0)?.toInt()

fun listeningModes(model: AirPodsModel, allowOff: Int?): List<Int> {
    val capabilities = AirPodsSpecs.getSpec(model).baseCapabilities
    if (BaseCapability.LISTENING_MODE !in capabilities) return emptyList()
    return buildList {
        // older pairs always have an off mode, newer ones only when allowed in the settings
        if (allowOff == 1 || BaseCapability.ADAPTIVE_AUDIO !in capabilities) add(1)
        add(3)
        if (BaseCapability.ADAPTIVE_AUDIO in capabilities) add(4)
        add(2)
    }
}

fun listeningModeLabel(mode: Int): Int = when (mode) {
    1 -> R.string.off
    3 -> R.string.transparency
    4 -> R.string.adaptive
    else -> R.string.noise_cancellation
}

fun listeningModeIcon(mode: Int): Int = when (mode) {
    1 -> R.drawable.ic_listening_off
    3 -> R.drawable.ic_transparency
    4 -> R.drawable.ic_adaptive
    else -> R.drawable.ic_noise_cancellation
}

fun batteryComponentLabel(component: BatteryComponent): Int = when (component) {
    BatteryComponent.LEFT -> R.string.left
    BatteryComponent.RIGHT -> R.string.right
    BatteryComponent.CASE -> R.string.case_alt
    BatteryComponent.HEADSET -> R.string.battery_headset
}
