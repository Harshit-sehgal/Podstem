package me.kavishdevar.librepods

import android.bluetooth.BluetoothManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import androidx.navigation3.runtime.NavBackStack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.audio.decodeRecording
import me.kavishdevar.librepods.core.data.audio.MicrophoneState
import me.kavishdevar.librepods.core.data.recording.RecordingState
import me.kavishdevar.librepods.core.devices.*
import me.kavishdevar.librepods.core.utils.HeadTracking
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.navigation.*
import me.kavishdevar.librepods.services.BackgroundSound
import me.kavishdevar.librepods.services.ListenService
import me.kavishdevar.librepods.services.Listening
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.sin

/** Draws the real screens with made-up AirPods and says what they cost. Only in lab builds. */
class BenchActivity : ComponentActivity() {
    private var shown by mutableStateOf<Screen?>(null)
    private val app get() = application as LibrePodsApplication
    private val adapter by lazy { getSystemService(BluetoothManager::class.java).adapter }
    private val device by lazy { AppleDevice(applicationContext, adapter, adapter.getRemoteDevice("AA:BB:CC:DD:EE:F0")) }
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var worst = 0L
    @Volatile private var running = true

    private fun say(text: String) = Log.w("LABRESULT", text)

    private fun battery() = listOf(BatteryComponent.LEFT, BatteryComponent.RIGHT, BatteryComponent.CASE).map {
        Battery(it, 80, BatteryStatus.NOT_CHARGING, BatterySource.BUDS_ADVERT, System.currentTimeMillis())
    }.toSet()

    private fun state(state: AppleState) = device.loadInitialState(state, device.settings.value, device.metadata.value)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        device.loadInitialState(
            AppleState(battery = battery()),
            AppleSettings(),
            AppleMetadata(name = "Bench", model = AirPodsModel.AIRPODS_PRO_3)
        )
        device.updateConnectionState(ConnectionState.CONNECTED)
        setContent {
            LibrePodsTheme {
                SharedTransitionLayout {
                    CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                        Box(Modifier.fillMaxSize()) {
                            shown?.let {
                                RenderScreenContent(
                                    screen = it,
                                    backStack = NavBackStack(Screen.DeviceList, it),
                                    backRequests = Channel<CompletableDeferred<Unit>>(1),
                                    devices = mapOf(device.macAddress to device),
                                    appDataRepository = app.appDataRepository,
                                    recordingRepository = app.recordingRepository,
                                    heartRateRepository = app.heartRateRepository,
                                    showReleaseNotes = false,
                                    updatesShown = {},
                                    onboardingComplete = {}
                                )
                            }
                        }
                    }
                }
            }
        }
        // the longest time that the main thread leaves a message waiting
        thread {
            while (running) {
                val sent = SystemClock.uptimeMillis()
                val done = java.util.concurrent.CountDownLatch(1)
                main.post { worst = maxOf(worst, SystemClock.uptimeMillis() - sent); done.countDown() }
                done.await()
                Thread.sleep(3)
            }
        }
        val sound = intent.getStringExtra("sound")
        lifecycleScope.launch { if (sound == null) runAll() else play(BackgroundSound.valueOf(sound)) }
    }

    override fun onDestroy() { running = false; super.onDestroy() }

    private suspend fun open(name: String, screen: Screen, report: Boolean = true) {
        shown = null
        delay(1200)
        worst = 0
        val cpu = SystemClock.currentThreadTimeMillis()
        shown = screen
        delay(4000)
        if (report) say("$name.open worst_freeze_ms=$worst main_cpu_ms=${SystemClock.currentThreadTimeMillis() - cpu}")
    }

    private suspend fun look(name: String, seconds: Int = 10, everyMs: Long = 0, change: (Int) -> Unit = {}) {
        val job = if (everyMs > 0) lifecycleScope.launch(Dispatchers.Default) {
            var i = 0
            while (isActive) { change(i++); delay(everyMs) }
        } else null
        delay(500)
        worst = 0
        val cpu = SystemClock.currentThreadTimeMillis()
        val all = Process.getElapsedCpuTime()
        delay(seconds * 1000L)
        say("$name main_cpu_ms_per_s=${(SystemClock.currentThreadTimeMillis() - cpu) / seconds} process_cpu_ms_per_s=${(Process.getElapsedCpuTime() - all) / seconds} worst_freeze_ms=$worst")
        job?.cancel()
    }

    private suspend fun recordings(count: Int) = withContext(Dispatchers.IO) {
        val folder = app.recordingRepository.createRecording().file.parentFile!!
        folder.mkdirs()
        folder.listFiles()?.forEach { it.delete() }
        val head = ByteBuffer.allocate(44 + 640).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(676).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(64000).putInt(128000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(640).array()
        repeat(count) {
            val file = app.recordingRepository.createRecording().file
            file.writeBytes(head)
            file.setLastModified(1_750_000_000_000 + (it * 7919L % count) * 3_600_000)
        }
        say("recordings_$count files=${folder.listFiles()?.size}")
    }

    private fun motion(i: Int) {
        val report = ByteBuffer.allocate(49).order(ByteOrder.LITTLE_ENDIAN)
        report.put(0, 3)
        for (k in 0..2) report.putShort(11 + 2 * k, (8000 * sin(i / 20.0 + k)).toInt().toShort())
        for (k in 0..2) report.putShort(17 + 2 * k, (900 * sin(i / 9.0 + k)).toInt().toShort())
        report.putShort(45, i.toShort())
        HeadTracking.updateFromPayload(ByteArray(9) + report.array())
    }

    private val advert: (Int) -> Unit = { state(device.state.value.copy(battery = battery())) }

    /** Plays a background sound on the emulator's own speaker, for lab/sound.sh to look at from outside. */
    private suspend fun play(sound: BackgroundSound) {
        running = false
        sound.recording?.let { recording ->
            withContext(Dispatchers.IO) {
                repeat(3) {
                    val start = SystemClock.elapsedRealtime()
                    val samples = decodeRecording(this@BenchActivity, recording).size
                    say("$sound.decode ms=${SystemClock.elapsedRealtime() - start} kb=${samples / 512} seconds=${samples / 96_000}")
                }
            }
        }
        val speaker = getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .first { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        ListenService.start(this, Listening.Sound(sound), speaker)
        delay(6000)
        say("$sound.playing ${ListenService.active.value}")
        say("ready")
        delay(75_000)
        ListenService.paused.value = true
        say("$sound.paused"); delay(4000)
        ListenService.paused.value = false
        say("$sound.resumed"); delay(4000)
        val start = SystemClock.uptimeMillis()
        ListenService.stop(this)
        main.post { say("$sound.stop main_blocked_ms=${SystemClock.uptimeMillis() - start}") }
        delay(1000)
        say("$sound.stopped active=${ListenService.active.value}")
        say("done")
    }

    private suspend fun runAll() {
        val mac = device.macAddress
        delay(3000)
        val recording = Screen.Recording(mac)
        open("warm", recording, false); open("warm", Screen.AppleScreen(mac), false); open("warm", recording, false)
        for (n in intent.getStringExtra("counts")!!.split(",").map { it.toInt() }) {
            shown = null
            recordings(n)
            repeat(2) { open("recordings_$n", recording) }
            look("recordings_$n.adverts", everyMs = 500, change = advert)
            look("recordings_$n.quiet", 5)
            Runtime.getRuntime().gc(); delay(500)
            val info = Debug.MemoryInfo().also(Debug::getMemoryInfo)
            say("recordings_$n.memory pss_kb=${info.totalPss} heap_kb=${Runtime.getRuntime().run { totalMemory() - freeMemory() } / 1024}")
        }
        recordings(0)

        open("recording_now", recording, false)
        state(device.state.value.copy(recordingState = RecordingState(true, app.recordingRepository.createRecording())))
        delay(1500)
        look("recording_now.levels_133_per_s", everyMs = 7) { i ->
            device.updateMicrophoneState { MicrophoneState(true, i.toLong(), 0, i * 30L, 0.5f + 0.4f * sin(i / 5f)) }
        }
        open("airpods", Screen.AppleScreen(mac), false)
        look("airpods.while_recording_133_per_s", everyMs = 7) { i ->
            device.updateMicrophoneState { MicrophoneState(true, i.toLong(), 0, i * 30L, 0.5f + 0.4f * sin(i / 5f)) }
        }
        state(device.state.value.copy(recordingState = RecordingState(), microphoneState = MicrophoneState()))

        repeat(2) { open("airpods", Screen.AppleScreen(mac)) }
        look("airpods.adverts", everyMs = 500, change = advert)
        look("airpods.quiet", 5)
        repeat(2) { open("list", Screen.DeviceList) }
        look("list.adverts", everyMs = 500, change = advert)
        look("list.quiet", 5)
        repeat(2) { open("head", Screen.HeadTracking(mac)) }
        look("head.reports_25_per_s", everyMs = 40, change = ::motion)
        look("head.quiet", 5)
        val others = listOf(
            "heart" to Screen.HeartRate(mac), "settings" to Screen.AppSettings, "appearance" to Screen.AppAppearance,
            "colors" to Screen.AppColorSettings, "haze" to Screen.HazeSettings, "island" to Screen.IslandSettings,
            "island_compact" to Screen.IslandCompactCustomize, "island_expanded" to Screen.IslandExpandedCustomize,
            "proxcard" to Screen.ProxCardCustomize, "accessibility" to Screen.Accessibility(mac),
            "equalizer" to Screen.Equalizer(mac), "find" to Screen.Find(mac), "listen" to Screen.Listen(mac),
            "overlay" to Screen.OverlaySettings(mac), "alerts" to Screen.AlertsAndAnnouncements(mac),
            "licenses" to Screen.OpenSourceLicenses, "releasenotes" to Screen.ReleaseNotes,
        )
        for ((name, screen) in others) {
            repeat(2) { open(name, screen) }
            look("$name.quiet", 3)
        }
        say("done")
    }
}
