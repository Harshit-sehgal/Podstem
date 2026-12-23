package me.kavishdevar.librepods.services

import android.content.Context
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatteryStatus

private const val PERCENT_TO_LEARN_FROM = 5

/** Adverts we can't decrypt have only steps of ten percent, too coarse to learn from. */
private const val COARSE_STEP = 10

/**
 * How long the AirPods will last, from how fast this pair drained while it was worn. AirPods don't
 * say it themselves. [minutesPerPercent] is what earlier sessions taught, if any.
 */
class BatteryLife(minutesPerPercent: Float?) {
    var minutesPerPercent = minutesPerPercent
        private set

    /** Measuring starts at the first drop, as before it we can't know how much of a percent was left. */
    private class Drain(var level: Int, var since: Pair<Int, Long>? = null)

    private val drains = mutableMapOf<BatteryComponent, Drain>()

    /** Minutes until the first of the [worn] components is empty, or null while unknown. */
    fun update(battery: Set<Battery>, worn: Set<BatteryComponent>, now: Long): Int? {
        val inUse = battery.filter { it.component in worn && it.status == BatteryStatus.NOT_CHARGING && it.level > 0 }
        drains.keys.retainAll(inUse.map { it.component }.toSet())

        inUse.mapNotNull { measure(it, now) }.minOrNull()?.let { minutesPerPercent = it }

        val rate = minutesPerPercent ?: return null
        return inUse.minOfOrNull { (it.level * rate).toInt() }
    }

    private fun measure(battery: Battery, now: Long): Float? {
        val drain = drains[battery.component]
        // the level comes from the connection and from adverts, and those can be a percent behind
        if (drain == null || battery.level > drain.level + 1 || battery.level <= drain.level - COARSE_STEP) {
            drains[battery.component] = Drain(battery.level)
            return null
        }
        if (battery.level >= drain.level) return null
        drain.level = battery.level
        val (level, at) = drain.since ?: run {
            drain.since = battery.level to now
            return null
        }
        val used = level - battery.level
        return if (used >= PERCENT_TO_LEARN_FROM) (now - at) / 60_000f / used else null
    }
}

/** An estimate to the minute would promise too much. */
fun roundedMinutes(minutes: Int): Int {
    val step = if (minutes >= 60) 10 else 5
    return (minutes / step * step).coerceAtLeast(5)
}

fun Context.timeLeftText(minutes: Int): String {
    val rounded = roundedMinutes(minutes)
    val hours = rounded / 60
    val rest = rounded % 60
    return when {
        hours == 0 -> getString(R.string.time_left_minutes, rest)
        rest == 0 -> getString(R.string.time_left_hours, hours)
        else -> getString(R.string.time_left_hours_minutes, hours, rest)
    }
}
