package me.kavishdevar.librepods.data.app

const val SOURCE_URL = "https://github.com/Harshit-sehgal/Podstem"

object LibrePodsIntents {
    const val ACTION_CONNECT = "app.podstem.action.CONNECT"
    const val ACTION_SET_ANC_MODE = "app.podstem.action.SET_ANC_MODE"

    object Extras {
        const val MAC_ADDRESS = "app.podstem.extra.MAC_ADDRESS"
        const val ANC_MODE = "app.podstem.extra.ANC_MODE"
    }
}
