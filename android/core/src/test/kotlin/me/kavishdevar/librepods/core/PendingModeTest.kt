package me.kavishdevar.librepods.core

import me.kavishdevar.librepods.core.devices.PendingMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PendingModeTest {
    private val pending = PendingMode()

    @Test
    fun `a mode chosen with the AirPods out of the ears is due once one is worn`() {
        pending.chosen(4, bothWorn = false)
        assertNull(pending.due(anyWorn = false))
        assertEquals(4, pending.due(anyWorn = true))
    }

    @Test
    fun `it stays due until sent with both worn, as the second one brings the old mode back`() {
        pending.chosen(4, bothWorn = false)
        pending.chosen(pending.due(anyWorn = true)!!, bothWorn = false) // sent with one in
        assertEquals(4, pending.due(anyWorn = true))
        pending.chosen(pending.due(anyWorn = true)!!, bothWorn = true) // sent with both in
        assertNull(pending.due(anyWorn = true))
    }

    @Test
    fun `the last choice wins`() {
        pending.chosen(4, bothWorn = false)
        pending.chosen(3, bothWorn = false)
        assertEquals(3, pending.due(anyWorn = true))
        pending.chosen(2, bothWorn = true)
        assertNull(pending.due(anyWorn = true))
    }

    @Test
    fun `a lost connection forgets it`() {
        pending.chosen(4, bothWorn = false)
        pending.clear()
        assertNull(pending.due(anyWorn = true))
    }
}
