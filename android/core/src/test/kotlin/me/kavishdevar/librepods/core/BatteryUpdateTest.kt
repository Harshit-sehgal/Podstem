package me.kavishdevar.librepods.core

import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.updatedWith
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class BatteryUpdateTest {
    private fun battery(
        component: BatteryComponent = BatteryComponent.LEFT,
        level: Int = 80,
        status: BatteryStatus = BatteryStatus.NOT_CHARGING,
        source: BatterySource = BatterySource.BUDS_ADVERT,
        timestamp: Long = 1_000_000,
    ) = Battery(component, level, status, source, timestamp)

    @Test
    fun `the last report wins for repeated components`() {
        val last = battery(timestamp = 1_000_250)
        assertEquals(setOf(last), setOf(battery()).updatedWith(listOf(battery(level = 79), last)))
    }

    private val before = setOf(battery(), battery(BatteryComponent.CASE, 50))

    @Test
    fun `the same levels again are no change`() {
        val again = before.map { it.copy(timestamp = it.timestamp + 500) }
        assertSame(before, before.updatedWith(again))
    }

    @Test
    fun `after a minute the timestamp moves on`() {
        val later = battery(timestamp = 1_060_000)
        assertEquals(setOf(later, battery(BatteryComponent.CASE, 50)), before.updatedWith(listOf(later)))
    }

    @Test
    fun `a new level, status or source counts at once`() {
        listOf(
            battery(level = 79, timestamp = 1_000_500),
            battery(status = BatteryStatus.CHARGING, timestamp = 1_000_500),
            battery(source = BatterySource.AACP, timestamp = 1_000_500),
        ).forEach {
            assertEquals(setOf(it, battery(BatteryComponent.CASE, 50)), before.updatedWith(listOf(it)))
        }
    }

    @Test
    fun `a clock set back does not hold updates up`() {
        val earlier = battery(timestamp = 500)
        assertEquals(setOf(earlier, battery(BatteryComponent.CASE, 50)), before.updatedWith(listOf(earlier)))
    }

    @Test
    fun `components missing from the update stay and new ones are added`() {
        val right = battery(BatteryComponent.RIGHT, 70)
        assertEquals(before + right, before.updatedWith(listOf(right)))
        assertSame(before, before.updatedWith(emptyList()))
    }
}
