package me.kavishdevar.librepods.core.devices

/**
 * The AirPods ignore a listening mode sent while neither of them is in an ear, and don't say so.
 * This keeps such a choice until one is worn.
 */
class PendingMode {
    private var mode: Byte? = null

    @Synchronized
    fun chosen(mode: Byte, worn: Boolean) {
        this.mode = mode.takeIf { !worn }
    }

    @Synchronized
    fun takeDue(worn: Boolean): Byte? = if (worn) mode.also { mode = null } else null

    @Synchronized
    fun clear() {
        mode = null
    }
}
