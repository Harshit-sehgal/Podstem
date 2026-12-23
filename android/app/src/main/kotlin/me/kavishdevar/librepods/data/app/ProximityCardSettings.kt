package me.kavishdevar.librepods.data.app

import android.content.res.Resources
import kotlinx.serialization.Serializable

internal val screen get() = Resources.getSystem().displayMetrics

/** Sizes are in pixels, as set with the sliders. The defaults suit any screen density. */
@Serializable
data class ProximityCardSettings(
    val width: Float = minOf(380 * screen.density, screen.widthPixels * 0.93f),
    val height: Float = minOf(370 * screen.density, screen.heightPixels / 2f),

    val borderRadius: Float = 30 * screen.density,
    val borderWidth: Float = 0f,

    val backgroundColor: OverlayBackgroundColor = OverlayBackgroundColor.Default(OverlayType.ProximityCard),
    val backgroundAlpha: Float = 0.95f,

    val showConnectButton: Boolean = true,

    val batteryStyle: OverlayBatteryStyle = OverlayBatteryStyle.CIRCLE_TEXT,

    val offsetY: Float = 0f,

    val centerOnTablet: Boolean = true,

    val useVideo: Boolean = false,

    val requireBothBudsInCase: Boolean = true,

    val showCloseButton: Boolean = true
)
