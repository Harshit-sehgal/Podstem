package me.kavishdevar.librepods.presentation.screens.settings

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.data.app.SOURCE_URL
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.services.LibrePodsService
import me.kavishdevar.librepods.utils.XposedState
import me.kavishdevar.librepods.utils.isSupported

// Keep this allowlist small. Never serialize device objects, user-defined names or logs.
private fun snapshot(context: Context): String {
    val service = LibrePodsService.instance.value
    val models = service?.devices?.value?.values.orEmpty().filterIsInstance<AppleDevice>()
        .filter { it.connectionState.value == ConnectionState.CONNECTED }
        .map { it.metadata.value.model.name.replace('_', ' ') }
    val advanced = isSupported(context.getSharedPreferences("settings", Context.MODE_PRIVATE)) ||
        XposedState.bluetoothScopeEnabled
    val exempt = context.getSystemService(PowerManager::class.java)
        ?.isIgnoringBatteryOptimizations(context.packageName)
    fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    return listOf(
        "Podstem ${BuildConfig.VERSION_NAME}",
        "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "Connected models: ${models.joinToString().ifEmpty { "none detected" }}",
        "Advanced controls enabled: $advanced",
        "Xposed Bluetooth scope: ${XposedState.bluetoothScopeEnabled}",
        "Bluetooth connect granted: ${granted(Manifest.permission.BLUETOOTH_CONNECT)}",
        "Bluetooth scan granted: ${granted(Manifest.permission.BLUETOOTH_SCAN)}",
        "Battery optimization exempt: ${exempt ?: "unknown"}",
    ).joinToString("\n")
}

@Composable
internal fun FeedbackSection() {
    val context = LocalContext.current
    val handler = LocalUriHandler.current
    var report by remember { mutableStateOf<String?>(null) }
    StyledListItem(
        contentText = stringResource(R.string.feedback_title),
        supportingText = stringResource(R.string.feedback_summary),
        orientation = StyledListItemOrientation.Vertical,
        onClick = { report = snapshot(context) }
    )
    val details = report ?: return
    AlertDialog(
        onDismissRequest = { report = null },
        title = { Text(stringResource(R.string.feedback_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(details, style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.feedback_info))
                TextButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("Podstem", details))
                }) { Text(stringResource(R.string.feedback_copy)) }
                listOf(
                    R.string.feedback_results to "/issues/new?template=compatibility.yml",
                    R.string.feedback_bug to "/issues/new?template=bug.yml",
                    R.string.feedback_devices to "/blob/main/COMPATIBILITY.md",
                    R.string.feedback_issues to "/issues",
                    R.string.feedback_idea to "/issues/new?template=feature.yml",
                    R.string.source_code to ""
                ).forEach { (label, path) ->
                    TextButton(onClick = {
                        try {
                            handler.openUri(SOURCE_URL + path)
                        } catch (_: IllegalArgumentException) {
                            Toast.makeText(context, R.string.feedback_browser, Toast.LENGTH_LONG).show()
                        }
                    }) { Text(stringResource(label)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { report = null }) { Text(stringResource(R.string.feedback_done)) }
        }
    )
}
