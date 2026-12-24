package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.StemPressBud
import me.kavishdevar.librepods.core.data.StemPressType
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.ComponentStatus
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.core.devices.DeviceComponentState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutomationTest {
    private val assistantLeft = AppleSettings(leftLongPressAction = StemAction.DIGITAL_ASSISTANT)
    private val cameraSingle = AppleSettings(cameraRemote = StemPressType.SINGLE_PRESS)

    @Test
    fun `the AirPods keep handling presses nothing is customised for`() {
        assertEquals(0, rawGesturesConfig(AppleSettings(), cameraOpen = false))
        assertEquals(0, rawGesturesConfig(cameraSingle, cameraOpen = false))
    }

    @Test
    fun `presses we act on are requested raw`() {
        assertEquals(0x08, rawGesturesConfig(assistantLeft, cameraOpen = false))
        assertEquals(0x01, rawGesturesConfig(cameraSingle, cameraOpen = true))
        assertEquals(0x09, rawGesturesConfig(assistantLeft.copy(cameraRemote = StemPressType.SINGLE_PRESS), cameraOpen = true))
    }

    @Test
    fun `a raw hold does what its own side is set to`() {
        assertEquals(StemEffect.ASSISTANT, stemEffect(StemPressType.LONG_PRESS, StemPressBud.LEFT, assistantLeft, cameraOpen = false))
        assertEquals(StemEffect.CYCLE_LISTENING_MODE, stemEffect(StemPressType.LONG_PRESS, StemPressBud.RIGHT, assistantLeft, cameraOpen = false))
    }

    @Test
    fun `background sounds on one side need raw holds`() {
        val soundsRight = AppleSettings(rightLongPressAction = StemAction.BACKGROUND_SOUND)
        assertEquals(0x08, rawGesturesConfig(soundsRight, cameraOpen = false))
        assertEquals(StemEffect.BACKGROUND_SOUND, stemEffect(StemPressType.LONG_PRESS, StemPressBud.RIGHT, soundsRight, cameraOpen = false))
    }

    @Test
    fun `the camera wins while it is open`() {
        assertEquals(StemEffect.SHUTTER, stemEffect(StemPressType.SINGLE_PRESS, StemPressBud.LEFT, cameraSingle, cameraOpen = true))
        // the camera closed between the press and its delivery: behave like a normal press
        assertEquals(StemEffect.PLAY_PAUSE, stemEffect(StemPressType.SINGLE_PRESS, StemPressBud.LEFT, cameraSingle, cameraOpen = false))
    }

    @Test
    fun `cycling visits only the enabled listening modes`() {
        // off 0x01, noise cancellation 0x02, transparency 0x04, adaptive 0x08; modes are 1..4 in that order
        assertEquals(3, nextListeningMode(current = 2, enabledModes = 0x06))
        assertEquals(2, nextListeningMode(current = 3, enabledModes = 0x06))
        assertEquals(4, nextListeningMode(current = 3, enabledModes = 0x0E))
        assertEquals(2, nextListeningMode(current = 1, enabledModes = 0x02))
        // nothing known yet: the iPhone default of noise cancellation and transparency
        assertEquals(2, nextListeningMode(current = 3, enabledModes = 0))
    }

    private fun battery(component: BatteryComponent, level: Int, status: BatteryStatus = BatteryStatus.NOT_CHARGING) =
        Battery(component, level, status, BatterySource.AACP, 0)

    @Test
    fun `low battery is announced once per threshold`() {
        val l = BatteryComponent.LEFT
        assertEquals(listOf(BatteryAlert.Low(l, 20)), batteryAlerts(setOf(battery(l, 21)), setOf(battery(l, 20))))
        assertEquals(emptyList(), batteryAlerts(setOf(battery(l, 20)), setOf(battery(l, 19))))
        assertEquals(listOf(BatteryAlert.Low(l, 9)), batteryAlerts(setOf(battery(l, 12)), setOf(battery(l, 9))))
        assertEquals(emptyList(), batteryAlerts(emptySet(), setOf(battery(l, 9))), "first reading is not a crossing")
        assertEquals(emptyList(), batteryAlerts(setOf(battery(l, 30)), setOf(battery(l, 0, BatteryStatus.DISCONNECTED))))
        assertEquals(emptyList(), batteryAlerts(setOf(battery(l, 30)), setOf(battery(l, 15, BatteryStatus.CHARGING))))
    }

    @Test
    fun `reaching full while charging is announced`() {
        val c = BatteryComponent.CASE
        assertEquals(
            listOf(BatteryAlert.Full(c)),
            batteryAlerts(setOf(battery(c, 99, BatteryStatus.CHARGING)), setOf(battery(c, 100, BatteryStatus.CHARGING)))
        )
        assertEquals(emptyList(), batteryAlerts(setOf(battery(c, 99)), setOf(battery(c, 100))))
    }

    @Test
    fun `ducking never raises the volume`() {
        assertEquals(4, duckedVolume(percent = 43, current = 10, max = 15, relative = true))
        assertEquals(6, duckedVolume(percent = 43, current = 10, max = 15, relative = false))
        assertEquals(3, duckedVolume(percent = 43, current = 3, max = 15, relative = false))
    }

    @Test
    fun `connection attempts back off after a failure`() {
        val backoff = ConnectBackoff(minGapMs = 30_000)
        assertTrue(backoff.tryStart("a", now = 0))
        assertFalse(backoff.tryStart("a", now = 29_000))
        assertTrue(backoff.tryStart("b", now = 29_000))
        assertTrue(backoff.tryStart("a", now = 30_000))
    }

    @Test
    fun `announcements read like a person would`() {
        assertEquals("Messages. Asha: On my way", spokenText("Messages", "Asha", "On my way"))
        assertEquals("Messages. Asha: See link", spokenText("Messages", "Asha", "See https://example.com/a?b=c"))
        assertEquals("Phone. Asha", spokenText("Phone", "Asha", null))
        assertEquals("Mail. Hello", spokenText("Mail", "Mail", "Hello"))
        assertNull(spokenText("Mail", null, "  "))
        assertTrue(spokenText("Mail", "Asha", "word ".repeat(200))!!.length < 330)
    }

    @Test
    fun `only AirPods outside their case count as left behind`() {
        val inEar = DeviceComponentState(DeviceComponent.LEFT, ComponentStatus.IN_EAR)
        val outLeft = DeviceComponentState(DeviceComponent.LEFT, ComponentStatus.OUT_OF_EAR)
        val caseRight = DeviceComponentState(DeviceComponent.RIGHT, ComponentStatus.IN_CASE)
        assertTrue(couldBeLeftBehind(setOf(outLeft, caseRight)))
        assertFalse(couldBeLeftBehind(setOf(caseRight)))
        assertFalse(couldBeLeftBehind(emptySet()))
        assertFalse(couldBeLeftBehind(setOf(inEar, caseRight)), "worn AirPods go where the wearer goes")
    }

    @Test
    fun `the shutter is found by name, else by shape`() {
        val gallery = ScreenButton(id = "app:id/gallery", label = "Gallery", left = 60, top = 1900, right = 200, bottom = 2040)
        val round = ScreenButton(id = null, label = null, left = 440, top = 1870, right = 640, bottom = 2070)
        val mode = ScreenButton(id = null, label = "Video", left = 460, top = 1700, right = 620, bottom = 1760)
        val named = ScreenButton(id = "app:id/shutter_button", label = null, left = 800, top = 900, right = 900, bottom = 1000)
        assertEquals(named, findShutter(listOf(gallery, round, named), width = 1080, height = 2400))
        assertEquals(round, findShutter(listOf(gallery, mode, round), width = 1080, height = 2400))
        assertNull(findShutter(listOf(gallery, mode), width = 1080, height = 2400))
        val spoken = ScreenButton(id = null, label = "Take photo", left = 0, top = 0, right = 50, bottom = 50)
        assertEquals(spoken, findShutter(listOf(gallery, spoken), width = 1080, height = 2400))
    }

    @Test
    fun `the assistant the phone is set to use is asked by name`() {
        val voice = listOf("google", "bixby")
        val assist = listOf("google", "claude")
        assertEquals(AssistantLaunch(byVoice = true, "bixby"), assistantLaunch("bixby", voice, assist))
        assertEquals(AssistantLaunch(byVoice = false, "claude"), assistantLaunch("claude", voice, assist))
    }

    @Test
    fun `without a usable default any assistant is better than none`() {
        assertEquals(AssistantLaunch(byVoice = true, "google"), assistantLaunch(null, listOf("google", "bixby"), emptyList()))
        assertEquals(AssistantLaunch(byVoice = false, "claude"), assistantLaunch("gone", emptyList(), listOf("claude")))
        assertEquals(null, assistantLaunch("gone", emptyList(), emptyList()))
    }

    @Test
    fun `our own sound does not count as music to pause and start again`() {
        assertTrue(otherMediaPlaying(musicActive = true, mediaPlayers = 1, ownPlaying = false))
        assertFalse(otherMediaPlaying(musicActive = true, mediaPlayers = 1, ownPlaying = true))
        assertTrue(otherMediaPlaying(musicActive = true, mediaPlayers = 2, ownPlaying = true))
        assertFalse(otherMediaPlaying(musicActive = false, mediaPlayers = 0, ownPlaying = false))
    }

    @Test
    fun `only access that a switched on feature needs is asked for`() {
        val nothing = AppleSettings(headGesturesEnabled = false, showIslandPopup = false, showBottomSheetPopup = false)
        assertEquals(setOf(Access.BATTERY), missingAccess(nothing, granted = emptySet()))
        assertEquals(emptySet<Access>(), missingAccess(nothing, granted = setOf(Access.BATTERY)))
        assertEquals(
            setOf(Access.NOTIFICATIONS, Access.ACCESSIBILITY, Access.OVERLAY),
            missingAccess(
                nothing.copy(announceMessages = true, cameraRemote = StemPressType.SINGLE_PRESS, showIslandPopup = true),
                granted = setOf(Access.BATTERY)
            )
        )
        // calls in other apps can only be answered through their notification
        assertEquals(setOf(Access.NOTIFICATIONS), missingAccess(nothing.copy(headGesturesEnabled = true), granted = setOf(Access.BATTERY)))
        // the assistant opens from the background, which Android allows with the overlay permission
        assertEquals(setOf(Access.OVERLAY), missingAccess(nothing.copy(leftLongPressAction = StemAction.DIGITAL_ASSISTANT), granted = setOf(Access.BATTERY)))
    }
}
