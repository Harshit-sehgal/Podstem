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

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.data.app.NightTheme
import me.kavishdevar.librepods.services.LibrePodsAccessibilityService
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class IslandType {
    CONNECTED,
    TAKING_OVER,
    MOVED_TO_REMOTE,
    MOVED_TO_OTHER_DEVICE,
}

enum class IslandState {
    COMPACT,
    EXPANDED,
    CLOSE
}

/** How long the island needs to come to rest at a new size. */
private const val RESIZE_MILLIS = 600L

/**
 * The room for the island in [state], in pixels. Somewhat more than its size, because it swings past
 * it when it opens and grows by up to a tenth while it is pressed.
 */
internal fun islandWindowSize(state: IslandState, settings: IslandSettings): IntSize = when (state) {
    IslandState.EXPANDED -> IntSize(
        ceil(settings.expandedWidth * 1.04f).toInt(),
        ceil(settings.expandedHeight * 1.04f).toInt()
    )
    IslandState.COMPACT, IslandState.CLOSE -> IntSize(
        ceil(settings.compactWidth * 1.13f).toInt(),
        ceil(settings.compactHeight * 1.08f).toInt()
    )
}

@Suppress("unused")
class IslandWindow(
    private var context: Context,
    private var appSettings: AppSettingsEntity
) {
    private var windowManager: WindowManager = context.getSystemService(WindowManager::class.java)
    private var composeView: ComposeView? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null

    private var autoCloseHandler: Handler? = null
    private var autoCloseRunnable: Runnable? = null

    private val resizeHandler = Handler(Looper.getMainLooper())

    private var currentAppSettings by mutableStateOf(appSettings)

    private var name by mutableStateOf("[Test] AirPods Pro")
    private var type by mutableStateOf(IslandType.CONNECTED)
    private var batteryLevel by mutableIntStateOf(70)
    private var reversed by mutableStateOf(false)
    private var otherDeviceName by mutableStateOf(null as String?)

    private var showOffListeningMode by mutableStateOf(false)
    private var showAdaptive by mutableStateOf(true)
    private var noiseControlModeValue by mutableIntStateOf(4)
    private var adaptiveStrength by mutableIntStateOf(30)

    private var onNoiseControlModeChanged: (Int) -> Unit = { noiseControlModeValue = it }
    private var onAdaptiveStrengthChanged: (Int) -> Unit = { adaptiveStrength = it }

    private var openApp: () -> Unit = {}

    var usingAccessibilityService by mutableStateOf(false)
        private set

    init {
        usingAccessibilityService = context is LibrePodsAccessibilityService
    }

    var islandState by mutableStateOf(IslandState.CLOSE)
        private set

    val isVisible: Boolean
        get() = composeView?.parent != null && composeView?.visibility == View.VISIBLE

    fun updateContext(context: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { updateContext(context) }
            return
        }

        this.context = context
        this.usingAccessibilityService = context is LibrePodsAccessibilityService
        this.windowManager = context.getSystemService(WindowManager::class.java)

        updateWindowParams(islandState)

        val wasVisible = isVisible
        val state = islandState
        cleanupAndRemoveView()

        if (wasVisible) {
            islandState = state
            setupComposeView()
            val params = createLayoutParams(islandState)
            try {
                lifecycleOwner?.start()
                windowManager.addView(composeView, params)
                composeView?.visibility = View.VISIBLE
            } catch (e: Exception) {
                Log.e("IslandWindow", "Error adding overlay view: $e")
            }
        }
    }

    fun updateSettings(appSettings: AppSettingsEntity) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { updateSettings(appSettings) }
            return
        }

        this.appSettings = appSettings
        this.currentAppSettings = appSettings

        updateWindowParams(islandState)
    }

    fun updateBattery(batteryPercentage: Int) {
        this.batteryLevel = batteryPercentage
    }

    fun updateNoiseControl(mode: Int, strength: Int, showOff: Boolean = showOffListeningMode) {
        this.noiseControlModeValue = mode
        this.adaptiveStrength = strength
        this.showOffListeningMode = showOff
    }

    fun changeState(state: IslandState) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { changeState(state) }
            return
        }

        islandState = state
        updateWindowParams(state)
    }

    fun show(
        name: String = this.name,
        batteryLevel: Int = this.batteryLevel,
        type: IslandType = IslandType.CONNECTED,
        reversed: Boolean = this.reversed,
        otherDeviceName: String? = this.otherDeviceName,
        onReverseAction: () -> Unit = {},

        openApp: () -> Unit = this.openApp,

        showOffListeningMode: Boolean = this.showOffListeningMode,
        showAdaptive: Boolean = this.showAdaptive,
        noiseControlModeValue: Int = this.noiseControlModeValue,
        onNoiseControlModeChanged: (Int) -> Unit = this.onNoiseControlModeChanged,
        adaptiveStrength: Int = this.adaptiveStrength,
        onAdaptiveStrengthChanged: (Int) -> Unit = this.onAdaptiveStrengthChanged,

        forcedState: IslandState? = null,
        keepOpen: Boolean = false
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post {
                show(name, batteryLevel, type, reversed, otherDeviceName, onReverseAction,
                    openApp, showOffListeningMode, showAdaptive, noiseControlModeValue, onNoiseControlModeChanged,
                    adaptiveStrength, onAdaptiveStrengthChanged, forcedState, keepOpen)
            }
            return
        }

        Log.d("IslandWindow", "Showing island window: accessibility = $usingAccessibilityService")

        this.batteryLevel = batteryLevel

        this.name = name
        this.type = type
        this.reversed = reversed
        this.otherDeviceName = otherDeviceName

        this.openApp = openApp

        this.showOffListeningMode = showOffListeningMode
        this.showAdaptive = showAdaptive
        this.noiseControlModeValue = noiseControlModeValue
        this.adaptiveStrength = adaptiveStrength

        this.onNoiseControlModeChanged = {
            this.noiseControlModeValue = it
            onNoiseControlModeChanged(it)
        }

        this.onAdaptiveStrengthChanged = {
            this.adaptiveStrength = it
            onAdaptiveStrengthChanged(it)
        }

        if (composeView == null) {
            setupComposeView()
        }

        // the window gets its size from the state
        islandState = forcedState?: if (appSettings.islandSettings.enableExpanded) IslandState.EXPANDED else IslandState.COMPACT

        if (composeView?.parent == null) {
            val params = createLayoutParams(islandState)
            try {
                lifecycleOwner?.start()
                windowManager.addView(composeView, params)
                composeView?.visibility = View.VISIBLE
            } catch (e: Exception) {
                Log.e("IslandWindow", "Error adding overlay view: $e")
            }
        } else {
            updateWindowParams(islandState)
        }

        if (!keepOpen) resetTimer()
    }

    /**
     * The window has the size of the island at rest, not of each step of its animation: a new size
     * makes the main thread wait for the system and for the drawing of the last frame. So it grows
     * before the island does, and shrinks once the island is done.
     */
    private fun updateWindowParams(state: IslandState) {
        val view = composeView ?: return
        if (view.parent == null) return
        resizeHandler.removeCallbacksAndMessages(null)

        val current = view.layoutParams
        val params = createLayoutParams(state)
        val shrinks = params.width < current.width || params.height < current.height
        params.width = maxOf(params.width, current.width)
        params.height = maxOf(params.height, current.height)
        windowManager.updateViewLayout(view, params)

        // a closing island is removed as soon as it is small
        if (shrinks && state != IslandState.CLOSE) resizeHandler.postDelayed({
            if (view.parent != null) windowManager.updateViewLayout(view, createLayoutParams(state))
        }, RESIZE_MILLIS)
    }

    private fun createLayoutParams(state: IslandState = islandState): WindowManager.LayoutParams {
        val windowType = if (context is android.accessibilityservice.AccessibilityService) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }
        val size = islandWindowSize(state, appSettings.islandSettings)
        return WindowManager.LayoutParams(
            size.width,
            size.height,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_SPLIT_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSPARENT
        ).apply {
            // Resizing a centered window changes its left edge. Only Compose should animate it.
            if (Build.VERSION.SDK_INT >= 34) setCanPlayMoveAnimation(false)
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = appSettings.islandSettings.offsetX.roundToInt()
            // Accessibility overlays draw above the status bar; app overlays draw below it, so keep them clear of it.
            val offsetY = appSettings.islandSettings.offsetY.roundToInt()
            y = if (usingAccessibilityService) offsetY else maxOf(offsetY, statusBarHeight())

            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun statusBarHeight(): Int =
        windowManager.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.statusBars()).top

    private fun setupComposeView() {
        val owner = OverlayLifecycleOwner()
        lifecycleOwner = owner

        composeView = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)

            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            useOverlayFrameClock(owner)

            setContent {
                val darkTheme = when (currentAppSettings.nightMode) {
                    NightTheme.Dark -> true
                    NightTheme.Light -> false
                    NightTheme.System -> isSystemInDarkTheme()
                }

                LibrePodsTheme(
                    design = Design(
                        system = currentAppSettings.designSystem,
                        colorStyle = currentAppSettings.colorStyle,
                        overrideMaterialColor = currentAppSettings.overrideMaterialColor,
                        contrastLevel = currentAppSettings.contrastLevel
                    ),
                    accessibilitySettings = currentAppSettings.accessibilitySettings,
                    fontSettings = currentAppSettings.fontSettings,
                    darkTheme = darkTheme
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        IslandContent(
                            name = name,
                            type = type,
                            batteryLevel = batteryLevel,
                            reversed = reversed,
                            otherDeviceName = otherDeviceName,

                            islandSettings = currentAppSettings.islandSettings,
                            islandState = islandState,

                            openApp = { openApp() },
                            changeState = { state, updateBefore ->
                                if (updateBefore) updateWindowParams(state)
                                Log.d("Island", "Changing state: $islandState -> $state")
                                islandState = state
                                if (!updateBefore) updateWindowParams(state)
                            },
                            onClosed = { cleanupAndRemoveView() },
                            resetTimer = { resetTimer() },

                            showOffListeningMode = showOffListeningMode,
                            showAdaptive = showAdaptive,
                            noiseControlModeValue = noiseControlModeValue,
                            onNoiseControlModeChanged = this@IslandWindow.onNoiseControlModeChanged,
                            adaptiveStrength = this@IslandWindow.adaptiveStrength,
                            onAdaptiveStrengthChanged = this@IslandWindow.onAdaptiveStrengthChanged
                        )
                    }
                }
            }
        }
    }

    private fun resetTimer() {
        autoCloseRunnable?.let { autoCloseHandler?.removeCallbacks(it) }
        autoCloseHandler = Handler(Looper.getMainLooper())
        autoCloseRunnable = Runnable {
            if (appSettings.islandSettings.keepCompactVisible) {
                changeState(IslandState.COMPACT)
            } else {
                close()
            }
        }
        autoCloseHandler?.postDelayed(autoCloseRunnable!!, 4500)
    }

    fun close() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { close() }
            return
        }

        autoCloseRunnable?.let { autoCloseHandler?.removeCallbacks(it) }
        // the window keeps its size until it is removed, or it would cut off the shrinking island
        islandState = IslandState.CLOSE
    }

    private fun cleanupAndRemoveView() {
        resizeHandler.removeCallbacksAndMessages(null)
        try {
            composeView?.let { view ->
                if (view.parent != null) {
                    windowManager.removeView(view)
                }
            }
            lifecycleOwner?.stop()
        } catch (e: Exception) {
            Log.e("IslandWindow", "Error removing view: $e")
        } finally {
            composeView = null
            lifecycleOwner = null
            islandState = IslandState.CLOSE
        }
    }
}
