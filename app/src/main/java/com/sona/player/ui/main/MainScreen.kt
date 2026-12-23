package com.sona.player.ui.main

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.sona.player.R
import com.sona.player.data.model.BpmFilter
import com.sona.player.data.model.EnergyFilter
import com.sona.player.data.model.Song
import com.sona.player.data.model.SortOrder
import com.sona.player.ui.components.AddToPlaylistDialog
import com.sona.player.ui.components.ArtistAlbumViewTarget
import com.sona.player.ui.components.ArtistsAlbumsTabScreen
import com.sona.player.ui.components.ConfirmDeleteDialog
import com.sona.player.ui.components.CreatePlaylistDialog
import com.sona.player.ui.components.HomeScreen
import com.sona.player.ui.components.MiniPlayer
import com.sona.player.ui.components.NowPlayingScreen
import com.sona.player.ui.components.PlaylistViewTarget
import com.sona.player.ui.components.PlaylistsTabScreen
import com.sona.player.ui.components.TrackDetailsDialog
import com.sona.player.ui.components.TrackOptionsMenuSheet
import com.sona.player.ui.settings.SettingsScreen
import com.sona.player.ui.theme.LocalExpressiveAnimations
import com.sona.player.ui.theme.SonaMotion

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onRequestPermission: () -> Unit,
    onDeleteSong: (Song) -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val useNavRail = configuration.screenWidthDp >= 600

    val uiState by viewModel.uiState.collectAsState()
    val playerState by viewModel.playerState.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val sortOrder by viewModel.sortOrder.collectAsState()
    val trackFilter by viewModel.trackFilter.collectAsState()
    val availableCamelotKeys by viewModel.availableCamelotKeys.collectAsState()
    val selectedTab by viewModel.selectedTab.collectAsState()
    val playlistViewTarget by viewModel.playlistViewTarget.collectAsState()
    val artistAlbumViewTarget by viewModel.artistAlbumViewTarget.collectAsState()

    val analysis by viewModel.libraryAnalysis.collectAsState()
    val analyzedTrackCount by viewModel.analyzedTrackCount.collectAsState()
    val canAnalyze by viewModel.canAnalyze.collectAsState()

    val favorites by viewModel.favorites.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    val favoriteSongs by viewModel.favoriteSongs.collectAsState()
    val recentlyAddedSongs by viewModel.recentlyAddedSongs.collectAsState()
    val mostPlayedSongs by viewModel.mostPlayedSongs.collectAsState()
    val recentlyPlayedSongs by viewModel.recentlyPlayedSongs.collectAsState()
    val neverPlayedSongs by viewModel.neverPlayedSongs.collectAsState()
    val automixSets by viewModel.automixVibeSets.collectAsState()
    val generatingAutomixVibes by viewModel.generatingAutomixVibes.collectAsState()
    val albums by viewModel.albums.collectAsState()
    val artists by viewModel.artists.collectAsState()
    val folders by viewModel.folders.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val rawSongs by viewModel.rawSongs.collectAsState()
    val currentLyrics by viewModel.currentLyrics.collectAsState()
    val isLyricsLoading by viewModel.isLyricsLoading.collectAsState()

    // Dialog & Options states
    val trackForOptions by viewModel.trackForOptions.collectAsState()
    val trackDetails by viewModel.trackDetails.collectAsState()
    val trackForAddToPlaylist by viewModel.trackForAddToPlaylist.collectAsState()
    val showCreatePlaylistDialog by viewModel.showCreatePlaylistDialog.collectAsState()
    val trackToDelete by viewModel.trackToDelete.collectAsState()

    var settingsOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var forceAnalysis by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var isNowPlayingExpanded by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var trackOptionsFromNowPlaying by remember { mutableStateOf(false) }
    var playlistToExport by remember { mutableStateOf<com.sona.player.data.model.Playlist?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val expressiveAnimations = LocalExpressiveAnimations.current

    val importM3uLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val fallbackName = context.getString(R.string.playlist_imported_default_name)
            viewModel.importM3uPlaylist(context, uri, fallbackName) { count ->
                scope.launch {
                    val msg = when {
                        count > 0 -> context.getString(R.string.playlist_import_m3u_success, count)
                        count == 0 -> context.getString(R.string.playlist_import_m3u_empty)
                        else -> context.getString(R.string.playlist_import_m3u_error)
                    }
                    snackbarHostState.showSnackbar(msg)
                }
            }
        }
    }

    val exportM3uLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("audio/x-mpegurl")
    ) { uri ->
        val target = playlistToExport
        playlistToExport = null
        if (uri != null && target != null) {
            viewModel.exportPlaylistToM3u(context, target, uri) { success ->
                scope.launch {
                    val msg = if (success) {
                        context.getString(R.string.playlist_export_m3u_success, target.name)
                    } else {
                        context.getString(R.string.playlist_export_m3u_error)
                    }
                    snackbarHostState.showSnackbar(msg)
                }
            }
        }
    }

    val notificationPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { viewModel.startLibraryAnalysis(forceAnalysis) }

    fun shareSong(song: Song) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "audio/*"
            putExtra(Intent.EXTRA_STREAM, song.contentUri)
            putExtra(Intent.EXTRA_SUBJECT, song.title)
            putExtra(Intent.EXTRA_TEXT, "${song.title} — ${song.artist}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.share_track_title)))
    }

    BackHandler(enabled = isNowPlayingExpanded || settingsOpen || playlistViewTarget !is PlaylistViewTarget.Root || artistAlbumViewTarget !is ArtistAlbumViewTarget.Root || selectedTab != MainNavTab.HOME) {
        when {
            isNowPlayingExpanded -> isNowPlayingExpanded = false
            settingsOpen -> settingsOpen = false
            selectedTab == MainNavTab.PLAYLISTS && playlistViewTarget !is PlaylistViewTarget.Root -> {
                viewModel.closePlaylistSubView()
            }
            selectedTab == MainNavTab.ARTISTS_ALBUMS && artistAlbumViewTarget !is ArtistAlbumViewTarget.Root -> {
                viewModel.closeArtistAlbumSubView()
            }
            selectedTab != MainNavTab.HOME -> {
                viewModel.selectTab(MainNavTab.HOME)
            }
        }
    }

    val miniPlayerProgress = if (playerState.durationMs > 0) {
        playerState.currentPositionMs.toFloat() / playerState.durationMs.toFloat()
    } else {
        0f
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            val useHomeHeader = selectedTab == MainNavTab.HOME && uiState is LibraryUiState.Success
            if (!settingsOpen && !useHomeHeader) {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    actions = {
                        if (selectedTab == MainNavTab.TRACKS) {
                            Box {
                                IconButton(onClick = { sortMenuOpen = true }) {
                                    Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = stringResource(R.string.action_sort))
                                }

                                DropdownMenu(
                                    expanded = sortMenuOpen,
                                    onDismissRequest = { sortMenuOpen = false }
                                ) {
                                    SortOrder.values().forEach { order ->
                                        DropdownMenuItem(
                                            text = { Text(stringResource(order.displayNameRes)) },
                                            trailingIcon = {
                                                if (order == sortOrder) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            },
                                            onClick = {
                                                viewModel.setSortOrder(order)
                                                sortMenuOpen = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        IconButton(onClick = { settingsOpen = true }) {
                            Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.action_settings))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            }
        },
        bottomBar = {
            if (!settingsOpen && !useNavRail) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    MiniPlayer(
                        song = playerState.currentSong,
                        isPlaying = playerState.isPlaying,
                        progress = miniPlayerProgress,
                        automixState = playerState.automix,
                        onPlayPauseClick = { viewModel.togglePlayPause() },
                        onNextClick = { viewModel.skipToNext() },
                        onPreviousClick = { viewModel.skipToPrevious() },
                        onClick = { isNowPlayingExpanded = true }
                    )

                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        NavigationBarItem(
                            selected = selectedTab == MainNavTab.HOME,
                            onClick = { viewModel.selectTab(MainNavTab.HOME) },
                            icon = { Icon(Icons.Rounded.Home, contentDescription = stringResource(R.string.tab_home)) },
                            label = { Text(stringResource(R.string.tab_home)) }
                        )
                        NavigationBarItem(
                            selected = selectedTab == MainNavTab.TRACKS,
                            onClick = { viewModel.selectTab(MainNavTab.TRACKS) },
                            icon = { Icon(Icons.Rounded.MusicNote, contentDescription = stringResource(R.string.tab_tracks)) },
                            label = { Text(stringResource(R.string.tab_tracks)) }
                        )
                        NavigationBarItem(
                            selected = selectedTab == MainNavTab.PLAYLISTS,
                            onClick = { viewModel.selectTab(MainNavTab.PLAYLISTS) },
                            icon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = stringResource(R.string.tab_playlists)) },
                            label = { Text(stringResource(R.string.tab_playlists)) }
                        )
                        NavigationBarItem(
                            selected = selectedTab == MainNavTab.ARTISTS_ALBUMS,
                            onClick = { viewModel.selectTab(MainNavTab.ARTISTS_ALBUMS) },
                            icon = { Icon(Icons.Rounded.Album, contentDescription = stringResource(R.string.tab_albums)) },
                            label = { Text(stringResource(R.string.tab_albums)) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (useNavRail && !settingsOpen) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    Spacer(modifier = Modifier.height(12.dp))
                    NavigationRailItem(
                        selected = selectedTab == MainNavTab.HOME,
                        onClick = { viewModel.selectTab(MainNavTab.HOME) },
                        icon = { Icon(Icons.Rounded.Home, contentDescription = stringResource(R.string.tab_home)) },
                        label = { Text(stringResource(R.string.tab_home)) }
                    )
                    NavigationRailItem(
                        selected = selectedTab == MainNavTab.TRACKS,
                        onClick = { viewModel.selectTab(MainNavTab.TRACKS) },
                        icon = { Icon(Icons.Rounded.MusicNote, contentDescription = stringResource(R.string.tab_tracks)) },
                        label = { Text(stringResource(R.string.tab_tracks)) }
                    )
                    NavigationRailItem(
                        selected = selectedTab == MainNavTab.PLAYLISTS,
                        onClick = { viewModel.selectTab(MainNavTab.PLAYLISTS) },
                        icon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = stringResource(R.string.tab_playlists)) },
                        label = { Text(stringResource(R.string.tab_playlists)) }
                    )
                    NavigationRailItem(
                        selected = selectedTab == MainNavTab.ARTISTS_ALBUMS,
                        onClick = { viewModel.selectTab(MainNavTab.ARTISTS_ALBUMS) },
                        icon = { Icon(Icons.Rounded.Album, contentDescription = stringResource(R.string.tab_albums)) },
                        label = { Text(stringResource(R.string.tab_albums)) }
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f)
            ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
            AnimatedContent(
                targetState = settingsOpen,
                transitionSpec = {
                    SonaMotion.sharedAxisX(forward = targetState, expressive = expressiveAnimations)
                },
                label = "SettingsOverlayTransition"
            ) { isSettingsOpen ->
            if (isSettingsOpen) {
                SettingsScreen(
                    settings = settings,
                    allSongs = rawSongs,
                    analysisState = analysis,
                    canAnalyze = canAnalyze,
                    onClose = { settingsOpen = false },
                    onUpdateDefaultAutomixMode = { viewModel.updateDefaultAutomixMode(it) },
                    onUpdateTransitionDuration = { viewModel.updateTransitionDuration(it) },
                    onUpdateAutomixPlaylistSize = { viewModel.updateAutomixPlaylistSize(it) },
                    onUpdateHarmonicMixingStrict = { viewModel.updateHarmonicMixingStrict(it) },
                    onUpdateAvoidVocalClash = { viewModel.updateAvoidVocalClash(it) },
                    onUpdateEnergyMatching = { viewModel.updateEnergyMatching(it) },
                    onUpdateTransitionStylePreset = { viewModel.updateTransitionStylePreset(it) },
                    onUpdateMaxTempoShiftPercent = { viewModel.updateMaxTempoShiftPercent(it) },
                    onUpdateQuantizeTransitionsToBars = { viewModel.updateQuantizeTransitionsToBars(it) },
                    onUpdateAllowAutoMidMix = { viewModel.updateAllowAutoMidMix(it) },
                    onUpdateMinAutoTransitionPlaySeconds = { viewModel.updateMinAutoTransitionPlaySeconds(it) },
                    onUpdateMaxIntroSkipSeconds = { viewModel.updateMaxIntroSkipSeconds(it) },
                    onUpdateAvoidRepeatArtists = { viewModel.updateAvoidRepeatArtists(it) },
                    onUpdateQueueBalance = { viewModel.updateQueueBalance(it) },
                    onUpdateTimbreMatching = { viewModel.updateTimbreMatching(it) },
                    onUpdateTransitionLoudnessMatching = { viewModel.updateTransitionLoudnessMatching(it) },
                    onUpdateVocalDuckingEnabled = { viewModel.updateVocalDuckingEnabled(it) },
                    onUpdateAvoidRepeatedTransitionTools = { viewModel.updateAvoidRepeatedTransitionTools(it) },
                    onUpdateManualSkipStyle = { viewModel.updateManualSkipStyle(it) },
                    onUpdateShowTransitionBadges = { viewModel.updateShowTransitionBadges(it) },
                    onUpdateAutoAnalyzeOnChargingIdle = { viewModel.updateAutoAnalyzeOnChargingIdle(it) },
                    onToggleFolderBlacklist = { path, blacklisted -> viewModel.toggleFolderBlacklist(path, blacklisted) },
                    onUpdateMinTrackDurationSeconds = { viewModel.updateMinTrackDurationSeconds(it) },
                    onUpdateArtistSeparators = { viewModel.updateArtistSeparators(it) },
                    onUpdateGaplessPlayback = { viewModel.updateGaplessPlayback(it) },
                    onUpdateAudioFocusDucking = { viewModel.updateAudioFocusDucking(it) },
                    onUpdatePauseOnHeadsetDisconnect = { viewModel.updatePauseOnHeadsetDisconnect(it) },
                    onUpdateSkipSilence = { viewModel.updateSkipSilence(it) },
                    onUpdateStandardCrossfadeSeconds = { viewModel.updateStandardCrossfadeSeconds(it) },
                    onUpdateReplayGainMode = { viewModel.updateReplayGainMode(it) },
                    onUpdateReplayGainPreampDb = { viewModel.updateReplayGainPreampDb(it) },
                    onUpdateEqEnabled = { viewModel.updateEqEnabled(it) },
                    onUpdateEqPreset = { viewModel.updateEqPreset(it) },
                    onUpdateEqBand = { index, gain -> viewModel.updateEqBand(index, gain) },
                    onUpdateBassBoostPercent = { viewModel.updateBassBoostPercent(it) },
                    onUpdateVirtualizerPercent = { viewModel.updateVirtualizerPercent(it) },
                    onUpdateChannelBalance = { viewModel.updateChannelBalance(it) },
                    onUpdateForceMono = { viewModel.updateForceMono(it) },
                    onUpdateScrobbleBroadcasts = { viewModel.updateScrobbleBroadcasts(it) },
                    sleepTimerState = playerState.sleepTimer,
                    onOpenSleepTimer = { showSleepTimerSheet = true },
                    onOpenSystemEqualizer = {
                        com.sona.player.playback.launchSystemEqualizer(context, viewModel.audioSessionId)
                    },
                    onUpdateThemeMode = { viewModel.updateThemeMode(it) },
                    onUpdateAmoledDarkMode = { viewModel.updateAmoledDarkMode(it) },
                    onUpdateUseDynamicMonet = { viewModel.updateUseDynamicMonet(it) },
                    onUpdateUseArtworkPalette = { viewModel.updateUseArtworkPalette(it) },
                    onUpdateShowPlayerDiagnostics = { viewModel.updateShowPlayerDiagnostics(it) },
                    onUpdateExpressiveAnimations = { viewModel.updateExpressiveAnimations(it) },
                    onUpdatePlayerCoverLayout = { viewModel.updatePlayerCoverLayout(it) },
                    onUpdatePlayerCoverMotion = { viewModel.updatePlayerCoverMotion(it) },
                    onUpdatePlayerBackdropStyle = { viewModel.updatePlayerBackdropStyle(it) },
                    onUpdatePlayerProgressStyle = { viewModel.updatePlayerProgressStyle(it) },
                    onUpdateLyricsAnimationStyle = { viewModel.updateLyricsAnimationStyle(it) },
                    onUpdateFetchOnlineLyrics = { viewModel.updateFetchOnlineLyrics(it) },
                    onUpdateLyricsWifiOnly = { viewModel.updateLyricsWifiOnly(it) },
                    onResetSettings = { viewModel.resetSettings() },
                    onStartAnalysis = { force -> viewModel.startLibraryAnalysis(force) },
                    onCancelAnalysis = { viewModel.cancelLibraryAnalysis() },
                    context = context,
                    notificationPermissionLauncher = notificationPermission
                )
            } else {
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = { SonaMotion.fadeThrough(expressiveAnimations) },
                    label = "MainTabTransition"
                ) { tab ->
                when (tab) {
                MainNavTab.HOME -> {
                    when (uiState) {
                        is LibraryUiState.PermissionRequired,
                        is LibraryUiState.Loading,
                        is LibraryUiState.Empty -> {
                            LibraryStateNotice(
                                state = uiState,
                                onRequestPermission = onRequestPermission
                            )
                        }
                        is LibraryUiState.Success -> {
                            HomeScreen(
                                allSongs = (uiState as? LibraryUiState.Success)?.songs ?: rawSongs,
                                currentSong = playerState.currentSong,
                                isPlaying = playerState.isPlaying,
                                favoriteSongs = favoriteSongs,
                                recentlyAddedSongs = recentlyAddedSongs,
                                mostPlayedSongs = mostPlayedSongs,
                                albums = albums,
                                artists = artists,
                                isAutomixEnabled = playerState.automix.isEnabled,
                                onPlaySong = { viewModel.playSong(it) },
                                onPlayAll = { songs, shuffle -> viewModel.playAll(songs, shuffle) },
                                onTogglePlayPause = { viewModel.togglePlayPause() },
                                onOpenNowPlaying = { isNowPlayingExpanded = true },
                                onQuickAutomix = { viewModel.playQuickAutomix() },
                                onOpenTrackOptions = { viewModel.openTrackOptions(it) },
                                onOpenAlbum = { album ->
                                    viewModel.openAlbumDetail(album)
                                    viewModel.selectTab(MainNavTab.ARTISTS_ALBUMS)
                                },
                                onOpenArtist = { artist ->
                                    viewModel.openArtistDetail(artist)
                                    viewModel.selectTab(MainNavTab.ARTISTS_ALBUMS)
                                },
                                onNavigateToTab = { viewModel.selectTab(it) },
                                onSeeAllRecentlyAdded = {
                                    viewModel.setSortOrder(SortOrder.DATE_ADDED_DESC)
                                    viewModel.selectTab(MainNavTab.TRACKS)
                                },
                                onSeeAllMostPlayed = {
                                    viewModel.openMostPlayedView()
                                    viewModel.selectTab(MainNavTab.PLAYLISTS)
                                },
                                onOpenSettings = { settingsOpen = true },
                                analysisState = analysis,
                                analyzedTrackCount = analyzedTrackCount,
                                showAnalysisBanner = !settings.dismissedAnalysisBanner,
                                onStartAnalysis = {
                                    forceAnalysis = false
                                    if (Build.VERSION.SDK_INT >= 33 &&
                                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        viewModel.startLibraryAnalysis(false)
                                    }
                                },
                                onCancelAnalysis = { viewModel.cancelLibraryAnalysis() },
                                onDismissAnalysisBanner = { viewModel.updateDismissedAnalysisBanner(true) }
                            )
                        }
                    }
                }
                MainNavTab.TRACKS -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Search Bar
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = viewModel::onSearchQueryChanged,
                            placeholder = { Text(stringResource(R.string.search_placeholder)) },
                            leadingIcon = {
                                Icon(imageVector = Icons.Rounded.Search, contentDescription = stringResource(R.string.action_search))
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                                        Icon(imageVector = Icons.Rounded.Clear, contentDescription = stringResource(R.string.action_clear))
                                    }
                                }
                            },
                            shape = CircleShape,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        )

                        // Analysis-powered BPM / Energy / Key Filter Chips
                        var bpmMenuOpen by remember { mutableStateOf(false) }
                        var energyMenuOpen by remember { mutableStateOf(false) }
                        var keyMenuOpen by remember { mutableStateOf(false) }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp)
                        ) {
                            item {
                                Box {
                                    FilterChip(
                                        selected = trackFilter.bpm != BpmFilter.ALL,
                                        onClick = { bpmMenuOpen = true },
                                        label = {
                                            Text(
                                                if (trackFilter.bpm == BpmFilter.ALL) stringResource(R.string.filter_bpm_label)
                                                else stringResource(trackFilter.bpm.labelRes)
                                            )
                                        }
                                    )
                                    DropdownMenu(
                                        expanded = bpmMenuOpen,
                                        onDismissRequest = { bpmMenuOpen = false }
                                    ) {
                                        BpmFilter.entries.forEach { option ->
                                            DropdownMenuItem(
                                                text = { Text(stringResource(option.labelRes)) },
                                                trailingIcon = {
                                                    if (trackFilter.bpm == option) {
                                                        Icon(Icons.Rounded.Check, contentDescription = null)
                                                    }
                                                },
                                                onClick = {
                                                    viewModel.setBpmFilter(option)
                                                    bpmMenuOpen = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            item {
                                Box {
                                    FilterChip(
                                        selected = trackFilter.energy != EnergyFilter.ALL,
                                        onClick = { energyMenuOpen = true },
                                        label = {
                                            Text(
                                                if (trackFilter.energy == EnergyFilter.ALL) stringResource(R.string.filter_energy_label)
                                                else stringResource(trackFilter.energy.labelRes)
                                            )
                                        }
                                    )
                                    DropdownMenu(
                                        expanded = energyMenuOpen,
                                        onDismissRequest = { energyMenuOpen = false }
                                    ) {
                                        EnergyFilter.entries.forEach { option ->
                                            DropdownMenuItem(
                                                text = { Text(stringResource(option.labelRes)) },
                                                trailingIcon = {
                                                    if (trackFilter.energy == option) {
                                                        Icon(Icons.Rounded.Check, contentDescription = null)
                                                    }
                                                },
                                                onClick = {
                                                    viewModel.setEnergyFilter(option)
                                                    energyMenuOpen = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            if (availableCamelotKeys.isNotEmpty()) {
                                item {
                                    Box {
                                        FilterChip(
                                            selected = trackFilter.camelotKey != null,
                                            onClick = { keyMenuOpen = true },
                                            label = {
                                                Text(
                                                    trackFilter.camelotKey ?: stringResource(R.string.filter_key_label)
                                                )
                                            }
                                        )
                                        DropdownMenu(
                                            expanded = keyMenuOpen,
                                            onDismissRequest = { keyMenuOpen = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.filter_all)) },
                                                trailingIcon = {
                                                    if (trackFilter.camelotKey == null) {
                                                        Icon(Icons.Rounded.Check, contentDescription = null)
                                                    }
                                                },
                                                onClick = {
                                                    viewModel.setCamelotKeyFilter(null)
                                                    keyMenuOpen = false
                                                }
                                            )
                                            availableCamelotKeys.forEach { key ->
                                                DropdownMenuItem(
                                                    text = { Text(key) },
                                                    trailingIcon = {
                                                        if (trackFilter.camelotKey == key) {
                                                            Icon(Icons.Rounded.Check, contentDescription = null)
                                                        }
                                                    },
                                                    onClick = {
                                                        viewModel.setCamelotKeyFilter(key)
                                                        keyMenuOpen = false
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            if (trackFilter.isActive) {
                                item {
                                    FilterChip(
                                        selected = false,
                                        onClick = { viewModel.clearTrackFilters() },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        label = { Text(stringResource(R.string.filter_clear)) }
                                    )
                                }
                            }
                        }

                        // Content body
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .weight(1f)
                        ) {
                            when (val state = uiState) {
                                is LibraryUiState.PermissionRequired,
                                is LibraryUiState.Loading,
                                is LibraryUiState.Empty -> {
                                    LibraryStateNotice(
                                        state = state,
                                        onRequestPermission = onRequestPermission
                                    )
                                }
                                is LibraryUiState.Success -> {
                                    if (state.songs.isEmpty() && (searchQuery.isNotBlank() || trackFilter.isActive)) {
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    text = stringResource(R.string.tracks_filtered_empty),
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(bottom = 12.dp)
                                                )
                                                FilledTonalButton(
                                                    onClick = {
                                                        viewModel.onSearchQueryChanged("")
                                                        viewModel.clearTrackFilters()
                                                    }
                                                ) {
                                                    Text(stringResource(R.string.filter_clear))
                                                }
                                            }
                                        }
                                    } else {
                                        LazyColumn(
                                            contentPadding = PaddingValues(bottom = 16.dp)
                                        ) {
                                            items(
                                                items = state.songs,
                                                key = { it.id }
                                            ) { song ->
                                                SongListItem(
                                                    song = song,
                                                    isSelected = playerState.currentSong?.id == song.id,
                                                    isPlaying = playerState.isPlaying && playerState.currentSong?.id == song.id,
                                                    onClick = { viewModel.playSong(song) },
                                                    onOptionsClick = { viewModel.openTrackOptions(song) },
                                                    modifier = Modifier.animateItem()
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                MainNavTab.PLAYLISTS -> {
                    PlaylistsTabScreen(
                        currentView = playlistViewTarget,
                        playlists = playlists,
                        favoriteSongs = favoriteSongs,
                        recentlyAddedSongs = recentlyAddedSongs,
                        mostPlayedSongs = mostPlayedSongs,
                        recentlyPlayedSongs = recentlyPlayedSongs,
                        neverPlayedSongs = neverPlayedSongs,
                        automixSets = automixSets,
                        generatingAutomixVibes = generatingAutomixVibes,
                        currentPlayingSongId = playerState.currentSong?.id,
                        isPlaying = playerState.isPlaying,
                        onOpenFavorites = { viewModel.openFavoritesView() },
                        onOpenRecentlyAdded = { viewModel.openRecentlyAddedView() },
                        onOpenMostPlayed = { viewModel.openMostPlayedView() },
                        onOpenRecentlyPlayed = { viewModel.openRecentlyPlayedView() },
                        onOpenNeverPlayed = { viewModel.openNeverPlayedView() },
                        onOpenAutomixSet = { viewModel.openAutomixSet(it) },
                        onPlayAutomixSet = { vibe, songs -> viewModel.playAutomixSet(vibe, songs) },
                        onRefreshAutomixSet = { viewModel.refreshAutomixSet(it) },
                        onSaveAutomixSetAsPlaylist = { vibe, songs ->
                            val defaultName = context.getString(vibe.titleRes)
                            viewModel.saveSmartMixAsPlaylist(
                                name = defaultName,
                                smartType = vibe.id,
                                songs = songs
                            )
                            scope.launch {
                                snackbarHostState.showSnackbar(context.getString(R.string.smart_mix_saved_toast))
                            }
                        },
                        onOpenCustomPlaylist = { viewModel.openCustomPlaylist(it) },
                        onBackToRoot = { viewModel.closePlaylistSubView() },
                        onCreatePlaylistClick = { viewModel.openCreatePlaylist() },
                        onImportM3uClick = {
                            importM3uLauncher.launch(arrayOf("audio/x-mpegurl", "audio/mpegurl", "application/vnd.apple.mpegurl", "*/*"))
                        },
                        onExportPlaylistM3u = { playlist ->
                            playlistToExport = playlist
                            val safeName = playlist.name.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_").trim().ifBlank { "playlist" }
                            exportM3uLauncher.launch("$safeName.m3u8")
                        },
                        onDeletePlaylist = { viewModel.deletePlaylist(it) },
                        onPlaySong = { song, list -> viewModel.playSongFromList(song, list) },
                        onPlayAll = { list -> viewModel.playAll(list, shuffle = false) },
                        onShuffleAll = { list -> viewModel.playAll(list, shuffle = true) },
                        onTrackOptionsClick = { viewModel.openTrackOptions(it) },
                        onRemoveFromPlaylist = { playlist, song -> viewModel.removeTrackFromPlaylist(playlist, song) },
                        analysisProvider = { viewModel.getCachedAnalysis(it) },
                        onPlayCustomPlaylist = { playlist, songs, startIndex, shuffle ->
                            viewModel.playCustomPlaylist(playlist, songs, startIndex, shuffle)
                        },
                        onUpdatePlaylistAutomixSettings = { playlist, mode, durationSec ->
                            viewModel.updatePlaylistAutomixSettings(playlist, mode, durationSec)
                        },
                        onSavePlaylistTransition = { playlist, override ->
                            viewModel.savePlaylistTransition(playlist, override)
                        },
                        onReorderPlaylistTrack = { playlist, fromIndex, toIndex ->
                            viewModel.reorderPlaylistTrack(playlist, fromIndex, toIndex)
                        },
                        currentPositionMs = playerState.currentPositionMs,
                        onPreviewTransition = { from, to, override, mode ->
                            viewModel.previewTransition(from, to, override, mode)
                        },
                        onStopTransitionPreview = { viewModel.stopTransitionPreview() },
                        onPreviewMuteChange = { muteOut, muteIn -> viewModel.setPreviewMute(muteOut, muteIn) }
                    )
                }
                MainNavTab.ARTISTS_ALBUMS -> {
                    ArtistsAlbumsTabScreen(
                        currentView = artistAlbumViewTarget,
                        albums = albums,
                        artists = artists,
                        folders = folders,
                        currentPlayingSongId = playerState.currentSong?.id,
                        isPlaying = playerState.isPlaying,
                        onSelectAlbum = { viewModel.openAlbumDetail(it) },
                        onSelectArtist = { viewModel.openArtistDetail(it) },
                        onSelectFolder = { viewModel.openFolderDetail(it) },
                        onBackToRoot = { viewModel.closeArtistAlbumSubView() },
                        onPlaySong = { song, list -> viewModel.playSongFromList(song, list) },
                        onPlayAll = { list -> viewModel.playAll(list, shuffle = false) },
                        onShuffleAll = { list -> viewModel.playAll(list, shuffle = true) },
                        onTrackOptionsClick = { viewModel.openTrackOptions(it) }
                    )
                }
                }
            }
            }
            }
            if (useNavRail && !settingsOpen) {
                MiniPlayer(
                    song = playerState.currentSong,
                    isPlaying = playerState.isPlaying,
                    progress = miniPlayerProgress,
                    automixState = playerState.automix,
                    onPlayPauseClick = { viewModel.togglePlayPause() },
                    onNextClick = { viewModel.skipToNext() },
                    onPreviousClick = { viewModel.skipToPrevious() },
                    onClick = { isNowPlayingExpanded = true }
                )
            }
            }
        }
    }
}

    // Modal Bottom Sheet: Track Options
    trackForOptions?.let { song ->
        TrackOptionsMenuSheet(
            song = song,
            isFavorite = favorites.contains(song.id),
            onDismiss = {
                trackOptionsFromNowPlaying = false
                viewModel.closeTrackOptions()
            },
            onStartSmartMix = {
                viewModel.startSmartMix(song)
                scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.snackbar_smart_mix_started)) }
            },
            onPlayNext = {
                viewModel.playNext(song)
                scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.snackbar_playing_next)) }
            },
            onAddToQueue = {
                viewModel.addToQueue(song)
                scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.snackbar_added_to_queue)) }
            },
            onToggleFavorite = { viewModel.toggleFavorite(song.id) },
            onAddToPlaylist = { viewModel.openAddToPlaylist(song) },
            onShowDetails = { viewModel.showTrackDetails(context, song) },
            onShare = { shareSong(song) },
            onDelete = { viewModel.requestDeleteTrack(song) },
            onGoToAlbum = {
                if (viewModel.openAlbumByName(song.album)) {
                    isNowPlayingExpanded = false
                }
            },
            onGoToArtist = {
                if (viewModel.openArtistByName(song.artist)) {
                    isNowPlayingExpanded = false
                }
            },
            playbackSpeed = playerState.playbackSpeed,
            sleepTimerState = playerState.sleepTimer,
            onOpenPlaybackSpeed = if (trackOptionsFromNowPlaying) ({ showSpeedDialog = true }) else null,
            onOpenSleepTimer = if (trackOptionsFromNowPlaying) ({ showSleepTimerSheet = true }) else null,
            onOpenSystemEqualizer = if (trackOptionsFromNowPlaying) ({
                com.sona.player.playback.launchSystemEqualizer(context, viewModel.audioSessionId)
            }) else null
        )
    }

    // Dialog: Track Technical Details
    trackDetails?.let { details ->
        val automix = playerState.automix.analyzedTracks[details.songId]
            ?: playerState.automix.currentAnalysis?.takeIf { it.songId == details.songId }
            ?: viewModel.getCachedAnalysis(details.songId)
        TrackDetailsDialog(
            details = details,
            automixAnalysis = automix,
            onDismiss = { viewModel.closeTrackDetails() }
        )
    }

    // Dialog: Add to Playlist
    trackForAddToPlaylist?.let { song ->
        AddToPlaylistDialog(
            song = song,
            playlists = playlists,
            onSelectPlaylist = { playlist ->
                viewModel.addTrackToPlaylist(playlist, song)
                scope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.snackbar_added_to_playlist, playlist.name))
                }
            },
            onCreateNewPlaylistClick = { viewModel.openCreatePlaylist() },
            onDismiss = { viewModel.closeAddToPlaylist() }
        )
    }

    // Dialog: Create Playlist
    if (showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onConfirm = { name -> viewModel.createPlaylist(name) },
            onDismiss = { viewModel.closeCreatePlaylist() }
        )
    }

    // Dialog: Confirm Track Delete
    trackToDelete?.let { song ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.delete_track_dialog_title),
            message = stringResource(R.string.delete_track_dialog_message, song.title),
            onConfirm = {
                onDeleteSong(song)
                viewModel.closeDeleteTrack()
            },
            onDismiss = { viewModel.closeDeleteTrack() }
        )
    }

    // Full Screen Now Playing Overlay
    AnimatedVisibility(
        visible = isNowPlayingExpanded,
        enter = slideInVertically(
            animationSpec = SonaMotion.defaultSpatial(expressive = false),
            initialOffsetY = { it }
        ) + fadeIn(tween(200)),
        exit = slideOutVertically(
            animationSpec = SonaMotion.fastSpatial(false),
            targetOffsetY = { it }
        ) + fadeOut(tween(160))
    ) {
        val currentSong = playerState.currentSong
        NowPlayingScreen(
            song = currentSong,
            isPlaying = playerState.isPlaying,
            currentPositionMs = playerState.currentPositionMs,
            durationMs = playerState.durationMs,
            isShuffle = playerState.isShuffleEnabled,
            shuffleMode = playerState.shuffleMode,
            repeatMode = playerState.repeatMode,
            playbackSpeed = playerState.playbackSpeed,
            onPlaybackSpeedChange = { viewModel.setPlaybackSpeed(it) },
            preservePitch = playerState.preservePitch,
            onPreservePitchChange = { viewModel.setPreservePitch(it) },
            sleepTimerState = playerState.sleepTimer,
            onSleepTimerClick = { showSleepTimerSheet = true },
            onSystemEqualizerClick = {
                com.sona.player.playback.launchSystemEqualizer(context, viewModel.audioSessionId)
            },
            queue = playerState.currentQueue,
            currentIndex = playerState.currentIndex,
            automixState = playerState.automix,
            smartQueueUpdatedAtMs = playerState.smartQueueUpdatedAtMs,
            showDiagnostics = settings.showPlayerDiagnostics,
            showTransitionBadges = settings.showTransitionBadges,
            coverLayout = settings.playerCoverLayout,
            coverMotion = settings.playerCoverMotion,
            backdropStyle = settings.playerBackdropStyle,
            progressStyle = settings.playerProgressStyle,
            lyricsAnimationStyle = settings.lyricsAnimationStyle,
            isFavorite = currentSong != null && favorites.contains(currentSong.id),
            onToggleFavorite = { currentSong?.let { viewModel.toggleFavorite(it.id) } },
            onMoreClick = {
                currentSong?.let {
                    trackOptionsFromNowPlaying = true
                    viewModel.openTrackOptions(it)
                }
            },
            onShareClick = { currentSong?.let { shareSong(it) } },
            onPlayPauseClick = { viewModel.togglePlayPause() },
            onNextClick = { viewModel.skipToNext() },
            onPreviousClick = { viewModel.skipToPrevious() },
            onShuffleClick = { viewModel.toggleShuffle() },
            onRepeatClick = { viewModel.toggleRepeat() },
            onAutomixClick = { viewModel.toggleAutomix() },
            onSelectAutomixMode = { viewModel.setAutomixMode(it) },
            onSelectShuffleMode = { viewModel.setShuffleMode(it) },
            onArtistAlbumClick = {
                currentSong?.let { song ->
                    if (viewModel.openAlbumByName(song.album) || viewModel.openArtistByName(song.artist)) {
                        isNowPlayingExpanded = false
                    }
                }
            },
            onQueueItemClick = { viewModel.skipToQueueIndex(it) },
            onMoveQueueItem = { from, to -> viewModel.moveQueueItem(from, to) },
            onRemoveQueueItem = { viewModel.removeFromQueue(it) },
            onSeek = { viewModel.seekTo(it) },
            onDismiss = { isNowPlayingExpanded = false },
            lyrics = currentLyrics,
            isLyricsLoading = isLyricsLoading,
            onLyricsOffsetChange = { viewModel.updateLyricsOffset(it) },
            onResetLyricsOffset = { viewModel.resetLyricsOffset() },
            onSearchOnlineLyrics = { viewModel.searchOnlineLyrics(it) },
            onApplyManualLyrics = { viewModel.applyManualLyrics(it) },
            onSaveQueueAsPlaylist = {
                val song = playerState.currentSong
                val queue = playerState.currentQueue
                if (song != null && queue.isNotEmpty()) {
                    val name = context.getString(R.string.smart_mix_for_track, song.title)
                    viewModel.saveSmartMixAsPlaylist(
                        name = name,
                        smartType = "SEED",
                        seedSongId = song.id,
                        songs = queue
                    )
                    scope.launch {
                        snackbarHostState.showSnackbar(context.getString(R.string.smart_mix_saved_toast))
                    }
                }
            }
        )
    }

    if (showSleepTimerSheet) {
        com.sona.player.ui.components.SleepTimerSheet(
            state = playerState.sleepTimer,
            onStartMinutes = { viewModel.startSleepTimer(it) },
            onToggleStopAfterTrack = { viewModel.setSleepTimerStopAfterTrack(it) },
            onCancel = { viewModel.cancelSleepTimer() },
            onDismiss = { showSleepTimerSheet = false }
        )
    }

    if (showSpeedDialog) {
        val speed = playerState.playbackSpeed
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.playback_speed_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "%.2fx".format(speed),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0.75f, 0.9f, 1.0f, 1.1f, 1.25f, 1.5f).forEach { preset ->
                            androidx.compose.material3.FilterChip(
                                selected = kotlin.math.abs(speed - preset) < 0.02f,
                                onClick = { viewModel.setPlaybackSpeed(preset) },
                                label = { Text("${preset}x") }
                            )
                        }
                    }
                    androidx.compose.material3.Slider(
                        value = speed.coerceIn(0.5f, 2.0f),
                        onValueChange = { viewModel.setPlaybackSpeed(it) },
                        valueRange = 0.5f..2.0f
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.tempo_preserve_pitch),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        androidx.compose.material3.Switch(
                            checked = playerState.preservePitch,
                            onCheckedChange = { viewModel.setPreservePitch(it) }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) {
                    Text(stringResource(R.string.action_done))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    viewModel.setPlaybackSpeed(1.0f)
                    showSpeedDialog = false
                }) {
                    Text(stringResource(R.string.action_reset))
                }
            }
        )
    }
}

@Composable
fun SongListItem(
    song: Song,
    isSelected: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onOptionsClick: (() -> Unit)? = null
) {
    Surface(
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (song.albumArtUri != null) {
                    AsyncImage(
                        model = song.albumArtUri,
                        contentDescription = stringResource(R.string.content_desc_album_art),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(50.dp)
                    )
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(50.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${song.artist} • ${song.formattedDuration}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (onOptionsClick != null) {
                IconButton(onClick = onOptionsClick) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.action_more_options),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryStateNotice(
    state: LibraryUiState,
    onRequestPermission: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        when (state) {
            is LibraryUiState.PermissionRequired -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.permission_required_message),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.permission_required_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(onClick = onRequestPermission) {
                        Text(stringResource(R.string.permission_grant_button))
                    }
                }
            }
            is LibraryUiState.Loading -> {
                CircularProgressIndicator()
            }
            is LibraryUiState.Empty -> {
                Text(
                    text = stringResource(R.string.no_audio_files_found),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            is LibraryUiState.Success -> Unit
        }
    }
}
