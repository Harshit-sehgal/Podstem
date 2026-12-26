package me.kavishdevar.librepods.presentation.screens.apple

import me.kavishdevar.librepods.core.devices.isWorn
import android.content.Intent
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import android.text.format.DateUtils
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.components.primitives.StyledConfirmationDialog
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.audio.VoiceIsolationSettings
import me.kavishdevar.librepods.core.data.recording.Recording
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledListTitle
import me.kavishdevar.librepods.presentation.components.primitives.styledListItems
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.viewmodel.AppleUiState
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate

@Composable
fun RecordingScreenRoute(
    viewModel: AppleViewModel,
    navigateBack: (() -> Unit)?
) {
    val uiState by viewModel.uiState.collectAsState()

    // null until they are read
    var recordings by remember { mutableStateOf<List<Recording>?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(uiState.state.recordingState.isRecording) { recordings = viewModel.recordings() }

    RecordingScreen(
        uiState = uiState,
        microphoneLevel = viewModel.microphoneLevel,
        navigateBack = navigateBack,
        recordings = recordings,
        delete = {
            scope.launch {
                withContext(Dispatchers.IO) { it.file.delete() }
                recordings = viewModel.recordings()
            }
        },
        startRecording = viewModel::startRecording,
        stopRecording = viewModel::stopRecording,
    )
}

@Composable
fun RecordingScreen(
    uiState: AppleUiState,
    microphoneLevel: Flow<Float>,
    navigateBack: (() -> Unit)?,
    recordings: List<Recording>?,
    delete: (Recording) -> Unit,
    startRecording: () -> Unit,
    stopRecording: () -> Unit,
) {
    val state = uiState.state

    val locale = LocalLocale.current.platformLocale
    // a new one each time would also build the visible rows again
    val formatter = remember(locale) {
        val datePattern = DateFormat.getBestDateTimePattern(locale, "yMMMd")
        val timePattern = DateFormat.getBestDateTimePattern(locale, "jms")
        DateTimeFormatter.ofPattern("$datePattern - $timePattern")
    }

    val context = LocalContext.current
    val backdrop = rememberLayerBackdrop()
    val showDeleteDialog = remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Recording?>(null) }

    val history = rememberSaveable(
        saver = listSaver(
            save = { it.toList() },
            restore = { it.toMutableStateList() }
        )
    ) {
        mutableStateListOf<Float>()
    }

    LaunchedEffect(state.recordingState.isRecording) {
        if (!state.recordingState.isRecording) {
            history.clear()
            return@LaunchedEffect
        }

        // at most one bar for each frame on the screen, however fast the levels come
        microphoneLevel.conflate().collect { level ->
            history += level

            while (history.size > 240) {
                history.removeAt(0)
            }
            withFrameNanos {}
        }
    }

    StyledScaffold(
        title = stringResource(R.string.recorder),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .layerBackdrop(backdrop)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            AnimatedContent(
                targetState = state.recordingState.isRecording,
                label = "recording",
                modifier = Modifier.padding(vertical = 24.dp).weight(1f)
            ) { recording ->
                if (recording) {
                    Column(
                        modifier = Modifier.fillMaxSize()
                    ) {
                        // AI-generated
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxSize()
                                .weight(1f)
                                .background(
                                    MaterialTheme.colorScheme.surfaceContainerHigh,
                                    RoundedCornerShape(28.dp)
                                )
                                .padding(vertical = 24.dp)
                        ) {
                            if (history.isEmpty()) return@Canvas

                            val spacing = 2.dp.toPx()
                            val width = 3.dp.toPx()

                            val visible = ((size.width + spacing) / (width + spacing)).toInt()

                            val start = (history.size - visible).coerceAtLeast(0)

                            val centerY = size.height / 2f

                            var x = size.width - width

                            for (i in history.lastIndex downTo start) {
                                val h = history[i]
                                    .coerceIn(0f, 1f)
                                    .let { 6.dp.toPx() + it * (size.height * 0.45f) }

                                drawRoundRect(
                                    color = Color(0xFFFF4D4D),
                                    topLeft = Offset(
                                        x,
                                        centerY - h
                                    ),
                                    size = Size(
                                        width,
                                        h * 2
                                    ),
                                    cornerRadius = CornerRadius(
                                        width / 2,
                                        width / 2
                                    )
                                )

                                x -= width + spacing

                                if (x < 0f)
                                    break
                            }
                        }

                        Spacer(Modifier.height(24.dp))

//                        todo: duration is wrong, don't do +30ms
//                        Text(
//                            text = buildString {
//                                val total = microphoneState.durationMs
//
//                                append((total / 60000).toString().padStart(2, '0'))
//                                append(':')
//
//                                append(((total / 1000) % 60).toString().padStart(2, '0'))
//                            },
//                            modifier = Modifier.fillMaxWidth(),
//                            textAlign = TextAlign.Center,
//                            style = MaterialTheme.typography.displaySmall
//                        )
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        if (recordings == null) return@LazyColumn
                        if (recordings.isEmpty()) {
                            item {
                                Text(
                                    text = stringResource(R.string.no_recordings),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                            return@LazyColumn
                        }
                        item { StyledListTitle(stringResource(R.string.recordings)) }
                        styledListItems(recordings, key = { it.file.name }) {
                            styledListItem(
                                contentText = formatter.format(
                                    Instant.ofEpochMilli(it.createdAt.toEpochMilliseconds())
                                        .atZone(ZoneId.systemDefault())
                                ),
                                supportingText = DateUtils.formatElapsedTime(it.seconds),
                                orientation = StyledListItemOrientation.Vertical,
                                trailingContent = {
                                    IconButton(
                                        onClick = {
                                            toDelete = it
                                            showDeleteDialog.value = true
                                        }
                                    ) {
                                        Icon(
                                            imageVector = LocalIcons.current.Close,
                                            contentDescription = stringResource(R.string.delete_recording)
                                        )
                                    }
                                },
                                onClick = {
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${BuildConfig.APPLICATION_ID}.provider",
                                        it.file
                                    )

                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, "audio/wav")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }

                                    context.startActivity(
                                        Intent.createChooser(intent, null)
                                    )
                                }
                            )
                        }
                    }
                }
            }

            if (!state.recordingState.isRecording) {
                val isolating by VoiceIsolationSettings.recorder.collectAsState()
                StyledToggle(
                    label = stringResource(R.string.voice_isolation),
                    description = stringResource(R.string.voice_isolation_recorder_description),
                    checked = isolating,
                    onCheckedChange = { VoiceIsolationSettings.setRecorder(context, it) }
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
            val canRecord = state.isWorn || state.recordingState.isRecording
            if (!canRecord) {
                Text(
                    text = stringResource(R.string.record_when_worn),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
            StyledButton(
                enabled = canRecord,
                modifier = Modifier.fillMaxWidth(),
                onClick = if (state.recordingState.isRecording) {
                    stopRecording
                } else {
                    startRecording
                }
            ) {
                Text(
                    text = stringResource(if (state.recordingState.isRecording) R.string.stop_recording else R.string.start_recording),
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }
    StyledConfirmationDialog(
        showDialog = showDeleteDialog,
        title = stringResource(R.string.delete_recording),
        message = stringResource(R.string.delete_recording_description),
        confirmText = stringResource(R.string.delete),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            toDelete?.let(delete)
            showDeleteDialog.value = false
        },
        backdrop = backdrop
    )
}
