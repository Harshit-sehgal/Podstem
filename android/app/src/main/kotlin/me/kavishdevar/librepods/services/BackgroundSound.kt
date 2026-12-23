package me.kavishdevar.librepods.services

import androidx.annotation.StringRes
import me.kavishdevar.librepods.R
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

const val LISTEN_SAMPLE_RATE = 48_000

enum class BackgroundSound(@param:StringRes val label: Int) {
    BALANCED(R.string.sound_balanced),
    BRIGHT(R.string.sound_bright),
    DARK(R.string.sound_dark),
    OCEAN(R.string.sound_ocean),
    RAIN(R.string.sound_rain),
    STREAM(R.string.sound_stream)
}

/** Endless sounds made on the fly, so there are no recordings to ship and no loop to hear. */
class SoundGenerator(private val sound: BackgroundSound, private val random: Random = Random) {
    private val ears = arrayOf(Ear(), Ear())
    private var time = 0L

    /** Fills [out] with interleaved stereo. */
    fun fill(out: ShortArray) {
        for (frame in 0 until out.size / 2) {
            val seconds = time++.toDouble() / LISTEN_SAMPLE_RATE
            for (ear in 0..1) out[frame * 2 + ear] = limit(ears[ear].next(seconds))
        }
    }

    private inner class Ear {
        private val pinkRows = DoubleArray(3)
        private var brown = 0.0
        private var low = 0.0
        private var drop = 0.0
        private var dropPhase = 0.0
        private var dropPitch = 0.0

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

        /** Now and then a short falling tone: a raindrop or a bubble. */
        private fun drops(perSecond: Double, pitch: ClosedFloatingPointRange<Double>, decay: Double): Double {
            if (random.nextDouble() < perSecond / LISTEN_SAMPLE_RATE) {
                drop = random.nextDouble(0.1, 0.5)
                dropPitch = random.nextDouble(pitch.start, pitch.endInclusive)
                dropPhase = 0.0
            }
            drop *= decay
            dropPhase += 2 * PI * dropPitch / LISTEN_SAMPLE_RATE
            return drop * sin(dropPhase)
        }

        fun next(seconds: Double): Double = when (sound) {
            BackgroundSound.BALANCED -> pink() * 0.5
            BackgroundSound.BRIGHT -> white() * 0.15
            BackgroundSound.DARK -> brown() * 0.5
            BackgroundSound.OCEAN -> {
                // two swells of different length, so the waves don't repeat evenly
                val swell = (0.5 + 0.35 * sin(2 * PI * seconds / 9) + 0.15 * sin(2 * PI * seconds / 13.7))
                pink() * 0.7 * swell * swell + brown() * 0.2
            }
            BackgroundSound.RAIN -> {
                val white = white()
                low += 0.15 * (white - low)
                (white - low) * 0.1 + pink() * 0.15 + drops(14.0, 1800.0..5000.0, 0.997) * 0.3
            }
            BackgroundSound.STREAM -> {
                low += 0.08 * (white() - low)
                low * 0.5 * (0.8 + 0.2 * sin(2 * PI * seconds / 5.3)) + drops(18.0, 350.0..1100.0, 0.9992) * 0.25
            }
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
