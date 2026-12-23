package com.sona.player.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.sona.player.R
import com.sona.player.analysis.LibraryAnalysisState
import com.sona.player.data.model.Album
import com.sona.player.data.model.Artist
import com.sona.player.data.model.Song
import com.sona.player.ui.main.MainNavTab
import com.sona.player.ui.theme.LocalExpressiveAnimations
import com.sona.player.ui.theme.rememberArtworkPalette
import java.util.Calendar

private const val HOME_TRACK_ROW_LIMIT = 4

@Composable
fun HomeScreen(
    allSongs: List<Song>,
    currentSong: Song?,
    isPlaying: Boolean,
    favoriteSongs: List<Song>,
    recentlyAddedSongs: List<Song>,
    mostPlayedSongs: List<Song>,
    albums: List<Album>,
    artists: List<Artist>,
    isAutomixEnabled: Boolean,
    onPlaySong: (Song) -> Unit,
    onPlayAll: (List<Song>, Boolean) -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onQuickAutomix: () -> Unit,
    onOpenTrackOptions: (Song) -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onOpenArtist: (Artist) -> Unit,
    onNavigateToTab: (MainNavTab) -> Unit,
    onSeeAllRecentlyAdded: () -> Unit,
    onSeeAllMostPlayed: () -> Unit,
    onOpenSettings: () -> Unit,
    analysisState: LibraryAnalysisState = LibraryAnalysisState(),
    analyzedTrackCount: Int = 0,
    showAnalysisBanner: Boolean = false,
    onStartAnalysis: () -> Unit = {},
    onCancelAnalysis: () -> Unit = {},
    onDismissAnalysisBanner: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val greeting = remember {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        when (hour) {
            in 5..11 -> R.string.home_greeting_morning
            in 12..16 -> R.string.home_greeting_afternoon
            in 17..22 -> R.string.home_greeting_evening
            else -> R.string.home_greeting_night
        }
    }

    val heroSong = currentSong ?: mostPlayedSongs.firstOrNull() ?: allSongs.firstOrNull()
    val showAnalysisCard = analysisState.running ||
        (showAnalysisBanner && allSongs.isNotEmpty() && analyzedTrackCount < allSongs.size)

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWide = maxWidth >= 600.dp

        if (isWide) {
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .weight(0.44f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    HomeGreetingHeader(
                        greetingRes = greeting,
                        songCount = allSongs.size,
                        albumCount = albums.size,
                        artistCount = artists.size,
                        onOpenSettings = onOpenSettings
                    )
                    if (heroSong != null) {
                        HomeHeroCard(
                            heroSong = heroSong,
                            isCurrentSong = currentSong?.id == heroSong.id,
                            isPlaying = isPlaying,
                            onCardClick = {
                                if (currentSong?.id == heroSong.id) onOpenNowPlaying() else onPlaySong(heroSong)
                            },
                            onPlayPauseClick = {
                                if (currentSong?.id == heroSong.id) onTogglePlayPause() else onPlaySong(heroSong)
                            }
                        )
                    }
                    if (allSongs.isNotEmpty()) {
                        HomeQuickActionsRow(
                            isAutomixActive = isPlaying && isAutomixEnabled,
                            hasFavorites = favoriteSongs.isNotEmpty(),
                            onQuickAutomix = onQuickAutomix,
                            onShuffleAll = { onPlayAll(allSongs, true) },
                            onPlayFavorites = { onPlayAll(favoriteSongs, false) }
                        )
                    }
                    if (showAnalysisCard) {
                        HomeAnalysisCard(
                            analysisState = analysisState,
                            analyzedTrackCount = analyzedTrackCount,
                            totalTrackCount = allSongs.size,
                            onStartAnalysis = onStartAnalysis,
                            onCancelAnalysis = onCancelAnalysis,
                            onDismiss = onDismissAnalysisBanner
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(0.56f)
                        .fillMaxHeight(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)
                ) {
                    homeFeedSections(
                        recentlyAddedSongs = recentlyAddedSongs,
                        mostPlayedSongs = mostPlayedSongs,
                        albums = albums,
                        artists = artists,
                        currentSongId = currentSong?.id,
                        isPlaying = isPlaying,
                        onPlaySong = onPlaySong,
                        onOpenTrackOptions = onOpenTrackOptions,
                        onOpenAlbum = onOpenAlbum,
                        onOpenArtist = onOpenArtist,
                        onNavigateToTab = onNavigateToTab,
                        onSeeAllRecentlyAdded = onSeeAllRecentlyAdded,
                        onSeeAllMostPlayed = onSeeAllMostPlayed
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item(key = "greeting") {
                    HomeGreetingHeader(
                        greetingRes = greeting,
                        songCount = allSongs.size,
                        albumCount = albums.size,
                        artistCount = artists.size,
                        onOpenSettings = onOpenSettings
                    )
                }

                if (heroSong != null) {
                    item(key = "hero") {
                        Spacer(modifier = Modifier.height(4.dp))
                        HomeHeroCard(
                            heroSong = heroSong,
                            isCurrentSong = currentSong?.id == heroSong.id,
                            isPlaying = isPlaying,
                            onCardClick = {
                                if (currentSong?.id == heroSong.id) onOpenNowPlaying() else onPlaySong(heroSong)
                            },
                            onPlayPauseClick = {
                                if (currentSong?.id == heroSong.id) onTogglePlayPause() else onPlaySong(heroSong)
                            }
                        )
                    }
                }

                if (allSongs.isNotEmpty()) {
                    item(key = "quick_actions") {
                        Spacer(modifier = Modifier.height(12.dp))
                        HomeQuickActionsRow(
                            isAutomixActive = isPlaying && isAutomixEnabled,
                            hasFavorites = favoriteSongs.isNotEmpty(),
                            onQuickAutomix = onQuickAutomix,
                            onShuffleAll = { onPlayAll(allSongs, true) },
                            onPlayFavorites = { onPlayAll(favoriteSongs, false) }
                        )
                    }
                }

                if (showAnalysisCard) {
                    item(key = "analysis") {
                        Spacer(modifier = Modifier.height(12.dp))
                        HomeAnalysisCard(
                            analysisState = analysisState,
                            analyzedTrackCount = analyzedTrackCount,
                            totalTrackCount = allSongs.size,
                            onStartAnalysis = onStartAnalysis,
                            onCancelAnalysis = onCancelAnalysis,
                            onDismiss = onDismissAnalysisBanner
                        )
                    }
                }

                homeFeedSections(
                    recentlyAddedSongs = recentlyAddedSongs,
                    mostPlayedSongs = mostPlayedSongs,
                    albums = albums,
                    artists = artists,
                    currentSongId = currentSong?.id,
                    isPlaying = isPlaying,
                    onPlaySong = onPlaySong,
                    onOpenTrackOptions = onOpenTrackOptions,
                    onOpenAlbum = onOpenAlbum,
                    onOpenArtist = onOpenArtist,
                    onNavigateToTab = onNavigateToTab,
                    onSeeAllRecentlyAdded = onSeeAllRecentlyAdded,
                    onSeeAllMostPlayed = onSeeAllMostPlayed
                )
            }
        }
    }
}

private fun LazyListScope.homeFeedSections(
    recentlyAddedSongs: List<Song>,
    mostPlayedSongs: List<Song>,
    albums: List<Album>,
    artists: List<Artist>,
    currentSongId: Long?,
    isPlaying: Boolean,
    onPlaySong: (Song) -> Unit,
    onOpenTrackOptions: (Song) -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onOpenArtist: (Artist) -> Unit,
    onNavigateToTab: (MainNavTab) -> Unit,
    onSeeAllRecentlyAdded: () -> Unit,
    onSeeAllMostPlayed: () -> Unit
) {
    if (recentlyAddedSongs.isNotEmpty()) {
        item(key = "header_recent") {
            HomeSectionHeader(
                title = stringResource(R.string.smart_playlist_recently_added),
                onSeeAllClick = onSeeAllRecentlyAdded
            )
        }
        items(
            items = recentlyAddedSongs.take(HOME_TRACK_ROW_LIMIT),
            key = { "recent_${it.id}" }
        ) { song ->
            HomeTrackRow(
                song = song,
                isCurrentSong = currentSongId == song.id,
                isPlaying = isPlaying && currentSongId == song.id,
                onClick = { onPlaySong(song) },
                onOptionsClick = { onOpenTrackOptions(song) }
            )
        }
    }

    if (albums.isNotEmpty()) {
        item(key = "header_albums") {
            HomeSectionHeader(
                title = stringResource(R.string.home_section_albums),
                onSeeAllClick = { onNavigateToTab(MainNavTab.ARTISTS_ALBUMS) }
            )
        }
        item(key = "carousel_albums") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(albums.take(12), key = { it.title + it.artist }) { album ->
                    AlbumShelfItem(
                        album = album,
                        onClick = { onOpenAlbum(album) }
                    )
                }
            }
        }
    }

    if (artists.isNotEmpty()) {
        item(key = "header_artists") {
            HomeSectionHeader(
                title = stringResource(R.string.home_section_artists),
                onSeeAllClick = { onNavigateToTab(MainNavTab.ARTISTS_ALBUMS) }
            )
        }
        item(key = "carousel_artists") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(artists.take(10), key = { it.name }) { artist ->
                    ArtistAvatarItem(
                        artist = artist,
                        onClick = { onOpenArtist(artist) }
                    )
                }
            }
        }
    }

    if (mostPlayedSongs.isNotEmpty()) {
        item(key = "header_most_played") {
            HomeSectionHeader(
                title = stringResource(R.string.smart_playlist_most_played),
                onSeeAllClick = onSeeAllMostPlayed
            )
        }
        items(
            items = mostPlayedSongs.take(HOME_TRACK_ROW_LIMIT),
            key = { "most_${it.id}" }
        ) { song ->
            HomeTrackRow(
                song = song,
                isCurrentSong = currentSongId == song.id,
                isPlaying = isPlaying && currentSongId == song.id,
                onClick = { onPlaySong(song) },
                onOptionsClick = { onOpenTrackOptions(song) }
            )
        }
    }
}

@Composable
private fun HomeGreetingHeader(
    greetingRes: Int,
    songCount: Int,
    albumCount: Int,
    artistCount: Int,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(greetingRes),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (songCount > 0) {
                Text(
                    text = stringResource(
                        R.string.home_stats_summary,
                        songCount,
                        albumCount,
                        artistCount
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        IconButton(onClick = onOpenSettings) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = stringResource(R.string.action_settings),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun HomeHeroCard(
    heroSong: Song,
    isCurrentSong: Boolean,
    isPlaying: Boolean,
    onCardClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = rememberArtworkPalette(heroSong.albumArtUri)
    val isCurrentHeroPlaying = isPlaying && isCurrentSong
    val expressive = LocalExpressiveAnimations.current
    val buttonRadius by animateDpAsState(
        targetValue = if (isCurrentHeroPlaying) 18.dp else 28.dp,
        label = "HeroPlayButtonShape"
    )
    val playButtonShape = if (expressive) RoundedCornerShape(buttonRadius) else CircleShape

    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = palette.surfaceContainerTint,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(28.dp))
            .clickable(onClick = onCardClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.primaryContainer,
                modifier = Modifier.size(84.dp)
            ) {
                if (heroSong.albumArtUri != null) {
                    AsyncImage(
                        model = heroSong.albumArtUri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = palette.onPrimaryContainer,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        if (isCurrentSong) R.string.home_jump_back_in else R.string.home_start_listening
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.primaryAccent
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = heroSong.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${heroSong.artist} • ${heroSong.album}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            FilledIconButton(
                onClick = onPlayPauseClick,
                shape = playButtonShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = palette.primaryAccent,
                    contentColor = palette.onPrimaryAccent
                ),
                modifier = Modifier.size(56.dp)
            ) {
                Icon(
                    imageVector = if (isCurrentHeroPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(
                        if (isCurrentHeroPlaying) R.string.action_pause else R.string.action_play
                    ),
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
private fun HomeQuickActionsRow(
    isAutomixActive: Boolean,
    hasFavorites: Boolean,
    onQuickAutomix: () -> Unit,
    onShuffleAll: () -> Unit,
    onPlayFavorites: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isAutomixActive) {
            FilledTonalButton(
                onClick = onQuickAutomix,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                modifier = Modifier.semantics { selected = true }
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.home_quick_mix))
            }
        } else {
            Button(onClick = onQuickAutomix) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.home_quick_mix))
            }
        }

        FilledTonalButton(onClick = onShuffleAll) {
            Icon(
                imageVector = Icons.Rounded.Shuffle,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize)
            )
            Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.action_shuffle))
        }

        if (hasFavorites) {
            FilledTonalButton(onClick = onPlayFavorites) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.smart_playlist_favorites))
            }
        }
    }
}

@Composable
private fun HomeAnalysisCard(
    analysisState: LibraryAnalysisState,
    analyzedTrackCount: Int,
    totalTrackCount: Int,
    onStartAnalysis: () -> Unit,
    onCancelAnalysis: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (analysisState.running) {
                            if (analysisState.waitingForPlayback) {
                                stringResource(R.string.analysis_waiting_for_playback)
                            } else {
                                stringResource(R.string.analysis_in_progress, analysisState.title)
                            }
                        } else {
                            stringResource(R.string.home_analysis_card_title)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (analysisState.running) {
                            stringResource(R.string.analysis_progress_count, analysisState.completed, analysisState.total)
                        } else {
                            stringResource(R.string.home_analysis_card_desc, analyzedTrackCount, totalTrackCount)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!analysisState.running) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            if (analysisState.running) {
                val progress = if (analysisState.total > 0) {
                    analysisState.completed.toFloat() / analysisState.total.toFloat()
                } else 0f
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    TextButton(onClick = onCancelAnalysis) {
                        Text(stringResource(R.string.analysis_stop))
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    Button(onClick = onStartAnalysis) {
                        Text(stringResource(R.string.analysis_start))
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeSectionHeader(
    title: String,
    onSeeAllClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 20.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        TextButton(onClick = onSeeAllClick) {
            Text(
                text = stringResource(R.string.home_see_all),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeTrackRow(
    song: Song,
    isCurrentSong: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onOptionsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (isCurrentSong) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val titleColor = if (isCurrentSong) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val subtitleColor = if (isCurrentSong) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(16.dp))
            .semantics { selected = isCurrentSong }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onOptionsClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (song.albumArtUri != null) {
                    AsyncImage(
                        model = song.albumArtUri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isCurrentSong) FontWeight.SemiBold else FontWeight.Medium,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isCurrentSong) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.Pause,
                    contentDescription = stringResource(if (isPlaying) R.string.action_pause else R.string.action_play),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .size(20.dp)
                )
            }

            IconButton(onClick = onOptionsClick) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.action_more_options),
                    tint = subtitleColor
                )
            }
        }
    }
}

@Composable
private fun AlbumShelfItem(
    album: Album,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(144.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(bottom = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (album.albumArtUri != null) {
                AsyncImage(
                    model = album.albumArtUri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Album,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = album.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Text(
            text = album.artist,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ArtistAvatarItem(
    artist: Artist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .width(84.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(72.dp)
        ) {
            if (artist.albumArtUri != null) {
                AsyncImage(
                    model = artist.albumArtUri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = artist.name,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
