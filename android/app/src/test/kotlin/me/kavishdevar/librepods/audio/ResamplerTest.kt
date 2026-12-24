package me.kavishdevar.librepods.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ResamplerTest {
    private fun tone(hz: Double, rate: Int, samples: Int) =
        ShortArray(samples) { (10_000 * sin(2 * PI * hz * it / rate)).toInt().toShort() }

    /** Fed in uneven pieces, as the decoder delivers it. */
    private fun convert(input: ShortArray): ShortArray {
        val resampler = Resampler64To48()
        return input.toList().chunked(961).flatMap { resampler.process(it.toShortArray()).toList() }.toShortArray()
    }

    @Test
    fun `four samples become three, whatever the pieces`() {
        assertTrue(abs(convert(tone(1000.0, 64_000, 64_000)).size - 48_000) <= 16)
    }

    @Test
    fun `a voice keeps its pitch and level`() {
        val out = convert(tone(1000.0, 64_000, 64_000)).drop(1000).dropLast(1000)
        val crossings = out.zipWithNext().count { (a, b) -> (a < 0) != (b < 0) }
        assertEquals(2000.0 * out.size / 48_000, crossings.toDouble(), 2.0)
        val rms = sqrt(out.sumOf { it.toDouble() * it } / out.size)
        assertEquals(10_000 / sqrt(2.0), rms, 100.0)
    }

    @Test
    fun `what 48 kHz cannot hold is removed instead of folding back`() {
        val out = convert(tone(30_000.0, 64_000, 64_000)).drop(1000).dropLast(1000)
        val rms = sqrt(out.sumOf { it.toDouble() * it } / out.size)
        assertTrue(rms < 350, "rms $rms")
    }
}
