package me.kavishdevar.librepods.presentation.overlays

import androidx.compose.ui.unit.IntSize
import me.kavishdevar.librepods.data.app.IslandSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IslandWindowSizeTest {
    // every size is given, because the defaults ask Android for the screen
    private fun settings(width: Float = 1000f, height: Float = 250f) = IslandSettings(
        expandedHeight = height, expandedWidth = width, expandedBorderRadius = 100f,
        compactHeight = 84f, compactWidth = 300f, compactBorderRadius = 100f, offsetY = 30f
    )

    @Test
    fun leavesRoomForTheSwingAndForAPress() {
        val expanded = islandWindowSize(IslandState.EXPANDED, settings())
        // a press adds 1 % to the open island, and it swings 2 % past its size
        assertTrue(expanded.width >= 1000 * 1.01 * 1.02 && expanded.height >= 250 * 1.01 * 1.02, "$expanded")

        val compact = islandWindowSize(IslandState.COMPACT, settings())
        // a press adds 10 % to the width of the small one and 5 % to its height
        assertTrue(compact.width >= 300 * 1.1 * 1.02 && compact.height >= 84 * 1.05 * 1.02, "$compact")
    }

    /** The window takes the touches of everything below it. */
    @Test
    fun isBarelyLargerThanTheIsland() {
        assertEquals(IntSize(339, 91), islandWindowSize(IslandState.COMPACT, settings()))
        assertEquals(IntSize(1040, 260), islandWindowSize(IslandState.EXPANDED, settings()))
    }

    @Test
    fun followsTheSliders() {
        assertEquals(IntSize(520, 104), islandWindowSize(IslandState.EXPANDED, settings(width = 500f, height = 100f)))
    }
}
