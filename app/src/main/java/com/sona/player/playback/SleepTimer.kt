package com.sona.player.playback

/**
 * Current state of the playback sleep timer.
 * Either a countdown duration ([remainingMs] > 0) or [stopAfterCurrentTrack] (or both cleared).
 */
data class SleepTimerState(
    val remainingMs: Long? = null,
    val stopAfterCurrentTrack: Boolean = false
) {
    val isActive: Boolean
        get() = (remainingMs != null && remainingMs > 0L) || stopAfterCurrentTrack

    companion object {
        val PRESET_MINUTES = listOf(5, 10, 15, 30, 45, 60, 90, 120)

        fun formatRemaining(ms: Long): String {
            val totalSeconds = ((ms.coerceAtLeast(0L) + 999L) / 1000L)
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0L) {
                "%d:%02d:%02d".format(hours, minutes, seconds)
            } else {
                "%d:%02d".format(minutes, seconds)
            }
        }
    }
}
