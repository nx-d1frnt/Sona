package com.sona.player.automix

/** Immutable planning inputs shared by playback, queue ranking and previews. */
data class AutomixPreferences(
    val transitionDurationMs: Long? = null,
    val harmonicMixingStrict: Boolean = true,
    val avoidVocalClash: Boolean = true,
    val energyMatching: Boolean = true
)

/** Frozen for a shuffle session so background batches and previews remain reproducible. */
data class SmartShuffleSession(
    val seed: Long = 0L,
    val recentlyPlayedIds: Set<Long> = emptySet()
)

fun com.sona.player.data.repository.UserSettings.automixPreferences() = AutomixPreferences(
    transitionDurationMs = transitionDurationSeconds.coerceIn(4, 16) * 1000L,
    harmonicMixingStrict = harmonicMixingStrict,
    avoidVocalClash = avoidVocalClash,
    energyMatching = energyMatching
)
