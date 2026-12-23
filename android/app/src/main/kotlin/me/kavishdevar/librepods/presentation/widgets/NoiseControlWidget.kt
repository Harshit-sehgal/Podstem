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

@file:OptIn(ExperimentalEncodingApi::class)

package me.kavishdevar.librepods.presentation.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.data.app.LibrePodsIntents
import me.kavishdevar.librepods.services.listeningModes
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.services.LibrePodsService
import kotlin.io.encoding.ExperimentalEncodingApi

class NoiseControlWidget : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) = update(context, appWidgetManager, appWidgetIds)

    companion object {
        fun update(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
            for (appWidgetId in appWidgetIds) {
                val device = LibrePodsService.instance.value?.deviceForWidget(appWidgetId) as? AppleDevice
                val modes = device?.let { listeningModes(it) } ?: listOf(1, 3, 4, 2)
                val current = device?.state?.value?.controlStates
                    ?.get(ControlCommandIdentifier.LISTENING_MODE)?.getOrNull(0)?.toInt()

                val views = RemoteViews(context.packageName, R.layout.listening_mode_widget)
                fun button(id: Int, mode: Int, normal: Int, checked: Int) {
                    views.setViewVisibility(id, if (mode in modes) View.VISIBLE else View.GONE)
                    views.setInt(id, "setBackgroundResource", if (mode == current) checked else normal)
                    views.setOnClickPendingIntent(
                        id,
                        PendingIntent.getForegroundService(
                            context,
                            appWidgetId * 10 + mode, // extras don't tell pending intents apart
                            Intent(context, LibrePodsService::class.java).apply {
                                action = LibrePodsIntents.ACTION_SET_ANC_MODE
                                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                                putExtra(LibrePodsIntents.Extras.ANC_MODE, mode)
                            },
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                    )
                }
                button(R.id.widget_off_button, 1, R.drawable.shape_widget_button_start, R.drawable.shape_widget_button_start_checked)
                if (1 in modes) button(R.id.widget_transparency_button, 3, R.drawable.shape_widget_button_middle, R.drawable.shape_widget_button_middle_checked)
                else button(R.id.widget_transparency_button, 3, R.drawable.shape_widget_button_start, R.drawable.shape_widget_button_start_checked)
                button(R.id.widget_adaptive_button, 4, R.drawable.shape_widget_button_middle, R.drawable.shape_widget_button_middle_checked)
                button(R.id.widget_anc_button, 2, R.drawable.shape_widget_button_end, R.drawable.shape_widget_button_end_checked)
                manager.updateAppWidget(appWidgetId, views)
            }
        }
    }
}
