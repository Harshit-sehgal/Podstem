package me.kavishdevar.librepods.services

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.CancellationSignal
import android.util.Log
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds

/**
 * Where the phone was when it last had each pair of AirPods connected. Stays on the phone, and
 * holds a place only while the user has granted the location permission.
 */
class LastSeenStore(private val context: Context) {
    data class Place(val latitude: Double, val longitude: Double, val accuracyMeters: Float, val at: Long) {
        fun mapIntent(name: String): Intent {
            val label = Uri.encode(name)
            return Intent(Intent.ACTION_VIEW, "geo:$latitude,$longitude?q=$latitude,$longitude($label)".toUri())
        }
    }

    val preferences: SharedPreferences = context.getSharedPreferences("last_seen", Context.MODE_PRIVATE)

    fun seenAt(mac: MacAddress): Long? = preferences.getLong("$mac.at", 0L).takeIf { it != 0L }

    fun place(mac: MacAddress): Place? {
        val parts = preferences.getString("$mac.place", null)?.split(",") ?: return null
        return try {
            Place(parts[0].toDouble(), parts[1].toDouble(), parts[2].toFloat(), parts[3].toLong())
        } catch (_: Exception) {
            null
        }
    }

    fun forget(mac: MacAddress) = preferences.edit {
        remove("$mac.at")
        remove("$mac.place")
    }

    suspend fun record(mac: MacAddress): Place? {
        val now = System.currentTimeMillis()
        preferences.edit { putLong("$mac.at", now) }
        val location = currentLocation() ?: return null
        val place = Place(location.latitude, location.longitude, location.accuracy, now)
        preferences.edit {
            putString("$mac.place", "${place.latitude},${place.longitude},${place.accuracyMeters},${place.at}")
        }
        return place
    }

    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(): Location? {
        if (
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) return null

        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { it in manager.allProviders && manager.isProviderEnabled(it) } ?: return null

        return try {
            withTimeoutOrNull(20.seconds) {
                suspendCancellableCoroutine { continuation ->
                    val signal = CancellationSignal()
                    continuation.invokeOnCancellation { signal.cancel() }
                    manager.getCurrentLocation(provider, signal, context.mainExecutor) { continuation.resume(it) }
                }
            } ?: manager.getLastKnownLocation(provider)?.takeIf { System.currentTimeMillis() - it.time < 5 * 60_000 }
        } catch (e: Exception) {
            Log.w("LastSeenStore", "no location", e)
            null
        }
    }
}
