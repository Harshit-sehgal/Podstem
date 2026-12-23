package me.kavishdevar.librepods.presentation.screens.apple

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.StemPressType
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel
import me.kavishdevar.librepods.services.LibrePodsAccessibilityService

fun cameraRemoteLabel(press: StemPressType?): Int = when (press) {
    null -> R.string.off
    StemPressType.SINGLE_PRESS -> R.string.press_once
    StemPressType.DOUBLE_PRESS -> R.string.press_twice
    StemPressType.TRIPLE_PRESS -> R.string.press_three_times
    StemPressType.LONG_PRESS -> R.string.press_and_hold
}

@Composable
fun CameraRemoteRoute(viewModel: AppleViewModel, navigateBack: (() -> Unit)?) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val service by LibrePodsAccessibilityService.instance.collectAsState()

    StyledScaffold(
        title = stringResource(R.string.camera_remote),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            if (service == null) {
                StyledListItem(
                    contentText = stringResource(R.string.camera_remote_allow),
                    supportingText = stringResource(R.string.camera_remote_allow_description),
                    onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                    orientation = StyledListItemOrientation.Vertical
                )
            }

            StyledList(description = stringResource(R.string.camera_remote_description)) {
                listOf(null, StemPressType.SINGLE_PRESS, StemPressType.LONG_PRESS).forEach { press ->
                    styledListItem(
                        contentText = stringResource(cameraRemoteLabel(press)),
                        selected = uiState.settings.cameraRemote == press,
                        onClick = { viewModel.updateSettings { it.copy(cameraRemote = press) } }
                    )
                }
            }

            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }
}
