package me.kavishdevar.librepods.services

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.presentation.activities.MainActivity

internal fun TileService.openApp() {
    val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
    } else {
        @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
        startActivityAndCollapse(intent)
    }
}

/** Shows the listening mode and moves on to the next one when tapped. */
@OptIn(ExperimentalCoroutinesApi::class)
class AirPodsQSService : TileService() {
    private val scope: CoroutineScope = MainScope()
    private var listening: Job? = null

    override fun onStartListening() {
        listening?.cancel()
        listening = scope.launch {
            LibrePodsService.instance
                .flatMapLatest { it?.devices ?: flowOf(emptyMap()) }
                .flatMapLatest { devices ->
                    val apple = devices.values.filterIsInstance<AppleDevice>()
                    if (apple.isEmpty()) flowOf(null)
                    else combine(apple.map { device ->
                        combine(device.connectionState, device.state) { connection, state -> Triple(device, connection, state) }
                    }) { all -> all.find { it.second == ConnectionState.CONNECTED } }
                }
                .collect { show(it?.first, it?.third) }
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
        val device = connectedDevice()
        if (service != null && device != null && listeningModes(device).isNotEmpty()) {
            scope.launch(Dispatchers.IO) { service.cycleListeningMode(device) }
        } else {
            openApp()
        }
    }

    private fun connectedDevice(): AppleDevice? = LibrePodsService.instance.value?.devices?.value?.values
        ?.filterIsInstance<AppleDevice>()
        ?.find { it.connectionState.value == ConnectionState.CONNECTED }

    private fun show(device: AppleDevice?, state: AppleState?) {
        val tile = qsTile ?: return
        val mode = state?.controlStates?.get(ControlCommandIdentifier.LISTENING_MODE)?.getOrNull(0)?.toInt()
        if (device == null) {
            tile.state = Tile.STATE_INACTIVE
            tile.label = getString(R.string.listening_mode)
            tile.subtitle = getString(R.string.not_connected)
            tile.icon = Icon.createWithResource(this, R.drawable.ic_airpods)
        } else {
            tile.state = Tile.STATE_ACTIVE
            tile.label = if (mode == null) device.metadata.value.name else getString(listeningModeLabel(mode))
            tile.subtitle = if (mode == null) null else device.metadata.value.name
            tile.icon = Icon.createWithResource(this, if (mode == null) R.drawable.ic_airpods else listeningModeIcon(mode))
        }
        tile.updateTile()
    }
}
