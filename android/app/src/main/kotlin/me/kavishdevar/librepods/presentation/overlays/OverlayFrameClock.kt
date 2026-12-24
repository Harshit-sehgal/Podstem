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

import android.animation.ValueAnimator
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Frames from a timer instead of the Choreographer. One UI stops the Choreographer's animation
 * callbacks once an app has no visible window, and a window shown after that only gets them back
 * when it is touched: it would stay invisible, or never go away, while blocking the screen below.
 */
internal object OverlayFrameClock : MonotonicFrameClock {
    // ponytail: not aligned to the display's refresh, fine for short slides
    private const val FRAME_MILLIS = 8L

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        delay(FRAME_MILLIS)
        return onFrame(System.nanoTime())
    }
}

private object SystemMotionScale : MotionDurationScale {
    override val scaleFactor get() = ValueAnimator.getDurationScale()
}

/** Runs the view's composition on [OverlayFrameClock] until [owner] is destroyed. */
internal fun ComposeView.useOverlayFrameClock(owner: LifecycleOwner) {
    val context = owner.lifecycleScope.coroutineContext + Dispatchers.Main + OverlayFrameClock + SystemMotionScale
    val recomposer = Recomposer(context)
    setParentCompositionContext(recomposer)
    owner.lifecycleScope.launch(context) { recomposer.runRecomposeAndApplyChanges() }
}
