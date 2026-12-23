package com.sona.player.ui.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SettingsBrightness
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sona.player.R
import com.sona.player.data.repository.LyricsAnimationStyle
import com.sona.player.data.repository.PlayerBackdropStyle
import com.sona.player.data.repository.PlayerCoverLayout
import com.sona.player.data.repository.PlayerCoverMotion
import com.sona.player.data.repository.PlayerProgressStyle
import com.sona.player.data.repository.ThemeMode
import com.sona.player.data.repository.UserSettings

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppearanceSettingsSubPage(
    settings: UserSettings,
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
    onUpdateLyricsAnimationStyle: (LyricsAnimationStyle) -> Unit = {}
) {
    val modes = listOf(
        ThemeMode.SYSTEM to (stringResource(R.string.settings_appearance_theme_system) to Icons.Rounded.SettingsBrightness),
        ThemeMode.LIGHT to (stringResource(R.string.settings_appearance_theme_light) to Icons.Rounded.LightMode),
        ThemeMode.DARK to (stringResource(R.string.settings_appearance_theme_dark) to Icons.Rounded.DarkMode)
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Theme Mode Segmented Button
        ExpressiveSettingsGroup(title = stringResource(R.string.settings_appearance_theme_title)) {
            Surface(
                shape = connectedShapeFor(if (settings.themeMode != ThemeMode.LIGHT) ConnectedPosition.Top else ConnectedPosition.Single),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ExpressiveTonalIconBadge(
                            icon = Icons.Rounded.Palette,
                            contentDescription = null,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_appearance_theme_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Choose default look and feel",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        modes.forEachIndexed { index, (mode, pair) ->
                            val (label, icon) = pair
                            SegmentedButton(
                                selected = settings.themeMode == mode,
                                onClick = { onUpdateThemeMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                                icon = {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        modifier = Modifier.size(SegmentedButtonDefaults.IconSize)
                                    )
                                }
                            ) {
                                Text(label, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }

            if (settings.themeMode != ThemeMode.LIGHT) {
                ExpressiveSwitchItem(
                    title = stringResource(R.string.settings_appearance_amoled_title),
                    subtitle = stringResource(R.string.settings_appearance_amoled_desc),
                    icon = Icons.Rounded.DarkMode,
                    checked = settings.amoledDarkMode,
                    onCheckedChange = onUpdateAmoledDarkMode,
                    position = ConnectedPosition.Bottom
                )
            }
        }

        // Color & Palette Group
        ExpressiveSettingsGroup(title = "Color Engines") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ExpressiveSwitchItem(
                    title = stringResource(R.string.settings_appearance_monet_title),
                    subtitle = stringResource(R.string.settings_appearance_monet_desc),
                    icon = Icons.Rounded.ColorLens,
                    checked = settings.useDynamicMonet,
                    onCheckedChange = onUpdateUseDynamicMonet,
                    position = ConnectedPosition.Top
                )
            }

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_appearance_artwork_title),
                subtitle = stringResource(R.string.settings_appearance_artwork_desc),
                icon = Icons.Rounded.Palette,
                checked = settings.useArtworkPalette,
                onCheckedChange = onUpdateUseArtworkPalette,
                position = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ConnectedPosition.Middle else ConnectedPosition.Top
            )

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_appearance_expressive_title),
                subtitle = stringResource(R.string.settings_appearance_expressive_desc),
                icon = Icons.Rounded.Animation,
                checked = settings.expressiveAnimations,
                onCheckedChange = onUpdateExpressiveAnimations,
                position = ConnectedPosition.Bottom
            )

        }

        ExpressiveSettingsGroup(title = stringResource(R.string.now_playing_title)) {
            SegmentedSettingsCard(
                title = stringResource(R.string.settings_player_cover_layout_title),
                subtitle = stringResource(R.string.settings_player_cover_layout_desc),
                icon = Icons.Rounded.Album,
                options = listOf(
                    PlayerCoverLayout.FULLSCREEN to stringResource(R.string.settings_player_cover_layout_fullscreen),
                    PlayerCoverLayout.CARD to stringResource(R.string.settings_player_cover_layout_card)
                ),
                selected = settings.playerCoverLayout,
                onSelect = onUpdatePlayerCoverLayout,
                position = ConnectedPosition.Top
            )

            SegmentedSettingsCard(
                title = stringResource(R.string.settings_player_cover_motion_title),
                subtitle = stringResource(R.string.settings_player_cover_motion_desc),
                icon = Icons.Rounded.MotionPhotosOn,
                options = listOf(
                    PlayerCoverMotion.STATIC to stringResource(R.string.settings_player_cover_motion_static),
                    PlayerCoverMotion.PROGRESS_PARALLAX to stringResource(R.string.settings_player_cover_motion_parallax),
                    PlayerCoverMotion.KEN_BURNS to stringResource(R.string.settings_player_cover_motion_ken_burns)
                ),
                selected = settings.playerCoverMotion,
                onSelect = onUpdatePlayerCoverMotion,
                enabled = settings.playerCoverLayout == PlayerCoverLayout.FULLSCREEN,
                position = ConnectedPosition.Middle
            )

            SegmentedSettingsCard(
                title = stringResource(R.string.settings_player_backdrop_style_title),
                subtitle = stringResource(R.string.settings_player_backdrop_style_desc),
                icon = Icons.Rounded.BlurOn,
                options = listOf(
                    PlayerBackdropStyle.PROGRESSIVE_BLUR to stringResource(R.string.settings_player_backdrop_style_blur),
                    PlayerBackdropStyle.GRADIENT to stringResource(R.string.settings_player_backdrop_style_gradient)
                ),
                selected = settings.playerBackdropStyle,
                onSelect = onUpdatePlayerBackdropStyle,
                position = ConnectedPosition.Middle
            )

            SegmentedSettingsCard(
                title = stringResource(R.string.settings_player_progress_style_title),
                subtitle = stringResource(R.string.settings_player_progress_style_desc),
                icon = Icons.Rounded.GraphicEq,
                options = listOf(
                    PlayerProgressStyle.WAVE to stringResource(R.string.settings_player_progress_style_wave),
                    PlayerProgressStyle.CLASSIC to stringResource(R.string.settings_player_progress_style_classic)
                ),
                selected = settings.playerProgressStyle,
                onSelect = onUpdatePlayerProgressStyle,
                position = ConnectedPosition.Middle
            )

            Surface(
                shape = connectedShapeFor(ConnectedPosition.Middle),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ExpressiveTonalIconBadge(
                            icon = Icons.Rounded.Lyrics,
                            contentDescription = null,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_lyrics_animation_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.settings_lyrics_animation_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        LyricsAnimationStyle.entries.forEach { style ->
                            val label = when (style) {
                                LyricsAnimationStyle.KINETIC -> stringResource(R.string.lyrics_anim_kinetic)
                                LyricsAnimationStyle.SMOOTH -> stringResource(R.string.lyrics_anim_smooth)
                                LyricsAnimationStyle.WAVE -> stringResource(R.string.lyrics_anim_wave)
                                LyricsAnimationStyle.MINIMAL -> stringResource(R.string.lyrics_anim_minimal)
                            }
                            FilterChip(
                                selected = settings.lyricsAnimationStyle == style,
                                onClick = { onUpdateLyricsAnimationStyle(style) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            ExpressiveSwitchItem(
                title = stringResource(R.string.settings_player_diagnostics_title),
                subtitle = stringResource(R.string.settings_player_diagnostics_desc),
                icon = Icons.Rounded.BugReport,
                checked = settings.showPlayerDiagnostics,
                onCheckedChange = onUpdateShowPlayerDiagnostics,
                position = ConnectedPosition.Bottom
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> SegmentedSettingsCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    position: ConnectedPosition,
    enabled: Boolean = true
) {
    Surface(
        shape = connectedShapeFor(position),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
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
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.5f)
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.5f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth()
            ) {
                options.forEachIndexed { index, (value, label) ->
                    SegmentedButton(
                        selected = selected == value,
                        onClick = { onSelect(value) },
                        enabled = enabled,
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size)
                    ) {
                        Text(
                            text = label,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
