package me.kavishdevar.librepods.services

import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import android.util.Log

private const val TAG = "NotificationAnnouncer"

/**
 * Reads messages, calls and reminders out while the AirPods are worn, and lets a nod or a head
 * shake answer calls of apps like WhatsApp, which only exist as notifications. Nothing is stored.
 */
class NotificationAnnouncerService : NotificationListenerService() {
    private val announcer by lazy { Announcer(this) }

    // apps repost a notification for every read receipt, progress step or reply
    private val spoken = object : LinkedHashMap<String, String>() {
        override fun removeEldestEntry(eldest: Map.Entry<String, String>) = size > 50
    }
    private var ringingKey: String? = null
    private var connectedAt = 0L

    override fun onListenerConnected() {
        connectedAt = System.currentTimeMillis()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        if (sbn.packageName == packageName) return
        val service = LibrePodsService.instance.value ?: return
        val device = service.wornDevice() ?: return
        val settings = device.settings.value
        val notification = sbn.notification

        // muted conversations and do not disturb count here too
        val ranking = Ranking()
        val audible = !rankingMap.getRanking(sbn.key, ranking) ||
            (ranking.importance >= NotificationManager.IMPORTANCE_DEFAULT && ranking.matchesInterruptionFilter())

        // the phone app needn't offer its answer button in a form we can read
        if (isIncomingCall(notification) || (service.isCallRinging && isPhoneApp(sbn.packageName))) {
            if (settings.announceCalls && audible) announce(sbn, withText = false)
            if (sbn.key != ringingKey && !isPhoneApp(sbn.packageName)) {
                ringingKey = sbn.key
                service.startCallGestures { accept -> answer(notification, accept) }
            }
            return
        }
        // answered on the screen: from here a head shake must not hang up
        if (sbn.key == ringingKey) stopRinging()

        val wanted = when (notification.category) {
            Notification.CATEGORY_MESSAGE -> settings.announceMessages
            Notification.CATEGORY_REMINDER, Notification.CATEGORY_EVENT -> settings.announceReminders
            else -> false
        }
        if (!wanted) return
        if (notification.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0) return
        if (sbn.postTime < connectedAt) return

        if (audible) announce(sbn, withText = true)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        spoken.remove(sbn.key)
        if (sbn.key == ringingKey) stopRinging()
    }

    private fun stopRinging() {
        ringingKey = null
        announcer.stop()
        LibrePodsService.instance.value?.stopCallGestures()
    }

    override fun onDestroy() {
        announcer.shutdown()
        super.onDestroy()
    }

    private fun announce(sbn: StatusBarNotification, withText: Boolean) {
        val extras = sbn.notification.extras
        val app = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        } catch (_: Exception) {
            return
        }
        val text = spokenText(
            app = app,
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = if (withText) extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() else null
        ) ?: return
        if (spoken.put(sbn.key, text) == text) return
        announcer.say(text)
    }

    private fun isIncomingCall(notification: Notification): Boolean =
        notification.category == Notification.CATEGORY_CALL && answerIntent(notification) != null

    private fun answerIntent(notification: Notification): PendingIntent? =
        notification.extras.getParcelable(Notification.EXTRA_ANSWER_INTENT, PendingIntent::class.java)

    private fun declineIntent(notification: Notification): PendingIntent? =
        notification.extras.getParcelable(Notification.EXTRA_DECLINE_INTENT, PendingIntent::class.java)

    private fun isPhoneApp(app: String) =
        app == getSystemService(TelecomManager::class.java)?.defaultDialerPackage ||
            app == "com.android.server.telecom" || app == "com.samsung.android.incallui"

    private fun answer(notification: Notification, accept: Boolean) {
        val intent = (if (accept) answerIntent(notification) else declineIntent(notification)) ?: return
        try {
            val options = ActivityOptions.makeBasic()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                @Suppress("DEPRECATION")
                options.pendingIntentBackgroundActivityStartMode = ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
            }
            intent.send(options.toBundle())
        } catch (e: Exception) {
            Log.e(TAG, "couldn't answer the call", e)
        }
    }

    companion object {
        fun component(context: Context) = ComponentName(context, NotificationAnnouncerService::class.java)

        fun isAllowed(context: Context): Boolean =
            context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component(context))
    }
}
