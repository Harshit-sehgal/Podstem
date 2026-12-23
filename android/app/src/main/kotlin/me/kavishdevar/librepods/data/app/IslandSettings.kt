package me.kavishdevar.librepods.data.app

import kotlinx.serialization.Serializable

/** Sizes are in pixels, as set with the sliders. The defaults suit any screen density. */
@Serializable
data class IslandSettings(
    val enableExpanded: Boolean = true,
    val keepCompactVisible: Boolean = false,

    val showListeningModeControl: Boolean = false,

    val expandedHeight: Float = 96 * screen.density,
    val expandedWidth: Float = minOf(384 * screen.density, screen.widthPixels * 0.94f),
    val expandedBorderRadius: Float = 43 * screen.density,
    val expandedBorderWidth: Float = 0f,
    val expandedBackgroundColor: OverlayBackgroundColor = OverlayBackgroundColor.Default(OverlayType.Island),
    val expandedBackgroundAlpha: Float = 1f,
    val expandedUseMonochrome: Boolean = false,
    val expandedOpenAppOnTap: Boolean = false,
    val expandedBatteryStyle: OverlayBatteryStyle = OverlayBatteryStyle.CIRCLE_TEXT,

    val fontSize: Float = 17f,

    val compactHeight: Float = 32 * screen.density,
    val compactWidth: Float = 114 * screen.density,
    val compactBorderRadius: Float = 38 * screen.density,
    val compactBorderWidth: Float = 1f,
    val compactBackgroundColor: OverlayBackgroundColor = OverlayBackgroundColor.Default(OverlayType.Island),
    val compactBackgroundAlpha: Float = 1f,
    val compactUseMonochrome: Boolean = false,
    val compactOpenAppOnTap: Boolean = true,
    val compactBatteryStyle: OverlayBatteryStyle = OverlayBatteryStyle.CIRCLE,

    val offsetY: Float = 12 * screen.density,
    val offsetX: Float = 0f
)
