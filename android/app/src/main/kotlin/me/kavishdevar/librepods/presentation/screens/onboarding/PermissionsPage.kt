package me.kavishdevar.librepods.presentation.screens.onboarding

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberMultiplePermissionsState
import com.google.accompanist.permissions.rememberPermissionState
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.icons.MaterialIcons
import me.kavishdevar.librepods.presentation.permissions.rememberHeartRateWriteAccess

@Composable
fun PermissionsPage(
    onBackward: () -> Unit,
    onForward: () -> Unit
) {

    val context = LocalContext.current
    val canDrawOverlays = remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    fun requestOverlay() = context.startActivity(
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
    )

    val healthAccess = rememberHeartRateWriteAccess()

    val phonePermissionState = rememberMultiplePermissionsState(
        listOf(
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ANSWER_PHONE_CALLS
        )
    )

    val notificationPermissionState = rememberPermissionState(Manifest.permission.POST_NOTIFICATIONS)

    val bluetoothPermissionsState = rememberMultiplePermissionsState(
        listOf(
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_ADVERTISE
        )
    )

    var bluetoothRequestCount by rememberSaveable { mutableStateOf(0) }
    val bluetoothRequiresSettings =
        bluetoothRequestCount >= 2 && !bluetoothPermissionsState.shouldShowRationale

    fun requestBluetooth() {
        if (bluetoothRequiresSettings) {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
            )
        } else {
            bluetoothRequestCount++
            bluetoothPermissionsState.launchMultiplePermissionRequest()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canDrawOverlays.value = Settings.canDrawOverlays(context)
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val scrollState = rememberScrollState()

    Box(
        modifier = Modifier.background(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(42.dp)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StyledList(
                    title = stringResource(R.string.required_permissions),
                    surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    val animatedBluetoothIconColor by animateColorAsState(if (bluetoothPermissionsState.allPermissionsGranted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                    val animatedBluetoothContainerColor by animateColorAsState(
                        if (bluetoothPermissionsState.allPermissionsGranted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                    )

                    styledListItem(
                        contentText = stringResource(R.string.bluetooth),
                        onClick = if (!bluetoothPermissionsState.allPermissionsGranted) ::requestBluetooth else null,
                        supportingText = stringResource(R.string.permission_description_bluetooth),
                        orientation = StyledListItemOrientation.Vertical,
                        leadingContent = {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(
                                        animatedBluetoothContainerColor,
                                        MaterialShapes.SoftBurst.normalized()
                                            .toShape()
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = MaterialIcons.Bluetooth,
                                    contentDescription = "bluetooth",
                                    modifier = Modifier.size(24.dp),
                                    tint = animatedBluetoothIconColor
                                )
                            }
                        },
                    )
                }

                StyledList(
                    title = stringResource(R.string.optional_permissions),
                    surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    val animatedNotificationsIconColor by animateColorAsState(
                        if (notificationPermissionState.status.isGranted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val animatedNotificationsContainerColor by animateColorAsState(
                        if (notificationPermissionState.status.isGranted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                    )
                    val animatedPhoneIconColor by animateColorAsState(if (phonePermissionState.allPermissionsGranted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                    val animatedPhoneContainerColor by animateColorAsState(
                        if (phonePermissionState.allPermissionsGranted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                    )

                    styledListItem(
                        contentText = stringResource(R.string.notifications),
                        onClick = if (!notificationPermissionState.status.isGranted) {
                            {
                                notificationPermissionState.launchPermissionRequest()
                            }
                        } else null,
                        supportingText = stringResource(R.string.permission_description_notification),
                        orientation = StyledListItemOrientation.Vertical,
                        leadingContent = {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(
                                        animatedNotificationsContainerColor,
                                        MaterialShapes.SoftBurst.normalized()
                                            .toShape()
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = MaterialIcons.Notifications,
                                    contentDescription = "notifications",
                                    modifier = Modifier.size(24.dp),
                                    tint = animatedNotificationsIconColor
                                )
                            }
                        },
                    )
                    styledListItem(
                        contentText = stringResource(R.string.phone),
                        onClick = if (!phonePermissionState.allPermissionsGranted) {
                            {
                                phonePermissionState.launchMultiplePermissionRequest()
                            }
                        } else null,
                        supportingText = stringResource(R.string.permission_description_phone),
                        orientation = StyledListItemOrientation.Vertical,
                        leadingContent = {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(
                                        animatedPhoneContainerColor,
                                        MaterialShapes.SoftBurst.normalized()
                                            .toShape()
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = MaterialIcons.Call,
                                    contentDescription = "call",
                                    modifier = Modifier.size(24.dp),
                                    tint = animatedPhoneIconColor
                                )
                            }
                        },
                    )
                }

                if (healthAccess.available) {
                    val animatedHealthConnectIconColor by animateColorAsState(if (healthAccess.granted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                    val animatedHealthConnectContainerColor by animateColorAsState(if (healthAccess.granted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)

                    StyledListItem(
                        contentText = stringResource(R.string.permission_healthconnect),
                        onClick = healthAccess.request.takeUnless { healthAccess.granted },
                        supportingText = stringResource(R.string.permission_description_healthconnect),
                        leadingContent = {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(
                                        animatedHealthConnectContainerColor,
                                        MaterialShapes.SoftBurst.normalized()
                                            .toShape()
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = MaterialIcons.VitalSigns,
                                    contentDescription = "vital signs",
                                    modifier = Modifier.size(24.dp),
                                    tint = animatedHealthConnectIconColor
                                )
                            }
                        }
                    )
                }

                val animatedOverlayIconColor by animateColorAsState(if (canDrawOverlays.value) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                val animatedOverlayContainerColor by animateColorAsState(if (canDrawOverlays.value) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)

                StyledListItem(
                    contentText = stringResource(R.string.permission_overlay),
                    onClick = if (!canDrawOverlays.value) {
                        {
                            requestOverlay()
                        }
                    } else null,
                    supportingText = stringResource(R.string.permission_description_overlay),
                    orientation = StyledListItemOrientation.Vertical,
                    leadingContent = {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .background(
                                    animatedOverlayContainerColor,
                                    MaterialShapes.SoftBurst.normalized()
                                        .toShape()
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = MaterialIcons.Overlay,
                                contentDescription = "overlay",
                                modifier = Modifier.size(24.dp),
                                tint = animatedOverlayIconColor
                            )
                        }
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledIconButton(
                    onClick = onBackward,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(IconButtonDefaults.mediumContainerSize(IconButtonDefaults.IconButtonWidthOption.Narrow)),
                    shape = IconButtonDefaults.mediumRoundShape
                ) {
                    Icon(
                        Icons.AutoMirrored.Default.ArrowBack,
                        contentDescription = "backward",
                        modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
                    )
                }
                Button(
                    onClick = ::requestBluetooth,
                    modifier = Modifier.weight(1f),
                    enabled = !bluetoothPermissionsState.allPermissionsGranted
                ) {
                    Text(stringResource(
                        when {
                            bluetoothPermissionsState.allPermissionsGranted -> R.string.bt_allowed
                            bluetoothRequiresSettings -> R.string.settings
                            else -> R.string.bt_allow
                        }
                    ))
                }
                FilledIconButton(
                    onClick = onForward,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(
                            IconButtonDefaults.mediumContainerSize(IconButtonDefaults.IconButtonWidthOption.Narrow)
                        ),
                    shape = IconButtonDefaults.mediumRoundShape,
                    enabled = bluetoothPermissionsState.allPermissionsGranted
                ) {
                    Icon(
                        Icons.AutoMirrored.Default.ArrowForward,
                        contentDescription = "forward",
                        modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
                    )
                }
            }
        }
    }
}
