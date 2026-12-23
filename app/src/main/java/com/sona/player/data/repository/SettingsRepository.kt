package com.sona.player.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.sona.player.analysis.AutoAnalysisScheduler
import com.sona.player.automix.AutomixMode
import com.sona.player.automix.ManualSkipStyle
import com.sona.player.automix.QueueBalance
import com.sona.player.automix.TransitionStylePreset
import com.sona.player.playback.AudioEffectsConfig
import com.sona.player.playback.EqPreset
import com.sona.player.playback.ReplayGainMode
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "sona_user_settings")

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

enum class PlayerCoverLayout {
    FULLSCREEN,
    CARD
}

enum class PlayerCoverMotion {
    STATIC,
    PROGRESS_PARALLAX,
    KEN_BURNS
}

enum class PlayerBackdropStyle {
    PROGRESSIVE_BLUR,
    GRADIENT
}

enum class PlayerProgressStyle {
    WAVE,
    CLASSIC
}

enum class LyricsAnimationStyle {
    KINETIC,
    SMOOTH,
    WAVE,
    MINIMAL
}

data class UserSettings(
    // Automix settings
    val defaultAutomixMode: AutomixMode = AutomixMode.AUTO_DJ,
    val transitionDurationSeconds: Int = 8,
    val automixPlaylistSize: Int = 50,
    val harmonicMixingStrict: Boolean = true,
    val avoidVocalClash: Boolean = true,
    val energyMatching: Boolean = true,
    val transitionStylePreset: TransitionStylePreset = TransitionStylePreset.BALANCED,
    val maxTempoShiftPercent: Int = 6,
    val quantizeTransitionsToBars: Boolean = true,
    val allowAutoMidMix: Boolean = true,
    val minAutoTransitionPlaySeconds: Int = 45,
    val maxIntroSkipSeconds: Int = 24,
    val avoidRepeatArtists: Boolean = true,
    val queueBalance: QueueBalance = QueueBalance.BALANCED,
    val timbreMatching: Boolean = true,
    val transitionLoudnessMatching: Boolean = true,
    val vocalDuckingEnabled: Boolean = true,
    val avoidRepeatedTransitionTools: Boolean = true,
    val manualSkipStyle: ManualSkipStyle = ManualSkipStyle.QUICK_FADE,
    val showTransitionBadges: Boolean = true,
    val autoAnalyzeOnChargingIdle: Boolean = false,

    // Library settings
    val blacklistedFolders: Set<String> = emptySet(),
    val minTrackDurationSeconds: Int = 10,
    val artistSeparators: List<String> = listOf(", ", " & ", " feat. ", " ft. ", " / ", "; "),

    // Audio & Playback settings
    val gaplessPlayback: Boolean = true,
    val audioFocusDucking: Boolean = true,
    val pauseOnHeadsetDisconnect: Boolean = true,
    val skipSilence: Boolean = false,
    val standardCrossfadeSeconds: Int = 0,
    val replayGainMode: ReplayGainMode = ReplayGainMode.OFF,
    val replayGainPreampDb: Float = 0f,
    val eqEnabled: Boolean = false,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val eqBandsDb: List<Float> = listOf(0f, 0f, 0f, 0f, 0f),
    val bassBoostPercent: Int = 0,
    val virtualizerPercent: Int = 0,
    val channelBalance: Float = 0f,
    val forceMono: Boolean = false,
    val scrobbleBroadcasts: Boolean = false,

    // Appearance & Theme settings
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val amoledDarkMode: Boolean = false,
    val useDynamicMonet: Boolean = true,
    val useArtworkPalette: Boolean = true,
    val showPlayerDiagnostics: Boolean = false,
    val expressiveAnimations: Boolean = true,
    val playerCoverLayout: PlayerCoverLayout = PlayerCoverLayout.FULLSCREEN,
    val playerCoverMotion: PlayerCoverMotion = PlayerCoverMotion.STATIC,
    val playerBackdropStyle: PlayerBackdropStyle = PlayerBackdropStyle.PROGRESSIVE_BLUR,
    val playerProgressStyle: PlayerProgressStyle = PlayerProgressStyle.WAVE,
    val lyricsAnimationStyle: LyricsAnimationStyle = LyricsAnimationStyle.KINETIC,

    // Lyrics settings
    val fetchOnlineLyrics: Boolean = true,
    val lyricsWifiOnly: Boolean = false,

    // Onboarding
    val dismissedAnalysisBanner: Boolean = false
) {
    fun audioEffectsConfig(): AudioEffectsConfig = AudioEffectsConfig(
        eqEnabled = eqEnabled,
        eqPreset = eqPreset,
        eqBandsDb = eqBandsDb,
        bassBoostPercent = bassBoostPercent,
        virtualizerPercent = virtualizerPercent,
        channelBalance = channelBalance,
        forceMono = forceMono
    )
}

class SettingsRepository(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    object PreferencesKeys {
        val DEFAULT_AUTOMIX_MODE = stringPreferencesKey("automix_default_mode")
        val TRANSITION_DURATION = intPreferencesKey("automix_transition_duration")
        val AUTOMIX_PLAYLIST_SIZE = intPreferencesKey("automix_playlist_size")
        val HARMONIC_MIXING_STRICT = booleanPreferencesKey("automix_harmonic_mixing_strict")
        val AVOID_VOCAL_CLASH = booleanPreferencesKey("automix_avoid_vocal_clash")
        val ENERGY_MATCHING = booleanPreferencesKey("automix_energy_matching")
        val TRANSITION_STYLE_PRESET = stringPreferencesKey("automix_transition_style_preset")
        val MAX_TEMPO_SHIFT_PERCENT = intPreferencesKey("automix_max_tempo_shift_percent")
        val QUANTIZE_TRANSITIONS_TO_BARS = booleanPreferencesKey("automix_quantize_transitions_to_bars")
        val ALLOW_AUTO_MID_MIX = booleanPreferencesKey("automix_allow_auto_mid_mix")
        val MIN_AUTO_TRANSITION_PLAY_SECONDS = intPreferencesKey("automix_min_auto_transition_play_seconds")
        val MAX_INTRO_SKIP_SECONDS = intPreferencesKey("automix_max_intro_skip_seconds")
        val AVOID_REPEAT_ARTISTS = booleanPreferencesKey("automix_avoid_repeat_artists")
        val QUEUE_BALANCE = stringPreferencesKey("automix_queue_balance")
        val TIMBRE_MATCHING = booleanPreferencesKey("automix_timbre_matching")
        val TRANSITION_LOUDNESS_MATCHING = booleanPreferencesKey("automix_transition_loudness_matching")
        val VOCAL_DUCKING_ENABLED = booleanPreferencesKey("automix_vocal_ducking_enabled")
        val AVOID_REPEATED_TRANSITION_TOOLS = booleanPreferencesKey("automix_avoid_repeated_transition_tools")
        val MANUAL_SKIP_STYLE = stringPreferencesKey("automix_manual_skip_style")
        val SHOW_TRANSITION_BADGES = booleanPreferencesKey("automix_show_transition_badges")
        val AUTO_ANALYZE_ON_CHARGING_IDLE = booleanPreferencesKey("automix_auto_analyze_charging_idle")

        val BLACKLISTED_FOLDERS = stringSetPreferencesKey("library_blacklisted_folders")
        val MIN_TRACK_DURATION_SECONDS = intPreferencesKey("library_min_track_duration_seconds")
        val ARTIST_SEPARATORS = stringPreferencesKey("library_artist_separators")

        val GAPLESS_PLAYBACK = booleanPreferencesKey("audio_gapless_playback")
        val AUDIO_FOCUS_DUCKING = booleanPreferencesKey("audio_focus_ducking")
        val PAUSE_ON_HEADSET_DISCONNECT = booleanPreferencesKey("audio_pause_on_headset_disconnect")
        val SKIP_SILENCE = booleanPreferencesKey("audio_skip_silence")
        val STANDARD_CROSSFADE_SECONDS = intPreferencesKey("audio_standard_crossfade_seconds")
        val REPLAYGAIN_MODE = stringPreferencesKey("audio_replaygain_mode")
        val REPLAYGAIN_PREAMP_DB = floatPreferencesKey("audio_replaygain_preamp_db")
        val EQ_ENABLED = booleanPreferencesKey("audio_eq_enabled")
        val EQ_PRESET = stringPreferencesKey("audio_eq_preset")
        val EQ_BANDS_DB = stringPreferencesKey("audio_eq_bands_db")
        val BASS_BOOST_PERCENT = intPreferencesKey("audio_bass_boost_percent")
        val VIRTUALIZER_PERCENT = intPreferencesKey("audio_virtualizer_percent")
        val CHANNEL_BALANCE = floatPreferencesKey("audio_channel_balance")
        val FORCE_MONO = booleanPreferencesKey("audio_force_mono")
        val SCROBBLE_BROADCASTS = booleanPreferencesKey("audio_scrobble_broadcasts")

        val THEME_MODE = stringPreferencesKey("appearance_theme_mode")
        val AMOLED_DARK_MODE = booleanPreferencesKey("appearance_amoled_dark_mode")
        val USE_DYNAMIC_MONET = booleanPreferencesKey("appearance_use_dynamic_monet")
        val USE_ARTWORK_PALETTE = booleanPreferencesKey("appearance_use_artwork_palette")
        val SHOW_PLAYER_DIAGNOSTICS = booleanPreferencesKey("appearance_player_diagnostics")
        val EXPRESSIVE_ANIMATIONS = booleanPreferencesKey("appearance_expressive_animations")
        val PLAYER_COVER_LAYOUT = stringPreferencesKey("appearance_player_cover_layout")
        val PLAYER_COVER_MOTION = stringPreferencesKey("appearance_player_cover_motion")
        val PLAYER_BACKDROP_STYLE = stringPreferencesKey("appearance_player_backdrop_style")
        val PLAYER_PROGRESS_STYLE = stringPreferencesKey("appearance_player_progress_style")
        val LYRICS_ANIMATION_STYLE = stringPreferencesKey("appearance_lyrics_animation_style")

        val FETCH_ONLINE_LYRICS = booleanPreferencesKey("lyrics_fetch_online")
        val LYRICS_WIFI_ONLY = booleanPreferencesKey("lyrics_wifi_only")

        val DISMISSED_ANALYSIS_BANNER = booleanPreferencesKey("home_dismissed_analysis_banner")
    }

    private val defaultSeparators = listOf(", ", " & ", " feat. ", " ft. ", " / ", "; ")

    val settingsFlow: Flow<UserSettings> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val rawSeparators = prefs[PreferencesKeys.ARTIST_SEPARATORS]
            val separators = if (rawSeparators != null) {
                if (rawSeparators.isEmpty()) emptyList() else rawSeparators.split("\u001F")
            } else {
                defaultSeparators
            }

            val themeMode = enumOrDefault(prefs[PreferencesKeys.THEME_MODE], ThemeMode.SYSTEM)
            val playerCoverLayout = enumOrDefault(prefs[PreferencesKeys.PLAYER_COVER_LAYOUT], PlayerCoverLayout.FULLSCREEN)
            val playerCoverMotion = enumOrDefault(prefs[PreferencesKeys.PLAYER_COVER_MOTION], PlayerCoverMotion.STATIC)
            val playerBackdropStyle = enumOrDefault(prefs[PreferencesKeys.PLAYER_BACKDROP_STYLE], PlayerBackdropStyle.PROGRESSIVE_BLUR)
            val playerProgressStyle = enumOrDefault(prefs[PreferencesKeys.PLAYER_PROGRESS_STYLE], PlayerProgressStyle.WAVE)
            val lyricsAnimationStyle = enumOrDefault(prefs[PreferencesKeys.LYRICS_ANIMATION_STYLE], LyricsAnimationStyle.KINETIC)
            val replayGainMode = enumOrDefault(prefs[PreferencesKeys.REPLAYGAIN_MODE], ReplayGainMode.OFF)
            val eqPreset = enumOrDefault(prefs[PreferencesKeys.EQ_PRESET], EqPreset.FLAT)
            val eqBands = prefs[PreferencesKeys.EQ_BANDS_DB]
                ?.split(",")
                ?.mapNotNull { it.trim().toFloatOrNull()?.takeIf(Float::isFinite)?.coerceIn(EqPreset.MIN_DB, EqPreset.MAX_DB) }
                ?.takeIf { it.size == 5 }
                ?: eqPreset.gainsDb.toList()

            val defaultAutomixMode = enumOrDefault(prefs[PreferencesKeys.DEFAULT_AUTOMIX_MODE], AutomixMode.AUTO_DJ)
            val transitionStylePreset = enumOrDefault(prefs[PreferencesKeys.TRANSITION_STYLE_PRESET], TransitionStylePreset.BALANCED)
            val queueBalance = enumOrDefault(prefs[PreferencesKeys.QUEUE_BALANCE], QueueBalance.BALANCED)
            val manualSkipStyle = enumOrDefault(prefs[PreferencesKeys.MANUAL_SKIP_STYLE], ManualSkipStyle.QUICK_FADE)

            UserSettings(
                defaultAutomixMode = defaultAutomixMode,
                transitionDurationSeconds = prefs[PreferencesKeys.TRANSITION_DURATION] ?: 8,
                automixPlaylistSize = prefs[PreferencesKeys.AUTOMIX_PLAYLIST_SIZE] ?: 50,
                harmonicMixingStrict = prefs[PreferencesKeys.HARMONIC_MIXING_STRICT] ?: true,
                avoidVocalClash = prefs[PreferencesKeys.AVOID_VOCAL_CLASH] ?: true,
                energyMatching = prefs[PreferencesKeys.ENERGY_MATCHING] ?: true,
                transitionStylePreset = transitionStylePreset,
                maxTempoShiftPercent = (prefs[PreferencesKeys.MAX_TEMPO_SHIFT_PERCENT] ?: 6).coerceIn(0, 6),
                quantizeTransitionsToBars = prefs[PreferencesKeys.QUANTIZE_TRANSITIONS_TO_BARS] ?: true,
                allowAutoMidMix = prefs[PreferencesKeys.ALLOW_AUTO_MID_MIX] ?: true,
                minAutoTransitionPlaySeconds = (prefs[PreferencesKeys.MIN_AUTO_TRANSITION_PLAY_SECONDS] ?: 45).coerceIn(15, 90),
                maxIntroSkipSeconds = (prefs[PreferencesKeys.MAX_INTRO_SKIP_SECONDS] ?: 24).coerceIn(0, 24),
                avoidRepeatArtists = prefs[PreferencesKeys.AVOID_REPEAT_ARTISTS] ?: true,
                queueBalance = queueBalance,
                timbreMatching = prefs[PreferencesKeys.TIMBRE_MATCHING] ?: true,
                transitionLoudnessMatching = prefs[PreferencesKeys.TRANSITION_LOUDNESS_MATCHING] ?: true,
                vocalDuckingEnabled = prefs[PreferencesKeys.VOCAL_DUCKING_ENABLED] ?: true,
                avoidRepeatedTransitionTools = prefs[PreferencesKeys.AVOID_REPEATED_TRANSITION_TOOLS] ?: true,
                manualSkipStyle = manualSkipStyle,
                showTransitionBadges = prefs[PreferencesKeys.SHOW_TRANSITION_BADGES] ?: true,
                autoAnalyzeOnChargingIdle = prefs[PreferencesKeys.AUTO_ANALYZE_ON_CHARGING_IDLE] ?: false,
                blacklistedFolders = prefs[PreferencesKeys.BLACKLISTED_FOLDERS] ?: emptySet(),
                minTrackDurationSeconds = (prefs[PreferencesKeys.MIN_TRACK_DURATION_SECONDS] ?: 10).coerceIn(0, 300),
                artistSeparators = separators,
                gaplessPlayback = prefs[PreferencesKeys.GAPLESS_PLAYBACK] ?: true,
                audioFocusDucking = prefs[PreferencesKeys.AUDIO_FOCUS_DUCKING] ?: true,
                pauseOnHeadsetDisconnect = prefs[PreferencesKeys.PAUSE_ON_HEADSET_DISCONNECT] ?: true,
                skipSilence = prefs[PreferencesKeys.SKIP_SILENCE] ?: false,
                standardCrossfadeSeconds = (prefs[PreferencesKeys.STANDARD_CROSSFADE_SECONDS] ?: 0).coerceIn(0, 12),
                replayGainMode = replayGainMode,
                replayGainPreampDb = (prefs[PreferencesKeys.REPLAYGAIN_PREAMP_DB] ?: 0f).coerceIn(-12f, 12f),
                eqEnabled = prefs[PreferencesKeys.EQ_ENABLED] ?: false,
                eqPreset = eqPreset,
                eqBandsDb = eqBands,
                bassBoostPercent = (prefs[PreferencesKeys.BASS_BOOST_PERCENT] ?: 0).coerceIn(0, 100),
                virtualizerPercent = (prefs[PreferencesKeys.VIRTUALIZER_PERCENT] ?: 0).coerceIn(0, 100),
                channelBalance = (prefs[PreferencesKeys.CHANNEL_BALANCE] ?: 0f).coerceIn(-1f, 1f),
                forceMono = prefs[PreferencesKeys.FORCE_MONO] ?: false,
                scrobbleBroadcasts = prefs[PreferencesKeys.SCROBBLE_BROADCASTS] ?: false,
                themeMode = themeMode,
                amoledDarkMode = prefs[PreferencesKeys.AMOLED_DARK_MODE] ?: false,
                useDynamicMonet = prefs[PreferencesKeys.USE_DYNAMIC_MONET] ?: true,
                useArtworkPalette = prefs[PreferencesKeys.USE_ARTWORK_PALETTE] ?: true,
                showPlayerDiagnostics = prefs[PreferencesKeys.SHOW_PLAYER_DIAGNOSTICS] ?: false,
                expressiveAnimations = prefs[PreferencesKeys.EXPRESSIVE_ANIMATIONS] ?: true,
                playerCoverLayout = playerCoverLayout,
                playerCoverMotion = playerCoverMotion,
                playerBackdropStyle = playerBackdropStyle,
                playerProgressStyle = playerProgressStyle,
                lyricsAnimationStyle = lyricsAnimationStyle,
                fetchOnlineLyrics = prefs[PreferencesKeys.FETCH_ONLINE_LYRICS] ?: true,
                lyricsWifiOnly = prefs[PreferencesKeys.LYRICS_WIFI_ONLY] ?: false,
                dismissedAnalysisBanner = prefs[PreferencesKeys.DISMISSED_ANALYSIS_BANNER] ?: false
            )
        }

    val fetchOnlineLyricsFlow: Flow<Boolean> = settingsFlow.map { it.fetchOnlineLyrics }
    val lyricsWifiOnlyFlow: Flow<Boolean> = settingsFlow.map { it.lyricsWifiOnly }

    val settings: StateFlow<UserSettings> = settingsFlow.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = UserSettings()
    )

    init {
        scope.launch {
            try {
                val initial = settingsFlow.first()
                if (initial.autoAnalyzeOnChargingIdle) {
                    AutoAnalysisScheduler.schedule(context)
                }
            } catch (_: Exception) {}
        }
    }

    fun updateAutoAnalyzeOnChargingIdle(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.AUTO_ANALYZE_ON_CHARGING_IDLE] = enabled
            }
            if (enabled) {
                AutoAnalysisScheduler.schedule(context)
            } else {
                AutoAnalysisScheduler.cancel(context)
            }
        }
    }

    fun updateTransitionDuration(durationSec: Int) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.TRANSITION_DURATION] = durationSec.coerceIn(4, 16)
            }
        }
    }

    fun updateAutomixPlaylistSize(size: Int) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.AUTOMIX_PLAYLIST_SIZE] = size.coerceIn(20, 100)
            }
        }
    }

    fun updateHarmonicMixingStrict(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.HARMONIC_MIXING_STRICT] = enabled
            }
        }
    }

    fun updateAvoidVocalClash(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.AVOID_VOCAL_CLASH] = enabled
            }
        }
    }

    fun updateDefaultAutomixMode(mode: AutomixMode) {
        scope.launch {
            context.dataStore.edit { prefs -> prefs[PreferencesKeys.DEFAULT_AUTOMIX_MODE] = mode.name }
        }
    }

    fun updateTransitionStylePreset(preset: TransitionStylePreset) {
        scope.launch {
            context.dataStore.edit { prefs -> prefs[PreferencesKeys.TRANSITION_STYLE_PRESET] = preset.name }
        }
    }

    fun updateMaxTempoShiftPercent(percent: Int) {
        scope.launch {
            context.dataStore.edit { prefs -> prefs[PreferencesKeys.MAX_TEMPO_SHIFT_PERCENT] = percent.coerceIn(0, 6) }
        }
    }

    fun updateQuantizeTransitionsToBars(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs -> prefs[PreferencesKeys.QUANTIZE_TRANSITIONS_TO_BARS] = enabled }
        }
    }

    fun updateAllowAutoMidMix(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs -> prefs[PreferencesKeys.ALLOW_AUTO_MID_MIX] = enabled }
        }
    }

    fun updateMinAutoTransitionPlaySeconds(seconds: Int) {
        scope.launch {
            context.dataStore.edit { prefs -> prefs[PreferencesKeys.MIN_AUTO_TRANSITION_PLAY_SECONDS] = seconds.coerceIn(15, 90) }
        }
    }

    fun updateMaxIntroSkipSeconds(seconds: Int) {
        scope.launch {
            context.dataStore.edit { prefs -> prefs[PreferencesKeys.MAX_INTRO_SKIP_SECONDS] = seconds.coerceIn(0, 24) }
        }
    }

    fun updateAvoidRepeatArtists(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs -> prefs[PreferencesKeys.AVOID_REPEAT_ARTISTS] = enabled }
        }
    }

    fun updateQueueBalance(balance: QueueBalance) {
        scope.launch {
            context.dataStore.edit { prefs -> prefs[PreferencesKeys.QUEUE_BALANCE] = balance.name }
        }
    }

    fun updateTimbreMatching(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs -> prefs[PreferencesKeys.TIMBRE_MATCHING] = enabled }
        }
    }

    fun updateTransitionLoudnessMatching(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs -> prefs[PreferencesKeys.TRANSITION_LOUDNESS_MATCHING] = enabled }
        }
    }

    fun updateVocalDuckingEnabled(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs -> prefs[PreferencesKeys.VOCAL_DUCKING_ENABLED] = enabled }
        }
    }

    fun updateAvoidRepeatedTransitionTools(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs -> prefs[PreferencesKeys.AVOID_REPEATED_TRANSITION_TOOLS] = enabled }
        }
    }

    fun updateManualSkipStyle(style: ManualSkipStyle) {
        scope.launch {
            context.dataStore.edit { prefs -> prefs[PreferencesKeys.MANUAL_SKIP_STYLE] = style.name }
        }
    }

    fun updateShowTransitionBadges(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs -> prefs[PreferencesKeys.SHOW_TRANSITION_BADGES] = enabled }
        }
    }

    fun updateEnergyMatching(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.ENERGY_MATCHING] = enabled
            }
        }
    }

    fun setFolderBlacklisted(folderPath: String, blacklisted: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                val current = prefs[PreferencesKeys.BLACKLISTED_FOLDERS]?.toMutableSet() ?: mutableSetOf()
                if (blacklisted) {
                    current.add(folderPath)
                } else {
                    current.remove(folderPath)
                }
                prefs[PreferencesKeys.BLACKLISTED_FOLDERS] = current
            }
        }
    }

    fun updateMinTrackDurationSeconds(seconds: Int) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.MIN_TRACK_DURATION_SECONDS] = seconds.coerceIn(0, 300)
            }
        }
    }

    fun updateArtistSeparators(separators: List<String>) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.ARTIST_SEPARATORS] = separators.joinToString("\u001F")
            }
        }
    }

    fun updateGaplessPlayback(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.GAPLESS_PLAYBACK] = enabled
            }
        }
    }

    fun updateAudioFocusDucking(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.AUDIO_FOCUS_DUCKING] = enabled
            }
        }
    }

    fun updatePauseOnHeadsetDisconnect(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.PAUSE_ON_HEADSET_DISCONNECT] = enabled
            }
        }
    }

    fun updateSkipSilence(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.SKIP_SILENCE] = enabled
            }
        }
    }

    fun updateStandardCrossfadeSeconds(seconds: Int) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.STANDARD_CROSSFADE_SECONDS] = seconds.coerceIn(0, 12)
            }
        }
    }

    fun updateReplayGainMode(mode: ReplayGainMode) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.REPLAYGAIN_MODE] = mode.name
            }
        }
    }

    fun updateReplayGainPreampDb(preampDb: Float) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.REPLAYGAIN_PREAMP_DB] = preampDb.coerceIn(-12f, 12f)
            }
        }
    }

    fun updateEqEnabled(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.EQ_ENABLED] = enabled
            }
        }
    }

    fun updateEqPreset(preset: EqPreset) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.EQ_PRESET] = preset.name
                if (preset != EqPreset.CUSTOM) {
                    prefs[PreferencesKeys.EQ_BANDS_DB] = preset.gainsDb.joinToString(",")
                }
            }
        }
    }

    fun updateEqBand(index: Int, gainDb: Float) {
        if (index !in 0..4) return
        scope.launch {
            context.dataStore.edit { prefs ->
                val current = prefs[PreferencesKeys.EQ_BANDS_DB]
                    ?.split(",")
                    ?.mapNotNull { it.trim().toFloatOrNull() }
                    ?.takeIf { it.size == 5 }
                    ?.toMutableList()
                    ?: MutableList(5) { 0f }
                current[index] = gainDb.coerceIn(EqPreset.MIN_DB, EqPreset.MAX_DB)
                prefs[PreferencesKeys.EQ_PRESET] = EqPreset.CUSTOM.name
                prefs[PreferencesKeys.EQ_BANDS_DB] = current.joinToString(",")
            }
        }
    }

    fun updateBassBoostPercent(percent: Int) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.BASS_BOOST_PERCENT] = percent.coerceIn(0, 100)
            }
        }
    }

    fun updateVirtualizerPercent(percent: Int) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.VIRTUALIZER_PERCENT] = percent.coerceIn(0, 100)
            }
        }
    }

    fun updateChannelBalance(balance: Float) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.CHANNEL_BALANCE] = balance.coerceIn(-1f, 1f)
            }
        }
    }

    fun updateForceMono(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.FORCE_MONO] = enabled
            }
        }
    }

    fun updateScrobbleBroadcasts(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.SCROBBLE_BROADCASTS] = enabled
            }
        }
    }

    fun updateThemeMode(mode: ThemeMode) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.THEME_MODE] = mode.name
            }
        }
    }

    fun updateAmoledDarkMode(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.AMOLED_DARK_MODE] = enabled
            }
        }
    }

    fun updateUseDynamicMonet(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.USE_DYNAMIC_MONET] = enabled
            }
        }
    }

    fun updateUseArtworkPalette(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.USE_ARTWORK_PALETTE] = enabled
            }
        }
    }

    fun updateExpressiveAnimations(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.EXPRESSIVE_ANIMATIONS] = enabled
            }
        }
    }

    fun updateShowPlayerDiagnostics(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.SHOW_PLAYER_DIAGNOSTICS] = enabled
            }
        }
    }

    fun updatePlayerCoverLayout(layout: PlayerCoverLayout) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.PLAYER_COVER_LAYOUT] = layout.name
            }
        }
    }

    fun updatePlayerCoverMotion(motion: PlayerCoverMotion) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.PLAYER_COVER_MOTION] = motion.name
            }
        }
    }

    fun updatePlayerBackdropStyle(style: PlayerBackdropStyle) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.PLAYER_BACKDROP_STYLE] = style.name
            }
        }
    }

    fun updatePlayerProgressStyle(style: PlayerProgressStyle) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.PLAYER_PROGRESS_STYLE] = style.name
            }
        }
    }

    fun updateLyricsAnimationStyle(style: LyricsAnimationStyle) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.LYRICS_ANIMATION_STYLE] = style.name
            }
        }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, default: T): T {
        if (raw == null) return default
        return try {
            enumValueOf<T>(raw)
        } catch (_: Exception) {
            default
        }
    }

    fun updateFetchOnlineLyrics(enabled: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.FETCH_ONLINE_LYRICS] = enabled
            }
        }
    }

    fun updateLyricsWifiOnly(wifiOnly: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.LYRICS_WIFI_ONLY] = wifiOnly
            }
        }
    }

    fun updateDismissedAnalysisBanner(dismissed: Boolean) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.DISMISSED_ANALYSIS_BANNER] = dismissed
            }
        }
    }

    fun resetToDefaults() {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs.clear()
            }
        }
    }

    companion object {
        @Volatile
        private var instance: SettingsRepository? = null

        fun getInstance(context: Context): SettingsRepository {
            return instance ?: synchronized(this) {
                instance ?: SettingsRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
