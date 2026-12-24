package me.kavishdevar.librepods.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val TAPS = 32
private const val CUTOFF = 0.7 // of the input's Nyquist frequency; 48 kHz ends at 0.75

/** Turns the AirPods' 64 kHz recording into the 48 kHz that voice isolation needs. */
class Resampler64To48 {
    // every third of an input sample needs its own set of weights
    private val filters = Array(3) { phase ->
        val weights = DoubleArray(TAPS) { tap ->
            val x = tap - (TAPS / 2 - 1) - phase / 3.0
            val sinc = if (x == 0.0) CUTOFF else sin(PI * CUTOFF * x) / (PI * x)
            sinc * (0.5 + 0.5 * cos(2 * PI * x / TAPS))
        }
        val sum = weights.sum()
        DoubleArray(TAPS) { weights[it] / sum }
    }
    private var pending = ShortArray(TAPS / 2 - 1)
    private var position = 0 // in thirds of an input sample

    fun process(input: ShortArray): ShortArray {
        val samples = pending + input
        val out = ShortArray(maxOf(0, ((samples.size - TAPS + 1) * 3 - position + 3) / 4))
        for (i in out.indices) {
            val start = position / 3
            val filter = filters[position % 3]
            var sum = 0.0
            for (tap in 0 until TAPS) sum += samples[start + tap] * filter[tap]
            out[i] = sum.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            position += 4
        }
        val used = minOf(position / 3, samples.size)
        pending = samples.copyOfRange(used, samples.size)
        position -= used * 3
        return out
    }
}
