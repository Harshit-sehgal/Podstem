package me.kavishdevar.librepods.core.data.apple

enum class BuddyState {
    INACTIVE,
    WAITING,
    ACTIVE;

    /** Reports still on their way when the sensor was stopped must not make it look started. */
    fun afterReport() = if (this == INACTIVE) INACTIVE else ACTIVE
}
