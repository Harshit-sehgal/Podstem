package me.kavishdevar.librepods.presentation.screens.apple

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.components.primitives.styledToggle
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel

@Composable
fun ConversationAwarenessRoute(viewModel: AppleViewModel, navigateBack: (() -> Unit)?) {
    val uiState by viewModel.uiState.collectAsState()
    val settings = uiState.settings

    StyledScaffold(
        title = stringResource(R.string.conversation_awareness),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            StyledToggle(
                label = stringResource(R.string.conversation_awareness),
                description = stringResource(R.string.conversation_awareness_description),
                checked = uiState.state.controlStates[ControlCommandIdentifier.CONVERSATION_DETECT_CONFIG]?.getOrNull(0) == 0x01.toByte(),
                onCheckedChange = { viewModel.setControlCommand(ControlCommandIdentifier.CONVERSATION_DETECT_CONFIG, it) },
                header = true
            )

            StyledList {
                styledToggle(
                    label = stringResource(R.string.conversation_awareness_pause_music),
                    description = stringResource(R.string.conversation_awareness_pause_music_description),
                    checked = settings.conversationAwarenessPauseMusicEnabled,
                    onCheckedChange = { on -> viewModel.updateSettings { it.copy(conversationAwarenessPauseMusicEnabled = on) } }
                )
                styledToggle(
                    label = stringResource(R.string.relative_conversation_awareness_volume),
                    description = stringResource(R.string.relative_conversation_awareness_volume_description),
                    checked = settings.relativeConversationAwarenessVolumeEnabled,
                    enabled = !settings.conversationAwarenessPauseMusicEnabled,
                    onCheckedChange = { on -> viewModel.updateSettings { it.copy(relativeConversationAwarenessVolumeEnabled = on) } }
                )
            }

            StyledSlider(
                label = stringResource(R.string.conversation_volume_start),
                value = settings.conversationAwarenessVolume,
                onValueChange = { value -> viewModel.updateSettings { it.copy(conversationAwarenessVolume = value) } },
                valueRange = 0f..100f,
                independent = true,
                enabled = !settings.conversationAwarenessPauseMusicEnabled
            )
            StyledSlider(
                label = stringResource(R.string.conversation_volume_speaking),
                description = stringResource(R.string.conversation_volume_description),
                value = settings.conversationAwarenessReducedVolume,
                onValueChange = { value -> viewModel.updateSettings { it.copy(conversationAwarenessReducedVolume = value) } },
                valueRange = 0f..100f,
                independent = true,
                enabled = !settings.conversationAwarenessPauseMusicEnabled
            )

            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }
}
