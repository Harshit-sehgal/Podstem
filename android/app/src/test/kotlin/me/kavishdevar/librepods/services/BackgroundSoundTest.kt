package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.audio.GrowingRecording
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

class BackgroundSoundTest {
    private fun left(sound: BackgroundSound, seconds: Int = 10): List<Int> {
        val generator = SoundGenerator(sound, Random(1))
        val chunk = ShortArray(LISTEN_SAMPLE_RATE / 5)
        return buildList {
            repeat(seconds * 10) {
                generator.fill(chunk)
                for (i in chunk.indices step 2) add(chunk[i].toInt())
            }
        }
    }

    private val noises = BackgroundSound.entries.filter { it.recording == null }

    private fun crossings(samples: List<Int>) = samples.zipWithNext().count { (a, b) -> (a < 0) != (b < 0) }

    @Test
    fun `every sound is audible, never clips and has no offset`() {
        noises.forEach { sound ->
            val samples = left(sound)
            val rms = sqrt(samples.sumOf { it.toDouble() * it } / samples.size)
            assertTrue("$sound rms $rms", rms in 800.0..8000.0)
            assertTrue("$sound clips", samples.none { abs(it) >= Short.MAX_VALUE.toInt() })
            assertTrue("$sound offset", abs(samples.average()) < 300)
        }
    }

    @Test
    fun `dark, balanced and bright go from low to high`() {
        val (dark, balanced, bright) = listOf(BackgroundSound.DARK, BackgroundSound.BALANCED, BackgroundSound.BRIGHT)
            .map { crossings(left(it)) }
        assertTrue("$dark $balanced $bright", dark * 2 < balanced && balanced * 2 < bright)
    }

    @Test
    fun `boost makes speech louder without wrapping around`() {
        val samples = shortArrayOf(100, -100, 30_000, -30_000)
        val out = ShortArray(8)
        boost(samples, samples.size, 4f, out)
        assertEquals(out[0], out[1]) // both ears get the same
        assertTrue(out[0] in 350..400 && out[2] in -400..-350)
        assertTrue(out[4] > 30_000 && out[6] < -30_000)
    }

    @Test
    fun `the sleep timer fades out over the last half minute`() {
        assertEquals(1f, sleepFade(null), 0f)
        assertEquals(1f, sleepFade(60_000), 0f)
        assertEquals(0.25f, sleepFade(15_000), 0.001f) // squared, so it sounds even
        assertEquals(0f, sleepFade(0), 0f)
        assertEquals(0f, sleepFade(-5), 0f)
    }

    private fun recording(pcm: ShortArray) = GrowingRecording(pcm.size).apply {
        pcm.copyInto(this.pcm)
        grow(pcm.size)
        end()
    }

    private val ramp = ShortArray(LOOP_FADE * 4 * 2) { (it / 2 * 20_000L / (LOOP_FADE * 4)).toInt().toShort() }

    private fun play(loop: RecordingLoop, chunks: Int): List<Short> = buildList {
        val chunk = ShortArray(960)
        repeat(chunks) {
            loop.fill(chunk)
            addAll(chunk.asList())
        }
    }

    @Test
    fun `it sounds the same while the rest is still being decoded`() {
        val whole = play(RecordingLoop(recording(ramp)), 4000)
        val growing = GrowingRecording(ramp.size + 48_000) // the room on top must not be heard
        val decoder = thread {
            for (at in ramp.indices step 9_000) {
                val end = minOf(at + 9_000, ramp.size)
                ramp.copyInto(growing.pcm, at, at, end)
                growing.grow(end)
                if (at % 90_000 == 0) Thread.sleep(1)
            }
            growing.end()
        }
        assertEquals(whole, play(RecordingLoop(growing), 4000))
        decoder.join()
    }

    @Test
    fun `it starts long before the end is there`() {
        val growing = GrowingRecording(ramp.size)
        val size = (LOOP_FADE * 2 + 480) * 2
        ramp.copyInto(growing.pcm, 0, 0, size)
        growing.grow(size)
        assertEquals(ramp.asList().subList(LOOP_FADE * 2, LOOP_FADE * 2 + 960), play(RecordingLoop(growing), 1))
    }

    @Test
    fun `it goes round when the end becomes known just as it is reached`() {
        val whole = play(RecordingLoop(recording(ramp)), 4000)
        val growing = GrowingRecording(ramp.size)
        ramp.copyInto(growing.pcm)
        growing.grow(ramp.size)
        val loop = RecordingLoop(growing)
        val first = play(loop, LOOP_FADE * 2 / 480) // up to the blend
        growing.end()
        assertEquals(whole, first + play(loop, 4000 - LOOP_FADE * 2 / 480))
    }

    @Test
    fun `playing ends when decoding fails`() {
        val growing = GrowingRecording(ramp.size)
        thread { growing.end(IOException("broken")) }
        assertThrows(IllegalStateException::class.java) { play(RecordingLoop(growing), 1) }
    }

    @Test
    fun `a recording goes round without a gap or a jump`() {
        // a ramp: played end to start it would jump by its whole height
        val frames = LOOP_FADE * 4
        val pcm = ShortArray(frames * 2) { (it / 2 * 20_000L / frames).toInt().toShort() }
        val loop = RecordingLoop(recording(pcm))
        val out = ShortArray(frames * 4)
        val chunk = ShortArray(960)
        for (at in out.indices step chunk.size) {
            loop.fill(chunk)
            chunk.copyInto(out, at, 0, minOf(chunk.size, out.size - at))
        }
        val left = out.filterIndexed { i, _ -> i % 2 == 0 }
        val jump = left.zipWithNext().maxOf { (a, b) -> abs(a - b) }
        assertTrue("jump $jump", jump < 20)
        assertTrue("went round", left.zipWithNext().count { (a, b) -> b < a } > 100)
    }

    @Test
    fun `a full buffer loses nothing of the sound`() {
        var next = 0
        val feeder = SoundFeeder(object : EndlessSound {
            override fun fill(out: ShortArray) = out.indices.forEach { out[it] = (next++ % 30_000).toShort() }
        })
        val heard = mutableListOf<Short>()
        val random = Random(1)
        repeat(200) {
            var room = random.nextInt(0, 40_000)
            assertTrue(feeder.feed { chunk, from, count ->
                val taken = minOf(room, count)
                for (i in from until from + taken) heard += chunk[i]
                room -= taken
                taken
            })
            assertEquals("fills all the room", 0, room)
        }
        assertTrue(heard.withIndex().all { (i, value) -> value.toInt() == i % 30_000 })
    }

    @Test
    fun `feeding stops when the sound can't be played`() {
        val feeder = SoundFeeder(SoundGenerator(BackgroundSound.DARK))
        assertFalse(feeder.feed { _, _, _ -> -6 })
    }
}
