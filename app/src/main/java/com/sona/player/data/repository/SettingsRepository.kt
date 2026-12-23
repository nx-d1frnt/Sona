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

data class UserSettings(
    // Automix settings
    val transitionDurationSeconds: Int = 8,
    val automixPlaylistSize: Int = 50,
    val harmonicMixingStrict: Boolean = true,
    val avoidVocalClash: Boolean = true,
    val energyMatching: Boolean = true,
    val autoAnalyzeOnChargingIdle: Boolean = false,

    // Library settings
    val blacklistedFolders: Set<String> = emptySet(),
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

    // Appearance & Theme settings
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useDynamicMonet: Boolean = true,
    val useArtworkPalette: Boolean = true,
    val showPlayerDiagnostics: Boolean = false,
    val expressiveAnimations: Boolean = true,
    val playerCoverLayout: PlayerCoverLayout = PlayerCoverLayout.FULLSCREEN,
    val playerCoverMotion: PlayerCoverMotion = PlayerCoverMotion.STATIC,
    val playerBackdropStyle: PlayerBackdropStyle = PlayerBackdropStyle.PROGRESSIVE_BLUR,
    val playerProgressStyle: PlayerProgressStyle = PlayerProgressStyle.WAVE,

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
        val TRANSITION_DURATION = intPreferencesKey("automix_transition_duration")
        val AUTOMIX_PLAYLIST_SIZE = intPreferencesKey("automix_playlist_size")
        val HARMONIC_MIXING_STRICT = booleanPreferencesKey("automix_harmonic_mixing_strict")
        val AVOID_VOCAL_CLASH = booleanPreferencesKey("automix_avoid_vocal_clash")
        val ENERGY_MATCHING = booleanPreferencesKey("automix_energy_matching")
        val AUTO_ANALYZE_ON_CHARGING_IDLE = booleanPreferencesKey("automix_auto_analyze_charging_idle")

        val BLACKLISTED_FOLDERS = stringSetPreferencesKey("library_blacklisted_folders")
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

        val THEME_MODE = stringPreferencesKey("appearance_theme_mode")
        val USE_DYNAMIC_MONET = booleanPreferencesKey("appearance_use_dynamic_monet")
        val USE_ARTWORK_PALETTE = booleanPreferencesKey("appearance_use_artwork_palette")
        val SHOW_PLAYER_DIAGNOSTICS = booleanPreferencesKey("appearance_player_diagnostics")
        val EXPRESSIVE_ANIMATIONS = booleanPreferencesKey("appearance_expressive_animations")
        val PLAYER_COVER_LAYOUT = stringPreferencesKey("appearance_player_cover_layout")
        val PLAYER_COVER_MOTION = stringPreferencesKey("appearance_player_cover_motion")
        val PLAYER_BACKDROP_STYLE = stringPreferencesKey("appearance_player_backdrop_style")
        val PLAYER_PROGRESS_STYLE = stringPreferencesKey("appearance_player_progress_style")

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
            val replayGainMode = enumOrDefault(prefs[PreferencesKeys.REPLAYGAIN_MODE], ReplayGainMode.OFF)
            val eqPreset = enumOrDefault(prefs[PreferencesKeys.EQ_PRESET], EqPreset.FLAT)
            val eqBands = prefs[PreferencesKeys.EQ_BANDS_DB]
                ?.split(",")
                ?.mapNotNull { it.trim().toFloatOrNull()?.takeIf(Float::isFinite)?.coerceIn(EqPreset.MIN_DB, EqPreset.MAX_DB) }
                ?.takeIf { it.size == 5 }
                ?: eqPreset.gainsDb.toList()

            UserSettings(
                transitionDurationSeconds = prefs[PreferencesKeys.TRANSITION_DURATION] ?: 8,
                automixPlaylistSize = prefs[PreferencesKeys.AUTOMIX_PLAYLIST_SIZE] ?: 50,
                harmonicMixingStrict = prefs[PreferencesKeys.HARMONIC_MIXING_STRICT] ?: true,
                avoidVocalClash = prefs[PreferencesKeys.AVOID_VOCAL_CLASH] ?: true,
                energyMatching = prefs[PreferencesKeys.ENERGY_MATCHING] ?: true,
                autoAnalyzeOnChargingIdle = prefs[PreferencesKeys.AUTO_ANALYZE_ON_CHARGING_IDLE] ?: false,
                blacklistedFolders = prefs[PreferencesKeys.BLACKLISTED_FOLDERS] ?: emptySet(),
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
                themeMode = themeMode,
                useDynamicMonet = prefs[PreferencesKeys.USE_DYNAMIC_MONET] ?: true,
                useArtworkPalette = prefs[PreferencesKeys.USE_ARTWORK_PALETTE] ?: true,
                showPlayerDiagnostics = prefs[PreferencesKeys.SHOW_PLAYER_DIAGNOSTICS] ?: false,
                expressiveAnimations = prefs[PreferencesKeys.EXPRESSIVE_ANIMATIONS] ?: true,
                playerCoverLayout = playerCoverLayout,
                playerCoverMotion = playerCoverMotion,
                playerBackdropStyle = playerBackdropStyle,
                playerProgressStyle = playerProgressStyle,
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

    fun updateThemeMode(mode: ThemeMode) {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[PreferencesKeys.THEME_MODE] = mode.name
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
