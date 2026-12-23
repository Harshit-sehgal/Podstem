package me.kavishdevar.librepods.database.heartrate

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query

/** The samples of one slot of a chart. */
data class HeartRateBar(val slot: Int, val min: Int, val max: Int, val count: Long, val sum: Long)

@Dao
interface HeartRateDao {
    @Insert
    suspend fun insert(samples: List<HeartRateSampleEntity>)

    @Query("DELETE FROM HeartRateSampleEntity WHERE timestamp < :time")
    suspend fun deleteBefore(time: Long)

    /** [start] and [width] are in milliseconds, as timestamps are stored. */
    @Query("""
        SELECT (timestamp - :start) / :width AS slot, MIN(bpm) AS min, MAX(bpm) AS max, COUNT(*) AS count, SUM(bpm) AS sum
        FROM HeartRateSampleEntity
        WHERE timestamp >= :start AND timestamp < :start + :width * :bars AND bpm > 0
        GROUP BY slot
    """)
    suspend fun bars(start: Long, width: Long, bars: Int): List<HeartRateBar>
}
