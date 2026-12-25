package me.kavishdevar.librepods.repository

import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.database.heartrate.HeartRateBar
import me.kavishdevar.librepods.database.heartrate.HeartRateMinuteEntity
import java.time.Instant
import java.time.ZoneId

private const val MINUTE = 60_000L
private const val DAY_LENGTH = 24 * 60 * MINUTE

/** Samples before this are on no chart, whatever the time zone. */
fun oldestKept(now: Long): Long = now - (HeartRateRange.MONTH.bars + 1) * DAY_LENGTH

fun minutesOf(samples: List<HeartRateSample>): List<HeartRateMinuteEntity> = samples
    .filter { it.bpm > 0 }
    .groupBy { it.timestamp.toEpochMilliseconds() / MINUTE * MINUTE }
    .map { (minute, inIt) ->
        HeartRateMinuteEntity(minute, inIt.minOf { it.bpm }, inIt.maxOf { it.bpm }, inIt.size.toLong(), inIt.sumOf { it.bpm.toLong() })
    }

enum class HeartRateRange(val bars: Int, val width: Long) {
    HOUR(60, MINUTE),
    DAY(48, 30 * MINUTE),
    WEEK(7, DAY_LENGTH),
    MONTH(30, DAY_LENGTH);

    /** Where the first bar begins, so that the last one holds [now]. */
    // ponytail: every day counts 24 hours, so in a chart with a clock change some bars are an hour off
    fun start(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        if (width == DAY_LENGTH) Instant.ofEpochMilli(now).atZone(zone).toLocalDate().minusDays(bars - 1L)
            .atStartOfDay(zone).toInstant().toEpochMilli()
        else now / width * width - (bars - 1) * width
}

/** [bars] has one entry for each slot of the range, null where nothing was measured. */
data class HeartRateHistory(
    val range: HeartRateRange,
    val start: Long,
    val bars: List<HeartRateBar?>,
    val span: IntRange?,
    val average: Int?,
) {
    companion object {
        fun of(range: HeartRateRange, start: Long, measured: List<HeartRateBar>): HeartRateHistory {
            val bySlot = measured.associateBy { it.slot }
            return HeartRateHistory(
                range = range,
                start = start,
                bars = List(range.bars) { bySlot[it] },
                span = if (measured.isEmpty()) null else measured.minOf { it.min }..measured.maxOf { it.max },
                average = if (measured.isEmpty()) null else (measured.sumOf { it.sum } / measured.sumOf { it.count }).toInt()
            )
        }
    }
}
