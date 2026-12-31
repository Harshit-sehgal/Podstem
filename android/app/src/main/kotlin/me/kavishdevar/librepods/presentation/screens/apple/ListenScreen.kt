package me.kavishdevar.librepods.presentation.screens.apple

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.MediaRouter2
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.Toast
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
import androidx.compose.ui.platform.SoundEffectOnInteraction
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import me.kavishdevar.librepods.audio.VoiceIsolationSettings
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel
import me.kavishdevar.librepods.services.BackgroundSound
import me.kavishdevar.librepods.services.ListenService
import me.kavishdevar.librepods.services.Listening
import me.kavishdevar.librepods.services.SleepTimer
import java.util.Date

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun ListenRoute(viewModel: AppleViewModel, navigateBack: (() -> Unit)?) {
    val context = LocalContext.current
    val active by ListenService.active.collectAsState()
    val gain by ListenService.gain.collectAsState()
    val soundVolume by ListenService.soundVolume.collectAsState()
    val sleepTimer by ListenService.sleepTimer.collectAsState()

    fun start(what: Listening) {
        val output = viewModel.audioOutput() ?: return toast(context, R.string.listen_needs_audio)
        ListenService.start(context, what, output)
    }

    val microphone = rememberPermissionState(Manifest.permission.RECORD_AUDIO) { granted ->
        if (granted) start(Listening.Room) else toast(context, R.string.live_listen_microphone_denied)
    }

    StyledScaffold(
        title = stringResource(R.string.listen),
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
                label = stringResource(R.string.live_listen),
                description = stringResource(R.string.live_listen_description),
                checked = active == Listening.Room,
                onCheckedChange = { on ->
                    if (!on) ListenService.stop(context)
                    else if (microphone.status.isGranted) start(Listening.Room)
                    else microphone.launchPermissionRequest()
                }
            )
            if (active == Listening.Room) {
                StyledSlider(
                    label = stringResource(R.string.live_listen_boost),
                    value = gain,
                    onValueChange = { ListenService.gain.value = it },
                    valueRange = 1f..10f,
                    independent = true
                )
            }

            val isolating by VoiceIsolationSettings.liveListen.collectAsState()
            StyledToggle(
                label = stringResource(R.string.voice_isolation),
                description = stringResource(R.string.voice_isolation_listen_description),
                checked = isolating,
                onCheckedChange = { VoiceIsolationSettings.setLiveListen(context, it) }
            )

            // A separate tap sound plays before the selected audio is ready.
            SoundEffectOnInteraction(enabled = false) {
                StyledList(
                    title = stringResource(R.string.background_sounds),
                    description = stringResource(R.string.background_sounds_description)
                ) {
                    BackgroundSound.entries.forEach { sound ->
                        val selected = active == Listening.Sound(sound)
                        styledListItem(
                            contentText = context.getString(sound.label),
                            selected = selected,
                            onClick = { if (selected) ListenService.stop(context) else start(Listening.Sound(sound)) }
                        )
                    }
                }
            }
            if (active is Listening.Sound) {
                StyledSlider(
                    label = stringResource(R.string.background_sounds_volume),
                    value = soundVolume,
                    onValueChange = { ListenService.soundVolume.value = it },
                    valueRange = 0f..1f,
                    independent = true
                )
                StyledList(
                    title = stringResource(R.string.sleep_timer),
                    description = sleepTimer?.let {
                        val end = System.currentTimeMillis() + it.endsAt - SystemClock.elapsedRealtime()
                        stringResource(R.string.sleep_timer_ends, DateFormat.getTimeFormat(context).format(Date(end)))
                    }
                ) {
                    listOf(null, 15, 30, 60, 120).forEach { minutes ->
                        styledListItem(
                            contentText = if (minutes == null) context.getString(R.string.off)
                            else context.resources.getQuantityString(R.plurals.sleep_timer_minutes, minutes, minutes),
                            selected = minutes == sleepTimer?.minutes,
                            onClick = { ListenService.sleepTimer.value = minutes?.let { SleepTimer(it) } }
                        )
                    }
                }
            }

            StyledList(
                title = stringResource(R.string.phone_features),
                description = stringResource(R.string.phone_features_description)
            ) {
                @Composable
                fun row(title: Int, description: Int, onClick: () -> Unit) = styledListItem(
                    contentText = context.getString(title),
                    supportingText = context.getString(description),
                    onClick = onClick,
                    orientation = StyledListItemOrientation.Vertical
                )
                row(R.string.live_translation, R.string.live_translation_description) {
                    openApp(context, "com.google.android.apps.translate")
                }
                row(R.string.sound_recognition, R.string.sound_recognition_description) {
                    openApp(context, "com.google.audio.hearing.visualization.accessibility.scribe")
                }
                row(R.string.mono_audio, R.string.mono_audio_description) {
                    open(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                row(R.string.spatial_sound, R.string.spatial_sound_description) {
                    open(context, Intent(Settings.ACTION_SOUND_SETTINGS))
                }
                row(R.string.share_audio, R.string.share_audio_description) {
                    val shown = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                        MediaRouter2.getInstance(context).showSystemOutputSwitcher()
                    if (!shown) open(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }
            }

            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }
}

private fun toast(context: Context, text: Int) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

private fun open(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** Opens the app, or its page in the store when it isn't installed. */
private fun openApp(context: Context, name: String) {
    context.packageManager.getLaunchIntentForPackage(name)?.let { if (open(context, it)) return }
    if (!open(context, Intent(Intent.ACTION_VIEW, "market://details?id=$name".toUri()))) {
        open(context, Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=$name".toUri()))
    }
}
