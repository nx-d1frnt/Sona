package com.sona.player.ui.main

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sona.player.analysis.LibraryAnalysisState
import com.sona.player.automix.AutomixMode
import com.sona.player.automix.AutomixVibe
import com.sona.player.automix.CustomTransitionOverride
import com.sona.player.automix.PlaylistPlaybackConfig
import com.sona.player.automix.ShuffleMode
import com.sona.player.automix.automixPreferences
import com.sona.player.automix.SmartMixGenerator
import com.sona.player.automix.TrackAnalysis
import com.sona.player.data.model.Album
import com.sona.player.data.model.Artist
import com.sona.player.data.model.BpmFilter
import com.sona.player.data.model.EnergyFilter
import com.sona.player.data.model.LibraryTrackFilter
import com.sona.player.data.model.Playlist
import com.sona.player.data.model.Song
import com.sona.player.data.model.SortOrder
import com.sona.player.data.model.TrackAudioDetails
import com.sona.player.data.model.TrackOrdering
import com.sona.player.data.playlist.M3uPlaylistCodec
import com.sona.player.data.repository.AudioRepository
import com.sona.player.data.repository.LyricsAnimationStyle
import com.sona.player.data.repository.PlayerBackdropStyle
import com.sona.player.data.repository.PlayerCoverLayout
import com.sona.player.data.repository.PlayerCoverMotion
import com.sona.player.data.repository.PlayerProgressStyle
import com.sona.player.data.repository.SettingsRepository
import com.sona.player.data.repository.ThemeMode
import com.sona.player.data.repository.UserLibraryRepository
import com.sona.player.data.repository.UserSettings
import com.sona.player.playback.MusicPlayerManager
import com.sona.player.playback.PlayerState
import com.sona.player.lyrics.model.TrackLyrics
import com.sona.player.lyrics.network.LrclibResponse
import com.sona.player.lyrics.repository.LyricsRepository
import com.sona.player.ui.components.ArtistAlbumViewTarget
import com.sona.player.ui.components.FolderEntry
import com.sona.player.ui.components.PlaylistViewTarget
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface LibraryUiState {
    data object Loading : LibraryUiState
    data class Success(val songs: List<Song>) : LibraryUiState
    data object Empty : LibraryUiState
    data object PermissionRequired : LibraryUiState
}

enum class MainNavTab {
    HOME,
    TRACKS,
    PLAYLISTS,
    ARTISTS_ALBUMS
}

internal fun analysisRefreshKey(state: LibraryAnalysisState): Pair<Boolean, Int> =
    state.running to if (state.running) state.completed / 25 else state.completed

class MainViewModel(
    private val repository: AudioRepository,
    private val userLibraryRepository: UserLibraryRepository,
    private val playerManager: MusicPlayerManager,
    private val settingsRepository: SettingsRepository,
    private val lyricsRepository: LyricsRepository
) : ViewModel() {

    val settings: StateFlow<UserSettings> = settingsRepository.settings

    val playerState: StateFlow<PlayerState> = playerManager.playerState

    // Active lyrics song switches at 50% midpoint of Automix transitions
    val activeLyricsSong: StateFlow<Song?> = playerState.map { state ->
        if (state.automix.isTransitioning && state.automix.transitionProgress >= 0.5f && state.automix.transitionTargetSong != null) {
            state.automix.transitionTargetSong
        } else {
            state.currentSong
        }
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _currentLyrics = MutableStateFlow<TrackLyrics?>(null)
    val currentLyrics: StateFlow<TrackLyrics?> = _currentLyrics.asStateFlow()

    private val _isLyricsLoading = MutableStateFlow(false)
    val isLyricsLoading: StateFlow<Boolean> = _isLyricsLoading.asStateFlow()

    init {
        viewModelScope.launch {
            activeLyricsSong.collect { song ->
                if (song == null) {
                    _currentLyrics.value = null
                    _isLyricsLoading.value = false
                } else {
                    _isLyricsLoading.value = true
                    try {
                        _currentLyrics.value = lyricsRepository.getLyricsForSong(song)
                    } catch (_: Exception) {
                        _currentLyrics.value = null
                    } finally {
                        _isLyricsLoading.value = false
                    }
                }
            }
        }
    }

    private val _rawSongs = MutableStateFlow<List<Song>>(emptyList())
    val rawSongs: StateFlow<List<Song>> = _rawSongs.asStateFlow()

    // Songs filtered by blacklisted folders and minimum track duration
    val activeSongs: StateFlow<List<Song>> = combine(_rawSongs, settings) { songs, userSettings ->
        val blacklisted = userSettings.blacklistedFolders
        val minDurationMs = userSettings.minTrackDurationSeconds * 1000L
        songs.filter { song ->
            val meetsDuration = minDurationMs <= 0L || song.durationMs >= minDurationMs
            val path = song.filePath
            val notBlacklisted = blacklisted.isEmpty() || path.isBlank() ||
                blacklisted.none { folder -> path == folder || path.startsWith("$folder/") }
            meetsDuration && notBlacklisted
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery = _searchQuery.asStateFlow()

    private val _sortOrder = MutableStateFlow(SortOrder.TITLE_ASC)
    val sortOrder: StateFlow<SortOrder> = _sortOrder.asStateFlow()

    private val _trackFilter = MutableStateFlow(LibraryTrackFilter())
    val trackFilter: StateFlow<LibraryTrackFilter> = _trackFilter.asStateFlow()

    private val analysisRefreshTrigger: Flow<Pair<Boolean, Int>> = playerManager.libraryAnalysis
        .map(::analysisRefreshKey)
        .distinctUntilChanged()

    val availableCamelotKeys: StateFlow<List<String>> = combine(
        activeSongs,
        analysisRefreshTrigger
    ) { songs, _ ->
        songs.mapNotNull { playerManager.getCachedAnalysis(it.id)?.musicalKey }
            .distinctBy { it.camelotLabel }
            .sortedWith(compareBy({ it.camelotNumber }, { it.minor }))
            .map { it.camelotLabel }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val analyzedTrackCount: StateFlow<Int> = combine(
        activeSongs,
        analysisRefreshTrigger
    ) { songs, _ ->
        songs.count { playerManager.getCachedAnalysis(it.id) != null }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _selectedTab = MutableStateFlow(MainNavTab.HOME)
    val selectedTab: StateFlow<MainNavTab> = _selectedTab.asStateFlow()

    private val _playlistViewTarget = MutableStateFlow<PlaylistViewTarget>(PlaylistViewTarget.Root)
    val playlistViewTarget: StateFlow<PlaylistViewTarget> = _playlistViewTarget.asStateFlow()

    private val _artistAlbumViewTarget = MutableStateFlow<ArtistAlbumViewTarget>(ArtistAlbumViewTarget.Root)
    val artistAlbumViewTarget: StateFlow<ArtistAlbumViewTarget> = _artistAlbumViewTarget.asStateFlow()

    // Dialog & Sheet States
    private val _trackForOptions = MutableStateFlow<Song?>(null)
    val trackForOptions: StateFlow<Song?> = _trackForOptions.asStateFlow()

    private val _trackDetails = MutableStateFlow<TrackAudioDetails?>(null)
    val trackDetails: StateFlow<TrackAudioDetails?> = _trackDetails.asStateFlow()

    private val _trackForAddToPlaylist = MutableStateFlow<Song?>(null)
    val trackForAddToPlaylist: StateFlow<Song?> = _trackForAddToPlaylist.asStateFlow()

    private val _showCreatePlaylistDialog = MutableStateFlow(false)
    val showCreatePlaylistDialog: StateFlow<Boolean> = _showCreatePlaylistDialog.asStateFlow()

    private val _trackToDelete = MutableStateFlow<Song?>(null)
    val trackToDelete: StateFlow<Song?> = _trackToDelete.asStateFlow()

    // Repository flows
    val favorites: StateFlow<Set<Long>> = userLibraryRepository.favorites
    val playlists: StateFlow<List<Playlist>> = userLibraryRepository.playlists
    val playStats: StateFlow<Map<Long, Int>> = userLibraryRepository.playStats
    val recentlyPlayedIds: StateFlow<List<Long>> = userLibraryRepository.recentlyPlayedIds

    private val _isLoading = MutableStateFlow(true)
    private val _hasPermission = MutableStateFlow(false)

    // Main sorted and filtered song list
    @Suppress("UNCHECKED_CAST")
    val uiState: StateFlow<LibraryUiState> = combine(
        activeSongs,
        _searchQuery,
        _sortOrder,
        _trackFilter,
        analysisRefreshTrigger,
        _isLoading,
        _hasPermission
    ) { args ->
        val songs = args[0] as List<Song>
        val query = args[1] as String
        val sort = args[2] as SortOrder
        val filter = args[3] as LibraryTrackFilter
        val loading = args[5] as Boolean
        val hasPermission = args[6] as Boolean
        when {
            !hasPermission -> LibraryUiState.PermissionRequired
            loading -> LibraryUiState.Loading
            songs.isEmpty() -> LibraryUiState.Empty
            else -> {
                val queryFiltered = if (query.isBlank()) {
                    songs
                } else {
                    songs.filter {
                        it.title.contains(query, ignoreCase = true) ||
                        it.artist.contains(query, ignoreCase = true) ||
                        it.album.contains(query, ignoreCase = true)
                    }
                }
                val filtered = if (!filter.isActive) {
                    queryFiltered
                } else {
                    queryFiltered.filter { song ->
                        filter.matches(playerManager.getCachedAnalysis(song.id))
                    }
                }

                val sorted = when (sort) {
                    SortOrder.TITLE_ASC -> filtered.sortedBy { it.title.lowercase() }
                    SortOrder.TITLE_DESC -> filtered.sortedByDescending { it.title.lowercase() }
                    SortOrder.ARTIST_ASC -> filtered.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
                    SortOrder.ALBUM_ASC -> filtered.sortedWith(
                        compareBy<Song> { it.album.lowercase() }.then(TrackOrdering.ALBUM_TRACK_COMPARATOR)
                    )
                    SortOrder.YEAR_DESC -> filtered.sortedWith(
                        compareByDescending<Song> { if (it.year > 0) it.year else Int.MIN_VALUE }.thenBy { it.title.lowercase() }
                    )
                    SortOrder.YEAR_ASC -> filtered.sortedWith(
                        compareBy<Song> { if (it.year > 0) it.year else Int.MAX_VALUE }.thenBy { it.title.lowercase() }
                    )
                    SortOrder.TRACK_NUMBER_ASC -> filtered.sortedWith(TrackOrdering.ALBUM_TRACK_COMPARATOR)
                    SortOrder.PLAY_COUNT_DESC -> {
                        val stats = playStats.value
                        filtered.sortedWith(
                            compareByDescending<Song> { stats[it.id] ?: 0 }.thenBy { it.title.lowercase() }
                        )
                    }
                    SortOrder.DATE_ADDED_DESC -> filtered.sortedByDescending { it.dateAdded }
                    SortOrder.DATE_ADDED_ASC -> filtered.sortedBy { it.dateAdded }
                    SortOrder.DURATION_DESC -> filtered.sortedByDescending { it.durationMs }
                    SortOrder.DURATION_ASC -> filtered.sortedBy { it.durationMs }
                    SortOrder.BPM_ASC -> filtered.sortedWith(
                        compareBy<Song> {
                            val bpm = playerManager.getCachedAnalysis(it.id)?.bpm ?: 0f
                            if (bpm.isFinite() && bpm > 0f) bpm else Float.MAX_VALUE
                        }.thenBy { it.title.lowercase() }
                    )
                    SortOrder.BPM_DESC -> filtered.sortedWith(
                        compareByDescending<Song> {
                            val bpm = playerManager.getCachedAnalysis(it.id)?.bpm ?: 0f
                            if (bpm.isFinite() && bpm > 0f) bpm else -1f
                        }.thenBy { it.title.lowercase() }
                    )
                    SortOrder.ENERGY_DESC -> filtered.sortedWith(
                        compareByDescending<Song> {
                            val energy = playerManager.getCachedAnalysis(it.id)?.energy ?: -1f
                            if (energy.isFinite() && energy >= 0f) energy else -1f
                        }.thenBy { it.title.lowercase() }
                    )
                    SortOrder.RANDOM -> filtered.shuffled()
                }
                LibraryUiState.Success(sorted)
            }
        }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryUiState.Loading)

    // Derived smart collections
    val favoriteSongs: StateFlow<List<Song>> = combine(activeSongs, favorites) { songs, favs ->
        songs.filter { favs.contains(it.id) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyAddedSongs: StateFlow<List<Song>> = combine(activeSongs) { (songs) ->
        songs.sortedByDescending { it.dateAdded }.take(100)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mostPlayedSongs: StateFlow<List<Song>> = combine(activeSongs, playStats) { songs, stats ->
        songs.filter { (stats[it.id] ?: 0) > 0 }
            .sortedByDescending { stats[it.id] ?: 0 }
            .take(100)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyPlayedSongs: StateFlow<List<Song>> = combine(activeSongs, recentlyPlayedIds) { songs, orderedIds ->
        if (orderedIds.isEmpty()) return@combine emptyList()
        val byId = songs.associateBy { it.id }
        orderedIds.mapNotNull { byId[it] }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val neverPlayedSongs: StateFlow<List<Song>> = combine(activeSongs, playStats) { songs, stats ->
        songs.filter { (stats[it.id] ?: 0) == 0 }
            .sortedBy { it.title.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _automixVibeSets = MutableStateFlow<Map<AutomixVibe, List<Song>>>(emptyMap())
    val automixVibeSets: StateFlow<Map<AutomixVibe, List<Song>>> = _automixVibeSets.asStateFlow()

    private val _generatingAutomixVibes = MutableStateFlow<Set<AutomixVibe>>(emptySet())
    val generatingAutomixVibes: StateFlow<Set<AutomixVibe>> = _generatingAutomixVibes.asStateFlow()

    private var automixCacheKey: String = ""
    private var automixCachedSongs: List<Song> = emptyList()
    private var automixProgressiveJob: Job? = null

    private val automixDayFlow: Flow<Long> = flow {
        while (currentCoroutineContext().isActive) {
            emit(SmartMixGenerator.currentDayEpoch())
            delay(60_000L)
        }
    }.distinctUntilChanged()

    private val automixSettingsKeyFlow = settings
        .map { Triple(it.automixPlaylistSize, it.automixPreferences(), it.blacklistedFolders.sorted()) }
        .distinctUntilChanged()

    private val analysisFinishedFlow: Flow<Int> = playerManager.libraryAnalysis
        .filter { !it.running }
        .map { it.completed }
        .distinctUntilChanged()

    init {
        viewModelScope.launch {
            combine(
                activeSongs,
                automixDayFlow,
                automixSettingsKeyFlow,
                analysisFinishedFlow
            ) { songs, dayEpoch, (size, prefs, blacklisted), analysisCompleted ->
                val key = buildAutomixCacheKey(dayEpoch, size, prefs, blacklisted, analysisCompleted)
                songs to key
            }.collect { (songs, key) ->
                if (songs.isEmpty()) {
                    automixProgressiveJob?.cancel()
                    automixCacheKey = ""
                    automixCachedSongs = emptyList()
                    _automixVibeSets.value = emptyMap()
                    _generatingAutomixVibes.value = emptySet()
                    return@collect
                }
                automixCacheKey = key
                automixCachedSongs = songs
                automixProgressiveJob?.cancel()
                val diskCache = userLibraryRepository.getAutomixVibeCache()
                val songsById = songs.associateBy { it.id }
                val hydrated = mutableMapOf<AutomixVibe, List<Song>>()
                for (vibe in AutomixVibe.entries) {
                    val entry = diskCache[vibe.id] ?: continue
                    if (entry.first == key) {
                        hydrated[vibe] = entry.second.mapNotNull { songsById[it] }
                    }
                }
                _automixVibeSets.value = hydrated
                if (_selectedTab.value == MainNavTab.PLAYLISTS) {
                    ensureAutomixVibesGenerated()
                }
            }
        }
    }

    private fun buildAutomixCacheKey(
        dayEpoch: Long,
        size: Int,
        prefs: com.sona.player.automix.AutomixPreferences,
        blacklisted: List<String>,
        analysisCompleted: Int
    ): String = listOf(
        dayEpoch,
        size,
        prefs.harmonicMixingStrict,
        prefs.avoidVocalClash,
        prefs.energyMatching,
        prefs.transitionDurationMs ?: -1L,
        prefs.transitionStylePreset.name,
        prefs.maxTempoShiftPercent,
        prefs.quantizeTransitionsToBars,
        prefs.allowAutoMidMix,
        prefs.minAutoTransitionPlaySeconds,
        prefs.maxIntroSkipSeconds,
        prefs.avoidRepeatArtists,
        prefs.queueBalance.name,
        prefs.timbreMatching,
        prefs.transitionLoudnessMatching,
        prefs.vocalDuckingEnabled,
        prefs.avoidRepeatedTransitionTools,
        analysisCompleted,
        blacklisted.joinToString(",")
    ).joinToString("|")

    private fun ensureAutomixVibesGenerated() {
        val missing = AutomixVibe.entries.filter { it !in _automixVibeSets.value }
        if (missing.isEmpty() || automixCachedSongs.isEmpty()) return
        if (automixProgressiveJob?.isActive == true) return
        val targetKey = automixCacheKey
        val songs = automixCachedSongs
        val stats = playStats.value
        val userSettings = settings.value
        val dayEpoch = SmartMixGenerator.currentDayEpoch()
        automixProgressiveJob = viewModelScope.launch {
            val started = mutableSetOf<AutomixVibe>()
            try {
                for (vibe in missing) {
                    if (!currentCoroutineContext().isActive || automixCacheKey != targetKey) break
                    if (vibe in _automixVibeSets.value) continue
                    started.add(vibe)
                    _generatingAutomixVibes.value = _generatingAutomixVibes.value + vibe
                    val mix = withContext(Dispatchers.Default) {
                        SmartMixGenerator.generateVibeMix(
                            vibe = vibe,
                            allSongs = songs,
                            analysisProvider = { playerManager.getCachedAnalysis(it) },
                            playStats = stats,
                            maxTracks = userSettings.automixPlaylistSize,
                            preferences = userSettings.automixPreferences(),
                            dayEpoch = dayEpoch
                        )
                    }
                    started.remove(vibe)
                    _generatingAutomixVibes.value = _generatingAutomixVibes.value - vibe
                    if (automixCacheKey == targetKey) {
                        _automixVibeSets.value = _automixVibeSets.value + (vibe to mix)
                        userLibraryRepository.saveAutomixVibeCache(vibe.id, targetKey, mix.map { it.id })
                    }
                }
            } finally {
                if (started.isNotEmpty()) {
                    _generatingAutomixVibes.value = _generatingAutomixVibes.value - started
                }
            }
        }
    }

    val albums: StateFlow<List<Album>> = combine(activeSongs) { (songs) ->
        UserLibraryRepository.extractAlbums(songs)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val artists: StateFlow<List<Artist>> = combine(activeSongs, settings) { songs, userSettings ->
        UserLibraryRepository.extractArtists(songs, userSettings.artistSeparators)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folders: StateFlow<List<FolderEntry>> = activeSongs.map { songs ->
        songs.mapNotNull { song ->
            if (song.filePath.isBlank()) null else File(song.filePath).parent?.takeIf { it.isNotBlank() }
        }
            .groupingBy { it }
            .eachCount()
            .map { (path, count) ->
                FolderEntry(path = path, name = File(path).name.ifBlank { path }, songCount = count)
            }
            .sortedBy { it.name.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val libraryAnalysis = playerManager.libraryAnalysis
    val canAnalyze = combine(_rawSongs, _hasPermission, _isLoading) { songs, permission, loading ->
        permission && !loading && songs.isNotEmpty()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun startLibraryAnalysis(force: Boolean) {
        if (_hasPermission.value && !_isLoading.value && _rawSongs.value.isNotEmpty()) {
            playerManager.startLibraryAnalysis(force)
        }
    }
    fun cancelLibraryAnalysis() = playerManager.cancelLibraryAnalysis()

    fun updateDefaultAutomixMode(mode: com.sona.player.automix.AutomixMode) {
        settingsRepository.updateDefaultAutomixMode(mode)
        playerManager.setAutomixMode(mode)
    }
    fun updateTransitionDuration(durationSec: Int) = settingsRepository.updateTransitionDuration(durationSec)
    fun updateAutomixPlaylistSize(size: Int) = settingsRepository.updateAutomixPlaylistSize(size)
    fun updateHarmonicMixingStrict(enabled: Boolean) = settingsRepository.updateHarmonicMixingStrict(enabled)
    fun updateAvoidVocalClash(enabled: Boolean) = settingsRepository.updateAvoidVocalClash(enabled)
    fun updateEnergyMatching(enabled: Boolean) = settingsRepository.updateEnergyMatching(enabled)
    fun updateTransitionStylePreset(preset: com.sona.player.automix.TransitionStylePreset) = settingsRepository.updateTransitionStylePreset(preset)
    fun updateMaxTempoShiftPercent(percent: Int) = settingsRepository.updateMaxTempoShiftPercent(percent)
    fun updateQuantizeTransitionsToBars(enabled: Boolean) = settingsRepository.updateQuantizeTransitionsToBars(enabled)
    fun updateAllowAutoMidMix(enabled: Boolean) = settingsRepository.updateAllowAutoMidMix(enabled)
    fun updateMinAutoTransitionPlaySeconds(seconds: Int) = settingsRepository.updateMinAutoTransitionPlaySeconds(seconds)
    fun updateMaxIntroSkipSeconds(seconds: Int) = settingsRepository.updateMaxIntroSkipSeconds(seconds)
    fun updateAvoidRepeatArtists(enabled: Boolean) = settingsRepository.updateAvoidRepeatArtists(enabled)
    fun updateQueueBalance(balance: com.sona.player.automix.QueueBalance) = settingsRepository.updateQueueBalance(balance)
    fun updateTimbreMatching(enabled: Boolean) = settingsRepository.updateTimbreMatching(enabled)
    fun updateTransitionLoudnessMatching(enabled: Boolean) = settingsRepository.updateTransitionLoudnessMatching(enabled)
    fun updateVocalDuckingEnabled(enabled: Boolean) = settingsRepository.updateVocalDuckingEnabled(enabled)
    fun updateAvoidRepeatedTransitionTools(enabled: Boolean) = settingsRepository.updateAvoidRepeatedTransitionTools(enabled)
    fun updateManualSkipStyle(style: com.sona.player.automix.ManualSkipStyle) = settingsRepository.updateManualSkipStyle(style)
    fun updateShowTransitionBadges(enabled: Boolean) = settingsRepository.updateShowTransitionBadges(enabled)
    fun updateAutoAnalyzeOnChargingIdle(enabled: Boolean) = settingsRepository.updateAutoAnalyzeOnChargingIdle(enabled)
    fun updateDismissedAnalysisBanner(dismissed: Boolean) = settingsRepository.updateDismissedAnalysisBanner(dismissed)
    fun toggleFolderBlacklist(folderPath: String, blacklisted: Boolean) = settingsRepository.setFolderBlacklisted(folderPath, blacklisted)
    fun updateMinTrackDurationSeconds(seconds: Int) = settingsRepository.updateMinTrackDurationSeconds(seconds)
    fun updateArtistSeparators(separators: List<String>) = settingsRepository.updateArtistSeparators(separators)
    fun updateGaplessPlayback(enabled: Boolean) = settingsRepository.updateGaplessPlayback(enabled)
    fun updateAudioFocusDucking(enabled: Boolean) = settingsRepository.updateAudioFocusDucking(enabled)
    fun updatePauseOnHeadsetDisconnect(enabled: Boolean) = settingsRepository.updatePauseOnHeadsetDisconnect(enabled)
    fun updateSkipSilence(enabled: Boolean) = settingsRepository.updateSkipSilence(enabled)
    fun updateStandardCrossfadeSeconds(seconds: Int) = settingsRepository.updateStandardCrossfadeSeconds(seconds)
    fun updateReplayGainMode(mode: com.sona.player.playback.ReplayGainMode) = settingsRepository.updateReplayGainMode(mode)
    fun updateReplayGainPreampDb(preampDb: Float) = settingsRepository.updateReplayGainPreampDb(preampDb)
    fun updateEqEnabled(enabled: Boolean) = settingsRepository.updateEqEnabled(enabled)
    fun updateEqPreset(preset: com.sona.player.playback.EqPreset) = settingsRepository.updateEqPreset(preset)
    fun updateEqBand(index: Int, gainDb: Float) = settingsRepository.updateEqBand(index, gainDb)
    fun updateBassBoostPercent(percent: Int) = settingsRepository.updateBassBoostPercent(percent)
    fun updateVirtualizerPercent(percent: Int) = settingsRepository.updateVirtualizerPercent(percent)
    fun updateChannelBalance(balance: Float) = settingsRepository.updateChannelBalance(balance)
    fun updateForceMono(enabled: Boolean) = settingsRepository.updateForceMono(enabled)
    fun updateScrobbleBroadcasts(enabled: Boolean) = settingsRepository.updateScrobbleBroadcasts(enabled)
    fun updateThemeMode(mode: ThemeMode) = settingsRepository.updateThemeMode(mode)
    fun updateAmoledDarkMode(enabled: Boolean) = settingsRepository.updateAmoledDarkMode(enabled)
    fun updateUseDynamicMonet(enabled: Boolean) = settingsRepository.updateUseDynamicMonet(enabled)
    fun updateUseArtworkPalette(enabled: Boolean) = settingsRepository.updateUseArtworkPalette(enabled)
    fun updateShowPlayerDiagnostics(enabled: Boolean) = settingsRepository.updateShowPlayerDiagnostics(enabled)
    fun updatePlayerCoverLayout(layout: PlayerCoverLayout) = settingsRepository.updatePlayerCoverLayout(layout)
    fun updatePlayerCoverMotion(motion: PlayerCoverMotion) = settingsRepository.updatePlayerCoverMotion(motion)
    fun updatePlayerBackdropStyle(style: PlayerBackdropStyle) = settingsRepository.updatePlayerBackdropStyle(style)
    fun updatePlayerProgressStyle(style: PlayerProgressStyle) = settingsRepository.updatePlayerProgressStyle(style)
    fun updateLyricsAnimationStyle(style: LyricsAnimationStyle) = settingsRepository.updateLyricsAnimationStyle(style)

    fun updateFetchOnlineLyrics(enabled: Boolean) = settingsRepository.updateFetchOnlineLyrics(enabled)
    fun updateLyricsWifiOnly(wifiOnly: Boolean) = settingsRepository.updateLyricsWifiOnly(wifiOnly)

    fun updateLyricsOffset(deltaMs: Long) {
        val lyrics = _currentLyrics.value ?: return
        val newOffset = lyrics.userOffsetMs + deltaMs
        _currentLyrics.value = lyrics.copy(userOffsetMs = newOffset)
        viewModelScope.launch {
            lyricsRepository.updateOffset(lyrics.songId, newOffset)
        }
    }

    fun resetLyricsOffset() {
        val lyrics = _currentLyrics.value ?: return
        _currentLyrics.value = lyrics.copy(userOffsetMs = 0L)
        viewModelScope.launch {
            lyricsRepository.updateOffset(lyrics.songId, 0L)
        }
    }

    suspend fun searchOnlineLyrics(query: String): List<LrclibResponse> {
        return lyricsRepository.searchOnlineLyrics(query)
    }

    fun applyManualLyrics(response: LrclibResponse) {
        val currentSong = activeLyricsSong.value ?: return
        viewModelScope.launch {
            _isLyricsLoading.value = true
            try {
                val parsed = lyricsRepository.applyManualLyrics(currentSong.id, response)
                _currentLyrics.value = parsed
            } finally {
                _isLyricsLoading.value = false
            }
        }
    }

    fun updateExpressiveAnimations(enabled: Boolean) = settingsRepository.updateExpressiveAnimations(enabled)
    fun resetSettings() = settingsRepository.resetToDefaults()

    fun onPermissionGranted() {
        _hasPermission.value = true
        loadSongs()
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
    }

    fun setSortOrder(order: SortOrder) {
        _sortOrder.value = order
    }

    fun setBpmFilter(bpm: BpmFilter) {
        _trackFilter.value = _trackFilter.value.copy(bpm = bpm)
    }

    fun setEnergyFilter(energy: EnergyFilter) {
        _trackFilter.value = _trackFilter.value.copy(energy = energy)
    }

    fun setCamelotKeyFilter(key: String?) {
        _trackFilter.value = _trackFilter.value.copy(camelotKey = key)
    }

    fun clearTrackFilters() {
        _trackFilter.value = LibraryTrackFilter()
    }

    fun selectTab(tab: MainNavTab) {
        _selectedTab.value = tab
        if (tab == MainNavTab.PLAYLISTS) {
            ensureAutomixVibesGenerated()
        }
    }

    fun loadSongs() {
        viewModelScope.launch {
            _isLoading.value = true
            val songs = repository.getSongs()
            _rawSongs.value = songs
            _isLoading.value = false
            playerManager.restorePlaybackState(songs)
            userLibraryRepository.refreshAll()
        }
    }

    // Playback Helpers
    fun playSong(song: Song) {
        val currentList = (uiState.value as? LibraryUiState.Success)?.songs ?: _rawSongs.value
        val index = currentList.indexOfFirst { it.id == song.id }
        if (index != -1) {
            playerManager.playQueue(currentList, index)
        } else {
            playerManager.playQueue(listOf(song), 0)
        }
    }

    fun playSongFromList(song: Song, list: List<Song>) {
        val index = list.indexOfFirst { it.id == song.id }
        if (index != -1) {
            playerManager.playQueue(list, index)
        } else {
            playerManager.playQueue(listOf(song), 0)
        }
    }

    fun playAll(songs: List<Song>, shuffle: Boolean = false) {
        if (songs.isEmpty()) return
        val listToPlay = if (shuffle) songs.shuffled() else songs
        playerManager.playQueue(listToPlay, 0)
    }

    fun playNext(song: Song) {
        playerManager.playNext(song)
    }

    fun addToQueue(song: Song) {
        playerManager.addToQueue(song)
    }

    // Favorites & Playlists
    fun toggleFavorite(songId: Long) {
        viewModelScope.launch {
            userLibraryRepository.toggleFavorite(songId)
        }
    }

    fun isFavorite(songId: Long): Boolean {
        return favorites.value.contains(songId)
    }

    fun createPlaylist(name: String) {
        viewModelScope.launch {
            userLibraryRepository.createPlaylist(name)
        }
    }

    fun deletePlaylist(playlist: Playlist) {
        viewModelScope.launch {
            userLibraryRepository.deletePlaylist(playlist.id)
            if (_playlistViewTarget.value is PlaylistViewTarget.Custom &&
                (_playlistViewTarget.value as PlaylistViewTarget.Custom).playlist.id == playlist.id) {
                _playlistViewTarget.value = PlaylistViewTarget.Root
            }
        }
    }

    fun addTrackToPlaylist(playlist: Playlist, song: Song) {
        viewModelScope.launch {
            userLibraryRepository.addTrackToPlaylist(playlist.id, song.id)
        }
    }

    fun removeTrackFromPlaylist(playlist: Playlist, song: Song) {
        viewModelScope.launch {
            userLibraryRepository.removeTrackFromPlaylist(playlist.id, song.id)
            // Refresh custom playlist view if currently open
            if (_playlistViewTarget.value is PlaylistViewTarget.Custom &&
                (_playlistViewTarget.value as PlaylistViewTarget.Custom).playlist.id == playlist.id) {
                openCustomPlaylist(playlist)
            }
        }
    }

    // Navigation sub-views
    fun openFavoritesView() {
        _playlistViewTarget.value = PlaylistViewTarget.Favorites(favoriteSongs.value)
    }

    fun openRecentlyAddedView() {
        _playlistViewTarget.value = PlaylistViewTarget.RecentlyAdded(recentlyAddedSongs.value)
    }

    fun openMostPlayedView() {
        _playlistViewTarget.value = PlaylistViewTarget.MostPlayed(mostPlayedSongs.value)
    }

    fun openRecentlyPlayedView() {
        _playlistViewTarget.value = PlaylistViewTarget.RecentlyPlayed(recentlyPlayedSongs.value)
    }

    fun openNeverPlayedView() {
        _playlistViewTarget.value = PlaylistViewTarget.NeverPlayed(neverPlayedSongs.value)
    }

    fun importM3uPlaylist(context: Context, uri: Uri, defaultName: String, onResult: (Int) -> Unit = {}) {
        viewModelScope.launch {
            val importedCount = withContext(Dispatchers.IO) {
                val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: return@withContext -1
                val entries = M3uPlaylistCodec.parseEntries(content)
                val matched = M3uPlaylistCodec.matchSongs(entries, _rawSongs.value)
                if (matched.isEmpty()) return@withContext 0
                val displayName = resolveDisplayName(context, uri)
                    ?.substringBeforeLast('.')
                    ?.takeIf { it.isNotBlank() }
                    ?: defaultName
                val playlistId = userLibraryRepository.createPlaylist(displayName)
                if (playlistId > 0) {
                    userLibraryRepository.updatePlaylistTracks(playlistId, matched.map { it.id })
                }
                matched.size
            }
            onResult(importedCount)
        }
    }

    fun exportPlaylistToM3u(context: Context, playlist: Playlist, uri: Uri, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val success = withContext(Dispatchers.IO) {
                try {
                    val trackIds = userLibraryRepository.getPlaylistTrackIds(playlist.id)
                    val byId = _rawSongs.value.associateBy { it.id }
                    val songs = trackIds.mapNotNull { byId[it] }
                    val text = M3uPlaylistCodec.export(songs)
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                        it.write(text)
                    } ?: return@withContext false
                    true
                } catch (_: Exception) {
                    false
                }
            }
            onResult(success)
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()

    fun openAutomixSet(vibe: AutomixVibe) {
        val cached = _automixVibeSets.value[vibe]
        if (cached != null) {
            triggerMicroAnalysisIfNeeded(cached.size)
            _playlistViewTarget.value = PlaylistViewTarget.AutomixSet(vibe, cached)
            return
        }
        _playlistViewTarget.value = PlaylistViewTarget.AutomixSet(vibe, emptyList(), isLoading = true)
        viewModelScope.launch {
            val allSongs = activeSongs.value.ifEmpty { _rawSongs.value }
            val stats = playStats.value
            val userSettings = settings.value
            val dayEpoch = SmartMixGenerator.currentDayEpoch()
            val targetKey = automixCacheKey
            _generatingAutomixVibes.value = _generatingAutomixVibes.value + vibe
            try {
                val songs = withContext(Dispatchers.Default) {
                    SmartMixGenerator.generateVibeMix(
                        vibe = vibe,
                        allSongs = allSongs,
                        analysisProvider = { playerManager.getCachedAnalysis(it) },
                        playStats = stats,
                        maxTracks = userSettings.automixPlaylistSize,
                        preferences = userSettings.automixPreferences(),
                        dayEpoch = dayEpoch
                    )
                }
                if (targetKey.isNotEmpty() && automixCacheKey == targetKey) {
                    _automixVibeSets.value = _automixVibeSets.value + (vibe to songs)
                    userLibraryRepository.saveAutomixVibeCache(vibe.id, targetKey, songs.map { it.id })
                }
                triggerMicroAnalysisIfNeeded(songs.size)
                val current = _playlistViewTarget.value
                if (current is PlaylistViewTarget.AutomixSet && current.vibe == vibe) {
                    _playlistViewTarget.value = PlaylistViewTarget.AutomixSet(vibe, songs, isLoading = false)
                }
            } finally {
                _generatingAutomixVibes.value = _generatingAutomixVibes.value - vibe
            }
        }
    }

    fun refreshAutomixSet(vibe: AutomixVibe) {
        val effectiveDay = SmartMixGenerator.currentDayEpoch() xor System.currentTimeMillis()
        _playlistViewTarget.value = PlaylistViewTarget.AutomixSet(vibe, emptyList(), isLoading = true)
        viewModelScope.launch {
            val allSongs = activeSongs.value.ifEmpty { _rawSongs.value }
            val stats = playStats.value
            val userSettings = settings.value
            val targetKey = automixCacheKey
            _generatingAutomixVibes.value = _generatingAutomixVibes.value + vibe
            try {
                val refreshed = withContext(Dispatchers.Default) {
                    SmartMixGenerator.generateVibeMix(
                        vibe = vibe,
                        allSongs = allSongs,
                        analysisProvider = { playerManager.getCachedAnalysis(it) },
                        playStats = stats,
                        maxTracks = userSettings.automixPlaylistSize,
                        preferences = userSettings.automixPreferences(),
                        dayEpoch = effectiveDay
                    )
                }
                if (targetKey.isNotEmpty() && automixCacheKey == targetKey) {
                    _automixVibeSets.value = _automixVibeSets.value + (vibe to refreshed)
                    userLibraryRepository.saveAutomixVibeCache(vibe.id, targetKey, refreshed.map { it.id })
                }
                val current = _playlistViewTarget.value
                if (current is PlaylistViewTarget.AutomixSet && current.vibe == vibe) {
                    _playlistViewTarget.value = PlaylistViewTarget.AutomixSet(vibe, refreshed, isLoading = false)
                }
            } finally {
                _generatingAutomixVibes.value = _generatingAutomixVibes.value - vibe
            }
        }
    }

    fun playAutomixSet(vibe: AutomixVibe, songs: List<Song>? = null) {
        val ready = if (!songs.isNullOrEmpty()) songs else _automixVibeSets.value[vibe]
        if (ready != null) {
            if (ready.isEmpty()) return
            triggerMicroAnalysisIfNeeded(ready.size)
            playerManager.setAutomixMode(AutomixMode.AUTO_DJ)
            playerManager.setShuffleMode(ShuffleMode.OFF)
            playerManager.playQueue(ready, 0)
            return
        }
        viewModelScope.launch {
            val allSongs = activeSongs.value.ifEmpty { _rawSongs.value }
            val stats = playStats.value
            val userSettings = settings.value
            val dayEpoch = SmartMixGenerator.currentDayEpoch()
            val targetKey = automixCacheKey
            _generatingAutomixVibes.value = _generatingAutomixVibes.value + vibe
            val listToPlay = try {
                withContext(Dispatchers.Default) {
                    SmartMixGenerator.generateVibeMix(
                        vibe = vibe,
                        allSongs = allSongs,
                        analysisProvider = { playerManager.getCachedAnalysis(it) },
                        playStats = stats,
                        maxTracks = userSettings.automixPlaylistSize,
                        preferences = userSettings.automixPreferences(),
                        dayEpoch = dayEpoch
                    )
                }
            } finally {
                _generatingAutomixVibes.value = _generatingAutomixVibes.value - vibe
            }
            if (targetKey.isNotEmpty() && automixCacheKey == targetKey) {
                _automixVibeSets.value = _automixVibeSets.value + (vibe to listToPlay)
                userLibraryRepository.saveAutomixVibeCache(vibe.id, targetKey, listToPlay.map { it.id })
            }
            if (listToPlay.isEmpty()) return@launch
            triggerMicroAnalysisIfNeeded(listToPlay.size)
            playerManager.setAutomixMode(AutomixMode.AUTO_DJ)
            playerManager.setShuffleMode(ShuffleMode.OFF)
            playerManager.playQueue(listToPlay, 0)
        }
    }

    fun startSmartMix(seedSong: Song) {
        closeTrackOptions()
        viewModelScope.launch {
            val allSongs = _rawSongs.value
            val stats = playStats.value
            val userSettings = settings.value
            val dayEpoch = SmartMixGenerator.currentDayEpoch()
            val mix = withContext(Dispatchers.Default) {
                SmartMixGenerator.generateSeedMix(
                    seedSong = seedSong,
                    allSongs = allSongs,
                    analysisProvider = { playerManager.getCachedAnalysis(it) },
                    playStats = stats,
                    maxTracks = userSettings.automixPlaylistSize,
                    preferences = userSettings.automixPreferences(),
                    dayEpoch = dayEpoch
                )
            }
            triggerMicroAnalysisIfNeeded(mix.size)
            playerManager.setAutomixMode(AutomixMode.AUTO_DJ)
            playerManager.setShuffleMode(ShuffleMode.OFF)
            playerManager.playQueue(mix, 0)
        }
    }

    fun playQuickAutomix() {
        val songs = _rawSongs.value
        if (songs.isEmpty()) return

        viewModelScope.launch {
            val currentState = playerState.value
            val current = currentState.currentSong

            // If already playing a track from library and automix is off, seamlessly activate Automix & Smart DJ queue
            if (currentState.isPlaying && current != null && !currentState.automix.isEnabled) {
                playerManager.setAutomixMode(AutomixMode.AUTO_DJ)
                playerManager.setShuffleMode(ShuffleMode.SMART)
                triggerMicroAnalysisIfNeeded(songs.size)
                return@launch
            }

            // Otherwise, start a fresh Quick Automix session
            val seedSong = (if (currentState.isPlaying) null else current)?.takeIf { songs.any { s -> s.id == it.id } }
                ?: mostPlayedSongs.value.firstOrNull()
                ?: songs.random()

            val stats = playStats.value
            val userSettings = settings.value
            val dayEpoch = SmartMixGenerator.currentDayEpoch()
            val mix = withContext(Dispatchers.Default) {
                SmartMixGenerator.generateSeedMix(
                    seedSong = seedSong,
                    allSongs = songs,
                    analysisProvider = { playerManager.getCachedAnalysis(it) },
                    playStats = stats,
                    maxTracks = userSettings.automixPlaylistSize,
                    preferences = userSettings.automixPreferences(),
                    dayEpoch = dayEpoch
                )
            }

            val mixIds = mix.map { it.id }.toSet()
            val remaining = songs.filter { it.id !in mixIds }.shuffled()
            val fullQueue = if (mix.isNotEmpty()) mix + remaining else songs.shuffled()

            triggerMicroAnalysisIfNeeded(fullQueue.size)
            playerManager.setAutomixMode(AutomixMode.AUTO_DJ)
            playerManager.setShuffleMode(ShuffleMode.SMART)
            playerManager.playQueue(fullQueue, 0)
        }
    }

    fun saveSmartMixAsPlaylist(name: String, smartType: String, seedSongId: Long? = null, songs: List<Song>) {
        viewModelScope.launch {
            userLibraryRepository.createSmartPlaylist(
                name = name,
                smartType = smartType,
                seedSongId = seedSongId,
                initialTrackIds = songs.map { it.id }
            )
        }
    }

    private fun triggerMicroAnalysisIfNeeded(matchCount: Int) {
        if (matchCount >= 15) return
        viewModelScope.launch(Dispatchers.IO) {
            val unanalyzed = _rawSongs.value.filter { playerManager.needsLibraryAnalysis(it.id) }.take(12)
            for (song in unanalyzed) {
                try {
                    playerManager.analyzeLibrarySong(song, force = false)
                } catch (_: Exception) {}
            }
        }
    }

    fun openCustomPlaylist(playlist: Playlist) {
        viewModelScope.launch {
            val songs: List<Song>
            if (playlist.isSmart) {
                val allSongs = _rawSongs.value
                val stats = playStats.value
                val userSettings = settings.value
                val dayEpoch = SmartMixGenerator.currentDayEpoch()
                val regenerated = withContext(Dispatchers.Default) {
                    when {
                        playlist.smartType == "SEED" && playlist.seedSongId != null -> {
                            val seedSong = allSongs.firstOrNull { it.id == playlist.seedSongId }
                            if (seedSong != null) {
                                SmartMixGenerator.generateSeedMix(
                                    seedSong = seedSong,
                                    allSongs = allSongs,
                                    analysisProvider = { playerManager.getCachedAnalysis(it) },
                                    playStats = stats,
                                    maxTracks = userSettings.automixPlaylistSize,
                                    preferences = userSettings.automixPreferences(),
                                    dayEpoch = dayEpoch
                                )
                            } else null
                        }
                        AutomixVibe.fromId(playlist.smartType) != null -> {
                            val vibe = AutomixVibe.fromId(playlist.smartType)!!
                            SmartMixGenerator.generateVibeMix(
                                vibe = vibe,
                                allSongs = allSongs,
                                analysisProvider = { playerManager.getCachedAnalysis(it) },
                                playStats = stats,
                                maxTracks = userSettings.automixPlaylistSize,
                                preferences = userSettings.automixPreferences(),
                                dayEpoch = dayEpoch
                            )
                        }
                        else -> null
                    }
                }

                if (!regenerated.isNullOrEmpty()) {
                    songs = regenerated
                    userLibraryRepository.updatePlaylistTracks(playlist.id, songs.map { it.id })
                } else {
                    val trackIds = userLibraryRepository.getPlaylistTrackIds(playlist.id)
                    val idMap = _rawSongs.value.associateBy { it.id }
                    songs = trackIds.mapNotNull { idMap[it] }
                }
            } else {
                val trackIds = userLibraryRepository.getPlaylistTrackIds(playlist.id)
                val idMap = _rawSongs.value.associateBy { it.id }
                songs = trackIds.mapNotNull { idMap[it] }
            }
            val transitions = userLibraryRepository.getPlaylistTransitions(playlist.id)
            _playlistViewTarget.value = PlaylistViewTarget.Custom(
                playlist = playlist.copy(trackCount = songs.size),
                songs = songs,
                customTransitions = transitions
            )
        }
    }

    fun playCustomPlaylist(playlist: Playlist, songs: List<Song>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            val transitions = (playlistViewTarget.value as? PlaylistViewTarget.Custom)
                ?.takeIf { it.playlist.id == playlist.id }
                ?.customTransitions
                ?: userLibraryRepository.getPlaylistTransitions(playlist.id)
            val listToPlay = if (shuffle) songs.shuffled() else songs
            val config = PlaylistPlaybackConfig(
                playlistId = playlist.id,
                automixModeOverride = playlist.parsedAutomixMode,
                transitionDurationMsOverride = playlist.transitionDurationSec?.let { it * 1000L },
                customTransitions = if (shuffle) emptyMap() else transitions
            )
            playerManager.playQueue(listToPlay, startIndex, config)
        }
    }

    fun updatePlaylistAutomixSettings(playlist: Playlist, automixMode: AutomixMode?, transitionDurationSec: Int?) {
        viewModelScope.launch {
            val modeName = automixMode?.name
            val duration = if (automixMode == AutomixMode.OFF) null else transitionDurationSec
            userLibraryRepository.updatePlaylistAutomixSettings(playlist.id, modeName, duration)
            val currentTarget = _playlistViewTarget.value
            val updatedPlaylist = playlist.copy(automixMode = modeName, transitionDurationSec = duration)
            val transitions = if (currentTarget is PlaylistViewTarget.Custom && currentTarget.playlist.id == playlist.id) {
                _playlistViewTarget.value = currentTarget.copy(playlist = updatedPlaylist)
                currentTarget.customTransitions
            } else {
                userLibraryRepository.getPlaylistTransitions(playlist.id)
            }
            playerManager.updateActivePlaylistConfig(
                playlist.id,
                PlaylistPlaybackConfig(
                    playlistId = playlist.id,
                    automixModeOverride = updatedPlaylist.parsedAutomixMode,
                    transitionDurationMsOverride = updatedPlaylist.transitionDurationSec?.let { it * 1000L },
                    customTransitions = transitions
                )
            )
        }
    }

    fun savePlaylistTransition(playlist: Playlist, override: CustomTransitionOverride) {
        viewModelScope.launch {
            userLibraryRepository.setPlaylistTransition(playlist.id, override)
            val transitions = userLibraryRepository.getPlaylistTransitions(playlist.id)
            val currentTarget = _playlistViewTarget.value
            if (currentTarget is PlaylistViewTarget.Custom && currentTarget.playlist.id == playlist.id) {
                _playlistViewTarget.value = currentTarget.copy(customTransitions = transitions)
            }
            playerManager.updateActivePlaylistConfig(
                playlist.id,
                PlaylistPlaybackConfig(
                    playlistId = playlist.id,
                    automixModeOverride = playlist.parsedAutomixMode,
                    transitionDurationMsOverride = playlist.transitionDurationSec?.let { it * 1000L },
                    customTransitions = transitions
                )
            )
        }
    }

    fun reorderPlaylistTrack(playlist: Playlist, fromIndex: Int, toIndex: Int) {
        viewModelScope.launch {
            val currentTarget = _playlistViewTarget.value as? PlaylistViewTarget.Custom ?: return@launch
            if (currentTarget.playlist.id != playlist.id) return@launch
            val mutable = currentTarget.songs.toMutableList()
            if (fromIndex !in mutable.indices || toIndex !in mutable.indices || fromIndex == toIndex) return@launch
            val moved = mutable.removeAt(fromIndex)
            mutable.add(toIndex, moved)
            userLibraryRepository.updatePlaylistTracks(playlist.id, mutable.map { it.id })
            _playlistViewTarget.value = currentTarget.copy(
                playlist = currentTarget.playlist.copy(trackCount = mutable.size),
                songs = mutable
            )
        }
    }

    fun closePlaylistSubView() {
        _playlistViewTarget.value = PlaylistViewTarget.Root
    }

    fun openAlbumDetail(album: Album) {
        val songs = activeSongs.value.filter { it.album.equals(album.title, ignoreCase = true) }
            .sortedWith(TrackOrdering.ALBUM_TRACK_COMPARATOR)
        _artistAlbumViewTarget.value = ArtistAlbumViewTarget.AlbumDetail(album, songs)
    }

    fun openArtistDetail(artist: Artist) {
        val songs = activeSongs.value.filter { it.artist.equals(artist.name, ignoreCase = true) }
            .sortedWith(compareBy<Song> { it.album.lowercase() }.then(TrackOrdering.ALBUM_TRACK_COMPARATOR))
        _artistAlbumViewTarget.value = ArtistAlbumViewTarget.ArtistDetail(artist, songs)
    }

    fun openFolderDetail(folder: FolderEntry) {
        val songs = activeSongs.value.filter { song ->
            song.filePath.isNotBlank() && File(song.filePath).parent == folder.path
        }.sortedWith(compareBy({ it.album.lowercase() }, { it.trackNumber.takeIf { n -> n > 0 } ?: Int.MAX_VALUE }, { it.title.lowercase() }))
        _artistAlbumViewTarget.value = ArtistAlbumViewTarget.FolderDetail(folder, songs)
    }

    fun closeArtistAlbumSubView() {
        _artistAlbumViewTarget.value = ArtistAlbumViewTarget.Root
    }

    fun openAlbumByName(albumName: String): Boolean {
        val album = albums.value.firstOrNull { it.title.equals(albumName, ignoreCase = true) } ?: return false
        openAlbumDetail(album)
        selectTab(MainNavTab.ARTISTS_ALBUMS)
        return true
    }

    fun openArtistByName(artistName: String): Boolean {
        val artist = artists.value.firstOrNull { it.name.equals(artistName, ignoreCase = true) } ?: return false
        openArtistDetail(artist)
        selectTab(MainNavTab.ARTISTS_ALBUMS)
        return true
    }

    // Track Options & Details
    fun openTrackOptions(song: Song) {
        _trackForOptions.value = song
    }

    fun closeTrackOptions() {
        _trackForOptions.value = null
    }

    fun getCachedAnalysis(songId: Long): TrackAnalysis? = playerManager.getCachedAnalysis(songId)

    fun showTrackDetails(context: Context, song: Song) {
        viewModelScope.launch {
            val details = TrackAudioDetails.extract(context, song)
            _trackDetails.value = details
            if (playerManager.needsLibraryAnalysis(song.id)) {
                launch(Dispatchers.Default) {
                    try {
                        playerManager.analyzeLibrarySong(song, force = false)
                    } catch (_: Exception) {}
                }
            }
        }
    }

    fun closeTrackDetails() {
        _trackDetails.value = null
    }

    fun openAddToPlaylist(song: Song) {
        _trackForAddToPlaylist.value = song
    }

    fun closeAddToPlaylist() {
        _trackForAddToPlaylist.value = null
    }

    fun openCreatePlaylist() {
        _showCreatePlaylistDialog.value = true
    }

    fun closeCreatePlaylist() {
        _showCreatePlaylistDialog.value = false
    }

    fun requestDeleteTrack(song: Song) {
        _trackToDelete.value = song
    }

    fun closeDeleteTrack() {
        _trackToDelete.value = null
    }

    // Transport controls
    fun togglePlayPause() = playerManager.togglePlayPause()
    fun setPlaybackSpeed(speed: Float) = playerManager.setPlaybackSpeed(speed)
    fun setPreservePitch(preserve: Boolean) = playerManager.setPreservePitch(preserve)
    val audioSessionId: Int get() = playerManager.audioSessionId
    fun startSleepTimer(durationMinutes: Int) = playerManager.startSleepTimer(durationMinutes)
    fun setSleepTimerStopAfterTrack(enabled: Boolean) = playerManager.setSleepTimerStopAfterTrack(enabled)
    fun cancelSleepTimer() = playerManager.cancelSleepTimer()
    fun previewTransition(
        fromSong: Song,
        toSong: Song,
        override: CustomTransitionOverride,
        playlistMode: AutomixMode? = null
    ) = playerManager.previewTransition(fromSong, toSong, override, playlistMode)
    fun stopTransitionPreview() = playerManager.stopTransitionPreview()
    fun setPreviewMute(muteOutgoing: Boolean, muteIncoming: Boolean) = playerManager.setPreviewMute(muteOutgoing, muteIncoming)
    fun skipToNext() = playerManager.skipToNext()
    fun skipToPrevious() = playerManager.skipToPrevious()
    fun seekTo(positionMs: Long) = playerManager.seekTo(positionMs)
    fun toggleShuffle() = playerManager.toggleShuffle()
    fun setShuffleMode(mode: com.sona.player.automix.ShuffleMode) = playerManager.setShuffleMode(mode)
    fun toggleRepeat() = playerManager.toggleRepeatMode()
    fun toggleAutomix() = playerManager.toggleAutomix()
    fun setAutomixMode(mode: com.sona.player.automix.AutomixMode) = playerManager.setAutomixMode(mode)
    fun skipToQueueIndex(index: Int) = playerManager.skipToQueueIndex(index)
    fun moveQueueItem(fromIndex: Int, toIndex: Int) = playerManager.moveQueueItem(fromIndex, toIndex)
    fun removeFromQueue(index: Int) = playerManager.removeFromQueue(index)
}
