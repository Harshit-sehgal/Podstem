package me.kavishdevar.librepods.presentation.screens.apple

import android.Manifest
import android.content.ActivityNotFoundException
import android.media.AudioManager
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberMultiplePermissionsState
import com.google.accompanist.permissions.rememberPermissionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.ComponentStatus
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel
import me.kavishdevar.librepods.services.FindSound
import me.kavishdevar.librepods.services.LastSeenStore
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private enum class Side(val label: Int, val left: Boolean, val right: Boolean) {
    LEFT(R.string.left, true, false),
    RIGHT(R.string.right, false, true),
    BOTH(R.string.find_both, true, true),
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun FindRoute(viewModel: AppleViewModel, navigateBack: (() -> Unit)?) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val rssi by viewModel.signal.collectAsState(null)
    val audioAvailable by produceState(viewModel.audioOutput() != null) {
        while (true) {
            value = viewModel.audioOutput() != null
            delay(1.seconds)
        }
    }

    val audioManager = remember { context.getSystemService(AudioManager::class.java) }
    val sound = remember { FindSound() }
    var playing by remember { mutableStateOf<Side?>(null) }
    var volumeBefore by remember { mutableIntStateOf(-1) }
    var connecting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var askedFor by remember { mutableStateOf<Side?>(null) }

    fun isWorn() = viewModel.uiState.value.state.componentState.any { it.status == ComponentStatus.IN_EAR }
    val worn = uiState.state.componentState.any { it.status == ComponentStatus.IN_EAR }

    fun stop() {
        sound.stop()
        playing = null
        if (volumeBefore >= 0) audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volumeBefore, 0)
        volumeBefore = -1
    }

    suspend fun play(side: Side) {
        // audio is disconnected while nobody wears them, which is exactly when they get lost
        if (viewModel.audioOutput() == null) {
            connecting = true
            viewModel.connect()
            withTimeoutOrNull(12.seconds) { while (viewModel.audioOutput() == null) delay(200.milliseconds) }
            connecting = false
        }
        val output = viewModel.audioOutput()
        if (output == null) {
            Toast.makeText(context, R.string.find_play_sound_unavailable, Toast.LENGTH_LONG).show()
            return
        }
        // loud enough to hear from under a cushion, but never into someone's ear
        if (!isWorn() && volumeBefore < 0) { // asked again: connecting takes seconds
            volumeBefore = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0)
        }
        sound.play(output, side.left, side.right)
        playing = side
    }

    // putting one in, or losing the connection, ends it
    LaunchedEffect(playing, worn, audioAvailable) {
        if (playing != null && (viewModel.audioOutput() == null || (worn && volumeBefore >= 0))) stop()
    }

    DisposableEffect(Unit) { onDispose { stop() } }

    val store = remember { LastSeenStore(context) }
    val seenAt = remember(uiState.connected) { store.seenAt(viewModel.macAddress) }
    val location = rememberMultiplePermissionsState(
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    )
    val background = rememberPermissionState(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    val locationGranted = location.permissions.any { it.status.isGranted }
    val place = remember(uiState.connected, locationGranted) { store.place(viewModel.macAddress) }

    StyledScaffold(
        title = stringResource(R.string.find_airpods),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(
                        when (val signal = rssi) {
                            null -> R.string.find_signal_none
                            else -> when {
                                signal > -50 -> R.string.find_signal_very_close
                                signal > -70 -> R.string.find_signal_near
                                else -> R.string.find_signal_far
                            }
                        }
                    ),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                LinearProgressIndicator(
                    progress = { ((rssi ?: -100) + 100).coerceIn(0, 60) / 60f },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(R.string.find_signal_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            StyledList(
                title = stringResource(R.string.find_play_sound),
                description = stringResource(
                    if (connecting) R.string.connecting else R.string.find_play_sound_description
                )
            ) {
                Side.entries.forEach { side ->
                    styledListItem(
                        contentText = stringResource(side.label),
                        selected = playing == side,
                        enabled = !connecting,
                        onClick = {
                            if (playing == side) stop()
                            else if (worn) askedFor = side
                            else scope.launch { play(side) }
                        }
                    )
                }
            }
            if (playing != null) {
                StyledButton(onClick = ::stop, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.find_stop_sound))
                }
            }

            StyledList(
                title = stringResource(R.string.find_last_seen),
                description = stringResource(R.string.find_last_seen_description)
            ) {
                styledListItem(
                    contentText = when {
                        uiState.connected || audioAvailable -> stringResource(R.string.find_connected_now)
                        seenAt == null -> stringResource(R.string.find_never_seen)
                        else -> DateUtils.getRelativeTimeSpanString(seenAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
                    },
                    supportingText = place?.let {
                        stringResource(
                            R.string.find_place_recorded,
                            DateUtils.formatDateTime(context, it.at, DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE),
                            it.accuracyMeters.toInt()
                        )
                    },
                    orientation = StyledListItemOrientation.Vertical
                )
                if (place != null) {
                    styledListItem(
                        contentText = stringResource(R.string.find_open_map),
                        onClick = {
                            try {
                                context.startActivity(place.mapIntent(uiState.metadata.name))
                            } catch (_: ActivityNotFoundException) {
                                Toast.makeText(context, R.string.find_no_map_app, Toast.LENGTH_LONG).show()
                            }
                        }
                    )
                }
            }

            if (!locationGranted) {
                StyledListItem(
                    contentText = stringResource(R.string.find_remember_place),
                    supportingText = stringResource(R.string.find_remember_place_description),
                    onClick = { location.launchMultiplePermissionRequest() },
                    orientation = StyledListItemOrientation.Vertical
                )
            } else if (!background.status.isGranted) {
                StyledListItem(
                    contentText = stringResource(R.string.find_background_location),
                    supportingText = stringResource(R.string.find_background_location_description),
                    onClick = { background.launchPermissionRequest() },
                    orientation = StyledListItemOrientation.Vertical
                )
            }

            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }

    askedFor?.let { side ->
        AlertDialog(
            onDismissRequest = { askedFor = null },
            title = { Text(stringResource(R.string.find_in_ear_title)) },
            text = { Text(stringResource(R.string.find_in_ear_message)) },
            confirmButton = {
                TextButton(onClick = { askedFor = null; scope.launch { play(side) } }) { Text(stringResource(R.string.find_play_anyway)) }
            },
            dismissButton = {
                TextButton(onClick = { askedFor = null }) { Text(stringResource(android.R.string.cancel)) }
            }
        )
    }
}
