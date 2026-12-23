package me.kavishdevar.librepods.presentation.screens.apple

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledToggle
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel
import me.kavishdevar.librepods.services.NotificationAnnouncerService

@Composable
fun AlertsAndAnnouncementsRoute(viewModel: AppleViewModel, navigateBack: (() -> Unit)?) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val settings = uiState.settings

    var listening by remember { mutableStateOf(NotificationAnnouncerService.isAllowed(context)) }
    LifecycleResumeEffect(Unit) {
        listening = NotificationAnnouncerService.isAllowed(context)
        onPauseOrDispose { }
    }

    StyledScaffold(
        title = stringResource(R.string.alerts_and_announcements),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            if (!listening) {
                StyledListItem(
                    contentText = stringResource(R.string.announce_allow),
                    supportingText = stringResource(R.string.announce_allow_description),
                    onClick = {
                        try {
                            context.startActivity(
                                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                    NotificationAnnouncerService.component(context).flattenToString()
                                )
                            )
                        } catch (_: ActivityNotFoundException) { // some makers only have the list
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }
                    },
                    orientation = StyledListItemOrientation.Vertical
                )
            }

            StyledList(
                title = stringResource(R.string.announce),
                description = stringResource(R.string.announce_description)
            ) {
                styledToggle(
                    label = stringResource(R.string.announce_calls),
                    checked = settings.announceCalls,
                    enabled = listening,
                    onCheckedChange = { on -> viewModel.updateSettings { it.copy(announceCalls = on) } }
                )
                styledToggle(
                    label = stringResource(R.string.announce_messages),
                    checked = settings.announceMessages,
                    enabled = listening,
                    onCheckedChange = { on -> viewModel.updateSettings { it.copy(announceMessages = on) } }
                )
                styledToggle(
                    label = stringResource(R.string.announce_reminders),
                    checked = settings.announceReminders,
                    enabled = listening,
                    onCheckedChange = { on -> viewModel.updateSettings { it.copy(announceReminders = on) } }
                )
            }

            StyledList(title = stringResource(R.string.alerts)) {
                styledToggle(
                    label = stringResource(R.string.alert_low_battery_setting),
                    description = stringResource(R.string.alert_low_battery_setting_description),
                    checked = settings.lowBatteryAlerts,
                    onCheckedChange = { on -> viewModel.updateSettings { it.copy(lowBatteryAlerts = on) } }
                )
                styledToggle(
                    label = stringResource(R.string.alert_fully_charged_setting),
                    checked = settings.fullyChargedAlerts,
                    onCheckedChange = { on -> viewModel.updateSettings { it.copy(fullyChargedAlerts = on) } }
                )
                styledToggle(
                    label = stringResource(R.string.alert_left_behind_setting),
                    description = stringResource(R.string.alert_left_behind_setting_description),
                    checked = settings.leftBehindAlerts,
                    onCheckedChange = { on -> viewModel.updateSettings { it.copy(leftBehindAlerts = on) } }
                )
            }

            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }
}
