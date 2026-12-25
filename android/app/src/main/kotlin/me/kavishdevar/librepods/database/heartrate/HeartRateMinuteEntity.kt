package me.kavishdevar.librepods.database.heartrate

import androidx.room3.Entity
import androidx.room3.PrimaryKey

/** All samples of one minute. Every bar of every chart begins on a whole minute, so charts need nothing finer. */
@Entity
data class HeartRateMinuteEntity(
    /** Its first millisecond, on the clock of the sample timestamps. */
    @PrimaryKey
    val minute: Long,

    val min: Int,
    val max: Int,
    val count: Long,
    val sum: Long,
) {
    operator fun plus(other: HeartRateMinuteEntity) = HeartRateMinuteEntity(
        minute = minute,
        min = minOf(min, other.min),
        max = maxOf(max, other.max),
        count = count + other.count,
        sum = sum + other.sum,
    )
}
