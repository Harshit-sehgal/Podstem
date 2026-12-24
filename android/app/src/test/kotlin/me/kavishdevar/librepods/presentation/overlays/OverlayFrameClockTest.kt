/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.presentation.overlays

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertTrue

class OverlayFrameClockTest {
    /** There is no Choreographer in a unit test, just as there is no working one in an app One UI froze. */
    @Test
    fun framesComeWithoutTheChoreographer() = runBlocking {
        val frames = withTimeout(1_000) { List(5) { OverlayFrameClock.withFrameNanos { it } } }

        assertTrue(frames.zipWithNext().all { (first, second) -> second > first }, "$frames")
    }
}
