package me.kavishdevar.librepods.presentation.permissions

import android.content.ActivityNotFoundException
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class HeartRateWriteAccess(
    val available: Boolean,
    val granted: Boolean,
    val request: () -> Unit,
)

@Composable
fun rememberHeartRateWriteAccess(): HeartRateWriteAccess {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val permission = remember { HealthPermission.getWritePermission(HeartRateRecord::class) }
    val permissions = remember(permission) { setOf(permission) }
    val contract = remember { PermissionController.createRequestPermissionResultContract() }
    var available by remember { mutableStateOf(false) }
    var granted by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(contract) { granted = permission in it }
    LifecycleResumeEffect(context) {
        available = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
        val refresh = scope.launch {
            granted = if (available) {
                try {
                    permission in HealthConnectClient.getOrCreate(context)
                        .permissionController.getGrantedPermissions()
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Log.w("HeartRateWriteAccess", "Unable to check Health Connect permissions", exception)
                    false
                }
            } else {
                false
            }
        }
        onPauseOrDispose { refresh.cancel() }
    }

    return HeartRateWriteAccess(available, granted) {
        try {
            launcher.launch(permissions)
        } catch (exception: ActivityNotFoundException) {
            // The provider may have been removed since the last resume.
            available = false
            granted = false
        }
    }
}
