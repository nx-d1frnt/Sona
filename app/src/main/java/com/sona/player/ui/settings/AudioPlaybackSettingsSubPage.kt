package com.sona.player.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LinearScale
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sona.player.R
import com.sona.player.data.repository.UserSettings
import com.sona.player.playback.EqPreset
import com.sona.player.playback.ReplayGainMode
import com.sona.player.playback.SleepTimerState
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun AudioPlaybackSettingsSubPage(
    settings: UserSettings,
    onUpdateGaplessPlayback: (Boolean) -> Unit,
    onUpdateAudioFocusDucking: (Boolean) -> Unit,
    onUpdatePauseOnHeadsetDisconnect: (Boolean) -> Unit,
    onUpdateSkipSilence: (Boolean) -> Unit = {},
    onUpdateStandardCrossfadeSeconds: (Int) -> Unit = {},
    onUpdateReplayGainMode: (ReplayGainMode) -> Unit = {},
    onUpdateReplayGainPreampDb: (Float) -> Unit = {},
    onUpdateEqEnabled: (Boolean) -> Unit = {},
    onUpdateEqPreset: (EqPreset) -> Unit = {},
    onUpdateEqBand: (Int, Float) -> Unit = { _, _ -> },
    onUpdateBassBoostPercent: (Int) -> Unit = {},
    onUpdateVirtualizerPercent: (Int) -> Unit = {},
    onUpdateChannelBalance: (Float) -> Unit = {},
    onUpdateForceMono: (Boolean) -> Unit = {},
    onUpdateScrobbleBroadcasts: (Boolean) -> Unit = {},
    sleepTimerState: SleepTimerState = SleepTimerState(),
    onOpenSleepTimer: () -> Unit = {},
    onOpenSystemEqualizer: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Playback behavior
        ExpressiveSettingsGroup(title = stringResource(R.string.settings_cat_playback_title)) {
            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_audio_gapless_title),
                subtitle = stringResource(R.string.settings_audio_gapless_desc),
                icon = Icons.Rounded.Repeat,
                checked = settings.gaplessPlayback,
                onCheckedChange = onUpdateGaplessPlayback,
                position = ConnectedPosition.Top
            )

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_audio_skip_silence_title),
                subtitle = stringResource(R.string.settings_audio_skip_silence_desc),
                icon = Icons.Rounded.FastForward,
                checked = settings.skipSilence,
                onCheckedChange = onUpdateSkipSilence,
                position = ConnectedPosition.Middle
            )

            ExpressiveSliderItem(
                title = stringResource(R.string.settings_audio_crossfade_title),
                subtitle = stringResource(R.string.settings_audio_crossfade_desc),
                icon = Icons.Rounded.LinearScale,
                value = settings.standardCrossfadeSeconds.toFloat(),
                valueRange = 0f..12f,
                steps = 11,
                valueLabel = if (settings.standardCrossfadeSeconds == 0) {
                    stringResource(R.string.settings_audio_off)
                } else {
                    "${settings.standardCrossfadeSeconds}s"
                },
                onValueChange = { onUpdateStandardCrossfadeSeconds(it.roundToInt()) },
                position = ConnectedPosition.Middle
            )

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_audio_ducking_title),
                subtitle = stringResource(R.string.settings_audio_ducking_desc),
                icon = Icons.AutoMirrored.Rounded.VolumeDown,
                checked = settings.audioFocusDucking,
                onCheckedChange = onUpdateAudioFocusDucking,
                position = ConnectedPosition.Middle
            )

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_audio_headset_title),
                subtitle = stringResource(R.string.settings_audio_headset_desc),
                icon = Icons.Rounded.Headphones,
                checked = settings.pauseOnHeadsetDisconnect,
                onCheckedChange = onUpdatePauseOnHeadsetDisconnect,
                position = ConnectedPosition.Middle
            )

            val sleepSubtitle = when {
                sleepTimerState.remainingMs != null && sleepTimerState.remainingMs > 0L ->
                    stringResource(R.string.sleep_timer_remaining, SleepTimerState.formatRemaining(sleepTimerState.remainingMs))
                sleepTimerState.stopAfterCurrentTrack ->
                    stringResource(R.string.sleep_timer_end_of_track_active)
                else ->
                    stringResource(R.string.sleep_timer_off)
            }
            ExpressiveActionItem(
                title = stringResource(R.string.sleep_timer_title),
                subtitle = sleepSubtitle,
                icon = Icons.Rounded.Bedtime,
                onClick = onOpenSleepTimer,
                position = ConnectedPosition.Bottom
            )
        }

        // ReplayGain normalization
        ExpressiveSettingsGroup(title = stringResource(R.string.settings_audio_replaygain_group)) {
            Surface(
                shape = connectedShapeFor(
                    if (settings.replayGainMode != ReplayGainMode.OFF) ConnectedPosition.Top else ConnectedPosition.Single
                ),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_audio_replaygain_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_audio_replaygain_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReplayGainMode.entries.forEach { mode ->
                            val label = when (mode) {
                                ReplayGainMode.OFF -> stringResource(R.string.settings_audio_off)
                                ReplayGainMode.TRACK -> stringResource(R.string.settings_audio_rg_track)
                                ReplayGainMode.ALBUM -> stringResource(R.string.settings_audio_rg_album)
                            }
                            FilterChip(
                                selected = settings.replayGainMode == mode,
                                onClick = { onUpdateReplayGainMode(mode) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            if (settings.replayGainMode != ReplayGainMode.OFF) {
                val roundedPreamp = (settings.replayGainPreampDb * 2f).roundToInt() / 2f
                ExpressiveSliderItem(
                    title = stringResource(R.string.settings_audio_rg_preamp_title),
                    subtitle = stringResource(R.string.settings_audio_rg_preamp_desc),
                    icon = Icons.Rounded.Tune,
                    value = roundedPreamp,
                    valueRange = -12f..12f,
                    steps = 47,
                    valueLabel = formatDb(roundedPreamp),
                    onValueChange = { onUpdateReplayGainPreampDb((it * 2f).roundToInt() / 2f) },
                    position = ConnectedPosition.Bottom
                )
            }
        }

        // Built-in Equalizer & Effects
        ExpressiveSettingsGroup(title = stringResource(R.string.settings_audio_eq_group)) {
            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_audio_eq_title),
                subtitle = stringResource(R.string.settings_audio_eq_desc),
                icon = Icons.Rounded.Equalizer,
                checked = settings.eqEnabled,
                onCheckedChange = onUpdateEqEnabled,
                position = if (settings.eqEnabled) ConnectedPosition.Top else ConnectedPosition.Single
            )

            AnimatedVisibility(visible = settings.eqEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Surface(
                        shape = connectedShapeFor(ConnectedPosition.Middle),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_audio_eq_preset),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                TextButton(onClick = { onUpdateEqPreset(EqPreset.FLAT) }) {
                                    Text(stringResource(R.string.settings_audio_eq_reset))
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                EqPreset.entries.forEach { preset ->
                                    FilterChip(
                                        selected = settings.eqPreset == preset,
                                        onClick = { onUpdateEqPreset(preset) },
                                        label = { Text(eqPresetLabel(preset)) }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            val bands = settings.eqBandsDb
                            EqPreset.BAND_LABELS.forEachIndexed { idx, freqLabel ->
                                val db = bands.getOrElse(idx) { 0f }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = freqLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(end = 2.dp)
                                    )
                                    Slider(
                                        value = db,
                                        onValueChange = { onUpdateEqBand(idx, (it * 2f).roundToInt() / 2f) },
                                        valueRange = EqPreset.MIN_DB..EqPreset.MAX_DB,
                                        steps = 47,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ) {
                                        Text(
                                            text = formatDb(db),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    ExpressiveSliderItem(
                        title = stringResource(R.string.settings_audio_bass_boost_title),
                        subtitle = stringResource(R.string.settings_audio_bass_boost_desc),
                        icon = Icons.Rounded.GraphicEq,
                        value = settings.bassBoostPercent.toFloat(),
                        valueRange = 0f..100f,
                        steps = 19,
                        valueLabel = "${settings.bassBoostPercent}%",
                        onValueChange = { onUpdateBassBoostPercent(it.roundToInt()) },
                        position = ConnectedPosition.Middle
                    )

                    ExpressiveSliderItem(
                        title = stringResource(R.string.settings_audio_virtualizer_title),
                        subtitle = stringResource(R.string.settings_audio_virtualizer_desc),
                        icon = Icons.Rounded.SurroundSound,
                        value = settings.virtualizerPercent.toFloat(),
                        valueRange = 0f..100f,
                        steps = 19,
                        valueLabel = "${settings.virtualizerPercent}%",
                        onValueChange = { onUpdateVirtualizerPercent(it.roundToInt()) },
                        position = ConnectedPosition.Bottom
                    )
                }
            }
        }

        // Balance & Mono
        ExpressiveSettingsGroup(title = stringResource(R.string.settings_audio_output_group)) {
            val balanceLabel = when {
                abs(settings.channelBalance) < 0.04f -> stringResource(R.string.settings_audio_balance_center)
                settings.channelBalance < 0f -> "L ${(abs(settings.channelBalance) * 100f).roundToInt()}%"
                else -> "R ${(settings.channelBalance * 100f).roundToInt()}%"
            }
            ExpressiveSliderItem(
                title = stringResource(R.string.settings_audio_balance_title),
                subtitle = stringResource(R.string.settings_audio_balance_desc),
                icon = Icons.Rounded.Balance,
                value = settings.channelBalance,
                valueRange = -1f..1f,
                steps = 19,
                valueLabel = balanceLabel,
                onValueChange = {
                    val snapped = if (abs(it) < 0.06f) 0f else (it * 20f).roundToInt() / 20f
                    onUpdateChannelBalance(snapped)
                },
                position = ConnectedPosition.Top
            )

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_audio_mono_title),
                subtitle = stringResource(R.string.settings_audio_mono_desc),
                icon = Icons.Rounded.Speaker,
                checked = settings.forceMono,
                onCheckedChange = onUpdateForceMono,
                position = ConnectedPosition.Middle
            )

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_audio_scrobble_title),
                subtitle = stringResource(R.string.settings_audio_scrobble_desc),
                icon = Icons.Rounded.GraphicEq,
                checked = settings.scrobbleBroadcasts,
                onCheckedChange = onUpdateScrobbleBroadcasts,
                position = ConnectedPosition.Middle
            )

            ExpressiveActionItem(
                title = stringResource(R.string.system_eq_title),
                subtitle = stringResource(R.string.system_eq_desc),
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                onClick = onOpenSystemEqualizer,
                position = ConnectedPosition.Bottom
            )
        }
    }
}

private fun formatDb(db: Float): String {
    val rounded = (db * 10f).roundToInt() / 10f
    return if (rounded > 0f) "+${rounded} dB" else "${rounded} dB"
}

@Composable
private fun eqPresetLabel(preset: EqPreset): String = when (preset) {
    EqPreset.FLAT -> stringResource(R.string.eq_preset_flat)
    EqPreset.BASS_BOOST -> stringResource(R.string.eq_preset_bass_boost)
    EqPreset.VOCAL -> stringResource(R.string.eq_preset_vocal)
    EqPreset.ROCK -> stringResource(R.string.eq_preset_rock)
    EqPreset.POP -> stringResource(R.string.eq_preset_pop)
    EqPreset.ELECTRONIC -> stringResource(R.string.eq_preset_electronic)
    EqPreset.JAZZ -> stringResource(R.string.eq_preset_jazz)
    EqPreset.CLASSICAL -> stringResource(R.string.eq_preset_classical)
    EqPreset.CUSTOM -> stringResource(R.string.eq_preset_custom)
}
