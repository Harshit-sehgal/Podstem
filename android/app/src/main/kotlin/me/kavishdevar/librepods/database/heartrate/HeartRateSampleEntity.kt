package me.kavishdevar.librepods.database.heartrate

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import kotlin.time.Instant

/** What versions before 5 saved, one row a second. Nothing is added; see [HeartRateDao.moveOldestSamples]. */
@Entity(indices = [Index("timestamp")])
data class HeartRateSampleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    val timestamp: Instant,
    val bpm: Int,
)
