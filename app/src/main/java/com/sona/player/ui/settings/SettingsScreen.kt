package com.sona.player.ui.settings

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sona.player.R
import com.sona.player.analysis.LibraryAnalysisState
import com.sona.player.data.model.Song
import com.sona.player.data.repository.LyricsAnimationStyle
import com.sona.player.data.repository.PlayerBackdropStyle
import com.sona.player.data.repository.PlayerCoverLayout
import com.sona.player.data.repository.PlayerCoverMotion
import com.sona.player.data.repository.PlayerProgressStyle
import com.sona.player.data.repository.ThemeMode
import com.sona.player.data.repository.UserSettings
import com.sona.player.ui.theme.SonaMotion

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    allSongs: List<Song>,
    analysisState: LibraryAnalysisState,
    canAnalyze: Boolean,
    onClose: () -> Unit,
    onUpdateDefaultAutomixMode: (com.sona.player.automix.AutomixMode) -> Unit = {},
    onUpdateTransitionDuration: (Int) -> Unit,
    onUpdateAutomixPlaylistSize: (Int) -> Unit = {},
    onUpdateHarmonicMixingStrict: (Boolean) -> Unit,
    onUpdateAvoidVocalClash: (Boolean) -> Unit,
    onUpdateEnergyMatching: (Boolean) -> Unit,
    onUpdateTransitionStylePreset: (com.sona.player.automix.TransitionStylePreset) -> Unit = {},
    onUpdateMaxTempoShiftPercent: (Int) -> Unit = {},
    onUpdateQuantizeTransitionsToBars: (Boolean) -> Unit = {},
    onUpdateAllowAutoMidMix: (Boolean) -> Unit = {},
    onUpdateMinAutoTransitionPlaySeconds: (Int) -> Unit = {},
    onUpdateMaxIntroSkipSeconds: (Int) -> Unit = {},
    onUpdateAvoidRepeatArtists: (Boolean) -> Unit = {},
    onUpdateQueueBalance: (com.sona.player.automix.QueueBalance) -> Unit = {},
    onUpdateTimbreMatching: (Boolean) -> Unit = {},
    onUpdateTransitionLoudnessMatching: (Boolean) -> Unit = {},
    onUpdateVocalDuckingEnabled: (Boolean) -> Unit = {},
    onUpdateAvoidRepeatedTransitionTools: (Boolean) -> Unit = {},
    onUpdateManualSkipStyle: (com.sona.player.automix.ManualSkipStyle) -> Unit = {},
    onUpdateShowTransitionBadges: (Boolean) -> Unit = {},
    onUpdateAutoAnalyzeOnChargingIdle: (Boolean) -> Unit,
    onToggleFolderBlacklist: (String, Boolean) -> Unit,
    onUpdateMinTrackDurationSeconds: (Int) -> Unit = {},
    onUpdateArtistSeparators: (List<String>) -> Unit,
    onUpdateGaplessPlayback: (Boolean) -> Unit,
    onUpdateAudioFocusDucking: (Boolean) -> Unit,
    onUpdatePauseOnHeadsetDisconnect: (Boolean) -> Unit,
    onUpdateSkipSilence: (Boolean) -> Unit = {},
    onUpdateStandardCrossfadeSeconds: (Int) -> Unit = {},
    onUpdateReplayGainMode: (com.sona.player.playback.ReplayGainMode) -> Unit = {},
    onUpdateReplayGainPreampDb: (Float) -> Unit = {},
    onUpdateEqEnabled: (Boolean) -> Unit = {},
    onUpdateEqPreset: (com.sona.player.playback.EqPreset) -> Unit = {},
    onUpdateEqBand: (Int, Float) -> Unit = { _, _ -> },
    onUpdateBassBoostPercent: (Int) -> Unit = {},
    onUpdateVirtualizerPercent: (Int) -> Unit = {},
    onUpdateChannelBalance: (Float) -> Unit = {},
    onUpdateForceMono: (Boolean) -> Unit = {},
    onUpdateScrobbleBroadcasts: (Boolean) -> Unit = {},
    sleepTimerState: com.sona.player.playback.SleepTimerState = com.sona.player.playback.SleepTimerState(),
    onOpenSleepTimer: () -> Unit = {},
    onOpenSystemEqualizer: () -> Unit = {},
    onUpdateThemeMode: (ThemeMode) -> Unit,
    onUpdateAmoledDarkMode: (Boolean) -> Unit = {},
    onUpdateUseDynamicMonet: (Boolean) -> Unit,
    onUpdateUseArtworkPalette: (Boolean) -> Unit,
    onUpdateShowPlayerDiagnostics: (Boolean) -> Unit,
    onUpdateExpressiveAnimations: (Boolean) -> Unit,
    onUpdatePlayerCoverLayout: (PlayerCoverLayout) -> Unit = {},
    onUpdatePlayerCoverMotion: (PlayerCoverMotion) -> Unit = {},
    onUpdatePlayerBackdropStyle: (PlayerBackdropStyle) -> Unit = {},
    onUpdatePlayerProgressStyle: (PlayerProgressStyle) -> Unit = {},
    onUpdateLyricsAnimationStyle: (LyricsAnimationStyle) -> Unit = {},
    onUpdateFetchOnlineLyrics: (Boolean) -> Unit = {},
    onUpdateLyricsWifiOnly: (Boolean) -> Unit = {},
    onResetSettings: () -> Unit,
    onStartAnalysis: (Boolean) -> Unit,
    onCancelAnalysis: () -> Unit,
    context: Context,
    notificationPermissionLauncher: ManagedActivityResultLauncher<String, Boolean>?,
    modifier: Modifier = Modifier
) {
    var destination by remember { mutableStateOf(SettingsDestination.HUB) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    BackHandler {
        if (destination != SettingsDestination.HUB) {
            destination = SettingsDestination.HUB
        } else {
            onClose()
        }
    }

    val titleText = when (destination) {
        SettingsDestination.HUB -> stringResource(R.string.settings_title)
        SettingsDestination.AUTOMIX -> stringResource(R.string.settings_cat_automix_title)
        SettingsDestination.LIBRARY -> stringResource(R.string.settings_cat_library_title)
        SettingsDestination.AUDIO_PLAYBACK -> stringResource(R.string.settings_cat_playback_title)
        SettingsDestination.APPEARANCE -> stringResource(R.string.settings_cat_appearance_title)
        SettingsDestination.ABOUT -> stringResource(R.string.settings_cat_about_title)
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = {
                    Text(
                        text = titleText,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (destination != SettingsDestination.HUB) {
                                destination = SettingsDestination.HUB
                            } else {
                                onClose()
                            }
                        }
                    ) {
                        if (destination == SettingsDestination.HUB) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close))
                        } else {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.largeTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isExpressiveMotion = settings.expressiveAnimations

            AnimatedContent(
                targetState = destination,
                transitionSpec = {
                    SonaMotion.sharedAxisX(
                        forward = targetState != SettingsDestination.HUB && initialState == SettingsDestination.HUB,
                        expressive = isExpressiveMotion
                    )
                },
                label = "settings_destination_transition"
            ) { target ->
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    when (target) {
                        SettingsDestination.HUB -> {
                            SettingsHubScreen(
                                onNavigate = { destination = it }
                            )
                        }
                        SettingsDestination.AUTOMIX -> {
                            AutomixSettingsSubPage(
                                settings = settings,
                                analysisState = analysisState,
                                canAnalyze = canAnalyze,
                                onUpdateDefaultAutomixMode = onUpdateDefaultAutomixMode,
                                onUpdateTransitionDuration = onUpdateTransitionDuration,
                                onUpdateAutomixPlaylistSize = onUpdateAutomixPlaylistSize,
                                onUpdateHarmonicMixingStrict = onUpdateHarmonicMixingStrict,
                                onUpdateAvoidVocalClash = onUpdateAvoidVocalClash,
                                onUpdateEnergyMatching = onUpdateEnergyMatching,
                                onUpdateTransitionStylePreset = onUpdateTransitionStylePreset,
                                onUpdateMaxTempoShiftPercent = onUpdateMaxTempoShiftPercent,
                                onUpdateQuantizeTransitionsToBars = onUpdateQuantizeTransitionsToBars,
                                onUpdateAllowAutoMidMix = onUpdateAllowAutoMidMix,
                                onUpdateMinAutoTransitionPlaySeconds = onUpdateMinAutoTransitionPlaySeconds,
                                onUpdateMaxIntroSkipSeconds = onUpdateMaxIntroSkipSeconds,
                                onUpdateAvoidRepeatArtists = onUpdateAvoidRepeatArtists,
                                onUpdateQueueBalance = onUpdateQueueBalance,
                                onUpdateTimbreMatching = onUpdateTimbreMatching,
                                onUpdateTransitionLoudnessMatching = onUpdateTransitionLoudnessMatching,
                                onUpdateVocalDuckingEnabled = onUpdateVocalDuckingEnabled,
                                onUpdateAvoidRepeatedTransitionTools = onUpdateAvoidRepeatedTransitionTools,
                                onUpdateManualSkipStyle = onUpdateManualSkipStyle,
                                onUpdateShowTransitionBadges = onUpdateShowTransitionBadges,
                                onUpdateAutoAnalyzeOnChargingIdle = onUpdateAutoAnalyzeOnChargingIdle,
                                onStartAnalysis = onStartAnalysis,
                                onCancelAnalysis = onCancelAnalysis,
                                context = context,
                                notificationPermissionLauncher = notificationPermissionLauncher
                            )
                        }
                        SettingsDestination.LIBRARY -> {
                            LibrarySettingsSubPage(
                                settings = settings,
                                allSongs = allSongs,
                                onToggleFolderBlacklist = onToggleFolderBlacklist,
                                onUpdateMinTrackDurationSeconds = onUpdateMinTrackDurationSeconds,
                                onUpdateArtistSeparators = onUpdateArtistSeparators,
                                onUpdateFetchOnlineLyrics = onUpdateFetchOnlineLyrics,
                                onUpdateLyricsWifiOnly = onUpdateLyricsWifiOnly
                            )
                        }
                        SettingsDestination.AUDIO_PLAYBACK -> {
                            AudioPlaybackSettingsSubPage(
                                settings = settings,
                                onUpdateGaplessPlayback = onUpdateGaplessPlayback,
                                onUpdateAudioFocusDucking = onUpdateAudioFocusDucking,
                                onUpdatePauseOnHeadsetDisconnect = onUpdatePauseOnHeadsetDisconnect,
                                onUpdateSkipSilence = onUpdateSkipSilence,
                                onUpdateStandardCrossfadeSeconds = onUpdateStandardCrossfadeSeconds,
                                onUpdateReplayGainMode = onUpdateReplayGainMode,
                                onUpdateReplayGainPreampDb = onUpdateReplayGainPreampDb,
                                onUpdateEqEnabled = onUpdateEqEnabled,
                                onUpdateEqPreset = onUpdateEqPreset,
                                onUpdateEqBand = onUpdateEqBand,
                                onUpdateBassBoostPercent = onUpdateBassBoostPercent,
                                onUpdateVirtualizerPercent = onUpdateVirtualizerPercent,
                                onUpdateChannelBalance = onUpdateChannelBalance,
                                onUpdateForceMono = onUpdateForceMono,
                                onUpdateScrobbleBroadcasts = onUpdateScrobbleBroadcasts,
                                sleepTimerState = sleepTimerState,
                                onOpenSleepTimer = onOpenSleepTimer,
                                onOpenSystemEqualizer = onOpenSystemEqualizer
                            )
                        }
                        SettingsDestination.APPEARANCE -> {
                            AppearanceSettingsSubPage(
                                settings = settings,
                                onUpdateThemeMode = onUpdateThemeMode,
                                onUpdateAmoledDarkMode = onUpdateAmoledDarkMode,
                                onUpdateUseDynamicMonet = onUpdateUseDynamicMonet,
                                onUpdateUseArtworkPalette = onUpdateUseArtworkPalette,
                                onUpdateShowPlayerDiagnostics = onUpdateShowPlayerDiagnostics,
                                onUpdateExpressiveAnimations = onUpdateExpressiveAnimations,
                                onUpdatePlayerCoverLayout = onUpdatePlayerCoverLayout,
                                onUpdatePlayerCoverMotion = onUpdatePlayerCoverMotion,
                                onUpdatePlayerBackdropStyle = onUpdatePlayerBackdropStyle,
                                onUpdatePlayerProgressStyle = onUpdatePlayerProgressStyle,
                                onUpdateLyricsAnimationStyle = onUpdateLyricsAnimationStyle
                            )
                        }
                        SettingsDestination.ABOUT -> {
                            AboutSettingsSubPage(
                                onResetSettings = onResetSettings
                            )
                        }
                    }
                }
                }
            }
        }
    }
}
