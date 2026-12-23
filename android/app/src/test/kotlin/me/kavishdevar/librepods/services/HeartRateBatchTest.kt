package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

class HeartRateBatchTest {
    private fun sample(second: Long, bpm: Int = 80) =
        HeartRateSample(bpm = bpm, timestamp = Instant.fromEpochSeconds(second))

    @Test
    fun `a minute of samples comes out as one batch`() {
        val batch = HeartRateBatch()
        val batches = (0L..125L).map { batch.add(sample(it)) }.filter { it.isNotEmpty() }
        assertEquals(listOf(61, 61), batches.map { it.size })
        assertEquals(4, batch.take().size)
        assertEquals(0, batch.take().size)
    }

    @Test
    fun `samples Health Connect refuses or already has are left out`() {
        val batch = HeartRateBatch()
        listOf(sample(0, 0), sample(1, 301), sample(2, 300), sample(2, 300), sample(3, 1)).forEach { batch.add(it) }
        assertEquals(listOf(300, 1), batch.take().map { it.bpm })
    }
}
