package me.kavishdevar.librepods.repository

import kotlinx.coroutines.delay
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.database.heartrate.HeartRateDao
import kotlin.time.Duration.Companion.milliseconds

class HeartRateRepository(
    private val dao: HeartRateDao,
) {
    /** Keeps minutes, not samples, and only those a chart can show. Health Connect keeps its own. */
    suspend fun insert(samples: List<HeartRateSample>) {
        dao.add(minutesOf(samples))
        dao.deleteBefore(oldestKept(System.currentTimeMillis()))
    }

    /** Can stop at any point and go on another time; charts are right all along, only slower until it is done. */
    suspend fun moveOldSamples() {
        // the pause lets other writes to the database in
        while (dao.moveOldestSamples()) delay(50.milliseconds)
    }

    suspend fun history(range: HeartRateRange): HeartRateHistory {
        val start = range.start(System.currentTimeMillis())
        return HeartRateHistory.of(range, start, dao.bars(start, range.width, range.bars))
    }
}
