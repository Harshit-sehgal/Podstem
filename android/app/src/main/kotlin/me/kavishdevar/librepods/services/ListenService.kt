package me.kavishdevar.librepods.services

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRouting
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Handler
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.audio.VoiceIsolation
import me.kavishdevar.librepods.audio.VoiceIsolationSettings
import me.kavishdevar.librepods.audio.decodeRecording
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.milliseconds

private const val TAG = "ListenService"
private const val EXTRA_SOUND = "sound"
private const val EXTRA_OUTPUT = "output"
private const val ACTION_STOP = "app.podstem.STOP_LISTENING"
private const val CHANNEL = "listen"
private const val NOTIFICATION = 4711
private const val SOUND_BUFFER_MS = 1000L
private const val SOUND_BUFFER_BYTES = (LISTEN_SAMPLE_RATE * 4 * SOUND_BUFFER_MS / 1000).toInt() // 16 bit stereo

sealed interface Listening {
    data object Room : Listening
    data class Sound(val sound: BackgroundSound) : Listening
}

/** [endsAt] is in elapsedRealtime. */
data class SleepTimer(val minutes: Int, val endsAt: Long = SystemClock.elapsedRealtime() + minutes * 60_000L)

/**
 * Plays the phone's microphone (Live Listen) or a background sound on the AirPods, also with the
 * screen off. It never plays on the phone itself: the microphone would hear it and howl.
 */
class ListenService : Service() {
    companion object {
        private val _active = MutableStateFlow<Listening?>(null)
        val active: StateFlow<Listening?> = _active.asStateFlow()

        /** How much louder Live Listen makes the room. */
        val gain = MutableStateFlow(3f)
        val soundVolume = MutableStateFlow(0.5f)

        /** What the tile and a press and hold play: the sound chosen last. */
        val lastSound = MutableStateFlow(BackgroundSound.RAIN)

        /** Ends the background sound; null lets it go on until stopped. */
        val sleepTimer = MutableStateFlow<SleepTimer?>(null)

        /** Set while the wearer has taken a bud out. */
        val paused = MutableStateFlow(false)

        /** Restores the choices above and keeps them from now on, all but the timer. */
        suspend fun remember(context: Context) {
            val saved = context.getSharedPreferences("listen", MODE_PRIVATE)
            gain.value = saved.getFloat("gain", gain.value)
            soundVolume.value = saved.getFloat("volume", soundVolume.value)
            lastSound.value = BackgroundSound.entries.find { it.name == saved.getString("sound", null) } ?: lastSound.value
            combine(gain, soundVolume, lastSound, ::Triple).drop(1).debounce(500.milliseconds).collect { (gain, volume, sound) ->
                saved.edit {
                    putFloat("gain", gain)
                    putFloat("volume", volume)
                    putString("sound", sound.name)
                }
            }
        }

        fun toggleSound(context: Context, output: AudioDeviceInfo) {
            if (active.value is Listening.Sound) stop(context)
            else start(context, Listening.Sound(lastSound.value), output)
        }

        fun start(context: Context, what: Listening, output: AudioDeviceInfo) {
            try {
                context.startForegroundService(
                    Intent(context, ListenService::class.java)
                        .putExtra(EXTRA_SOUND, (what as? Listening.Sound)?.sound?.name)
                        .putExtra(EXTRA_OUTPUT, output.id)
                )
            } catch (e: IllegalStateException) { // not on screen, and the system doesn't allow it this time
                Log.w(TAG, "can't start from the background", e)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ListenService::class.java))
        }
    }

    @Volatile
    private var playing: Thread? = null

    private val scope = MainScope()

    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), RECEIVER_NOT_EXPORTED)
        // a sound sleeps for half a second at a time, so tell it what can't wait that long
        scope.launch { merge(soundVolume, sleepTimer, paused).collect { LockSupport.unpark(playing) } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val what = intent?.getStringExtra(EXTRA_SOUND)?.let { Listening.Sound(BackgroundSound.valueOf(it)) } ?: Listening.Room
        val output = getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.id == intent?.getIntExtra(EXTRA_OUTPUT, -1) }
        try {
            startForeground(
                NOTIFICATION,
                notification(what),
                if (what == Listening.Room) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } catch (e: Exception) { // the permission was taken away, or the app is no longer on screen
            Log.e(TAG, "can't start listening", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (output == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        stopPlaying()
        paused.value = false
        _active.value = what
        if (what is Listening.Sound) lastSound.value = what.sound
        else sleepTimer.value = null // it only ends sounds, and would be over by the next one
        playing = thread(start = false, name = "listen", priority = Thread.MAX_PRIORITY) {
            try {
                play(what, output)
            } catch (e: Exception) {
                // stopping also ends the decoding of a recording, half way through
                if (playing == Thread.currentThread()) Log.e(TAG, "listening failed", e)
            }
            // ended by itself, not by a stop or by the next sound
            if (playing == Thread.currentThread()) stopSelf()
        }.also {
            playing = it // the loop checks this, so set it before the thread runs
            it.start()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        stopPlaying()
        unregisterReceiver(noisy)
        _active.value = null
        sleepTimer.value = null
        super.onDestroy()
    }

    private fun stopPlaying() {
        val old = playing ?: return
        playing = null
        LockSupport.unpark(old)
        old.join(1000)
    }

    private fun play(what: Listening, output: AudioDeviceInfo) {
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(if (what == Listening.Room) AudioAttributes.CONTENT_TYPE_SPEECH else AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(LISTEN_SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
            )
            .setPerformanceMode(if (what == Listening.Room) AudioTrack.PERFORMANCE_MODE_LOW_LATENCY else AudioTrack.PERFORMANCE_MODE_POWER_SAVING)
            .apply { if (what is Listening.Sound) setBufferSizeInBytes(SOUND_BUFFER_BYTES) }
            .build()
        try {
            track.preferredDevice = output
            track.play()
            when (what) {
                Listening.Room -> playRoom(track, output)
                is Listening.Sound -> playSound(track, output, what.sound)
            }
        } finally {
            track.release()
        }
    }

    /** Fills the track's buffer and sleeps until half of it has been played: a sound may go on all night. */
    private fun playSound(track: AudioTrack, output: AudioDeviceInfo, sound: BackgroundSound) {
        val thread = Thread.currentThread()
        track.addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener { LockSupport.unpark(thread) }, Handler(mainLooper))
        val feeder = SoundFeeder(sound.recording?.let { RecordingLoop(decodeRecording(this, it) { playing == thread }) } ?: SoundGenerator(sound))
        while (keepsPlaying(track, output)) {
            val fade = sleepFade(sleepTimer.value?.let { it.endsAt - SystemClock.elapsedRealtime() })
            if (fade == 0f) break
            if (paused.value) {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
            } else {
                if (track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
                track.setVolume(soundVolume.value * fade)
                if (!feeder.feed { chunk, from, count -> track.write(chunk, from, count, AudioTrack.WRITE_NON_BLOCKING) }) break
            }
            // in small steps while it fades out
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(if (fade < 1f) 50 else SOUND_BUFFER_MS / 2))
        }
    }

    @SuppressLint("MissingPermission") // startForeground has already refused without it
    private fun playRoom(track: AudioTrack, output: AudioDeviceInfo) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        val out = ShortArray(LISTEN_SAMPLE_RATE / 100 * 2) // 10 ms of stereo
        val mono = ShortArray(out.size / 2)
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(LISTEN_SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val recorder = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION) // no noise gate, it would swallow quiet voices
            .setAudioFormat(format)
            .build()
        try {
            recorder.preferredDevice = getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_INPUTS)
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
            recorder.startRecording()
            VoiceIsolation(this).use { isolation ->
                while (keepsPlaying(track, output)) {
                    val count = recorder.read(mono, 0, mono.size)
                    if (count < 0) break
                    if (paused.value) continue
                    if (count == mono.size && VoiceIsolationSettings.liveListen.value) isolation.processFrame(mono)
                    boost(mono, count, gain.value, out)
                    if (track.write(out, 0, count * 2) < 0) break
                }
            }
        } finally {
            recorder.release()
        }
    }

    private fun keepsPlaying(track: AudioTrack, output: AudioDeviceInfo): Boolean =
        playing == Thread.currentThread() && track.routedDevice.let { it == null || it.id == output.id }

    private fun notification(what: Listening) = NotificationCompat.Builder(this, CHANNEL).also {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.listen), NotificationManager.IMPORTANCE_LOW)
        )
    }
        .setSmallIcon(R.drawable.ic_airpods)
        .setContentTitle(getString(if (what is Listening.Sound) R.string.background_sounds else R.string.live_listen))
        .setContentText(getString(if (what is Listening.Sound) what.sound.label else R.string.live_listen_running))
        .setOngoing(true)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .addAction(
            0, getString(R.string.stop),
            PendingIntent.getService(
                this, 0, Intent(this, ListenService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
            )
        )
        .build()
}
