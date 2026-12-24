package me.kavishdevar.librepods.core.devices

/**
 * The AirPods ignore a listening mode sent while neither of them is in an ear, and don't say so.
 * With one in they take it, but go back to their old mode when the second follows. This keeps such
 * a choice until it was sent with both worn.
 */
class PendingMode {
    private var mode: Byte? = null

    /** Call for every mode sent, also for one that was [due]. */
    @Synchronized
    fun chosen(mode: Byte, bothWorn: Boolean) {
        this.mode = mode.takeIf { !bothWorn }
    }

    @Synchronized
    fun due(anyWorn: Boolean): Byte? = mode.takeIf { anyWorn }

    @Synchronized
    fun clear() {
        mode = null
    }
}
