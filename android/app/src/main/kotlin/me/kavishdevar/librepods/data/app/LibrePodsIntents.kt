package me.kavishdevar.librepods.data.app

object LibrePodsIntents {
    const val ACTION_CONNECT = "app.budbridge.action.CONNECT"
    const val ACTION_SET_ANC_MODE = "app.budbridge.action.SET_ANC_MODE"

    object Extras {
        const val MAC_ADDRESS = "app.budbridge.extra.MAC_ADDRESS"
        const val ANC_MODE = "app.budbridge.extra.ANC_MODE"
    }
}
