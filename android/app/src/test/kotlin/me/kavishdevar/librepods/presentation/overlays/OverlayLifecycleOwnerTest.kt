package me.kavishdevar.librepods.presentation.overlays

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import kotlin.test.Test
import kotlin.test.assertEquals

class OverlayLifecycleOwnerTest {
    /** Android refuses the window until the overlay permission is there; the next attempt has to work. */
    @Test
    fun `can be started again after the window was refused`() {
        val owner = OverlayLifecycleOwner { LifecycleRegistry.createUnsafe(it) }
        owner.start()
        owner.start()
        assertEquals(Lifecycle.State.RESUMED, owner.lifecycle.currentState)
    }
}
