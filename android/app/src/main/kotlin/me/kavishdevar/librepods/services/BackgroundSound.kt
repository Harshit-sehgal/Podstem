package me.kavishdevar.librepods.services

import androidx.annotation.RawRes
import androidx.annotation.StringRes
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.audio.GrowingRecording
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

const val LISTEN_SAMPLE_RATE = 48_000

/** The noises are made on the fly; nature is recorded, as no formula sounds like the sea. */
enum class BackgroundSound(@param:StringRes val label: Int, @param:RawRes val recording: Int? = null) {
    BALANCED(R.string.sound_balanced),
    BRIGHT(R.string.sound_bright),
    DARK(R.string.sound_dark),
    OCEAN(R.string.sound_ocean, R.raw.sound_ocean),
    RAIN(R.string.sound_rain, R.raw.sound_rain),
    STREAM(R.string.sound_stream, R.raw.sound_stream),
    NIGHT(R.string.sound_night, R.raw.sound_night),
    FIRE(R.string.sound_fire, R.raw.sound_fire)
}

/** Something that goes on for as long as it is asked for more. */
interface EndlessSound {
    /** Fills [out] with interleaved stereo. */
    fun fill(out: ShortArray)
}

/** Hands [sound] on in pieces, to something that takes only what it has room for. */
class SoundFeeder(private val sound: EndlessSound) {
    private val chunk = ShortArray(LISTEN_SAMPLE_RATE / 10 * 2) // 100 ms of stereo
    private var taken = chunk.size

    /** Calls [write] until it takes less than offered. False when it failed, with a negative count. */
    fun feed(write: (chunk: ShortArray, from: Int, count: Int) -> Int): Boolean {
        while (true) {
            if (taken == chunk.size) {
                sound.fill(chunk)
                taken = 0
            }
            val offered = chunk.size - taken
            val count = write(chunk, taken, offered)
            if (count < 0) return false
            taken += count
            if (count < offered) return true
        }
    }
}

/** Endless noise, without a loop to hear. */
class SoundGenerator(private val sound: BackgroundSound, private val random: Random = Random) : EndlessSound {
    private val ears = arrayOf(Ear(), Ear())

    override fun fill(out: ShortArray) {
        for (i in out.indices) out[i] = limit(ears[i % 2].next())
    }

    private inner class Ear {
        private val pinkRows = DoubleArray(3)
        private var brown = 0.0

        private fun white() = random.nextDouble(-1.0, 1.0)

        // Paul Kellet's economy filter
        private fun pink(): Double {
            val white = white()
            pinkRows[0] = 0.99765 * pinkRows[0] + white * 0.0990460
            pinkRows[1] = 0.96300 * pinkRows[1] + white * 0.2965164
            pinkRows[2] = 0.57000 * pinkRows[2] + white * 1.0526913
            return (pinkRows.sum() + white * 0.1848) * 0.2
        }

        private fun brown(): Double {
            brown = 0.995 * brown + white() * 0.05
            return brown
        }

        fun next(): Double = when (sound) {
            BackgroundSound.BRIGHT -> white() * 0.15
            BackgroundSound.DARK -> brown() * 0.5
            else -> pink() * 0.5
        }
    }
}

const val LOOP_FADE = LISTEN_SAMPLE_RATE * 4 // frames

/** Repeats [recording], blending its end into its start. Begins before the end is there. */
class RecordingLoop(private val recording: GrowingRecording) : EndlessSound {
    private val pcm = recording.pcm
    private var length = Int.MAX_VALUE // until all of it is there
    private var frame = LOOP_FADE // past the blend, which has no end to come from yet

    override fun fill(out: ShortArray) {
        if (length == Int.MAX_VALUE) {
            // the end of the recording goes into the blend, so stay clear of it until it is known
            recording.await((frame + out.size / 2 + LOOP_FADE) * 2)
            if (recording.complete) {
                length = recording.size / 2 - LOOP_FADE
                check(length > LOOP_FADE) { "too short to loop" }
                if (frame == length) frame = 0
            }
        }
        for (i in 0 until out.size / 2) {
            for (ear in 0..1) {
                val now = pcm[frame * 2 + ear]
                out[i * 2 + ear] = if (frame >= LOOP_FADE) now else {
                    val turn = PI / 2 * frame / LOOP_FADE
                    val mixed = now * sin(turn) + pcm[(length + frame) * 2 + ear] * cos(turn)
                    mixed.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
            }
            if (++frame == length) frame = 0
        }
    }
}

private const val SLEEP_FADE_MS = 30_000f

/** How loud to play with this long left on the sleep timer: null is no timer, 0 is time to stop. */
fun sleepFade(remainingMs: Long?): Float =
    if (remainingMs == null) 1f else (remainingMs / SLEEP_FADE_MS).coerceIn(0f, 1f).let { it * it }

private fun limit(value: Double): Short = (tanh(value) * (Short.MAX_VALUE - 1)).toInt().toShort()

/** Copies mono [samples] to both ears, louder; loud peaks bend instead of clipping. */
fun boost(samples: ShortArray, count: Int, gain: Float, out: ShortArray) {
    for (i in 0 until count) {
        val value = limit(samples[i] / 32768.0 * gain)
        out[i * 2] = value
        out[i * 2 + 1] = value
    }
}
