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

package me.kavishdevar.librepods.presentation.screens.settings

import me.kavishdevar.librepods.data.app.SOURCE_URL
import android.os.Process
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.common.AppInfoCard
import me.kavishdevar.librepods.presentation.components.common.DeviceInfoCard
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledConfirmationDialog
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.components.primitives.styledToggle
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsViewModel
import me.kavishdevar.librepods.utils.XposedState
import kotlin.system.exitProcess

@Composable
fun AppSettingsScreen(
    viewModel: AppSettingsViewModel = viewModel(),
    navigateBack: (() -> Unit)?,
    navigateToPurchase: () -> Unit,
    navigateToOpenSourceLicenses: () -> Unit,
    navigateToReleaseNotesScreen: () -> Unit,
    navigateToBleSettingsScreen: () -> Unit,
    navigateToAppAppearanceScreen: () -> Unit,
    navigateToAppAccessibilityScreen: () -> Unit,
    navigateToIslandSettingsScreen: () -> Unit,
    navigateToProxCardSizeAndPosition: () -> Unit,
    navigateToProxCardCustomize: () -> Unit
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val state by viewModel.uiState.collectAsState()

    val backdrop = rememberLayerBackdrop()

    val uriHandler = LocalUriHandler.current

    StyledScaffold(
        title = stringResource(R.string.settings),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            Spacer(modifier = Modifier.height(20.dp))

            if (!state.isPremium && state.state.hasConnectedToAACP) {
                StyledButton(
                    onClick = navigateToPurchase,
                    backdrop = rememberLayerBackdrop(),
                    modifier = Modifier.fillMaxWidth(),
                    maxScale = 0.05f,
                    surfaceColor = MaterialTheme.colorScheme.primary
                ) {
                    Text(
                        stringResource(R.string.unlock_advanced_features),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            if (state.state.hasConnectedToAACP) {
                StyledListItem(
                    contentText = stringResource(R.string.appearance),
                    onClick = navigateToAppAppearanceScreen
                )

                Spacer(modifier = Modifier.height(16.dp))

                StyledList(title = stringResource(R.string.interaction)) {
                    styledToggle(
                        label = stringResource(R.string.swipe_anywhere_to_go_back),
                        checked = state.settings.swipeAnywhereForBack,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings {
                                it.copy(swipeAnywhereForBack = checked)
                            }
                        },
                    )

                    styledToggle(
                        label = stringResource(R.string.use_highest_refresh_rate),
                        checked = state.settings.useHighestRefreshRate,
                        onCheckedChange = { checked ->
                            viewModel.updateSettings {
                                it.copy(useHighestRefreshRate = checked)
                            }
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            StyledListItem(
                contentText = stringResource(R.string.accessibility),
                onClick = navigateToAppAccessibilityScreen
            )

            if (state.state.hasConnectedToAACP) {
                Spacer(modifier = Modifier.height(16.dp))

                StyledListItem(
                    contentText = stringResource(R.string.island_settings),
                    onClick = navigateToIslandSettingsScreen
                )

                Spacer(modifier = Modifier.height(16.dp))

                StyledList(
                    title = stringResource(R.string.proximity_card),
                    description = stringResource(R.string.proximity_card_description)
                ) {
                    styledListItem(
                        contentText = stringResource(R.string.size_and_position),
                        onClick = navigateToProxCardSizeAndPosition
                    )
                    styledListItem(
                        contentText = stringResource(R.string.customize),
                        onClick = navigateToProxCardCustomize
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            StyledList(
                title = stringResource(R.string.advanced_options),
                description = stringResource(R.string.do_not_change)
            ) {
                if (XposedState.isAvailable && XposedState.bluetoothScopeEnabled) {
                    val restartBluetoothText =
                        stringResource(R.string.found_offset_restart_bluetooth)
                    styledToggle(
                        label = stringResource(R.string.act_as_an_apple_device) + " (${
                            stringResource(
                                R.string.requires_xposed
                            )
                        })",
                        description = stringResource(R.string.act_as_an_apple_device_description),
                        checked = state.vendorIdHook,
                        onCheckedChange = { checked ->
                            Toast.makeText(context, restartBluetoothText, Toast.LENGTH_SHORT).show()
                            viewModel.setVendorIdHook(checked)
                        }
                    )
                    styledToggle(
                        label = stringResource(R.string.hfp_xapl_fix) + " (${
                            stringResource(
                                R.string.requires_xposed
                            )
                        })",
                        description = stringResource(R.string.hfp_xapl_fix_description),
                        checked = state.hfpXaplFix,
                        onCheckedChange = { checked -> viewModel.setHfpXaplFix(checked) }
                    )
                }

                styledToggle(
                    label = stringResource(R.string.enable_debug_mode),
                    description = stringResource(R.string.debug_mode_description),
                    checked = state.settings.debugMode,
                    onCheckedChange = { checked ->
                        viewModel.updateSettings {
                            it.copy(debugMode = checked)
                        }
                    }
                )

                styledListItem(
                    contentText = stringResource(R.string.ble_settings),
                    orientation = StyledListItemOrientation.Vertical,
                    onClick = navigateToBleSettingsScreen
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            FeedbackSection()
            Spacer(modifier = Modifier.height(16.dp))

            DeviceInfoCard()

            Spacer(modifier = Modifier.height(16.dp))

            AppInfoCard(navigateToReleaseNotesScreen)

            Spacer(modifier = Modifier.height(16.dp))

            StyledListItem(
                contentText = stringResource(R.string.source_code),
                supportingText = stringResource(R.string.source_code_description),
                orientation = StyledListItemOrientation.Vertical,
                onClick = { uriHandler.openUri(SOURCE_URL) },
            )

            Spacer(modifier = Modifier.height(16.dp))

            StyledListItem(
                contentText = stringResource(R.string.based_on_librepods),
                supportingText = stringResource(R.string.based_on_librepods_description),
                orientation = StyledListItemOrientation.Vertical,
                onClick = { uriHandler.openUri("https://github.com/kavishdevar/librepods") },
            )

            Spacer(modifier = Modifier.height(16.dp))

            StyledListItem(
                contentText =  stringResource(R.string.open_source_licenses),
                onClick = navigateToOpenSourceLicenses,
            )

            Spacer(modifier = Modifier.height(16.dp))

            StyledListItem(
                contentText =  stringResource(R.string.reset_app_settings),
                onClick = viewModel::showResetDialog,
            )


            Spacer(modifier = Modifier.height(bottomPadding))

        }
    }

    val showResetDialog = remember(state.showResetDialog) { mutableStateOf(state.showResetDialog) }

    StyledConfirmationDialog(
        showDialog = showResetDialog,
        title = stringResource(R.string.reset_app_settings),
        message = stringResource(R.string.reset_app_settings_description),
        confirmText = stringResource(R.string.reset),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            viewModel.resetAppSettings {
                Process.killProcess(Process.myPid())
                exitProcess(0)
            }
        },
        onDismiss = viewModel::resetDialogDismissed,
        backdrop = backdrop
    )
}
