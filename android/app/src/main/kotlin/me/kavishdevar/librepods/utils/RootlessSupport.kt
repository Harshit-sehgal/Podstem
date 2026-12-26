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

package me.kavishdevar.librepods.utils

import android.content.SharedPreferences
import android.os.Build
import androidx.core.content.edit

fun isSupported(sharedPreferences: SharedPreferences): Boolean {
    return sharedPreferences.getBoolean("bypass_device_check.v2", false) ||
        supportsAdvancedControls(Build.VERSION.SDK_INT, Build.MANUFACTURER, Build.ID)
}

internal fun supportsAdvancedControls(sdk: Int, manufacturer: String, buildId: String): Boolean {
    if (sdk >= 37) return true
    if (sdk != 36) return false
    return when (manufacturer.lowercase()) {
        "google" -> buildId.startsWith("CP1A")
        "oneplus", "oppo", "realme" -> true
        else -> false
    }
}

fun bypassDeviceCheck(sharedPreferences: SharedPreferences) {
    sharedPreferences.edit{ putBoolean("bypass_device_check.v2", true) }
}
