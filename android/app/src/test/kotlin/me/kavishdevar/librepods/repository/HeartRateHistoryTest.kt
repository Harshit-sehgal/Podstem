package me.kavishdevar.librepods.repository

import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.database.heartrate.HeartRateBar
import me.kavishdevar.librepods.database.heartrate.HeartRateMinuteEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.time.Instant

class HeartRateHistoryTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 23, 22, 47, 31, 0, zone)

    private fun at(range: HeartRateRange) = range.start(now.toInstant().toEpochMilli(), zone)

    private fun millis(day: Int, hour: Int, minute: Int) =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun `the last bar of every range holds the present`() {
        HeartRateRange.entries.forEach { range ->
            val slot = (now.toInstant().toEpochMilli() - at(range)) / range.width
            assertEquals(range.name, range.bars - 1L, slot)
        }
    }

    @Test
    fun `bars start on the clock, days at midnight here`() {
        assertEquals(millis(23, 21, 48), at(HeartRateRange.HOUR))
        assertEquals(millis(22, 23, 0), at(HeartRateRange.DAY))
        assertEquals(millis(17, 0, 0), at(HeartRateRange.WEEK))
        assertEquals(ZonedDateTime.of(2026, 11, 24, 0, 0, 0, 0, zone).toInstant().toEpochMilli(), at(HeartRateRange.MONTH))
    }

    @Test
    fun `only samples no chart can show are dropped`() {
        val present = now.toInstant().toEpochMilli()
        HeartRateRange.entries.forEach { assert(it.start(present, zone) >= oldestKept(present)) { it.name } }
    }

    @Test
    fun `every bar begins on a whole minute, whatever the time zone`() {
        val present = now.toInstant().toEpochMilli()
        for (id in ZoneId.getAvailableZoneIds()) for (month in 0 until 24) for (range in HeartRateRange.entries) {
            val start = range.start(present + month * 30 * 86_400_000L, ZoneId.of(id))
            assertEquals("$range in $id", 0L, start % 60_000)
            assertEquals(range.name, 0L, range.width % 60_000)
        }
    }

    @Test
    fun `samples add up to minutes, and two parts of a minute to the whole`() {
        fun sample(millis: Long, bpm: Int) = HeartRateSample(bpm = bpm, timestamp = Instant.fromEpochMilliseconds(millis))
        val samples = listOf(sample(119_999, 70), sample(120_000, 90), sample(121_000, 0), sample(150_000, 60), sample(179_999, 75))
        val whole = HeartRateMinuteEntity(minute = 120_000, min = 60, max = 90, count = 3, sum = 225)
        assertEquals(listOf(HeartRateMinuteEntity(60_000, 70, 70, 1, 70), whole), minutesOf(samples))
        assertEquals(whole, minutesOf(samples.drop(3)).single() + minutesOf(samples.subList(1, 3)).single())
        assertEquals(emptyList<HeartRateMinuteEntity>(), minutesOf(listOf(sample(0, 0))))
    }

    @Test
    fun `gaps stay empty and the average counts samples, not bars`() {
        val history = HeartRateHistory.of(
            HeartRateRange.WEEK, 0,
            listOf(HeartRateBar(0, 60, 80, 3, 210), HeartRateBar(6, 100, 120, 1, 110))
        )
        assertEquals(7, history.bars.size)
        assertNull(history.bars[3])
        assertEquals(60..120, history.span)
        assertEquals(80, history.average)
        assertNull(HeartRateHistory.of(HeartRateRange.WEEK, 0, emptyList()).span)
    }
}
