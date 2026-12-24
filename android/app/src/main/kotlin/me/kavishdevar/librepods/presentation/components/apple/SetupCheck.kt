package me.kavishdevar.librepods.presentation.components.apple

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Context.MODE_PRIVATE
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.services.Access
import me.kavishdevar.librepods.services.LibrePodsAccessibilityService
import me.kavishdevar.librepods.services.NotificationAnnouncerService
import me.kavishdevar.librepods.services.missingAccess

/** Lists what still has to be allowed for the features that are switched on; nothing when all is. */
@Composable
fun SetupCheck(settings: AppleSettings) {
    val context = LocalContext.current
    val saved = remember { context.getSharedPreferences("setup_check", MODE_PRIVATE) }
    var hidden by remember { mutableStateOf(saved.getStringSet("hidden", emptySet()).orEmpty()) }
    var granted by remember { mutableStateOf(grantedAccess(context)) }
    LifecycleResumeEffect(Unit) { // back from the settings
        granted = grantedAccess(context)
        onPauseOrDispose {}
    }

    val missing = missingAccess(settings, granted).filter { it.name !in hidden }
    if (missing.isEmpty()) return

    Column {
        Spacer(modifier = Modifier.height(16.dp))
        StyledList(
            title = stringResource(R.string.finish_setup),
            description = stringResource(R.string.finish_setup_description)
        ) {
            missing.forEach { access ->
                val (title, description) = when (access) {
                    Access.BATTERY -> R.string.setup_battery to R.string.setup_battery_description
                    Access.NOTIFICATIONS -> R.string.setup_notifications to R.string.setup_notifications_description
                    Access.ACCESSIBILITY -> R.string.setup_accessibility to R.string.setup_accessibility_description
                    Access.OVERLAY -> R.string.setup_overlay to R.string.setup_overlay_description
                }
                styledListItem(
                    contentText = context.getString(title),
                    supportingText = context.getString(description),
                    onClick = { request(context, access) },
                    orientation = StyledListItemOrientation.Vertical
                )
            }
            styledListItem(
                contentText = context.getString(R.string.setup_hide),
                onClick = {
                    hidden = hidden + missing.map { it.name }
                    saved.edit { putStringSet("hidden", hidden) }
                }
            )
        }
    }
}

private fun grantedAccess(context: Context): Set<Access> = buildSet {
    if (context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)) add(Access.BATTERY)
    if (NotificationAnnouncerService.isAllowed(context)) add(Access.NOTIFICATIONS)
    val service = ComponentName(context, LibrePodsAccessibilityService::class.java)
    if (
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == service }
    ) add(Access.ACCESSIBILITY)
    if (Settings.canDrawOverlays(context)) add(Access.OVERLAY)
}

@SuppressLint("BatteryLife") // it has to notice the AirPods while the phone lies on the table
private fun request(context: Context, access: Access) {
    val app = "package:${context.packageName}".toUri()
    val intent = when (access) {
        Access.BATTERY -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app)
        Access.NOTIFICATIONS -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
            NotificationAnnouncerService.component(context).flattenToString()
        )
        Access.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        Access.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app)
    }
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Log.w("SetupCheck", "no settings page for $access", e)
    }
}
