package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import kotlin.time.Duration.Companion.minutes

/** Collects a minute of samples, because Health Connect limits how often an app may write. */
class HeartRateBatch {
    private val samples = mutableListOf<HeartRateSample>()

    /** Returns the samples to write now, usually none. */
    @Synchronized
    fun add(sample: HeartRateSample): List<HeartRateSample> {
        // Health Connect refuses anything outside 1..300
        if (sample.bpm !in 1..300 || samples.lastOrNull()?.let { sample.timestamp <= it.timestamp } == true) return emptyList()
        samples += sample
        return if (sample.timestamp - samples.first().timestamp >= 1.minutes) take() else emptyList()
    }

    @Synchronized
    fun take(): List<HeartRateSample> = samples.toList().also { samples.clear() }
}
