package me.kavishdevar.librepods.core

import me.kavishdevar.librepods.core.data.apple.BuddyState
import kotlin.test.Test
import kotlin.test.assertEquals

class BuddyStateTest {
    @Test
    fun `a report that arrives after stopping does not mark the sensor as running`() {
        assertEquals(BuddyState.INACTIVE, BuddyState.INACTIVE.afterReport())
    }

    @Test
    fun `the first report after starting marks the sensor as running`() {
        assertEquals(BuddyState.ACTIVE, BuddyState.WAITING.afterReport())
        assertEquals(BuddyState.ACTIVE, BuddyState.ACTIVE.afterReport())
    }
}
