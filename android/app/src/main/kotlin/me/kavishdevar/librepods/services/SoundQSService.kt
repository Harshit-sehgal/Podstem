package me.kavishdevar.librepods.services

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R

/** Starts and stops the background sound chosen last. */
class SoundQSService : TileService() {
    private val scope: CoroutineScope = MainScope()
    private var listening: Job? = null

    override fun onStartListening() {
        listening?.cancel()
        listening = scope.launch {
            combine(ListenService.active, ListenService.lastSound, ::Pair).collect { (active, sound) ->
                val tile = qsTile ?: return@collect
                tile.state = if (active is Listening.Sound) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.subtitle = getString(sound.label)
                tile.updateTile()
            }
        }
    }

    override fun onStopListening() {
        listening?.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        val service = LibrePodsService.instance.value
        val output = service?.devices?.value?.values?.firstNotNullOfOrNull { service.findAudioOutput(it) }
        if (ListenService.active.value is Listening.Sound) ListenService.stop(this)
        else if (output != null) ListenService.toggleSound(this, output)
        else openApp()
    }
}
