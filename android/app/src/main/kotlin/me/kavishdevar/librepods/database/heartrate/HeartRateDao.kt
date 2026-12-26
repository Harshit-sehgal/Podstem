package me.kavishdevar.librepods.database.heartrate

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert

private const val HOUR = 60 * 60_000L

/** The samples of one slot of a chart. */
data class HeartRateBar(val slot: Int, val min: Int, val max: Int, val count: Long, val sum: Long)

@Dao
interface HeartRateDao {
    @Query("SELECT * FROM HeartRateMinuteEntity WHERE minute IN (:minutes)")
    suspend fun get(minutes: List<Long>): List<HeartRateMinuteEntity>

    @Upsert
    suspend fun upsert(minutes: List<HeartRateMinuteEntity>)

    /** Two batches can share a minute, so what is saved already counts too. [minutes] has each minute once. */
    @Transaction
    suspend fun add(minutes: List<HeartRateMinuteEntity>) {
        val saved = get(minutes.map { it.minute }).associateBy { it.minute }
        upsert(minutes.map { new -> saved[new.minute]?.let { it + new } ?: new })
    }

    @Query("DELETE FROM HeartRateMinuteEntity WHERE minute < :time")
    suspend fun deleteBefore(time: Long)

    /** [start] and [width] are in milliseconds and whole minutes. Samples not moved yet are read where they are. */
    @Query("""
        SELECT slot, MIN(min) AS min, MAX(max) AS max, SUM(count) AS count, SUM(sum) AS sum
        FROM (
            SELECT (minute - :start) / :width AS slot, min, max, count, sum
            FROM HeartRateMinuteEntity
            WHERE minute >= :start AND minute < :start + :width * :bars
            UNION ALL
            SELECT (timestamp - :start) / :width AS slot, bpm AS min, bpm AS max, 1 AS count, bpm AS sum
            FROM HeartRateSampleEntity
            WHERE timestamp >= :start AND timestamp < :start + :width * :bars AND bpm > 0
        )
        GROUP BY slot
    """)
    suspend fun bars(start: Long, width: Long, bars: Int): List<HeartRateBar>

    @Query("SELECT MIN(timestamp) FROM HeartRateSampleEntity")
    suspend fun oldestSample(): Long?

    @Query("""
        SELECT timestamp / 60000 * 60000 AS minute, MIN(bpm) AS min, MAX(bpm) AS max, COUNT(*) AS count, SUM(bpm) AS sum
        FROM HeartRateSampleEntity
        WHERE timestamp < :time AND bpm > 0
        GROUP BY minute
    """)
    suspend fun sampleMinutesBefore(time: Long): List<HeartRateMinuteEntity>

    @Query("DELETE FROM HeartRateSampleEntity WHERE timestamp < :time")
    suspend fun deleteSamplesBefore(time: Long)

    /** Turns the oldest hour of single samples into minutes, all or nothing. False when there are none left. */
    @Transaction
    suspend fun moveOldestSamples(): Boolean {
        val oldest = oldestSample() ?: return false
        val end = (oldest / HOUR + 1) * HOUR
        add(sampleMinutesBefore(end))
        deleteSamplesBefore(end)
        return true
    }
}
