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

data class CustomTransitionOverride(
    val fromSongId: Long,
    val toSongId: Long,
    val tool: AutomixTransitionTool? = null,
    val durationMs: Long? = null,
    val mixOutMs: Long? = null,
    val cueInMs: Long? = null
) {
    val isEmpty: Boolean get() = tool == null && durationMs == null && mixOutMs == null && cueInMs == null
}

data class PlaylistPlaybackConfig(
    val playlistId: Long? = null,
    val automixModeOverride: AutomixMode? = null,
    val transitionDurationMsOverride: Long? = null,
    val customTransitions: Map<String, CustomTransitionOverride> = emptyMap()
)

fun com.sona.player.data.repository.UserSettings.automixPreferences() = AutomixPreferences(
    transitionDurationMs = transitionDurationSeconds.coerceIn(4, 16) * 1000L,
    harmonicMixingStrict = harmonicMixingStrict,
    avoidVocalClash = avoidVocalClash,
    energyMatching = energyMatching
)
