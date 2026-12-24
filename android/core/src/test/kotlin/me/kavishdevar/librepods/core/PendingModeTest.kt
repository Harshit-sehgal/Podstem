package me.kavishdevar.librepods.core

import me.kavishdevar.librepods.core.devices.PendingMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PendingModeTest {
    private val pending = PendingMode()

    @Test
    fun `a mode chosen with the AirPods out of the ears is due once one is worn`() {
        pending.chosen(4, worn = false)
        assertNull(pending.takeDue(worn = false))
        assertEquals(4, pending.takeDue(worn = true))
        assertNull(pending.takeDue(worn = true)) // only once
    }

    @Test
    fun `a mode chosen while worn is not sent again`() {
        pending.chosen(4, worn = true)
        assertNull(pending.takeDue(worn = true))
    }

    @Test
    fun `the last choice wins`() {
        pending.chosen(4, worn = false)
        pending.chosen(3, worn = false)
        assertEquals(3, pending.takeDue(worn = true))
        pending.chosen(4, worn = false)
        pending.chosen(2, worn = true)
        assertNull(pending.takeDue(worn = true))
    }

    @Test
    fun `a lost connection forgets it`() {
        pending.chosen(4, worn = false)
        pending.clear()
        assertNull(pending.takeDue(worn = true))
    }
}
