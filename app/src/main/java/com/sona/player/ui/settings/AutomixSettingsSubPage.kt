package com.sona.player.ui.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sona.player.R
import com.sona.player.analysis.AnalysisEtaEstimator
import com.sona.player.analysis.LibraryAnalysisState
import com.sona.player.automix.AutomixMode
import com.sona.player.automix.ManualSkipStyle
import com.sona.player.automix.QueueBalance
import com.sona.player.automix.TransitionStylePreset
import com.sona.player.data.repository.UserSettings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutomixSettingsSubPage(
    settings: UserSettings,
    analysisState: LibraryAnalysisState,
    canAnalyze: Boolean,
    onUpdateDefaultAutomixMode: (AutomixMode) -> Unit = {},
    onUpdateTransitionDuration: (Int) -> Unit,
    onUpdateAutomixPlaylistSize: (Int) -> Unit,
    onUpdateHarmonicMixingStrict: (Boolean) -> Unit,
    onUpdateAvoidVocalClash: (Boolean) -> Unit,
    onUpdateEnergyMatching: (Boolean) -> Unit,
    onUpdateTransitionStylePreset: (TransitionStylePreset) -> Unit = {},
    onUpdateMaxTempoShiftPercent: (Int) -> Unit = {},
    onUpdateQuantizeTransitionsToBars: (Boolean) -> Unit = {},
    onUpdateAllowAutoMidMix: (Boolean) -> Unit = {},
    onUpdateMinAutoTransitionPlaySeconds: (Int) -> Unit = {},
    onUpdateMaxIntroSkipSeconds: (Int) -> Unit = {},
    onUpdateAvoidRepeatArtists: (Boolean) -> Unit = {},
    onUpdateQueueBalance: (QueueBalance) -> Unit = {},
    onUpdateTimbreMatching: (Boolean) -> Unit = {},
    onUpdateTransitionLoudnessMatching: (Boolean) -> Unit = {},
    onUpdateVocalDuckingEnabled: (Boolean) -> Unit = {},
    onUpdateAvoidRepeatedTransitionTools: (Boolean) -> Unit = {},
    onUpdateManualSkipStyle: (ManualSkipStyle) -> Unit = {},
    onUpdateShowTransitionBadges: (Boolean) -> Unit = {},
    onUpdateAutoAnalyzeOnChargingIdle: (Boolean) -> Unit,
    onStartAnalysis: (Boolean) -> Unit,
    onCancelAnalysis: () -> Unit,
    context: Context,
    notificationPermissionLauncher: ManagedActivityResultLauncher<String, Boolean>?
) {
    var forceAnalysis by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Library Analysis Card
        ExpressiveSettingsGroup(title = stringResource(R.string.settings_library_analysis_title)) {
            Surface(
                shape = connectedShapeFor(ConnectedPosition.Single),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ExpressiveTonalIconBadge(
                            icon = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_library_analysis_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.settings_library_analysis_description),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = stringResource(R.string.settings_library_analysis_background_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    if (!analysisState.running) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    androidx.compose.material3.Checkbox(
                                        checked = forceAnalysis,
                                        onCheckedChange = { forceAnalysis = it }
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.settings_force_analysis_checkbox),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                if (forceAnalysis) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = stringResource(R.string.settings_force_analysis_warning),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.padding(start = 12.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    if (analysisState.message.isNotEmpty()) {
                        Text(
                            text = analysisState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    if (analysisState.total > 0) {
                        val progressFraction = analysisState.completed.toFloat() / analysisState.total.coerceAtLeast(1)
                        val statusText = when {
                            analysisState.running && analysisState.waitingForPlayback -> stringResource(R.string.analysis_waiting_for_playback)
                            analysisState.running -> stringResource(R.string.analysis_in_progress, analysisState.title)
                            analysisState.cancelled -> stringResource(R.string.analysis_cancelled)
                            else -> stringResource(R.string.analysis_completed)
                        }

                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        LinearProgressIndicator(
                            progress = { progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp),
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.analysis_progress_count, analysisState.completed, analysisState.total),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (analysisState.running && analysisState.etaMillis != null && analysisState.etaMillis > 0L && !analysisState.waitingForPlayback) {
                                Text(
                                    text = stringResource(R.string.analysis_eta, AnalysisEtaEstimator.formatEta(context, analysisState.etaMillis)),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (analysisState.running) {
                            FilledTonalButton(
                                onClick = onCancelAnalysis,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.analysis_stop))
                            }
                        }

                        Button(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= 33 &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                    notificationPermissionLauncher?.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    onStartAnalysis(forceAnalysis)
                                }
                            },
                            enabled = canAnalyze && !analysisState.running
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                if (forceAnalysis) stringResource(R.string.analysis_recalculate_all)
                                else stringResource(R.string.analysis_start)
                            )
                        }
                    }

                    if (!canAnalyze) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.analysis_need_library_access),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_auto_analysis_charging_idle_title),
                subtitle = stringResource(R.string.settings_auto_analysis_charging_idle_desc),
                icon = Icons.Rounded.BatteryChargingFull,
                checked = settings.autoAnalyzeOnChargingIdle,
                onCheckedChange = onUpdateAutoAnalyzeOnChargingIdle,
                position = ConnectedPosition.Single
            )
        }

        // Transition Duration
        ExpressiveSettingsGroup(title = stringResource(R.string.settings_automix_duration_title)) {
            ExpressiveSliderItem(
                title = stringResource(R.string.settings_automix_duration_title),
                subtitle = stringResource(R.string.settings_automix_duration_desc),
                icon = Icons.Rounded.Tune,
                value = settings.transitionDurationSeconds.toFloat(),
                valueRange = 4f..16f,
                steps = 11,
                valueLabel = stringResource(R.string.settings_automix_duration_value, settings.transitionDurationSeconds),
                onValueChange = { onUpdateTransitionDuration(it.toInt()) },
                position = ConnectedPosition.Single
            )
        }

        // Automix Playlist Size
        ExpressiveSettingsGroup(title = stringResource(R.string.settings_automix_playlist_size_title)) {
            ExpressiveSliderItem(
                title = stringResource(R.string.settings_automix_playlist_size_title),
                subtitle = stringResource(R.string.settings_automix_playlist_size_desc),
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                value = settings.automixPlaylistSize.toFloat(),
                valueRange = 20f..100f,
                steps = 15,
                valueLabel = stringResource(R.string.settings_automix_playlist_size_value, settings.automixPlaylistSize),
                onValueChange = { onUpdateAutomixPlaylistSize(it.toInt()) },
                position = ConnectedPosition.Single
            )
        }

        // DJ Intelligence Group
        ExpressiveSettingsGroup(title = stringResource(R.string.settings_cat_automix_title)) {
            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_automix_harmonic_title),
                subtitle = stringResource(R.string.settings_automix_harmonic_desc),
                icon = Icons.Rounded.GraphicEq,
                checked = settings.harmonicMixingStrict,
                onCheckedChange = onUpdateHarmonicMixingStrict,
                position = ConnectedPosition.Top
            )

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_automix_vocal_clash_title),
                subtitle = stringResource(R.string.settings_automix_vocal_clash_desc),
                icon = Icons.Rounded.RecordVoiceOver,
                checked = settings.avoidVocalClash,
                onCheckedChange = onUpdateAvoidVocalClash,
                position = ConnectedPosition.Middle
            )

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_automix_energy_title),
                subtitle = stringResource(R.string.settings_automix_energy_desc),
                icon = Icons.Rounded.Bolt,
                checked = settings.energyMatching,
                onCheckedChange = onUpdateEnergyMatching,
                position = ConnectedPosition.Middle
            )

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_automix_timbre_title),
                subtitle = stringResource(R.string.settings_automix_timbre_desc),
                icon = Icons.Rounded.MusicNote,
                checked = settings.timbreMatching,
                onCheckedChange = onUpdateTimbreMatching,
                position = ConnectedPosition.Bottom
            )
        }

        // Playback & Transition Behavior
        ExpressiveSettingsGroup(title = stringResource(R.string.settings_automix_group_behavior)) {
            AutomixSegmentedItem(
                title = stringResource(R.string.settings_automix_default_mode_title),
                subtitle = stringResource(R.string.settings_automix_default_mode_desc),
                icon = Icons.Rounded.AutoAwesome,
                options = listOf(
                    AutomixMode.AUTO_DJ to stringResource(R.string.settings_automix_mode_auto),
                    AutomixMode.CLASSIC_OUTRO to stringResource(R.string.settings_automix_mode_outro),
                    AutomixMode.QUICK_MID_MIX to stringResource(R.string.settings_automix_mode_mid),
                    AutomixMode.OFF to stringResource(R.string.settings_automix_mode_off)
                ),
                selected = settings.defaultAutomixMode,
                onSelect = onUpdateDefaultAutomixMode,
                position = ConnectedPosition.Top
            )

            AutomixSegmentedItem(
                title = stringResource(R.string.settings_automix_style_title),
                subtitle = stringResource(R.string.settings_automix_style_desc),
                icon = Icons.Rounded.Tune,
                options = listOf(
                    TransitionStylePreset.SMOOTH to stringResource(R.string.settings_automix_style_smooth),
                    TransitionStylePreset.BALANCED to stringResource(R.string.settings_automix_style_balanced),
                    TransitionStylePreset.CLUB to stringResource(R.string.settings_automix_style_club)
                ),
                selected = settings.transitionStylePreset,
                onSelect = onUpdateTransitionStylePreset,
                position = ConnectedPosition.Middle
            )

            ExpressiveSliderItem(
                title = stringResource(R.string.settings_automix_tempo_sync_title),
                subtitle = stringResource(R.string.settings_automix_tempo_sync_desc),
                icon = Icons.Rounded.Speed,
                value = settings.maxTempoShiftPercent.toFloat(),
                valueRange = 0f..6f,
                steps = 5,
                valueLabel = if (settings.maxTempoShiftPercent == 0) {
                    stringResource(R.string.settings_automix_tempo_sync_off)
                } else {
                    stringResource(R.string.settings_automix_tempo_sync_value, settings.maxTempoShiftPercent)
                },
                onValueChange = { onUpdateMaxTempoShiftPercent(it.toInt()) },
                position = ConnectedPosition.Middle
            )

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_automix_quantize_bars_title),
                subtitle = stringResource(R.string.settings_automix_quantize_bars_desc),
                icon = Icons.Rounded.Equalizer,
                checked = settings.quantizeTransitionsToBars,
                onCheckedChange = onUpdateQuantizeTransitionsToBars,
                position = ConnectedPosition.Middle
            )

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_automix_allow_mid_title),
                subtitle = stringResource(R.string.settings_automix_allow_mid_desc),
                icon = Icons.Rounded.FastForward,
                checked = settings.allowAutoMidMix,
                onCheckedChange = onUpdateAllowAutoMidMix,
                position = ConnectedPosition.Middle
            )

            ExpressiveSliderItem(
                title = stringResource(R.string.settings_automix_min_play_title),
                subtitle = stringResource(R.string.settings_automix_min_play_desc),
                icon = Icons.Rounded.Timer,
                value = settings.minAutoTransitionPlaySeconds.toFloat(),
                valueRange = 15f..90f,
                steps = 4,
                valueLabel = stringResource(R.string.settings_automix_min_play_value, settings.minAutoTransitionPlaySeconds),
                onValueChange = { onUpdateMinAutoTransitionPlaySeconds(it.toInt()) },
                position = ConnectedPosition.Middle
            )

            ExpressiveSliderItem(
                title = stringResource(R.string.settings_automix_intro_skip_title),
                subtitle = stringResource(R.string.settings_automix_intro_skip_desc),
                icon = Icons.Rounded.SkipNext,
                value = settings.maxIntroSkipSeconds.toFloat(),
                valueRange = 0f..24f,
                steps = 3,
                valueLabel = if (settings.maxIntroSkipSeconds == 0) {
                    stringResource(R.string.settings_automix_intro_skip_off)
                } else {
                    stringResource(R.string.settings_automix_intro_skip_value, settings.maxIntroSkipSeconds)
                },
                onValueChange = { onUpdateMaxIntroSkipSeconds(it.toInt()) },
                position = ConnectedPosition.Middle
            )

            AutomixSegmentedItem(
                title = stringResource(R.string.settings_automix_manual_skip_title),
                subtitle = stringResource(R.string.settings_automix_manual_skip_desc),
                icon = Icons.Rounded.SkipNext,
                options = listOf(
                    ManualSkipStyle.FULL_TRANSITION to stringResource(R.string.settings_automix_skip_full),
                    ManualSkipStyle.QUICK_FADE to stringResource(R.string.settings_automix_skip_quick),
                    ManualSkipStyle.INSTANT to stringResource(R.string.settings_automix_skip_instant)
                ),
                selected = settings.manualSkipStyle,
                onSelect = onUpdateManualSkipStyle,
                position = ConnectedPosition.Middle
            )

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_automix_show_badges_title),
                subtitle = stringResource(R.string.settings_automix_show_badges_desc),
                icon = Icons.Rounded.Visibility,
                checked = settings.showTransitionBadges,
                onCheckedChange = onUpdateShowTransitionBadges,
                position = ConnectedPosition.Bottom
            )
        }

        // Smart Queue & Variety
        ExpressiveSettingsGroup(title = stringResource(R.string.settings_automix_group_queue)) {
            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_automix_avoid_repeats_title),
                subtitle = stringResource(R.string.settings_automix_avoid_repeats_desc),
                icon = Icons.Rounded.Shuffle,
                checked = settings.avoidRepeatArtists,
                onCheckedChange = onUpdateAvoidRepeatArtists,
                position = ConnectedPosition.Top
            )

            AutomixSegmentedItem(
                title = stringResource(R.string.settings_automix_queue_balance_title),
                subtitle = stringResource(R.string.settings_automix_queue_balance_desc),
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                options = listOf(
                    QueueBalance.TRANSITIONS to stringResource(R.string.settings_automix_queue_transitions),
                    QueueBalance.BALANCED to stringResource(R.string.settings_automix_queue_balanced),
                    QueueBalance.VARIETY to stringResource(R.string.settings_automix_queue_variety)
                ),
                selected = settings.queueBalance,
                onSelect = onUpdateQueueBalance,
                position = ConnectedPosition.Bottom
            )
        }

        // Audio Processing (DSP)
        ExpressiveSettingsGroup(title = stringResource(R.string.settings_automix_group_dsp)) {
            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_automix_loudness_title),
                subtitle = stringResource(R.string.settings_automix_loudness_desc),
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                checked = settings.transitionLoudnessMatching,
                onCheckedChange = onUpdateTransitionLoudnessMatching,
                position = ConnectedPosition.Top
            )

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_automix_vocal_ducking_title),
                subtitle = stringResource(R.string.settings_automix_vocal_ducking_desc),
                icon = Icons.Rounded.RecordVoiceOver,
                checked = settings.vocalDuckingEnabled,
                onCheckedChange = onUpdateVocalDuckingEnabled,
                position = ConnectedPosition.Middle
            )

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_automix_avoid_tool_repeats_title),
                subtitle = stringResource(R.string.settings_automix_avoid_tool_repeats_desc),
                icon = Icons.Rounded.GraphicEq,
                checked = settings.avoidRepeatedTransitionTools,
                onCheckedChange = onUpdateAvoidRepeatedTransitionTools,
                position = ConnectedPosition.Bottom
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ColumnScope.AutomixSegmentedItem(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    position: ConnectedPosition
) {
    Surface(
        shape = connectedShapeFor(position),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ExpressiveTonalIconBadge(
                    icon = icon,
                    contentDescription = null,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                options.forEachIndexed { index, (value, label) ->
                    SegmentedButton(
                        selected = selected == value,
                        onClick = { onSelect(value) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                        icon = {}
                    ) {
                        Text(text = label, maxLines = 1)
                    }
                }
            }
        }
    }
}
