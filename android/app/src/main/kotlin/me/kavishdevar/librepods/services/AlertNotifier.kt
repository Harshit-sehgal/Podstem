package me.kavishdevar.librepods.services

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.core.app.NotificationCompat
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.presentation.activities.MainActivity

private const val CHANNEL = "airpods_alerts"

/** One-off notifications; the ongoing status notification belongs to the service. */
@SuppressLint("MissingPermission")
class AlertNotifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun battery(device: AppleDevice, alert: BatteryAlert) {
        val part = context.getString(batteryComponentLabel(alert.component))
        val text = when (alert) {
            is BatteryAlert.Low -> context.getString(R.string.alert_low_battery, part, alert.level)
            is BatteryAlert.Full -> context.getString(R.string.alert_fully_charged, part)
        }
        notify("battery_${alert.component}", device, text)
    }

    fun posture(device: AppleDevice) = notify("posture", device, context.getString(R.string.alert_posture))

    fun leftBehind(device: AppleDevice, place: LastSeenStore.Place?) = notify(
        "left_behind",
        device,
        context.getString(R.string.alert_left_behind),
        place?.mapIntent(device.metadata.value.name)
    )

    private fun notify(tag: String, device: AppleDevice, text: String, target: Intent? = null) {
        // creating an existing channel again changes nothing
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.alerts), NotificationManager.IMPORTANCE_HIGH)
        )
        val intent = target ?: Intent(context, MainActivity::class.java)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_airpods)
            .setContentTitle(device.metadata.value.name)
            .setContentText(text)
            .setAutoCancel(true)
            .setTimeoutAfter(12 * DateUtils.HOUR_IN_MILLIS)
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    tag.hashCode(),
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()
        manager.notify(tag, device.macAddress.toNotificationId(), notification)
    }
}
