package com.sona.player.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ElectricBolt
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Nightlife
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sona.player.R
import com.sona.player.automix.AutomixMode
import com.sona.player.automix.AutomixVibe
import com.sona.player.automix.CustomTransitionOverride
import com.sona.player.automix.SavedTransition
import com.sona.player.automix.TrackAnalysis
import com.sona.player.data.model.Playlist
import com.sona.player.data.model.Song
import com.sona.player.ui.theme.LocalExpressiveAnimations
import com.sona.player.ui.theme.SonaMotion

sealed interface PlaylistViewTarget {
    data object Root : PlaylistViewTarget
    data class Favorites(val songs: List<Song>) : PlaylistViewTarget
    data class RecentlyAdded(val songs: List<Song>) : PlaylistViewTarget
    data class MostPlayed(val songs: List<Song>) : PlaylistViewTarget
    data class RecentlyPlayed(val songs: List<Song>) : PlaylistViewTarget
    data class NeverPlayed(val songs: List<Song>) : PlaylistViewTarget
    data class AutomixSet(val vibe: AutomixVibe, val songs: List<Song>, val isLoading: Boolean = false) : PlaylistViewTarget
    data class Custom(
        val playlist: Playlist,
        val songs: List<Song>,
        val customTransitions: Map<String, CustomTransitionOverride> = emptyMap()
    ) : PlaylistViewTarget
}

@Composable
fun PlaylistsTabScreen(
    currentView: PlaylistViewTarget,
    playlists: List<Playlist>,
    favoriteSongs: List<Song>,
    recentlyAddedSongs: List<Song>,
    mostPlayedSongs: List<Song>,
    recentlyPlayedSongs: List<Song> = emptyList(),
    neverPlayedSongs: List<Song> = emptyList(),
    automixSets: Map<AutomixVibe, List<Song>> = emptyMap(),
    generatingAutomixVibes: Set<AutomixVibe> = emptySet(),
    currentPlayingSongId: Long?,
    isPlaying: Boolean,
    onOpenFavorites: () -> Unit,
    onOpenRecentlyAdded: () -> Unit,
    onOpenMostPlayed: () -> Unit,
    onOpenRecentlyPlayed: () -> Unit = {},
    onOpenNeverPlayed: () -> Unit = {},
    onOpenAutomixSet: (AutomixVibe) -> Unit = {},
    onPlayAutomixSet: (AutomixVibe, List<Song>) -> Unit = { _, _ -> },
    onSaveAutomixSetAsPlaylist: (AutomixVibe, List<Song>) -> Unit = { _, _ -> },
    onRefreshAutomixSet: (AutomixVibe) -> Unit = {},
    onOpenCustomPlaylist: (Playlist) -> Unit,
    onBackToRoot: () -> Unit,
    onCreatePlaylistClick: () -> Unit,
    onImportM3uClick: () -> Unit = {},
    onExportPlaylistM3u: (Playlist) -> Unit = {},
    onDeletePlaylist: (Playlist) -> Unit,
    onPlaySong: (Song, List<Song>) -> Unit,
    onPlayAll: (List<Song>) -> Unit,
    onShuffleAll: (List<Song>) -> Unit,
    onTrackOptionsClick: (Song) -> Unit,
    onRemoveFromPlaylist: ((Playlist, Song) -> Unit)? = null,
    analysisProvider: (Long) -> TrackAnalysis? = { null },
    onPlayCustomPlaylist: (Playlist, List<Song>, Int, Boolean) -> Unit = { _, songs, startIndex, shuffle ->
        if (shuffle) onShuffleAll(songs)
        else if (startIndex in songs.indices) onPlaySong(songs[startIndex], songs)
        else onPlayAll(songs)
    },
    onUpdatePlaylistAutomixSettings: (Playlist, AutomixMode?, Int?) -> Unit = { _, _, _ -> },
    onSavePlaylistTransition: (Playlist, CustomTransitionOverride) -> Unit = { _, _ -> },
    onReorderPlaylistTrack: (Playlist, Int, Int) -> Unit = { _, _, _ -> },
    currentPositionMs: Long = 0L,
    onPreviewTransition: (Song, Song, CustomTransitionOverride, AutomixMode?) -> Unit = { _, _, _, _ -> },
    onStopTransitionPreview: () -> Unit = {},
    onPreviewMuteChange: (Boolean, Boolean) -> Unit = { _, _ -> }
) {
    val expressiveAnimations = LocalExpressiveAnimations.current
    AnimatedContent(
        targetState = currentView,
        contentKey = { it::class },
        transitionSpec = {
            SonaMotion.sharedAxisX(
                forward = targetState !is PlaylistViewTarget.Root,
                expressive = expressiveAnimations
            )
        },
        label = "PlaylistsTransition"
    ) { targetView ->
    when (targetView) {
        is PlaylistViewTarget.Root -> {
            PlaylistsRootView(
                playlists = playlists,
                favoritesCount = favoriteSongs.size,
                recentlyAddedCount = recentlyAddedSongs.size,
                mostPlayedCount = mostPlayedSongs.size,
                recentlyPlayedCount = recentlyPlayedSongs.size,
                neverPlayedCount = neverPlayedSongs.size,
                automixSets = automixSets,
                generatingAutomixVibes = generatingAutomixVibes,
                onOpenFavorites = onOpenFavorites,
                onOpenRecentlyAdded = onOpenRecentlyAdded,
                onOpenMostPlayed = onOpenMostPlayed,
                onOpenRecentlyPlayed = onOpenRecentlyPlayed,
                onOpenNeverPlayed = onOpenNeverPlayed,
                onOpenAutomixSet = onOpenAutomixSet,
                onPlayAutomixSet = { vibe ->
                    val songs = automixSets[vibe] ?: emptyList()
                    onPlayAutomixSet(vibe, songs)
                },
                onOpenCustomPlaylist = onOpenCustomPlaylist,
                onCreatePlaylistClick = onCreatePlaylistClick,
                onImportM3uClick = onImportM3uClick,
                onExportPlaylistM3u = onExportPlaylistM3u,
                onDeletePlaylist = onDeletePlaylist
            )
        }
        is PlaylistViewTarget.Favorites -> {
            PlaylistDetailView(
                title = stringResource(R.string.smart_playlist_favorites),
                subtitle = stringResource(R.string.smart_playlist_favorites_subtitle, targetView.songs.size),
                icon = Icons.Rounded.Favorite,
                iconColor = MaterialTheme.colorScheme.tertiary,
                songs = targetView.songs,
                currentPlayingSongId = currentPlayingSongId,
                isPlaying = isPlaying,
                onBack = onBackToRoot,
                onPlayAll = { onPlayAll(targetView.songs) },
                onShuffleAll = { onShuffleAll(targetView.songs) },
                onPlaySong = { song -> onPlaySong(song, targetView.songs) },
                onTrackOptionsClick = onTrackOptionsClick
            )
        }
        is PlaylistViewTarget.RecentlyAdded -> {
            PlaylistDetailView(
                title = stringResource(R.string.smart_playlist_recently_added),
                subtitle = stringResource(R.string.smart_playlist_recently_added_subtitle, targetView.songs.size),
                icon = Icons.Rounded.Update,
                iconColor = MaterialTheme.colorScheme.primary,
                songs = targetView.songs,
                currentPlayingSongId = currentPlayingSongId,
                isPlaying = isPlaying,
                onBack = onBackToRoot,
                onPlayAll = { onPlayAll(targetView.songs) },
                onShuffleAll = { onShuffleAll(targetView.songs) },
                onPlaySong = { song -> onPlaySong(song, targetView.songs) },
                onTrackOptionsClick = onTrackOptionsClick
            )
        }
        is PlaylistViewTarget.MostPlayed -> {
            PlaylistDetailView(
                title = stringResource(R.string.smart_playlist_most_played),
                subtitle = stringResource(R.string.smart_playlist_most_played_subtitle, targetView.songs.size),
                icon = Icons.Rounded.LocalFireDepartment,
                iconColor = MaterialTheme.colorScheme.secondary,
                songs = targetView.songs,
                currentPlayingSongId = currentPlayingSongId,
                isPlaying = isPlaying,
                onBack = onBackToRoot,
                onPlayAll = { onPlayAll(targetView.songs) },
                onShuffleAll = { onShuffleAll(targetView.songs) },
                onPlaySong = { song -> onPlaySong(song, targetView.songs) },
                onTrackOptionsClick = onTrackOptionsClick
            )
        }
        is PlaylistViewTarget.RecentlyPlayed -> {
            PlaylistDetailView(
                title = stringResource(R.string.smart_playlist_recently_played),
                subtitle = stringResource(R.string.smart_playlist_recently_played_subtitle, targetView.songs.size),
                icon = Icons.Rounded.History,
                iconColor = MaterialTheme.colorScheme.primary,
                songs = targetView.songs,
                currentPlayingSongId = currentPlayingSongId,
                isPlaying = isPlaying,
                onBack = onBackToRoot,
                onPlayAll = { onPlayAll(targetView.songs) },
                onShuffleAll = { onShuffleAll(targetView.songs) },
                onPlaySong = { song -> onPlaySong(song, targetView.songs) },
                onTrackOptionsClick = onTrackOptionsClick
            )
        }
        is PlaylistViewTarget.NeverPlayed -> {
            PlaylistDetailView(
                title = stringResource(R.string.smart_playlist_never_played),
                subtitle = stringResource(R.string.smart_playlist_never_played_subtitle, targetView.songs.size),
                icon = Icons.Rounded.NewReleases,
                iconColor = MaterialTheme.colorScheme.tertiary,
                songs = targetView.songs,
                currentPlayingSongId = currentPlayingSongId,
                isPlaying = isPlaying,
                onBack = onBackToRoot,
                onPlayAll = { onPlayAll(targetView.songs) },
                onShuffleAll = { onShuffleAll(targetView.songs) },
                onPlaySong = { song -> onPlaySong(song, targetView.songs) },
                onTrackOptionsClick = onTrackOptionsClick
            )
        }
        is PlaylistViewTarget.Custom -> {
            val playlist = targetView.playlist
            val songs = targetView.songs
            var showAutomixRulesDialog by remember(playlist.id) { mutableStateOf(false) }
            var isEditingTransitions by remember(playlist.id) { mutableStateOf(false) }
            var editingPair by remember(playlist.id) { mutableStateOf<Pair<Song, Song>?>(null) }

            val ruleParts = buildList {
                playlist.parsedAutomixMode?.let { add(it.shortLabel) }
                playlist.transitionDurationSec?.let { add("${it}s") }
                if (targetView.customTransitions.isNotEmpty()) {
                    add(stringResource(R.string.playlist_custom_transitions_count, targetView.customTransitions.size))
                }
            }

            PlaylistDetailView(
                title = playlist.name,
                subtitle = stringResource(R.string.playlist_tracks_count, songs.size),
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                iconColor = MaterialTheme.colorScheme.tertiary,
                songs = songs,
                currentPlayingSongId = currentPlayingSongId,
                isPlaying = isPlaying,
                onBack = onBackToRoot,
                onPlayAll = { onPlayCustomPlaylist(playlist, songs, 0, false) },
                onShuffleAll = { onPlayCustomPlaylist(playlist, songs, 0, true) },
                onPlaySong = { song ->
                    val idx = songs.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
                    onPlayCustomPlaylist(playlist, songs, idx, false)
                },
                onTrackOptionsClick = onTrackOptionsClick,
                onRemoveTrack = onRemoveFromPlaylist?.let { remover ->
                    { song -> remover(playlist, song) }
                },
                rulesSummary = ruleParts.joinToString(" • ").takeIf { it.isNotEmpty() },
                customTransitions = targetView.customTransitions,
                isEditingTransitions = isEditingTransitions,
                onOpenAutomixRules = { showAutomixRulesDialog = true },
                onToggleEditTransitions = if (!playlist.isSmart && songs.size >= 2) {
                    { isEditingTransitions = !isEditingTransitions }
                } else null,
                onEditTransitionPair = { fromSong, toSong -> editingPair = fromSong to toSong },
                onReorderTrack = if (!playlist.isSmart) {
                    { fromIdx, toIdx -> onReorderPlaylistTrack(playlist, fromIdx, toIdx) }
                } else null
            )

            if (showAutomixRulesDialog) {
                PlaylistAutomixSettingsDialog(
                    playlist = playlist,
                    onSave = { mode, durationSec ->
                        onUpdatePlaylistAutomixSettings(playlist, mode, durationSec)
                    },
                    onDismiss = { showAutomixRulesDialog = false }
                )
            }

            editingPair?.let { (fromSong, toSong) ->
                val key = SavedTransition.key(fromSong.id, toSong.id)
                val isPreviewingPair = isPlaying && (currentPlayingSongId == fromSong.id || currentPlayingSongId == toSong.id)
                CustomTransitionStudioDialog(
                    fromSong = fromSong,
                    toSong = toSong,
                    fromAnalysis = analysisProvider(fromSong.id),
                    toAnalysis = analysisProvider(toSong.id),
                    existingOverride = targetView.customTransitions[key],
                    isPreviewPlaying = isPreviewingPair,
                    previewPositionMs = currentPositionMs,
                    previewSongId = currentPlayingSongId,
                    onPreviewToggle = { override ->
                        onPreviewTransition(fromSong, toSong, override, playlist.parsedAutomixMode)
                    },
                    onStopPreview = onStopTransitionPreview,
                    onPreviewMuteChange = onPreviewMuteChange,
                    onSave = { override -> onSavePlaylistTransition(playlist, override) },
                    onReset = {
                        onSavePlaylistTransition(
                            playlist,
                            CustomTransitionOverride(fromSongId = fromSong.id, toSongId = toSong.id)
                        )
                    },
                    onDismiss = { editingPair = null }
                )
            }
        }
        is PlaylistViewTarget.AutomixSet -> {
            val vibe = targetView.vibe
            val (icon, iconColor) = when (vibe) {
                AutomixVibe.HIGH_ENERGY -> Icons.Rounded.ElectricBolt to MaterialTheme.colorScheme.tertiary
                AutomixVibe.CHILL -> Icons.Rounded.Spa to MaterialTheme.colorScheme.secondary
                AutomixVibe.INSTRUMENTAL -> Icons.Rounded.GraphicEq to MaterialTheme.colorScheme.primary
                AutomixVibe.NIGHT_DRIVE -> Icons.Rounded.Nightlife to MaterialTheme.colorScheme.primary
                AutomixVibe.ENERGY_ARC -> Icons.Rounded.Timeline to MaterialTheme.colorScheme.tertiary
                AutomixVibe.WORKOUT -> Icons.Rounded.FitnessCenter to MaterialTheme.colorScheme.error
            }
            PlaylistDetailView(
                title = stringResource(vibe.titleRes),
                subtitle = stringResource(vibe.subtitleRes),
                icon = icon,
                iconColor = iconColor,
                songs = targetView.songs,
                currentPlayingSongId = currentPlayingSongId,
                isPlaying = isPlaying,
                onBack = onBackToRoot,
                onPlayAll = { onPlayAutomixSet(vibe, targetView.songs) },
                onShuffleAll = { onPlayAutomixSet(vibe, targetView.songs) },
                onPlaySong = { song -> onPlaySong(song, targetView.songs) },
                onTrackOptionsClick = onTrackOptionsClick,
                isSmart = true,
                isLoading = targetView.isLoading,
                onSaveAsPlaylist = { onSaveAutomixSetAsPlaylist(vibe, targetView.songs) },
                onRefreshMix = { onRefreshAutomixSet(vibe) }
            )
        }
    }
    }
}

@Composable
private fun PlaylistsRootView(
    playlists: List<Playlist>,
    favoritesCount: Int,
    recentlyAddedCount: Int,
    mostPlayedCount: Int,
    recentlyPlayedCount: Int = 0,
    neverPlayedCount: Int = 0,
    automixSets: Map<AutomixVibe, List<Song>> = emptyMap(),
    generatingAutomixVibes: Set<AutomixVibe> = emptySet(),
    onOpenFavorites: () -> Unit,
    onOpenRecentlyAdded: () -> Unit,
    onOpenMostPlayed: () -> Unit,
    onOpenRecentlyPlayed: () -> Unit = {},
    onOpenNeverPlayed: () -> Unit = {},
    onOpenAutomixSet: (AutomixVibe) -> Unit = {},
    onPlayAutomixSet: (AutomixVibe) -> Unit = {},
    onOpenCustomPlaylist: (Playlist) -> Unit,
    onCreatePlaylistClick: () -> Unit,
    onImportM3uClick: () -> Unit = {},
    onExportPlaylistM3u: (Playlist) -> Unit = {},
    onDeletePlaylist: (Playlist) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = stringResource(R.string.playlists_smart_section),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        }

        item {
            SmartPlaylistCard(
                title = stringResource(R.string.smart_playlist_favorites),
                subtitle = stringResource(R.string.smart_playlist_favorites_count, favoritesCount),
                icon = Icons.Rounded.Favorite,
                iconColor = MaterialTheme.colorScheme.tertiary,
                containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
                onClick = onOpenFavorites
            )
        }

        item {
            SmartPlaylistCard(
                title = stringResource(R.string.smart_playlist_recently_added),
                subtitle = stringResource(R.string.smart_playlist_recently_added_count, recentlyAddedCount),
                icon = Icons.Rounded.Update,
                iconColor = MaterialTheme.colorScheme.primary,
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                onClick = onOpenRecentlyAdded
            )
        }

        item {
            SmartPlaylistCard(
                title = stringResource(R.string.smart_playlist_most_played),
                subtitle = stringResource(R.string.smart_playlist_most_played_count, mostPlayedCount),
                icon = Icons.Rounded.LocalFireDepartment,
                iconColor = MaterialTheme.colorScheme.secondary,
                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                onClick = onOpenMostPlayed
            )
        }

        item {
            SmartPlaylistCard(
                title = stringResource(R.string.smart_playlist_recently_played),
                subtitle = stringResource(R.string.smart_playlist_recently_played_count, recentlyPlayedCount),
                icon = Icons.Rounded.History,
                iconColor = MaterialTheme.colorScheme.primary,
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                onClick = onOpenRecentlyPlayed
            )
        }

        item {
            SmartPlaylistCard(
                title = stringResource(R.string.smart_playlist_never_played),
                subtitle = stringResource(R.string.smart_playlist_never_played_count, neverPlayedCount),
                icon = Icons.Rounded.NewReleases,
                iconColor = MaterialTheme.colorScheme.tertiary,
                containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
                onClick = onOpenNeverPlayed
            )
        }

        // Dedicated Automix Sets Section & Carousel
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = stringResource(R.string.playlists_automix_sets_section),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = stringResource(R.string.playlists_automix_sets_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            AutomixSetsCarousel(
                automixSets = automixSets,
                generatingAutomixVibes = generatingAutomixVibes,
                onOpenAutomixSet = onOpenAutomixSet,
                onPlayAutomixSet = onPlayAutomixSet
            )
        }

        item {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.playlists_my_section),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = onImportM3uClick) {
                        Icon(
                            imageVector = Icons.Rounded.FileDownload,
                            contentDescription = stringResource(R.string.playlist_import_m3u),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    FilledTonalButton(
                        onClick = onCreatePlaylistClick,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.action_create))
                    }
                }
            }
        }

        if (playlists.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.playlists_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(playlists, key = { it.id }) { playlist ->
                var menuExpanded by remember { mutableStateOf(false) }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onOpenCustomPlaylist(playlist) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (playlist.isSmart) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (playlist.isSmart) Icons.Rounded.AutoAwesome else Icons.AutoMirrored.Rounded.QueueMusic,
                                    contentDescription = null,
                                    tint = if (playlist.isSmart) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = playlist.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (playlist.isSmart) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.AutoAwesome,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(11.dp)
                                            )
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text(
                                                text = stringResource(R.string.smart_badge),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = stringResource(R.string.playlist_tracks_count, playlist.trackCount),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = stringResource(R.string.action_more_options)
                                )
                            }

                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.playlist_export_m3u)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.FileUpload,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onExportPlaylistM3u(playlist)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.playlist_delete)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onDeletePlaylist(playlist)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartPlaylistCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconColor: Color,
    containerColor: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.25f),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PlaylistDetailView(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconColor: Color,
    songs: List<Song>,
    currentPlayingSongId: Long?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onPlaySong: (Song) -> Unit,
    onTrackOptionsClick: (Song) -> Unit,
    onRemoveTrack: ((Song) -> Unit)? = null,
    isSmart: Boolean = false,
    isLoading: Boolean = false,
    onSaveAsPlaylist: (() -> Unit)? = null,
    onRefreshMix: (() -> Unit)? = null,
    rulesSummary: String? = null,
    customTransitions: Map<String, CustomTransitionOverride> = emptyMap(),
    isEditingTransitions: Boolean = false,
    onOpenAutomixRules: (() -> Unit)? = null,
    onToggleEditTransitions: (() -> Unit)? = null,
    onEditTransitionPair: ((Song, Song) -> Unit)? = null,
    onReorderTrack: ((Int, Int) -> Unit)? = null
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Top navigation bar with Back button and playlist info
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.action_back)
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isSmart) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = stringResource(R.string.smart_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (rulesSummary != null) {
                    Text(
                        text = rulesSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (onToggleEditTransitions != null) {
                IconButton(onClick = onToggleEditTransitions) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = stringResource(R.string.playlist_transitions_edit),
                        tint = if (isEditingTransitions) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (onOpenAutomixRules != null) {
                IconButton(onClick = onOpenAutomixRules) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = stringResource(R.string.playlist_automix_rules_title),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (onRefreshMix != null) {
                IconButton(onClick = onRefreshMix) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.automix_refresh_action),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (onSaveAsPlaylist != null) {
                IconButton(onClick = onSaveAsPlaylist) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkAdd,
                        contentDescription = stringResource(R.string.smart_mix_save_action),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Action Buttons: Play All & Shuffle / Save
        if (songs.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onPlayAll,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = if (isSmart) Icons.Rounded.AutoAwesome else Icons.Rounded.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isSmart) stringResource(R.string.home_quick_mix) else stringResource(R.string.action_play))
                }

                if (isSmart && onSaveAsPlaylist != null) {
                    FilledTonalButton(
                        onClick = onSaveAsPlaylist,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(imageVector = Icons.Rounded.BookmarkAdd, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.action_save))
                    }
                } else {
                    FilledTonalButton(
                        onClick = onShuffleAll,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(imageVector = Icons.Rounded.Shuffle, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.action_shuffle))
                    }
                }
            }
        }

        // Songs list
        if (songs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isLoading) {
                    CircularProgressIndicator()
                } else {
                    Text(
                        text = stringResource(R.string.playlist_is_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                com.sona.player.ui.main.SongListItem(
                                    song = song,
                                    isSelected = currentPlayingSongId == song.id,
                                    isPlaying = isPlaying && currentPlayingSongId == song.id,
                                    onClick = { onPlaySong(song) },
                                    onOptionsClick = { onTrackOptionsClick(song) }
                                )
                            }
                            if (isEditingTransitions && onReorderTrack != null) {
                                IconButton(
                                    onClick = { onReorderTrack(index, index - 1) },
                                    enabled = index > 0,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowUpward,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { onReorderTrack(index, index + 1) },
                                    enabled = index < songs.lastIndex,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDownward,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                        }

                        if (index < songs.lastIndex && onEditTransitionPair != null) {
                            val nextSong = songs[index + 1]
                            val override = customTransitions[SavedTransition.key(song.id, nextSong.id)]
                            if (isEditingTransitions || (override != null && !override.isEmpty)) {
                                val badgeText = if (override != null && !override.isEmpty) {
                                    val parts = buildList {
                                        override.tool?.let { add(it.shortBadge) }
                                        override.durationMs?.let { add("${(it / 1000L)}s") }
                                        if (override.mixOutMs != null || override.cueInMs != null) {
                                            add(stringResource(R.string.transition_custom_cues_short))
                                        }
                                    }
                                    parts.joinToString(" • ").ifEmpty { stringResource(R.string.transition_auto_customize) }
                                } else {
                                    stringResource(R.string.transition_auto_customize)
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (override != null && !override.isEmpty)
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                    else
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier
                                        .padding(start = 68.dp, end = 16.dp, top = 2.dp, bottom = 4.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onEditTransitionPair(song, nextSong) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = badgeText,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = if (override != null && !override.isEmpty)
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            else
                                                MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AutomixSetsCarousel(
    automixSets: Map<AutomixVibe, List<Song>>,
    generatingAutomixVibes: Set<AutomixVibe> = emptySet(),
    onOpenAutomixSet: (AutomixVibe) -> Unit,
    onPlayAutomixSet: (AutomixVibe) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 0.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(AutomixVibe.entries.toTypedArray(), key = { it.id }) { vibe ->
            val songs = automixSets[vibe] ?: emptyList()
            AutomixSetCard(
                vibe = vibe,
                trackCount = songs.size,
                isGenerating = vibe in generatingAutomixVibes,
                onClick = { onOpenAutomixSet(vibe) },
                onPlay = { onPlayAutomixSet(vibe) }
            )
        }
    }
}

@Composable
private fun AutomixSetCard(
    vibe: AutomixVibe,
    trackCount: Int,
    isGenerating: Boolean = false,
    onClick: () -> Unit,
    onPlay: () -> Unit
) {
    val (gradientColors, icon, accentColor) = when (vibe) {
        AutomixVibe.HIGH_ENERGY -> Triple(
            listOf(Color(0xFF381207), Color(0xFF1F0D09)),
            Icons.Rounded.ElectricBolt,
            Color(0xFFFF7043)
        )
        AutomixVibe.CHILL -> Triple(
            listOf(Color(0xFF072728), Color(0xFF0A191C)),
            Icons.Rounded.Spa,
            Color(0xFF26A69A)
        )
        AutomixVibe.INSTRUMENTAL -> Triple(
            listOf(Color(0xFF221133), Color(0xFF140D24)),
            Icons.Rounded.GraphicEq,
            Color(0xFFBA68C8)
        )
        AutomixVibe.NIGHT_DRIVE -> Triple(
            listOf(Color(0xFF0C192E), Color(0xFF0A101C)),
            Icons.Rounded.Nightlife,
            Color(0xFF42A5F5)
        )
        AutomixVibe.ENERGY_ARC -> Triple(
            listOf(Color(0xFF281238), Color(0xFF140B1F)),
            Icons.Rounded.Timeline,
            Color(0xFFFFB74D)
        )
        AutomixVibe.WORKOUT -> Triple(
            listOf(Color(0xFF3A0C14), Color(0xFF1E080C)),
            Icons.Rounded.FitnessCenter,
            Color(0xFFEF5350)
        )
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        modifier = Modifier
            .width(176.dp)
            .height(184.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(gradientColors))
                .padding(14.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = accentColor.copy(alpha = 0.20f),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = accentColor.copy(alpha = 0.25f),
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onPlay)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.action_play),
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Column {
                    Text(
                        text = stringResource(vibe.titleRes),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(vibe.subtitleRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color.White.copy(alpha = 0.12f)
                    ) {
                        if (isGenerating && trackCount == 0) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                                    .size(12.dp),
                                strokeWidth = 1.5.dp,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.playlist_tracks_count, trackCount),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = Color.White.copy(alpha = 0.90f),
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = accentColor.copy(alpha = 0.22f)
                    ) {
                        Text(
                            text = stringResource(R.string.automix_daily_badge),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = accentColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}
