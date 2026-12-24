package me.kavishdevar.librepods.core.devices

import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier

/**
 * The modes a press and hold goes through; bit n-1 is listening mode n. The AirPods take this setting
 * but never report it, so until it was set here we go by what they do out of the box.
 */
fun stemModes(stored: Int?, model: AirPodsModel): Int = stored
    ?: if (BaseCapability.ADAPTIVE_AUDIO in AirPodsSpecs.getSpec(model).baseCapabilities) 0x0E else 0x06

fun stemModes(state: AppleState, model: AirPodsModel): Int =
    stemModes(state.controlStates[ControlCommandIdentifier.LISTENING_MODE_CONFIGS]?.getOrNull(0)?.toInt(), model)

/** The AirPods need two modes to go back and forth between. */
fun toggleStemMode(modes: Int, modeBit: Int): Int {
    val toggled = modes xor modeBit
    return if (modes and modeBit != 0 && toggled.countOneBits() < 2) modes else toggled
}
