package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.StemPressBud
import me.kavishdevar.librepods.core.data.StemPressType
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.ComponentStatus
import me.kavishdevar.librepods.core.devices.DeviceComponentState
import kotlin.math.abs

// The decisions the service makes, kept free of Android so they can be tested.

enum class StemEffect {
    PLAY_PAUSE,
    PREVIOUS_TRACK,
    NEXT_TRACK,
    ASSISTANT,
    BACKGROUND_SOUND,
    CYCLE_LISTENING_MODE,
    SHUTTER,
}

/**
 * Which presses the AirPods should report to us instead of acting on them themselves.
 * 0 leaves everything to the AirPods, which is faster and works without the app.
 */
fun rawGesturesConfig(settings: AppleSettings, cameraOpen: Boolean): Int {
    var bits = 0
    if (
        settings.leftLongPressAction != StemAction.CYCLE_listening_mode_MODES ||
        settings.rightLongPressAction != StemAction.CYCLE_listening_mode_MODES
    ) bits = bits or StemPressType.LONG_PRESS.rawGestureBit
    if (cameraOpen) settings.cameraRemote?.let { bits = bits or it.rawGestureBit }
    return bits
}

private val StemPressType.rawGestureBit: Int
    get() = when (this) {
        StemPressType.SINGLE_PRESS -> 0x01
        StemPressType.DOUBLE_PRESS -> 0x02
        StemPressType.TRIPLE_PRESS -> 0x04
        StemPressType.LONG_PRESS -> 0x08
    }

fun stemEffect(press: StemPressType, bud: StemPressBud, settings: AppleSettings, cameraOpen: Boolean): StemEffect {
    if (cameraOpen && press == settings.cameraRemote) return StemEffect.SHUTTER
    val action = when (press) {
        StemPressType.SINGLE_PRESS -> StemAction.PLAY_PAUSE
        StemPressType.DOUBLE_PRESS -> StemAction.NEXT_TRACK
        StemPressType.TRIPLE_PRESS -> StemAction.PREVIOUS_TRACK
        StemPressType.LONG_PRESS ->
            if (bud == StemPressBud.LEFT) settings.leftLongPressAction else settings.rightLongPressAction
    }
    return when (action) {
        StemAction.PLAY_PAUSE -> StemEffect.PLAY_PAUSE
        StemAction.PREVIOUS_TRACK -> StemEffect.PREVIOUS_TRACK
        StemAction.NEXT_TRACK -> StemEffect.NEXT_TRACK
        StemAction.DIGITAL_ASSISTANT -> StemEffect.ASSISTANT
        StemAction.BACKGROUND_SOUND -> StemEffect.BACKGROUND_SOUND
        StemAction.CYCLE_listening_mode_MODES -> StemEffect.CYCLE_LISTENING_MODE
    }
}

/** Which app is the assistant, and whether it is one that listens for a headset's button. */
data class AssistantLaunch(val byVoice: Boolean, val packageName: String)

/**
 * A voice assistant (Google, Bixby) has to be started by the system: Google turns away other apps
 * that ask for it. One without a voice command, such as Claude or ChatGPT, is opened by name.
 */
fun assistantLaunch(default: String?, voice: List<String>, assist: List<String>): AssistantLaunch? = when {
    default in voice -> AssistantLaunch(true, default!!)
    default in assist -> AssistantLaunch(false, default!!)
    else -> voice.firstOrNull()?.let { AssistantLaunch(true, it) } ?: assist.firstOrNull()?.let { AssistantLaunch(false, it) }
}

private val listeningModeCycle = listOf(1, 3, 4, 2) // off, transparency, adaptive, noise cancellation
private const val DEFAULT_ENABLED_MODES = 0x02 or 0x04

/** [enabledModes] is the LISTENING_MODE_CONFIGS bit field: bit n-1 is listening mode n. */
fun nextListeningMode(current: Int, enabledModes: Int): Int {
    val enabled = if (enabledModes and 0x0F == 0) DEFAULT_ENABLED_MODES else enabledModes
    val start = listeningModeCycle.indexOf(current)
    return (1..listeningModeCycle.size)
        .map { listeningModeCycle[(start + it).mod(listeningModeCycle.size)] }
        .first { enabled and (1 shl (it - 1)) != 0 }
}

sealed interface BatteryAlert {
    val component: BatteryComponent

    data class Low(override val component: BatteryComponent, val level: Int) : BatteryAlert
    data class Full(override val component: BatteryComponent) : BatteryAlert
}

private val lowBatteryThresholds = listOf(20, 10)

fun batteryAlerts(previous: Set<Battery>, current: Set<Battery>): List<BatteryAlert> = current.mapNotNull { now ->
    val before = previous.find { it.component == now.component } ?: return@mapNotNull null
    if (before.status == BatteryStatus.DISCONNECTED) return@mapNotNull null
    val charging = now.status == BatteryStatus.CHARGING || now.status == BatteryStatus.OPTIMIZED_CHARGING
    when {
        now.status == BatteryStatus.DISCONNECTED -> null
        charging && before.level < 100 && now.level == 100 -> BatteryAlert.Full(now.component)
        !charging && lowBatteryThresholds.any { before.level > it && now.level <= it } ->
            BatteryAlert.Low(now.component, now.level)
        else -> null
    }
}

/** Whether an app other than ours plays: a background sound of our own also counts as music to Android. */
fun otherMediaPlaying(musicActive: Boolean, mediaPlayers: Int, ownPlaying: Boolean): Boolean =
    musicActive && (!ownPlaying || mediaPlayers > 1)

/**
 * The volume to lower media to while the wearer talks. [percent] is a share of the current volume
 * when [relative], else of the maximum, which can lie above what the wearer was listening at.
 */
fun duckedVolume(percent: Int, current: Int, max: Int, relative: Boolean): Int =
    minOf((if (relative) current else max) * percent / 100, current)

/** Keeps automatic attempts from hammering a phone that can't open the channel. */
class ConnectBackoff(private val minGapMs: Long) {
    private val lastAttempt = mutableMapOf<String, Long>()

    @Synchronized
    fun tryStart(key: String, now: Long): Boolean {
        val last = lastAttempt[key]
        if (last != null && now - last < minGapMs) return false
        lastAttempt[key] = now
        return true
    }

    @Synchronized
    fun reset(key: String) {
        lastAttempt.remove(key)
    }
}

private val urlPattern = Regex("""https?://\S+""")
private const val MAX_SPOKEN_BODY = 300

/** What to read out for a notification, or null when there is nothing worth saying. */
fun spokenText(app: String, title: String?, text: String?): String? {
    val sender = title?.trim().orEmpty().takeUnless { it.equals(app, ignoreCase = true) }.orEmpty()
    val body = text?.replace(urlPattern, "link")?.trim().orEmpty().take(MAX_SPOKEN_BODY)
    val content = listOf(sender, body).filter { it.isNotEmpty() }.joinToString(": ")
    return if (content.isEmpty()) null else "$app. ${content.take(MAX_SPOKEN_BODY)}"
}

/** A bud lying around is easy to forget; worn or cased AirPods are not. */
fun couldBeLeftBehind(components: Set<DeviceComponentState>): Boolean =
    components.any { it.status == ComponentStatus.OUT_OF_EAR } &&
        components.none { it.status == ComponentStatus.IN_EAR }

data class ScreenButton(
    val id: String?,
    val label: String?,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width get() = right - left
    val height get() = bottom - top
}

private val shutterLabels = listOf("shutter", "take photo", "take picture", "take a photo", "take a picture", "capture")

/**
 * The shutter among a camera app's clickable elements. Most apps name it; for the rest it is the
 * large round thing in the middle of the lower part of the screen.
 */
fun findShutter(buttons: List<ScreenButton>, width: Int, height: Int): ScreenButton? =
    buttons.find { it.id?.contains("shutter", ignoreCase = true) == true }
        ?: buttons.find { button -> shutterLabels.any { button.label?.contains(it, ignoreCase = true) == true } }
        ?: buttons
            .filter { button ->
                button.top > height * 0.6 &&
                    abs((button.left + button.right) / 2 - width / 2) < width * 0.05 &&
                    button.width >= width * 0.12 &&
                    abs(button.width - button.height) < button.width * 0.15
            }
            .maxByOrNull { it.width }

/** What Android only gives from its settings, one app at a time. */
enum class Access { BATTERY, NOTIFICATIONS, ACCESSIBILITY, OVERLAY }

/** Without these, features that are switched on silently do nothing. */
fun missingAccess(settings: AppleSettings, granted: Set<Access>): Set<Access> = buildSet {
    add(Access.BATTERY)
    if (settings.headGesturesEnabled || settings.announceCalls || settings.announceMessages || settings.announceReminders) add(Access.NOTIFICATIONS)
    if (settings.cameraRemote != null) add(Access.ACCESSIBILITY)
    if (
        settings.showIslandPopup || settings.showBottomSheetPopup ||
        StemAction.DIGITAL_ASSISTANT in setOf(settings.leftLongPressAction, settings.rightLongPressAction)
    ) add(Access.OVERLAY)
} - granted
