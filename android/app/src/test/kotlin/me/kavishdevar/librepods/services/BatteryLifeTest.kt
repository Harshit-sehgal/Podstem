package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatteryComponent.LEFT
import me.kavishdevar.librepods.core.devices.BatteryComponent.RIGHT
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryLifeTest {
    private val both = setOf(LEFT, RIGHT)

    private fun levels(left: Int, right: Int, status: BatteryStatus = BatteryStatus.NOT_CHARGING) = setOf(
        Battery(LEFT, left, status, BatterySource.AACP, 0),
        Battery(RIGHT, right, status, BatterySource.AACP, 0),
        Battery(BatteryComponent.CASE, 5, BatteryStatus.NOT_CHARGING, BatterySource.AACP, 0),
    )

    private fun minutes(n: Int) = n * 60_000L

    @Test
    fun `learns from the drain after the first whole percent`() {
        val life = BatteryLife(null)
        assertNull(life.update(levels(80, 80), both, minutes(0)))
        // the first drop only says where a percent begins
        assertNull(life.update(levels(79, 80), both, minutes(1)))
        assertNull(life.update(levels(75, 80), both, minutes(13)))
        assertEquals(74 * 3, life.update(levels(74, 80), both, minutes(16)))
        assertEquals(3f, life.minutesPerPercent)
    }

    @Test
    fun `the emptier bud in use decides and the case does not count`() {
        val life = BatteryLife(4f)
        assertEquals(120, life.update(levels(60, 30), both, 0))
        assertEquals(240, life.update(levels(60, 30), setOf(LEFT), 0))
        assertNull(life.update(levels(60, 30), emptySet(), 0))
    }

    @Test
    fun `time out of the ear or on the charger teaches nothing`() {
        val life = BatteryLife(null)
        life.update(levels(80, 80), both, minutes(0))
        life.update(levels(79, 79), both, minutes(1))
        life.update(levels(77, 77), emptySet(), minutes(7))
        life.update(levels(76, 76), both, minutes(500))
        assertNull(life.update(levels(72, 72), both, minutes(512)))
        life.update(levels(90, 90, BatteryStatus.CHARGING), both, minutes(520))
        assertNull(life.update(levels(80, 80), both, minutes(900)))
        assertNull(life.minutesPerPercent)
    }

    @Test
    fun `an advert one percent behind does not start over`() {
        val life = BatteryLife(null)
        listOf(80 to 0, 79 to 1, 78 to 4, 79 to 5, 78 to 6, 74 to 16).forEach { (level, at) ->
            life.update(levels(level, 80), both, minutes(at))
        }
        assertEquals(3f, life.minutesPerPercent)
    }

    @Test
    fun `advertised levels are too coarse to learn from`() {
        val life = BatteryLife(null)
        listOf(80, 70, 60, 50).forEachIndexed { i, level ->
            val coarse = levels(level, level).map { it.copy(source = BatterySource.BUDS_ADVERT) }.toSet()
            assertNull(life.update(coarse, both, minutes(30 * i)))
        }
    }

    @Test
    fun `rounds to what can be known`() {
        assertEquals(200, roundedMinutes(203))
        assertEquals(35, roundedMinutes(37))
        assertEquals(5, roundedMinutes(2))
    }
}
