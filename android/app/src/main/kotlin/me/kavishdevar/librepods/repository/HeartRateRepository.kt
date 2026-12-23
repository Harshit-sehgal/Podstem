package me.kavishdevar.librepods.repository

import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.database.heartrate.HeartRateDao
import me.kavishdevar.librepods.database.heartrate.HeartRateSampleEntity

class HeartRateRepository(
    private val dao: HeartRateDao,
) {
    suspend fun insert(samples: List<HeartRateSample>) =
        dao.insert(samples.map { HeartRateSampleEntity(timestamp = it.timestamp, bpm = it.bpm) })

    suspend fun history(range: HeartRateRange): HeartRateHistory {
        val start = range.start(System.currentTimeMillis())
        return HeartRateHistory.of(range, start, dao.bars(start, range.width, range.bars))
    }
}
