package com.sona.player.playback

import android.content.Context
import android.media.AudioAttributes as FrameworkAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.session.MediaSession
import com.sona.player.automix.AutomixPreferences
import com.sona.player.automix.CustomTransitionOverride
import com.sona.player.automix.PlaylistPlaybackConfig
import com.sona.player.automix.SmartShuffleSession
import com.sona.player.automix.automixPreferences
import com.sona.player.data.repository.SettingsRepository
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import com.sona.player.automix.LoudnessNormalizer
import com.sona.player.automix.TransitionEnvelopes
import com.sona.player.automix.TransitionPlan
import com.sona.player.automix.TransitionPlanner
import com.sona.player.automix.MusicalCueSelector
import com.sona.player.automix.AudioAnalysisEngine
import com.sona.player.automix.AutomixEqAudioProcessor
import com.sona.player.automix.AutomixMode
import com.sona.player.automix.AutomixQueueSelector
import com.sona.player.automix.AutomixTransitionState
import com.sona.player.automix.AutomixTransitionTool
import com.sona.player.automix.changedQueueRange
import com.sona.player.automix.SmartQueueProgress
import com.sona.player.automix.SavedTransition
import com.sona.player.automix.ShuffleMode
import com.sona.player.automix.TrackAnalysis
import com.sona.player.data.model.Song
import kotlin.math.roundToInt
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Dual-Deck ExoPlayer engine powering Sona's intelligent background Automix:
 * - Hybrid background PCM analysis (BPM, energy, cue-in, mix-out) with local disk cache
 * - Background transition-aware smart queue chaining
 * - Equal-Power Crossfade (cos/sin curves) + subtle pitch-preserving tempo sync (up to ±6%)
 */
class AutomixPlaybackEngine private constructor(private val context: Context) {

    companion object {
        @Volatile
        private var INSTANCE: AutomixPlaybackEngine? = null

        fun getInstance(context: Context): AutomixPlaybackEngine {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AutomixPlaybackEngine(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val analysisEngine = AudioAnalysisEngine(context)
    suspend fun releaseAnalysisResources() = analysisEngine.releaseVocalDetector()
    suspend fun flushPendingAnalysisWrites() = analysisEngine.flushPendingWrites()

    fun needsLibraryAnalysis(songId: Long) = analysisEngine.needsAnalysis(songId)

    private val stateThrottleJob = java.util.concurrent.atomic.AtomicReference<Job?>(null)
    private val lastStatePushMs = java.util.concurrent.atomic.AtomicLong(0L)

    fun notifyLibraryAnalysisProgress(forceImmediate: Boolean = false) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (forceImmediate || now - lastStatePushMs.get() >= 500L) {
            lastStatePushMs.set(now)
            stateThrottleJob.getAndSet(null)?.cancel()
            _playerState.update { state ->
                state.copy(automix = state.automix.copy(
                    currentAnalysis = state.currentSong?.let { analysisEngine.getCached(it.id) },
                    nextMatchedAnalysis = playlist.getOrNull(state.currentIndex + 1)?.let { analysisEngine.getCached(it.id) },
                    analyzedTracks = analysisEngine.getAllCached()
                ))
            }
        } else if (stateThrottleJob.get()?.isActive != true) {
            val job = scope.launch {
                delay(500L)
                lastStatePushMs.set(android.os.SystemClock.elapsedRealtime())
                _playerState.update { state ->
                    state.copy(automix = state.automix.copy(
                        currentAnalysis = state.currentSong?.let { analysisEngine.getCached(it.id) },
                        nextMatchedAnalysis = playlist.getOrNull(state.currentIndex + 1)?.let { analysisEngine.getCached(it.id) },
                        analyzedTracks = analysisEngine.getAllCached()
                    ))
                }
            }
            stateThrottleJob.set(job)
        }
    }

    suspend fun analyzeLibrarySong(song: Song, force: Boolean) {
        analysisEngine.analyzeSong(song, force)
        notifyLibraryAnalysisProgress(forceImmediate = false)
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val stateStore = PlaybackStateStore(context)
    @Volatile private var hasRestoredState = false
    @Volatile private var lastPersistedAtMs = 0L
    @Volatile private var standardCrossfadeSeconds = 0
    @Volatile private var scrobbleBroadcastsEnabled = false
    @Volatile private var replayGainMode = ReplayGainMode.OFF
    @Volatile private var replayGainPreampDb = 0f
    private val songFilePathMap = java.util.concurrent.ConcurrentHashMap<Long, String>()

    private val media3AudioAttrs = AudioAttributes.Builder()
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .setUsage(C.USAGE_MEDIA)
        .build()

    // Shared single-AudioTrack mixer summing both decks sample-accurately
    private val audioMixer = SingleAudioTrackMixer()
    val audioSessionId: Int get() = audioMixer.audioSessionId

    private var sleepTimerJob: Job? = null
    private var sleepTimerStopAfterTrack: Boolean = false
    private var sleepTimerEndRealtimeMs: Long = 0L
    private val channelA = audioMixer.createChannel("A")
    private val channelB = audioMixer.createChannel("B")

    // Dedicated real-time Biquad DJ EQ processors for each deck
    private val eqProcessorA = AutomixEqAudioProcessor()
    private val eqProcessorB = AutomixEqAudioProcessor()

    // Two ExoPlayer decks decoding into the shared mixer with custom EQ AudioProcessors
    private val deckA: ExoPlayer = buildDeckWithEq(context, eqProcessorA, channelA)
    private val deckB: ExoPlayer = buildDeckWithEq(context, eqProcessorB, channelB)

    @OptIn(UnstableApi::class)
    private fun buildDeckWithEq(
        context: Context,
        eqProcessor: AutomixEqAudioProcessor,
        channel: SingleAudioTrackMixer.DeckChannel
    ): ExoPlayer {
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink = MixerDeckAudioSink(channel, eqProcessor, audioMixer)
        }
        return ExoPlayer.Builder(context, renderersFactory)
            .setAudioAttributes(media3AudioAttrs, false)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    private fun getEqForDeck(deck: ExoPlayer): AutomixEqAudioProcessor {
        return if (deck === deckA) eqProcessorA else eqProcessorB
    }

    private fun getChannelForDeck(deck: ExoPlayer): SingleAudioTrackMixer.DeckChannel {
        return if (deck === deckA) channelA else channelB
    }

    private fun applyTrackNormalization(deck: ExoPlayer, songId: Long?, immediate: Boolean = false) {
        val rampMs = if (immediate) 0L else 1500L
        val mode = replayGainMode
        if (mode != ReplayGainMode.OFF && songId != null) {
            val path = songFilePathMap[songId] ?: playlist.firstOrNull { it.id == songId }?.filePath.orEmpty()
            if (path.isNotBlank()) {
                val preamp = replayGainPreampDb
                scope.launch(Dispatchers.IO) {
                    val rgGain = ReplayGainParser.getOrParse(path).computeLinearGain(mode, preamp)
                    val finalGain = rgGain ?: if (_playerState.value.automix.isEnabled) {
                        LoudnessNormalizer.gain(analysisEngine.getCached(songId))
                    } else 1f
                    withContext(Dispatchers.Main) {
                        if (crossfadeJob?.isActive != true && _playerState.value.currentSong?.id == songId) {
                            getEqForDeck(deck).setNormalizationGain(finalGain, rampMs)
                        }
                    }
                }
                return
            }
        }
        val gain = if (_playerState.value.automix.isEnabled) LoudnessNormalizer.gain(songId?.let { analysisEngine.getCached(it) }) else 1f
        getEqForDeck(deck).setNormalizationGain(gain, rampMs)
    }

    private fun restoreEchoQueue() {
        val deck = echoTailDeck ?: return
        echoTailDeck = null
        if (deck.mediaItemCount < playlist.size) {
            deck.addMediaItems(buildMediaItems(playlist.drop(deck.mediaItemCount)))
        }
    }

    var activeDeck: ExoPlayer = deckA
        private set
    private var inactiveDeck: ExoPlayer = deckB
    private var transitionIncomingDeck: ExoPlayer? = null
    private var echoTailDeck: ExoPlayer? = null

    private val sessionDeckA: Player = buildSessionPlayer(deckA)
    private val sessionDeckB: Player = buildSessionPlayer(deckB)
    val sessionPlayer: Player
        get() = if (activeDeck === deckA) sessionDeckA else sessionDeckB

    private fun buildSessionPlayer(deck: Player): Player = AutomixSessionPlayer(
        deck = deck,
        onPlay = ::play,
        onPause = ::pauseInternal,
        onStop = {
            pauseInternal()
            activeDeck.stop()
        },
        onSeek = ::seekTo,
        onSeekToItem = { index, position ->
            lastManualSeekTimeMs = System.currentTimeMillis()
            cancelActiveCrossfade()
        cancelTempoGlide()
        listeningGuard.enter(0L)
            activeDeck.seekTo(index, position)
            listeningGuard.onManualSeek()
        },
        onNext = ::skipToNext,
        onPrevious = ::skipToPrevious
    )

    private var mediaSession: MediaSession? = null

    private val _playerState = MutableStateFlow(PlayerState())
    val playerState: StateFlow<PlayerState> = _playerState.asStateFlow()

    private val playlist = mutableListOf<Song>()
    private val originalQueueOrder = mutableListOf<Song>()
    private val savedTransitions = mutableMapOf<String, SavedTransition>()
    private val userLockedNextForSongId = mutableSetOf<Long>()
    private val smartQueueProgress = SmartQueueProgress()
    private var globalPreferences = AutomixPreferences(transitionDurationMs = 8000L)
    private var preferences = AutomixPreferences(transitionDurationMs = 8000L)
    private var defaultAutomixMode = AutomixMode.AUTO_DJ
    private var manualSkipStyle = com.sona.player.automix.ManualSkipStyle.QUICK_FADE
    private var activePlaylistId: Long? = null
    private var playlistDurationOverrideMs: Long? = null
    private var savedModeBeforePlaylistOverride: AutomixMode? = null
    private var activeCustomTransitions: Map<String, CustomTransitionOverride> = emptyMap()
    private var userPlaybackSpeed: Float = 1.0f
    private var userPreservePitch: Boolean = true
    private var shuffleSession = SmartShuffleSession()

    private fun playbackParams(speed: Float, preservePitch: Boolean): PlaybackParameters =
        PlaybackParameters(speed, if (preservePitch) 1f else speed)
    private var needsNewShuffleSession = true

    private fun effectivePreferences(): AutomixPreferences =
        globalPreferences.copy(transitionDurationMs = playlistDurationOverrideMs ?: globalPreferences.transitionDurationMs)

    private suspend fun loadShuffleSession(): SmartShuffleSession {
        val recent = withContext(Dispatchers.IO) {
            com.sona.player.data.database.UserLibraryDatabaseHelper.getInstance(context)
                .getRecentlyPlayedSongIds(System.currentTimeMillis() - 24 * 60 * 60 * 1000L)
        }
        return SmartShuffleSession(kotlin.random.Random.nextLong(), recent)
    }

    private fun applyAutomixPreferences(updated: AutomixPreferences) {
        if (preferences == updated && _playerState.value.automix.preferences == updated) return
        preferences = updated
        _playerState.value = _playerState.value.copy(automix = _playerState.value.automix.copy(preferences = updated))
        transitionRebuildJob?.cancel()
        foregroundPlanJob?.cancel()
        foregroundPlanSource = null
        foregroundPlan = null
        isPrebufferedForIndex = -1
        smartQueueProgress.clear()
        val index = _playerState.value.currentIndex
        rebuildSavedTransitions(index.coerceAtLeast(0))
        if (index in playlist.indices) triggerAnalysisAndSmartQueue(index)
    }

    private var progressTrackerJob: Job? = null
    private var analysisJob: Job? = null
    private var crossfadeJob: Job? = null
    private var tempoGlideJob: Job? = null

    private fun cancelTempoGlide() {
        tempoGlideJob?.cancel()
        tempoGlideJob = null
    }

    private var isPrebufferedForIndex: Int = -1
    private var activeTransitionTargetIndex: Int = -1
    private var lastCompletedTransitionTool: AutomixTransitionTool? = null
    private var duckMultiplier: Float = 1.0f
    private var hasAudioFocus: Boolean = false
    private val listeningGuard = com.sona.player.automix.TrackListeningGuard()
    private var lastManualSeekTimeMs: Long = 0L

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                pauseInternal()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                pauseInternal()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                duckMultiplier = 0.25f
                if (crossfadeJob?.isActive != true) {
                    activeDeck.volume = if (previewLoopJob?.isActive == true) {
                        effectiveDeckVolume(_playerState.value.currentIndex == 0)
                    } else duckMultiplier
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                duckMultiplier = 1.0f
                if (crossfadeJob?.isActive != true) {
                    activeDeck.volume = if (previewLoopJob?.isActive == true) {
                        effectiveDeckVolume(_playerState.value.currentIndex == 0)
                    } else 1.0f
                }
            }
        }
    }

    private val audioFocusRequest: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            FrameworkAudioAttributes.Builder()
                .setUsage(FrameworkAudioAttributes.USAGE_MEDIA)
                .setContentType(FrameworkAudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        .setOnAudioFocusChangeListener(focusChangeListener)
        .build()

    init {
        attachDeckListener(deckA)
        attachDeckListener(deckB)
        scope.launch {
            SettingsRepository.getInstance(context).settingsFlow.map { it.automixPreferences() }
                .distinctUntilChanged().collectLatest {
                    // The audible overlap keeps the immutable plan it started with.
                    while (crossfadeJob?.isActive == true) delay(100L)
                    globalPreferences = it
                    applyAutomixPreferences(effectivePreferences())
                }
        }
        scope.launch {
            SettingsRepository.getInstance(context).settingsFlow
                .map { it.defaultAutomixMode to it.manualSkipStyle }
                .distinctUntilChanged().collectLatest { (defMode, skipStyle) ->
                    defaultAutomixMode = defMode
                    manualSkipStyle = skipStyle
                }
        }
        scope.launch {
            SettingsRepository.getInstance(context).settingsFlow.map { it.audioEffectsConfig() }
                .distinctUntilChanged().collectLatest {
                    audioMixer.masterEffects.updateConfig(it)
                }
        }
        scope.launch {
            SettingsRepository.getInstance(context).settingsFlow.map { it.skipSilence }
                .distinctUntilChanged().collectLatest { enabled ->
                    deckA.skipSilenceEnabled = enabled
                    deckB.skipSilenceEnabled = enabled
                }
        }
        scope.launch {
            SettingsRepository.getInstance(context).settingsFlow.map { it.standardCrossfadeSeconds }
                .distinctUntilChanged().collectLatest { seconds ->
                    standardCrossfadeSeconds = seconds.coerceIn(0, 12)
                }
        }
        scope.launch {
            SettingsRepository.getInstance(context).settingsFlow.map { it.scrobbleBroadcasts }
                .distinctUntilChanged().collectLatest { enabled ->
                    scrobbleBroadcastsEnabled = enabled
                }
        }
        scope.launch {
            var lastSongId: Long? = null
            var lastPlaying: Boolean? = null
            _playerState.map { Triple(it.currentSong, it.isPlaying, it.currentPositionMs) }
                .distinctUntilChanged { a, b -> a.first?.id == b.first?.id && a.second == b.second }
                .collectLatest { (song, isPlaying, posMs) ->
                    if (song == null || !scrobbleBroadcastsEnabled) {
                        lastSongId = song?.id
                        lastPlaying = isPlaying
                        return@collectLatest
                    }
                    val metaChanged = song.id != lastSongId
                    if (metaChanged || isPlaying != lastPlaying) {
                        lastSongId = song.id
                        lastPlaying = isPlaying
                        Scrobbler.notifyTrackState(context, song, isPlaying, posMs, metaChanged)
                    }
                }
        }
        scope.launch {
            SettingsRepository.getInstance(context).settingsFlow
                .map { it.replayGainMode to it.replayGainPreampDb }
                .distinctUntilChanged().collectLatest { (mode, preamp) ->
                    replayGainMode = mode
                    replayGainPreampDb = preamp
                    if (crossfadeJob?.isActive != true) {
                        applyTrackNormalization(activeDeck, _playerState.value.currentSong?.id, immediate = false)
                    }
                }
        }
    }

    fun attachMediaSession(session: MediaSession) {
        this.mediaSession = session
        session.player = sessionPlayer
    }

    fun detachMediaSession(session: MediaSession) {
        if (this.mediaSession === session) {
            this.mediaSession = null
        }
    }

    private fun requestAudioFocus(): Boolean {
        if (hasAudioFocus) return true
        val res = audioManager.requestAudioFocus(audioFocusRequest)
        hasAudioFocus = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        return hasAudioFocus
    }

    private fun attachDeckListener(deck: ExoPlayer) {
        deck.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                    pauseInternal()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (deck !== activeDeck) return
                listeningGuard.tick(android.os.SystemClock.elapsedRealtime(), isPlaying,
                    deck.currentPosition, deck.playbackParameters.speed)
                _playerState.value = _playerState.value.copy(isPlaying = isPlaying)
                if (isPlaying) {
                    startTrackingProgress()
                } else if (crossfadeJob?.isActive != true) {
                    stopTrackingProgress()
                }
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo, reason: Int) {
                if (deck === activeDeck) listeningGuard.discontinuity()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (deck !== activeDeck) {
                    // Prevent inactive/outgoing deck from auto-advancing and playing the next track during a crossfade
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                        deck.pause()
                        deck.volume = 0f
                    }
                    return
                }
                if (crossfadeJob?.isActive == true) {
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                        deck.pause()
                        deck.volume = 0f
                    }
                    return // Handled by crossfade engine
                }

                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && sleepTimerStopAfterTrack) {
                    cancelSleepTimer()
                    pauseInternal()
                    deck.seekTo(0L)
                    _playerState.value = _playerState.value.copy(
                        currentSong = playlist.getOrNull(deck.currentMediaItemIndex),
                        currentIndex = deck.currentMediaItemIndex,
                        currentPositionMs = 0L
                    )
                    return
                }

                cancelTempoGlide()
                listeningGuard.enter(deck.currentPosition)
                val currentIdx = deck.currentMediaItemIndex
                val song = playlist.getOrNull(currentIdx)
                applyTrackNormalization(deck, song?.id)
                val duration = deck.duration.takeIf { it > 0 } ?: (song?.durationMs ?: 0L)

                isPrebufferedForIndex = -1

                val upcomingSong = playlist.getOrNull(currentIdx + 1)
                val upcomingAnalysis = upcomingSong?.let { analysisEngine.getCached(it.id) }

                _playerState.value = _playerState.value.copy(
                    currentSong = song,
                    currentIndex = currentIdx,
                    smartQueueUpdatedAtMs = 0L,
                    durationMs = duration,
                    currentPositionMs = deck.currentPosition.coerceAtLeast(0L),
                    automix = _playerState.value.automix.copy(
                        entryPositionMs = listeningGuard.entryPositionMs,
                        currentAnalysis = song?.let { analysisEngine.getCached(it.id) },
                        transitionTargetSong = null,
                        nextMatchedSong = upcomingSong,
                        nextMatchedAnalysis = upcomingAnalysis,
                        isTransitioning = false,
                        transitionProgress = 0f
                    )
                )

                if (song != null) {
                    persistPlaybackState(force = true)
                    scope.launch(Dispatchers.IO) {
                        com.sona.player.data.database.UserLibraryDatabaseHelper.getInstance(context).recordPlay(song.id)
                    }
                    triggerAnalysisAndSmartQueue(currentIdx)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (deck !== activeDeck) return
                if (playbackState == Player.STATE_ENDED && deck.playWhenReady && crossfadeJob?.isActive != true) {
                    if (sleepTimerStopAfterTrack) {
                        cancelSleepTimer()
                        pauseInternal()
                        return
                    }
                    scope.launch {
                        if (deck === activeDeck && deck.playbackState == Player.STATE_ENDED &&
                            deck.playWhenReady && crossfadeJob?.isActive != true) advanceAfterEnd()
                    }
                }
                if (playbackState == Player.STATE_READY) {
                    val duration = deck.duration.takeIf { it > 0 }
                        ?: (_playerState.value.currentSong?.durationMs ?: 0L)
                    _playerState.value = _playerState.value.copy(durationMs = duration)
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                android.util.Log.e("SonaAutomix", "Deck playback error active=${deck === activeDeck}", error)
                if (deck === activeDeck && deck.playWhenReady && crossfadeJob?.isActive != true) {
                    scope.launch {
                        if (deck === activeDeck && deck.playerError != null && deck.playWhenReady &&
                            crossfadeJob?.isActive != true) advanceAfterEnd()
                    }
                }
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (deck !== activeDeck) return
                _playerState.value = _playerState.value.copy(isShuffleEnabled = shuffleModeEnabled)
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                if (deck !== activeDeck) return
                _playerState.value = _playerState.value.copy(repeatMode = repeatMode)
            }
        })
    }

    fun playQueue(songs: List<Song>, startIndex: Int = 0, playlistConfig: PlaylistPlaybackConfig? = null) {
        previewLoopJob?.cancel()
        previewLoopJob = null
        previewMuteOutgoing = false
        previewMuteIncoming = false
        playQueueInternal(songs, startIndex, playlistConfig)
    }

    private fun playQueueInternal(
        songs: List<Song>,
        startIndex: Int = 0,
        playlistConfig: PlaylistPlaybackConfig? = null,
        initialPositionMs: Long = 0L,
        isPreview: Boolean = false
    ) {
        if (songs.isEmpty()) return
        cancelActiveCrossfade()
        cancelTempoGlide()
        listeningGuard.enter(0L)

        activePlaylistId = playlistConfig?.playlistId
        activeCustomTransitions = playlistConfig?.customTransitions ?: emptyMap()
        playlistDurationOverrideMs = playlistConfig?.transitionDurationMsOverride
        if (playlistConfig?.automixModeOverride != null) {
            if (savedModeBeforePlaylistOverride == null) {
                savedModeBeforePlaylistOverride = _playerState.value.automix.mode
            }
            val overrideMode = playlistConfig.automixModeOverride
            _playerState.value = _playerState.value.copy(
                automix = _playerState.value.automix.copy(
                    isEnabled = (overrideMode != AutomixMode.OFF),
                    mode = overrideMode
                )
            )
        } else if (savedModeBeforePlaylistOverride != null) {
            val restored = savedModeBeforePlaylistOverride!!
            savedModeBeforePlaylistOverride = null
            _playerState.value = _playerState.value.copy(
                automix = _playerState.value.automix.copy(
                    isEnabled = (restored != AutomixMode.OFF),
                    mode = restored
                )
            )
        }
        preferences = effectivePreferences()

        needsNewShuffleSession = true
        lastCompletedTransitionTool = null
        originalQueueOrder.clear()
        originalQueueOrder.addAll(songs)

        playlist.clear()
        playlist.addAll(songs)
        songs.forEach { if (it.filePath.isNotBlank()) songFilePathMap[it.id] = it.filePath }
        clearSavedTransitions()
        userLockedNextForSongId.clear()

        val safeIndex = startIndex.coerceIn(0, songs.lastIndex)
        if (_playerState.value.shuffleMode == ShuffleMode.RANDOM && safeIndex + 1 < playlist.size) {
            val upcomingShuffled = playlist.subList(safeIndex + 1, playlist.size).shuffled()
            for (k in upcomingShuffled.indices) {
                playlist[safeIndex + 1 + k] = upcomingShuffled[k]
            }
        }

        val mediaItems = buildMediaItems(playlist)

        val canPlay = requestAudioFocus()

        activeDeck.shuffleModeEnabled = false
        inactiveDeck.shuffleModeEnabled = false
        activeDeck.volume = if (isPreview && previewMuteOutgoing) 0f else 1.0f * duckMultiplier
        activeDeck.playbackParameters = playbackParams(userPlaybackSpeed, userPreservePitch)
        applyTrackNormalization(activeDeck, playlist[safeIndex].id, immediate = true)
        activeDeck.setMediaItems(mediaItems, safeIndex, initialPositionMs)
        activeDeck.prepare()
        activeDeck.playWhenReady = canPlay

        val initialSong = playlist[safeIndex]
        val cachedAnalysis = analysisEngine.getCached(initialSong.id)
        rebuildSavedTransitions(safeIndex)

        _playerState.value = _playerState.value.copy(
            currentQueue = playlist.toList(),
            currentIndex = safeIndex,
            currentSong = initialSong,
            smartQueueUpdatedAtMs = 0L,
            durationMs = initialSong.durationMs,
            currentPositionMs = initialPositionMs,
            automix = _playerState.value.automix.copy(
                preferences = preferences,
                currentAnalysis = cachedAnalysis,
                transitionTargetSong = null,
                transitionFromSongId = null,
                nextMatchedSong = playlist.getOrNull(safeIndex + 1),
                nextMatchedAnalysis = playlist.getOrNull(safeIndex + 1)?.let { analysisEngine.getCached(it.id) },
                isTransitioning = false,
                transitionProgress = 0f,
                activeTempoRatio = userPlaybackSpeed,
                analyzedTracks = analysisEngine.getAllCached(),
                savedTransitions = savedTransitions.toMap(),
                customTransitions = activeCustomTransitions
            )
        )

        if (isPreview) {
            listeningGuard.onManualSeek()
            lastManualSeekTimeMs = 0L
            if (songs.size > 1) prebufferInactiveDeck(1)
        } else {
            hasRestoredState = true
            persistPlaybackState(force = true)
            triggerAnalysisAndSmartQueue(safeIndex)
            scope.launch(Dispatchers.IO) {
                com.sona.player.data.database.UserLibraryDatabaseHelper.getInstance(context).recordPlay(initialSong.id)
            }
        }
    }

    /**
     * Restores the last persisted queue, track position, shuffle, repeat, automix mode,
     * and playback speed paused on startup if nothing is currently loaded.
     */
    fun restorePlaybackState(librarySongs: List<Song>) {
        if (hasRestoredState || playlist.isNotEmpty() || activeDeck.isPlaying || librarySongs.isEmpty()) return
        hasRestoredState = true
        scope.launch {
            val saved = withContext(Dispatchers.IO) { stateStore.load() } ?: return@launch
            if (playlist.isNotEmpty() || activeDeck.isPlaying) return@launch
            val (restoredQueue, indexAndPos) = saved.resolveQueue(librarySongs) ?: return@launch
            val (safeIndex, safePos) = indexAndPos

            originalQueueOrder.clear()
            originalQueueOrder.addAll(restoredQueue)
            playlist.clear()
            playlist.addAll(restoredQueue)
            restoredQueue.forEach { if (it.filePath.isNotBlank()) songFilePathMap[it.id] = it.filePath }

            userPlaybackSpeed = saved.playbackSpeed
            userPreservePitch = saved.preservePitch
            activeDeck.repeatMode = saved.repeatMode
            inactiveDeck.repeatMode = saved.repeatMode
            activeDeck.playbackParameters = playbackParams(saved.playbackSpeed, saved.preservePitch)
            applyTrackNormalization(activeDeck, restoredQueue[safeIndex].id, immediate = true)
            activeDeck.setMediaItems(buildMediaItems(restoredQueue), safeIndex, safePos)
            activeDeck.prepare()
            activeDeck.playWhenReady = false

            val currentSong = restoredQueue[safeIndex]
            val upcomingSong = restoredQueue.getOrNull(safeIndex + 1)
            _playerState.value = _playerState.value.copy(
                currentQueue = restoredQueue,
                currentIndex = safeIndex,
                currentSong = currentSong,
                isPlaying = false,
                currentPositionMs = safePos,
                durationMs = currentSong.durationMs,
                isShuffleEnabled = saved.shuffleMode != ShuffleMode.OFF,
                shuffleMode = saved.shuffleMode,
                repeatMode = saved.repeatMode,
                playbackSpeed = saved.playbackSpeed,
                preservePitch = saved.preservePitch,
                automix = _playerState.value.automix.copy(
                    isEnabled = saved.automixMode != AutomixMode.OFF,
                    mode = saved.automixMode,
                    currentAnalysis = analysisEngine.getCached(currentSong.id),
                    nextMatchedSong = upcomingSong,
                    nextMatchedAnalysis = upcomingSong?.let { analysisEngine.getCached(it.id) },
                    activeTempoRatio = saved.playbackSpeed
                )
            )
        }
    }

    private fun persistPlaybackState(force: Boolean = false) {
        if (previewLoopJob?.isActive == true || playlist.isEmpty()) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - lastPersistedAtMs < 5_000L) return
        lastPersistedAtMs = now
        val state = _playerState.value
        val snapshot = PersistedPlaybackState(
            queueSongIds = playlist.map { it.id },
            currentIndex = state.currentIndex.coerceIn(0, playlist.lastIndex),
            positionMs = activeDeck.currentPosition.coerceAtLeast(0L),
            shuffleMode = state.shuffleMode,
            repeatMode = state.repeatMode,
            automixMode = state.automix.mode,
            playbackSpeed = userPlaybackSpeed,
            preservePitch = userPreservePitch,
            updatedAtMs = System.currentTimeMillis()
        )
        scope.launch(Dispatchers.IO) {
            stateStore.save(snapshot)
        }
    }

    private fun effectiveDeckVolume(isOutgoingDeckInPreview: Boolean): Float {
        if (previewLoopJob?.isActive != true) return duckMultiplier
        val muted = if (isOutgoingDeckInPreview) previewMuteOutgoing else previewMuteIncoming
        return if (muted) 0f else duckMultiplier
    }

    private var previewLoopJob: Job? = null
    @Volatile private var previewMuteOutgoing = false
    @Volatile private var previewMuteIncoming = false

    fun setPreviewMute(muteOutgoing: Boolean, muteIncoming: Boolean) {
        previewMuteOutgoing = muteOutgoing
        previewMuteIncoming = muteIncoming
        if (previewLoopJob?.isActive == true) {
            if (crossfadeJob?.isActive != true) {
                activeDeck.volume = effectiveDeckVolume(_playerState.value.currentIndex == 0)
            } else {
                val incoming = transitionIncomingDeck
                val outgoing = if (incoming === deckA) deckB else if (incoming === deckB) deckA else null
                outgoing?.volume = effectiveDeckVolume(true)
                incoming?.volume = effectiveDeckVolume(false)
            }
        }
    }

    fun previewTransition(
        fromSong: Song,
        toSong: Song,
        override: CustomTransitionOverride,
        playlistMode: AutomixMode? = null
    ) {
        previewLoopJob?.cancel()
        val previewMode = playlistMode?.takeIf { it != AutomixMode.OFF } ?: AutomixMode.AUTO_DJ
        val config = PlaylistPlaybackConfig(
            playlistId = null,
            automixModeOverride = previewMode,
            customTransitions = mapOf(SavedTransition.key(fromSong.id, toSong.id) to override)
        )
        val fromAnalysis = analysisEngine.getCached(fromSong.id)
        val toAnalysis = analysisEngine.getCached(toSong.id)
        val planned = if (fromAnalysis != null && toAnalysis != null) {
            TransitionPlanner.plan(fromAnalysis, toAnalysis, previewMode, preferences = preferences, override = override)
        } else null
        val mixOutMs = override.mixOutMs
            ?: planned?.mixOutMs
            ?: (fromSong.durationMs - 12_000L).coerceAtLeast((fromSong.durationMs * 0.78f).toLong())
        val durationMs = override.durationMs ?: planned?.durationMs ?: 8000L

        previewLoopJob = scope.launch {
            while (isActive) {
                val seekTarget = (mixOutMs - 1500L).coerceAtLeast(0L)
                playQueueInternal(listOf(fromSong, toSong), 0, config, initialPositionMs = seekTarget, isPreview = true)

                val deadlineMs = android.os.SystemClock.elapsedRealtime() + 1500L + durationMs + 6000L
                while (isActive && android.os.SystemClock.elapsedRealtime() < deadlineMs) {
                    val state = _playerState.value
                    if (state.currentIndex == 1 && !state.automix.isTransitioning) break
                    if (!activeDeck.playWhenReady && crossfadeJob?.isActive != true) return@launch
                    delay(150L)
                }
                delay(2000L)
                if (!isActive || (!activeDeck.playWhenReady && crossfadeJob?.isActive != true)) break
            }
        }
    }

    fun stopTransitionPreview() {
        previewLoopJob?.cancel()
        previewLoopJob = null
        previewMuteOutgoing = false
        previewMuteIncoming = false
        cancelActiveCrossfade()
        cancelTempoGlide()
        pauseInternal()
    }

    fun togglePlayPause() {
        if (activeDeck.isPlaying) {
            pauseInternal()
        } else {
            play()
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.takeIf { it.isFinite() }?.coerceIn(0.5f, 2.0f) ?: 1.0f
        userPlaybackSpeed = clamped
        if (crossfadeJob?.isActive != true) {
            cancelTempoGlide()
            activeDeck.playbackParameters = playbackParams(clamped, userPreservePitch)
            _playerState.value = _playerState.value.copy(
                playbackSpeed = clamped,
                automix = _playerState.value.automix.copy(activeTempoRatio = clamped)
            )
        } else {
            _playerState.value = _playerState.value.copy(playbackSpeed = clamped)
        }
        persistPlaybackState(force = true)
    }

    fun setPreservePitch(preserve: Boolean) {
        userPreservePitch = preserve
        if (crossfadeJob?.isActive != true) {
            activeDeck.playbackParameters = playbackParams(userPlaybackSpeed, preserve)
        }
        _playerState.value = _playerState.value.copy(preservePitch = preserve)
        persistPlaybackState(force = true)
    }

    fun startSleepTimer(durationMinutes: Int) {
        if (durationMinutes <= 0) {
            cancelSleepTimer()
            return
        }
        sleepTimerJob?.cancel()
        sleepTimerStopAfterTrack = false
        val durationMs = durationMinutes * 60_000L
        sleepTimerEndRealtimeMs = android.os.SystemClock.elapsedRealtime() + durationMs
        _playerState.value = _playerState.value.copy(
            sleepTimer = SleepTimerState(remainingMs = durationMs, stopAfterCurrentTrack = false)
        )
        sleepTimerJob = scope.launch {
            while (isActive) {
                val remaining = sleepTimerEndRealtimeMs - android.os.SystemClock.elapsedRealtime()
                if (remaining <= 0L) {
                    cancelSleepTimer()
                    pauseInternal()
                    break
                }
                _playerState.value = _playerState.value.copy(
                    sleepTimer = SleepTimerState(remainingMs = remaining, stopAfterCurrentTrack = false)
                )
                delay(minOf(1000L, remaining))
            }
        }
    }

    fun setSleepTimerStopAfterTrack(enabled: Boolean) {
        if (enabled) {
            sleepTimerJob?.cancel()
            sleepTimerJob = null
            sleepTimerEndRealtimeMs = 0L
        }
        sleepTimerStopAfterTrack = enabled
        _playerState.value = _playerState.value.copy(
            sleepTimer = SleepTimerState(
                remainingMs = if (enabled) null else _playerState.value.sleepTimer.remainingMs,
                stopAfterCurrentTrack = enabled
            )
        )
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepTimerStopAfterTrack = false
        sleepTimerEndRealtimeMs = 0L
        if (_playerState.value.sleepTimer.isActive) {
            _playerState.value = _playerState.value.copy(sleepTimer = SleepTimerState())
        }
    }

    private fun play() {
        if (requestAudioFocus()) {
            if (activeDeck.playbackState == Player.STATE_IDLE) activeDeck.prepare()
            activeDeck.play()
        }
    }

    private fun pauseInternal() {
        if (crossfadeJob?.isActive == true) {
            cancelActiveCrossfade()
        cancelTempoGlide()
        listeningGuard.enter(0L)
        }
        channelA.clearStartGate()
        channelB.clearStartGate()
        activeDeck.pause()
        inactiveDeck.pause()
        persistPlaybackState(force = true)
    }

    fun seekTo(positionMs: Long) {
        lastManualSeekTimeMs = System.currentTimeMillis()
        cancelTempoGlide()
        if (crossfadeJob?.isActive == true) {
            cancelActiveCrossfade()
        cancelTempoGlide()
        listeningGuard.enter(0L)
        }
        activeDeck.seekTo(positionMs)
        listeningGuard.onManualSeek()
        _playerState.value = _playerState.value.copy(
            currentPositionMs = activeDeck.currentPosition.coerceAtLeast(0L)
        )
        persistPlaybackState(force = true)
    }

    fun skipToNext() {
        if (crossfadeJob?.isActive == true) {
            // If user taps Next during an Automix transition, jump immediately to the incoming track
            completeCrossfadeImmediately()
            return
        }
        val curIdx = _playerState.value.currentIndex
        val nextIdx = curIdx + 1
        val nextSong = playlist.getOrNull(nextIdx)
        if (_playerState.value.automix.isEnabled && activeDeck.isPlaying && nextSong != null) {
            when (manualSkipStyle) {
                com.sona.player.automix.ManualSkipStyle.INSTANT -> {
                    if (activeDeck.hasNextMediaItem()) activeDeck.seekToNextMediaItem()
                }
                com.sona.player.automix.ManualSkipStyle.QUICK_FADE -> {
                    startCrossfadeTransition(nextIdx, nextSong, customDurationMs = 3000L)
                }
                com.sona.player.automix.ManualSkipStyle.FULL_TRANSITION -> {
                    startCrossfadeTransition(nextIdx, nextSong, customDurationMs = preferences.transitionDurationMs ?: 5500L)
                }
            }
            return
        }
        if (activeDeck.hasNextMediaItem()) {
            activeDeck.seekToNextMediaItem()
        }
    }

    /**
     * Jumps or smoothly DJ-transitions to a specific track index from the Queue Menu.
     */
    fun skipToQueueIndex(targetIndex: Int) {
        if (targetIndex !in playlist.indices) return
        val curIdx = _playerState.value.currentIndex
        if (targetIndex == curIdx) return

        if (crossfadeJob?.isActive == true) {
            cancelActiveCrossfade()
        cancelTempoGlide()
        listeningGuard.enter(0L)
        }

        val targetSong = playlist[targetIndex]
        if (_playerState.value.automix.isEnabled && activeDeck.isPlaying) {
            // Perform a smooth 5.5s DJ EQ Automix transition directly into the selected queue track
            startCrossfadeTransition(targetIndex, targetSong, customDurationMs = 5500L)
        } else {
            activeDeck.seekToDefaultPosition(targetIndex)
            play()
        }
    }

    /**
     * Moves a track within the queue (e.g. Up / Down / Play Next) while preserving and recalculating DJ transitions.
     */
    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in playlist.indices || toIndex !in playlist.indices || fromIndex == toIndex) return
        val curIdx = _playerState.value.currentIndex
        if (fromIndex == curIdx || toIndex <= curIdx) return // Keep played history & active item stable
        if (crossfadeJob?.isActive == true) return

        isPrebufferedForIndex = -1
        smartQueueProgress.clear()
        val movedSong = playlist.removeAt(fromIndex)
        playlist.add(toIndex, movedSong)
        if (activeDeck.mediaItemCount > fromIndex && activeDeck.mediaItemCount > toIndex) {
            activeDeck.moveMediaItem(fromIndex, toIndex)
        }

        // Lock the transition for the current song if the user explicitly placed a song at curIdx + 1
        playlist.getOrNull(curIdx)?.let { curSong ->
            if (toIndex == curIdx + 1 || fromIndex == curIdx + 1) {
                userLockedNextForSongId.add(curSong.id)
                isPrebufferedForIndex = -1
            }
        }
        playlist.getOrNull(toIndex - 1)?.let { prevSong ->
            userLockedNextForSongId.add(prevSong.id)
        }

        rebuildSavedTransitions(curIdx)
        val nextSong = playlist.getOrNull(curIdx + 1)
        val nextAnalysis = nextSong?.let { analysisEngine.getCached(it.id) }
        val topTransition = if (nextSong != null) {
            savedTransitions[SavedTransition.key(playlist[curIdx].id, nextSong.id)]
        } else null

        _playerState.value = _playerState.value.copy(
            currentQueue = playlist.toList(),
            automix = _playerState.value.automix.copy(
                nextMatchedSong = nextSong,
                nextMatchedAnalysis = nextAnalysis,
                matchScorePercent = topTransition?.matchScorePercent ?: _playerState.value.automix.matchScorePercent,
                savedTransitions = savedTransitions.toMap()
            )
        )
        persistPlaybackState(force = true)
    }

    /**
     * Removes a track from the upcoming queue and updates adjacent DJ transition links.
     */
    fun removeFromQueue(index: Int) {
        val curIdx = _playerState.value.currentIndex
        if (index !in playlist.indices || index == curIdx) return
        if (crossfadeJob?.isActive == true) return

        isPrebufferedForIndex = -1
        smartQueueProgress.clear()
        val removed = playlist.removeAt(index)
        val origIdx = originalQueueOrder.indexOfFirst { it.id == removed.id }
        if (origIdx >= 0) originalQueueOrder.removeAt(origIdx)
        if (activeDeck.mediaItemCount > index) {
            activeDeck.removeMediaItem(index)
        }

        val newCurIdx = if (index < curIdx) curIdx - 1 else curIdx
        if (index == curIdx + 1) {
            isPrebufferedForIndex = -1
        }

        rebuildSavedTransitions(newCurIdx)
        val nextSong = playlist.getOrNull(newCurIdx + 1)
        val nextAnalysis = nextSong?.let { analysisEngine.getCached(it.id) }

        _playerState.value = _playerState.value.copy(
            currentQueue = playlist.toList(),
            currentIndex = newCurIdx,
            automix = _playerState.value.automix.copy(
                nextMatchedSong = nextSong,
                nextMatchedAnalysis = nextAnalysis,
                savedTransitions = savedTransitions.toMap()
            )
        )
        persistPlaybackState(force = true)
    }

    /**
     * Inserts a track immediately after the currently playing track in the queue.
     */
    fun playNext(song: Song) {
        if (playlist.isEmpty()) {
            playQueue(listOf(song), 0)
            return
        }
        val curIdx = _playerState.value.currentIndex
        val insertIndex = (curIdx + 1).coerceAtMost(playlist.size)
        playlist.add(insertIndex, song)
        originalQueueOrder.add(song)
        if (activeDeck.mediaItemCount >= insertIndex) {
            val mediaItem = buildMediaItems(listOf(song)).first()
            activeDeck.addMediaItem(insertIndex, mediaItem)
        }
        playlist.getOrNull(curIdx)?.let { curSong ->
            userLockedNextForSongId.add(curSong.id)
        }
        isPrebufferedForIndex = -1
        rebuildSavedTransitions(curIdx)
        val nextSong = playlist.getOrNull(curIdx + 1)
        val nextAnalysis = nextSong?.let { analysisEngine.getCached(it.id) }
        val topTransition = if (nextSong != null && curIdx in playlist.indices) {
            savedTransitions[SavedTransition.key(playlist[curIdx].id, nextSong.id)]
        } else null

        _playerState.value = _playerState.value.copy(
            currentQueue = playlist.toList(),
            automix = _playerState.value.automix.copy(
                nextMatchedSong = nextSong,
                nextMatchedAnalysis = nextAnalysis,
                matchScorePercent = topTransition?.matchScorePercent ?: _playerState.value.automix.matchScorePercent,
                savedTransitions = savedTransitions.toMap()
            )
        )
        persistPlaybackState(force = true)
    }

    /**
     * Appends a track to the end of the active playback queue.
     */
    fun addToQueue(song: Song) {
        if (playlist.isEmpty()) {
            playQueue(listOf(song), 0)
            return
        }
        playlist.add(song)
        originalQueueOrder.add(song)
        val mediaItem = buildMediaItems(listOf(song)).first()
        activeDeck.addMediaItem(mediaItem)

        val curIdx = _playerState.value.currentIndex
        rebuildSavedTransitions(curIdx)
        val nextSong = playlist.getOrNull(curIdx + 1)
        val nextAnalysis = nextSong?.let { analysisEngine.getCached(it.id) }

        _playerState.value = _playerState.value.copy(
            currentQueue = playlist.toList(),
            automix = _playerState.value.automix.copy(
                nextMatchedSong = nextSong,
                nextMatchedAnalysis = nextAnalysis,
                savedTransitions = savedTransitions.toMap()
            )
        )
        persistPlaybackState(force = true)
    }

    fun skipToPrevious() {
        cancelTempoGlide()
        if (crossfadeJob?.isActive == true) {
            cancelActiveCrossfade()
        cancelTempoGlide()
        listeningGuard.enter(0L)
        }
        if (activeDeck.currentPosition > 4000L) {
            activeDeck.seekTo(0L)
        } else if (activeDeck.hasPreviousMediaItem()) {
            activeDeck.seekToPreviousMediaItem()
        } else {
            activeDeck.seekTo(0L)
        }
    }

    /**
     * Cycles Queue Shuffle Mode:
     * OFF (Sequential) -> RANDOM (Random Shuffle) -> SMART (Harmonic BPM & Energy DJ Shuffle) -> OFF
     */
    fun toggleShuffle() {
        smartQueueProgress.clear()
        val currentShuffle = _playerState.value.shuffleMode
        val nextShuffle = when (currentShuffle) {
            ShuffleMode.OFF -> ShuffleMode.RANDOM
            ShuffleMode.RANDOM -> ShuffleMode.SMART
            ShuffleMode.SMART -> ShuffleMode.OFF
        }

        activeDeck.shuffleModeEnabled = false
        inactiveDeck.shuffleModeEnabled = false

        val curIdx = _playerState.value.currentIndex
        if (crossfadeJob?.isActive != true && curIdx in playlist.indices && curIdx + 1 < playlist.size) {
            when (nextShuffle) {
                ShuffleMode.RANDOM -> {
                    userLockedNextForSongId.clear()
                    val upcomingShuffled = playlist.subList(curIdx + 1, playlist.size).shuffled()
                    for (k in upcomingShuffled.indices) {
                        playlist[curIdx + 1 + k] = upcomingShuffled[k]
                    }
                    syncUpcomingDeckMediaItems(curIdx)
                }
                ShuffleMode.OFF -> {
                    userLockedNextForSongId.clear()
                    val alreadyPlayedOrCurrentIds = playlist.subList(0, curIdx + 1).map { it.id }.toHashSet()
                    val restoredUpcoming = originalQueueOrder.filter { it.id !in alreadyPlayedOrCurrentIds }
                    if (restoredUpcoming.size == playlist.size - (curIdx + 1)) {
                        for (k in restoredUpcoming.indices) {
                            playlist[curIdx + 1 + k] = restoredUpcoming[k]
                        }
                        syncUpcomingDeckMediaItems(curIdx)
                    }
                }
                ShuffleMode.SMART -> {
                    // Smart DJ Shuffle will build a transition-aware chain through the upcoming queue
                    userLockedNextForSongId.remove(playlist[curIdx].id)
                }
            }
        }

        isPrebufferedForIndex = -1
        rebuildSavedTransitions(curIdx.coerceAtLeast(0))
        val nextSong = playlist.getOrNull(curIdx + 1)
        val nextAnalysis = nextSong?.let { analysisEngine.getCached(it.id) }

        _playerState.value = _playerState.value.copy(
            isShuffleEnabled = (nextShuffle != ShuffleMode.OFF),
            shuffleMode = nextShuffle,
            smartQueueUpdatedAtMs = 0L,
            currentQueue = playlist.toList(),
            automix = _playerState.value.automix.copy(
                nextMatchedSong = nextSong,
                nextMatchedAnalysis = nextAnalysis,
                savedTransitions = savedTransitions.toMap()
            )
        )

        if (curIdx in playlist.indices) {
            triggerAnalysisAndSmartQueue(curIdx)
        }
        persistPlaybackState(force = true)
    }

    private fun syncUpcomingDeckMediaItems(curIdx: Int) {
        if (curIdx + 1 >= playlist.size) return
        val upcomingItems = buildMediaItems(playlist.subList(curIdx + 1, playlist.size))
        if (activeDeck.mediaItemCount > curIdx + 1) {
            activeDeck.replaceMediaItems(curIdx + 1, activeDeck.mediaItemCount, upcomingItems)
        }
    }

    fun toggleRepeatMode() {
        val nextMode = when (activeDeck.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        activeDeck.repeatMode = nextMode
        inactiveDeck.repeatMode = nextMode
        persistPlaybackState(force = true)
    }

    fun updateActivePlaylistConfig(playlistId: Long, config: PlaylistPlaybackConfig) {
        if (activePlaylistId != playlistId) return
        scope.launch {
            while (crossfadeJob?.isActive == true) delay(100L)
            if (activePlaylistId != playlistId) return@launch
            activeCustomTransitions = config.customTransitions
            playlistDurationOverrideMs = config.transitionDurationMsOverride
            val targetMode = config.automixModeOverride ?: savedModeBeforePlaylistOverride
            if (config.automixModeOverride != null && savedModeBeforePlaylistOverride == null) {
                savedModeBeforePlaylistOverride = _playerState.value.automix.mode
            } else if (config.automixModeOverride == null) {
                savedModeBeforePlaylistOverride = null
            }
            if (targetMode != null) {
                setAutomixMode(targetMode)
            }
            _playerState.value = _playerState.value.copy(
                automix = _playerState.value.automix.copy(customTransitions = activeCustomTransitions)
            )
            applyAutomixPreferences(effectivePreferences())
        }
    }

    fun getAllCachedAnalysis(): Map<Long, TrackAnalysis> = analysisEngine.getAllCached()
    fun getCachedAnalysis(songId: Long): TrackAnalysis? = analysisEngine.getCached(songId)

    fun setAutomixMode(mode: AutomixMode) {
        if (_playerState.value.automix.mode == mode) return
        val newEnabled = (mode != AutomixMode.OFF)
        if (!newEnabled && crossfadeJob?.isActive == true) {
            cancelActiveCrossfade()
        cancelTempoGlide()
        listeningGuard.enter(0L)
        }
        isPrebufferedForIndex = -1
        val curIdx = _playerState.value.currentIndex.coerceAtLeast(0)
        _playerState.value = _playerState.value.copy(
            automix = _playerState.value.automix.copy(
                isEnabled = newEnabled,
                mode = mode
            )
        )
        rebuildSavedTransitions(curIdx)
        _playerState.value = _playerState.value.copy(
            automix = _playerState.value.automix.copy(
                savedTransitions = savedTransitions.toMap()
            )
        )
        if (newEnabled && curIdx in playlist.indices) {
            triggerAnalysisAndSmartQueue(curIdx)
        }
        persistPlaybackState(force = true)
    }

    fun setShuffleMode(mode: ShuffleMode) {
        if (_playerState.value.shuffleMode == mode) return
        if (mode == ShuffleMode.SMART) needsNewShuffleSession = true
        smartQueueProgress.clear()
        activeDeck.shuffleModeEnabled = false
        inactiveDeck.shuffleModeEnabled = false

        val curIdx = _playerState.value.currentIndex
        if (crossfadeJob?.isActive != true && curIdx in playlist.indices && curIdx + 1 < playlist.size) {
            when (mode) {
                ShuffleMode.RANDOM -> {
                    userLockedNextForSongId.clear()
                    val upcomingShuffled = playlist.subList(curIdx + 1, playlist.size).shuffled()
                    for (k in upcomingShuffled.indices) {
                        playlist[curIdx + 1 + k] = upcomingShuffled[k]
                    }
                    syncUpcomingDeckMediaItems(curIdx)
                }
                ShuffleMode.OFF -> {
                    userLockedNextForSongId.clear()
                    val alreadyPlayedOrCurrentIds = playlist.subList(0, curIdx + 1).map { it.id }.toHashSet()
                    val restoredUpcoming = originalQueueOrder.filter { it.id !in alreadyPlayedOrCurrentIds }
                    if (restoredUpcoming.size == playlist.size - (curIdx + 1)) {
                        for (k in restoredUpcoming.indices) {
                            playlist[curIdx + 1 + k] = restoredUpcoming[k]
                        }
                        syncUpcomingDeckMediaItems(curIdx)
                    }
                }
                ShuffleMode.SMART -> {
                    userLockedNextForSongId.remove(playlist[curIdx].id)
                }
            }
        }

        isPrebufferedForIndex = -1
        rebuildSavedTransitions(curIdx.coerceAtLeast(0))
        val nextSong = playlist.getOrNull(curIdx + 1)
        val nextAnalysis = nextSong?.let { analysisEngine.getCached(it.id) }

        _playerState.value = _playerState.value.copy(
            isShuffleEnabled = (mode != ShuffleMode.OFF),
            shuffleMode = mode,
            smartQueueUpdatedAtMs = 0L,
            currentQueue = playlist.toList(),
            automix = _playerState.value.automix.copy(
                nextMatchedSong = nextSong,
                nextMatchedAnalysis = nextAnalysis,
                savedTransitions = savedTransitions.toMap()
            )
        )

        if (mode == ShuffleMode.SMART && curIdx in playlist.indices) {
            triggerAnalysisAndSmartQueue(curIdx)
        }
        persistPlaybackState(force = true)
    }

    /**
     * Cycles Automix mode:
     * AUTO_DJ (Auto Mid/Outro) -> CLASSIC_OUTRO (Outro Mix) -> QUICK_MID_MIX (Mid-Track DJ Set) -> OFF -> AUTO_DJ
     */
    fun toggleAutomix() {
        val currentAutomix = _playerState.value.automix
        val nextMode = when (currentAutomix.mode) {
            AutomixMode.AUTO_DJ -> AutomixMode.CLASSIC_OUTRO
            AutomixMode.CLASSIC_OUTRO -> AutomixMode.QUICK_MID_MIX
            AutomixMode.QUICK_MID_MIX -> AutomixMode.OFF
            AutomixMode.OFF -> defaultAutomixMode.takeIf { it != AutomixMode.OFF } ?: AutomixMode.AUTO_DJ
        }
        val newEnabled = (nextMode != AutomixMode.OFF)
        if (!newEnabled && crossfadeJob?.isActive == true) {
            cancelActiveCrossfade()
        cancelTempoGlide()
        listeningGuard.enter(0L)
        }
        isPrebufferedForIndex = -1
        val curIdx = _playerState.value.currentIndex.coerceAtLeast(0)
        _playerState.value = _playerState.value.copy(
            automix = _playerState.value.automix.copy(
                isEnabled = newEnabled,
                mode = nextMode
            )
        )
        rebuildSavedTransitions(curIdx)
        _playerState.value = _playerState.value.copy(
            automix = _playerState.value.automix.copy(
                savedTransitions = savedTransitions.toMap()
            )
        )
        if (newEnabled && curIdx in playlist.indices) {
            triggerAnalysisAndSmartQueue(curIdx)
        }
        persistPlaybackState(force = true)
    }

    /** Analyze a stable snapshot so reordering cannot skip candidates. SMART continues through the queue. */
    private fun triggerAnalysisAndSmartQueue(currentIndex: Int) {
        analysisJob?.cancel()
        val currentSong = playlist.getOrNull(currentIndex) ?: return
        val smart = _playerState.value.shuffleMode == ShuffleMode.SMART
        val candidates = playlist.drop(currentIndex + 1).let { if (smart) it else it.take(12) }
        analysisJob = scope.launch {
            fun stillCurrent() = _playerState.value.currentIndex == currentIndex &&
                playlist.getOrNull(currentIndex)?.id == currentSong.id
            suspend fun awaitPlayback() {
                while (crossfadeJob?.isActive == true && isActive) delay(250)
            }
            try {
                awaitPlayback()
                if (smart && needsNewShuffleSession) {
                    val session = loadShuffleSession()
                    if (!stillCurrent()) return@launch
                    shuffleSession = session
                    needsNewShuffleSession = false
                    smartQueueProgress.clear()
                }
                if (!stillCurrent()) return@launch
                _playerState.value = _playerState.value.copy(
                    automix = _playerState.value.automix.copy(isAnalyzing = true))
                val currentAnalysis = analysisEngine.analyzeSong(currentSong)
                if (!stillCurrent()) return@launch
                _playerState.value = _playerState.value.copy(
                    automix = _playerState.value.automix.copy(currentAnalysis = currentAnalysis))
                refreshAnalyzedQueue(currentIndex)
                var analyzedCount = 0
                val nextCandidateId = playlist.getOrNull(currentIndex + 1)?.id
                for (candidate in candidates) {
                    if (!isActive || !stillCurrent()) return@launch
                    if (!analysisEngine.needsAnalysis(candidate.id)) continue
                    awaitPlayback()
                    if (playlist.none { it.id == candidate.id }) continue
                    analysisEngine.analyzeSong(candidate)
                    if (!stillCurrent()) return@launch
                    analyzedCount++
                    val isImmediateNext = candidate.id == nextCandidateId || candidate.id == playlist.getOrNull(currentIndex + 1)?.id
                    if (isImmediateNext || analyzedCount % 4 == 0) {
                        refreshAnalyzedQueue(currentIndex, candidate.id)
                    }
                    delay(if (isImmediateNext) 100 else 150)
                }
                if (analyzedCount % 4 != 0 && stillCurrent()) {
                    refreshAnalyzedQueue(currentIndex)
                }
            } finally {
                if (stillCurrent() && analysisJob == coroutineContext[Job]) _playerState.value = _playerState.value.copy(
                    automix = _playerState.value.automix.copy(isAnalyzing = false))
            }
        }
    }

    private suspend fun refreshAnalyzedQueue(currentIndex: Int, changedSongId: Long? = null) {
        if (_playerState.value.shuffleMode == ShuffleMode.SMART && crossfadeJob?.isActive != true) {
            if (changedSongId == null) {
                // Initial pass: publish the first link immediately, then keep progressing into the tail.
                applySmartQueueChain(currentIndex)
            } else {
                // A new analysis affects only nearby candidate windows, not every link in the library.
                applySmartQueueChain(currentIndex, maxLinks = 8, forceReplan = true)
                val changedIndex = playlist.indexOfFirst { it.id == changedSongId }
                if (changedIndex > currentIndex + 8) {
                    applySmartQueueChain(currentIndex, startIndex = maxOf(currentIndex + 8, changedIndex - 25),
                        maxLinks = 33, forceReplan = true)
                }
            }
        } else {
            rebuildSavedTransitions(currentIndex)
        }
        publishAnalyzedQueue(currentIndex)
    }

    private fun publishAnalyzedQueue(
        currentIndex: Int, queueSnapshot: List<Song> = playlist.toList(),
        analysesSnapshot: Map<Long, TrackAnalysis> = analysisEngine.getAllCached(),
        queueNoticeAtMs: Long = _playerState.value.smartQueueUpdatedAtMs
    ) {
        val current = playlist.getOrNull(currentIndex)
        val next = playlist.getOrNull(currentIndex + 1)
        val transition = if (current != null && next != null)
            savedTransitions[SavedTransition.key(current.id, next.id)] else null
        _playerState.value = _playerState.value.copy(
            currentQueue = queueSnapshot,
            smartQueueUpdatedAtMs = queueNoticeAtMs,
            automix = _playerState.value.automix.copy(
                nextMatchedSong = next,
                nextMatchedAnalysis = next?.let { analysisEngine.getCached(it.id) },
                matchScorePercent = transition?.matchScorePercent ?: 0,
                analyzedTracks = analysesSnapshot,
                savedTransitions = savedTransitions.toMap()
            )
        )
    }

    /** Inputs a saved transition was planned from; analyses are immutable, so identity means "unchanged". */
    private data class TransitionSource(val mode: AutomixMode, val from: TrackAnalysis, val to: TrackAnalysis,
                                        val entryPositionMs: Long = 0L, val preferences: AutomixPreferences = AutomixPreferences(),
                                        val previousTool: AutomixTransitionTool? = null,
                                        val override: CustomTransitionOverride? = null)
    private class PendingTransition(val index: Int, val key: String, val fromId: Long, val toId: Long,
                                    val source: TransitionSource, val completed: Boolean)
    private val transitionSources = mutableMapOf<String, TransitionSource>()
    private var transitionRebuildJob: Job? = null

    /**
     * Refreshes queue transition previews. Only pairs whose analyses or mode changed are re-planned,
     * and planning (vocal/beat cue searches) runs on [Dispatchers.Default] so the main thread never
     * blocks on a long queue. Results are merged back on the main thread nearest-first, in chunks.
     */
    private fun rebuildSavedTransitions(currentIndex: Int) {
        val activeMode = _playerState.value.automix.mode
        val pending = ArrayList<PendingTransition>()
        // The SMART batch worker fills the distant tail progressively; prioritise nearby previews here.
        val previewStart = if (_playerState.value.shuffleMode == ShuffleMode.SMART) (currentIndex - 1).coerceAtLeast(0) else 0
        val previewEnd = if (_playerState.value.shuffleMode == ShuffleMode.SMART)
            minOf(playlist.lastIndex, currentIndex + 32) else playlist.lastIndex
        for (i in previewStart until previewEnd) {
            val songA = playlist[i]
            val songB = playlist[i + 1]
            val analysisA = analysisEngine.getCached(songA.id) ?: continue
            val analysisB = analysisEngine.getCached(songB.id) ?: continue
            val key = SavedTransition.key(songA.id, songB.id)
            val existing = savedTransitions[key]
            val completed = (i < currentIndex) || (existing?.isCompleted == true)
            if (existing != null && completed) {
                // Preserve the actual plan and its rating once this pair has played.
                if (!existing.isCompleted) savedTransitions[key] = existing.copy(isCompleted = true)
                continue
            }
            val customOverride = activeCustomTransitions[key]
            val source = TransitionSource(activeMode, analysisA, analysisB,
                if (i == currentIndex) listeningGuard.entryPositionMs else 0L, preferences,
                previousTool = if (i == currentIndex) lastCompletedTransitionTool else null, override = customOverride)
            if (existing != null && transitionSources[key]?.matches(source) == true) {
                if (existing.isCompleted != completed) savedTransitions[key] = existing.copy(isCompleted = completed)
            } else {
                pending += PendingTransition(i, key, songA.id, songB.id, source, completed)
            }
        }
        if (pending.isEmpty()) return
        // Upcoming pairs first (the next transition matters most), then history.
        pending.sortBy { if (it.index >= currentIndex) it.index - currentIndex else playlist.size + (currentIndex - it.index) }

        transitionRebuildJob?.cancel()
        transitionRebuildJob = scope.launch {
            for (chunk in pending.chunked(6)) {
                val built = withContext(Dispatchers.Default) {
                    chunk.map { p ->
                        p to AutomixQueueSelector.buildSavedTransition(
                            fromSongId = p.fromId,
                            toSongId = p.toId,
                            fromAnalysis = p.source.from,
                            toAnalysis = p.source.to,
                            mode = p.source.mode,
                            isCompleted = p.completed,
                            entryPositionMs = p.source.entryPositionMs,
                            preferences = p.source.preferences,
                            override = p.source.override,
                            previousTool = p.source.previousTool
                        )
                    }
                }
                for ((p, transition) in built) {
                    if (p.source.preferences != preferences || p.source.mode != _playerState.value.automix.mode) continue
                    if (playlist.getOrNull(p.index)?.id != p.fromId ||
                        playlist.getOrNull(p.index + 1)?.id != p.toId) continue
                    if (p.index == _playerState.value.currentIndex &&
                        p.source.entryPositionMs != listeningGuard.entryPositionMs) continue
                    // A live crossfade (or a newer rebuild) may already have filled this pair.
                    if (transitionSources[p.key]?.matches(p.source) == true) continue
                    val completed = p.completed || savedTransitions[p.key]?.isCompleted == true
                    savedTransitions[p.key] = transition.copy(isCompleted = completed)
                    transitionSources[p.key] = p.source
                }
                publishSavedTransitions()
            }
        }
    }

    private fun TransitionSource.matches(other: TransitionSource) =
        mode == other.mode && from === other.from && to === other.to &&
            entryPositionMs == other.entryPositionMs && preferences == other.preferences &&
            previousTool == other.previousTool && override == other.override

    private fun publishSavedTransitions() {
        val state = _playerState.value
        val current = playlist.getOrNull(state.currentIndex)
        val next = playlist.getOrNull(state.currentIndex + 1)
        val nextScore = if (current != null && next != null && !state.automix.isTransitioning)
            savedTransitions[SavedTransition.key(current.id, next.id)]?.matchScorePercent else null
        _playerState.value = state.copy(automix = state.automix.copy(
            matchScorePercent = nextScore ?: state.automix.matchScorePercent,
            savedTransitions = savedTransitions.toMap()
        ))
    }

    private fun clearSavedTransitions() {
        transitionRebuildJob?.cancel()
        transitionRebuildJob = null
        savedTransitions.clear()
        transitionSources.clear()
        smartQueueProgress.clear()
    }

    private data class QueueMove(val from: Int, val to: Int, val count: Int)
    private data class SmartQueueBatch(
        val queue: List<Song>, val moves: List<QueueMove>,
        val transitions: List<Pair<TransitionSource, SavedTransition>>,
        val adjacentPairs: Set<String>, val replacementStart: Int, val replacementEnd: Int,
        val replacementItems: List<MediaItem>
    )

    private suspend fun applySmartQueueChain(
        currentIndex: Int, startIndex: Int = currentIndex, maxLinks: Int = Int.MAX_VALUE,
        forceReplan: Boolean = false
    ) {
        val analyses = analysisEngine.getAllCached()
        val endExclusive = minOf(playlist.lastIndex.toLong(), startIndex.toLong() + maxLinks).toInt()
        var cursor = startIndex
        while (cursor < minOf(endExclusive, playlist.lastIndex)) {
            coroutineContext.ensureActive()
            if (_playerState.value.shuffleMode != ShuffleMode.SMART ||
                _playerState.value.currentIndex != currentIndex || crossfadeJob?.isActive == true) return
            val snapshot = playlist.toList()
            val locks = userLockedNextForSongId.toSet()
            val mode = _playerState.value.automix.mode
            val planningPreferences = preferences
            val session = shuffleSession
            val actualEntry = listeningGuard.entryPositionMs
            val previous = snapshot.getOrNull(cursor - 1)
            val current = snapshot.getOrNull(cursor) ?: return
            val entry = if (cursor == currentIndex) actualEntry else previous?.let {
                savedTransitions[SavedTransition.key(it.id, current.id)]?.cueInMs
            } ?: 0L
            val startPreviousTool = if (cursor == currentIndex) lastCompletedTransitionTool else previous?.let {
                savedTransitions[SavedTransition.key(it.id, current.id)]?.transitionTool
            }
            val count = minOf(if (cursor == currentIndex) 1 else 8,
                endExclusive - cursor, snapshot.lastIndex - cursor)
            var reusedEntry = entry
            val reusable = !forceReplan && (cursor until cursor + count).all { index ->
                val from = analyses[snapshot[index].id]
                val to = analyses[snapshot[index + 1].id]
                val nextEntry = if (from != null && to != null)
                    smartQueueProgress.nextEntryIfUnchanged(from, to, mode, reusedEntry) else null
                if (nextEntry == null) false else {
                    reusedEntry = nextEntry
                    true
                }
            }
            if (reusable) {
                cursor += count
                if ((cursor - startIndex) % 128 < count) delay(1)
                continue
            }
            val batchStartedAt = android.os.SystemClock.elapsedRealtime()
            val batch = withContext(Dispatchers.Default) {
                val threadId = android.os.Process.myTid()
                val oldPriority = android.os.Process.getThreadPriority(threadId)
                if (cursor > currentIndex + 8) android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                try {
                    val moves = mutableListOf<QueueMove>()
                    val ordered = AutomixQueueSelector.buildSmartQueue(snapshot, cursor, {
                        coroutineContext.ensureActive()
                        analyses[it]
                    }, locks, mode, entry, maxLinks = count, preferences = planningPreferences, session = session,
                        initialPreviousTool = startPreviousTool, onMove = { from, to, size ->
                        moves += QueueMove(from, to, size)
                    })
                    var plannedEntry = entry
                    var plannedPreviousTool = startPreviousTool
                    val transitions = (cursor until cursor + count).mapNotNull { index ->
                        coroutineContext.ensureActive()
                        val from = analyses[ordered[index].id]
                        val to = analyses[ordered[index + 1].id]
                        if (from == null || to == null) {
                            plannedEntry = 0L
                            plannedPreviousTool = null
                            null
                        } else {
                            val source = TransitionSource(mode, from, to, plannedEntry, planningPreferences, plannedPreviousTool)
                            val saved = AutomixQueueSelector.buildSavedTransition(from.songId, to.songId, from, to,
                                mode, entryPositionMs = plannedEntry, preferences = planningPreferences,
                                previousTool = plannedPreviousTool)
                            plannedEntry = saved.cueInMs
                            plannedPreviousTool = saved.transitionTool
                            source to saved
                        }
                    }
                    val adjacent = ordered.zipWithNext { from, to -> SavedTransition.key(from.id, to.id) }.toHashSet()
                    val changed = changedQueueRange(snapshot, ordered,
                        moves.minOfOrNull { it.to } ?: 0, moves.maxOfOrNull { it.from + it.count } ?: 0)
                    val first = changed?.first ?: 0
                    val end = changed?.let { it.last + 1 } ?: 0
                    SmartQueueBatch(ordered, moves, transitions, adjacent, first, end,
                        if (first < end) buildMediaItems(ordered.subList(first, end)) else emptyList())
                } finally {
                    android.os.Process.setThreadPriority(oldPriority)
                }
            }
            // Never apply a plan made before a seek, deck swap, mode change or manual queue edit.
            if (_playerState.value.shuffleMode != ShuffleMode.SMART ||
                _playerState.value.currentIndex != currentIndex || crossfadeJob?.isActive == true ||
                playlist != snapshot || userLockedNextForSongId != locks ||
                preferences != planningPreferences || shuffleSession != session ||
                _playerState.value.automix.mode != mode || listeningGuard.entryPositionMs != actualEntry) return
            val nextChanged = snapshot.getOrNull(currentIndex + 1)?.id != batch.queue.getOrNull(currentIndex + 1)?.id
            if (batch.replacementItems.isNotEmpty()) {
                playlist.clear()
                playlist.addAll(batch.queue)
                // One bounded timeline update replaces up to eight expensive whole-timeline move operations.
                if (batch.replacementEnd <= activeDeck.mediaItemCount) {
                    activeDeck.replaceMediaItems(batch.replacementStart, batch.replacementEnd, batch.replacementItems)
                }
                // Keep a prepared incoming deck's future items in sync while preserving its buffered next track.
                if (!nextChanged && isPrebufferedForIndex == currentIndex + 1 &&
                    prebufferedSongId == playlist.getOrNull(currentIndex + 1)?.id &&
                    batch.replacementEnd <= inactiveDeck.mediaItemCount) {
                    inactiveDeck.replaceMediaItems(batch.replacementStart, batch.replacementEnd, batch.replacementItems)
                }
                if (nextChanged) isPrebufferedForIndex = -1
            }
            for ((source, transition) in batch.transitions) {
                val key = SavedTransition.key(transition.fromSongId, transition.toSongId)
                if (savedTransitions[key]?.isCompleted != true) {
                    savedTransitions[key] = transition
                    transitionSources[key] = source
                    smartQueueProgress.record(source.from, source.to, source.mode, source.entryPositionMs,
                        transition.cueInMs)
                }
            }
            pruneUnusedTransitionPreviews(batch.adjacentPairs)
            val noticeAt = _playerState.value.smartQueueUpdatedAtMs.takeIf { it > 0L }
                ?: if (nextChanged) android.os.SystemClock.elapsedRealtime() else 0L
            publishAnalyzedQueue(currentIndex,
                if (batch.replacementItems.isNotEmpty()) batch.queue else _playerState.value.currentQueue,
                analyses, noticeAt)
            android.util.Log.i("SonaSmartQueue", "queue=${snapshot.size} start=$cursor links=$count " +
                "ms=${android.os.SystemClock.elapsedRealtime() - batchStartedAt} moves=${batch.moves.size}")
            cursor += count
            // Let playback and UI process this batch before planning the next one.
            delay(if (cursor > currentIndex + 8) 150L else 10L)
        }
    }

    private fun pruneUnusedTransitionPreviews(adjacent: Set<String>) {
        savedTransitions.entries.removeAll { (key, transition) -> key !in adjacent && !transition.isCompleted }
        transitionSources.keys.retainAll(savedTransitions.keys)
        smartQueueProgress.retainPairs(savedTransitions.keys)
    }

    private fun startTrackingProgress() {
        stopTrackingProgress()
        progressTrackerJob = scope.launch {
            while (isActive) {
                if (crossfadeJob?.isActive != true) {
                    applyTrackNormalization(activeDeck, _playerState.value.currentSong?.id)
                }
                listeningGuard.tick(android.os.SystemClock.elapsedRealtime(), activeDeck.isPlaying,
                    activeDeck.currentPosition, activeDeck.playbackParameters.speed)
                val pos = activeDeck.currentPosition.coerceAtLeast(0L)
                val dur = if (activeDeck.duration > 0) {
                    activeDeck.duration
                } else {
                    _playerState.value.durationMs
                }

                _playerState.value = _playerState.value.copy(
                    currentPositionMs = pos,
                    automix = _playerState.value.automix.copy(playedMs = listeningGuard.playedMs, manualSeek = listeningGuard.manualSeek),
                    durationMs = dur
                )

                checkAutomixTrigger(pos, dur)
                checkStandardCrossfadeTrigger(pos, dur)
                persistPlaybackState(force = false)
                delay(200)
            }
        }
    }

    private fun checkStandardCrossfadeTrigger(positionMs: Long, durationMs: Long) {
        val state = _playerState.value
        val fadeSec = standardCrossfadeSeconds
        if (fadeSec <= 0 || state.automix.isEnabled || !state.isPlaying || crossfadeJob?.isActive == true) return
        if (sleepTimerStopAfterTrack) return
        if (activeDeck.repeatMode == Player.REPEAT_MODE_ONE) return
        if (System.currentTimeMillis() - lastManualSeekTimeMs < 2500L) return

        val fadeMs = fadeSec * 1000L
        if (durationMs < fadeMs + 5000L) return
        val nextIndex = state.currentIndex + 1
        val nextSong = playlist.getOrNull(nextIndex) ?: return

        if (positionMs >= durationMs - fadeMs - 8000L) {
            prebufferInactiveDeck(nextIndex, isStandardCrossfade = true)
        }
        if (positionMs >= durationMs - fadeMs) {
            startCrossfadeTransition(nextIndex, nextSong, customDurationMs = fadeMs, isStandardCrossfade = true)
        }
    }

    private fun stopTrackingProgress() {
        progressTrackerJob?.cancel()
        progressTrackerJob = null
    }

    private var foregroundPlanSource: TransitionSource? = null
    private var foregroundPlan: TransitionPlan? = null
    private var foregroundPlanJob: Job? = null

    private fun foregroundTransitionPlan(from: TrackAnalysis, to: TrackAnalysis, mode: AutomixMode): TransitionPlan? {
        val customOverride = activeCustomTransitions[SavedTransition.key(from.songId, to.songId)]
        val source = TransitionSource(mode, from, to, listeningGuard.entryPositionMs, preferences, lastCompletedTransitionTool, customOverride)
        if (foregroundPlanSource?.matches(source) == true) return foregroundPlan
        foregroundPlanJob?.cancel()
        foregroundPlanSource = source
        foregroundPlan = null
        foregroundPlanJob = scope.launch {
            val plan = withContext(Dispatchers.Default) {
                TransitionPlanner.plan(from, to, mode, entryPositionMs = source.entryPositionMs,
                    preferences = source.preferences, previousTool = source.previousTool, override = source.override)
            }
            if (foregroundPlanSource?.matches(source) == true) foregroundPlan = plan
        }
        return null
    }

    private fun checkAutomixTrigger(positionMs: Long, durationMs: Long) {
        val state = _playerState.value
        val automix = state.automix
        if (!automix.isEnabled || !state.isPlaying || crossfadeJob?.isActive == true) return
        if (sleepTimerStopAfterTrack) return
        if (activeDeck.repeatMode == Player.REPEAT_MODE_ONE) return

        // Give the user a 2.5s grace period after a manual seek before triggering Automix
        if (System.currentTimeMillis() - lastManualSeekTimeMs < 2500L) return

        val nextIndex = state.currentIndex + 1
        val nextSong = playlist.getOrNull(nextIndex) ?: return

        val curAnalysis = automix.currentAnalysis?.takeIf { it.songId == state.currentSong?.id }
            ?: state.currentSong?.let { analysisEngine.getCached(it.id) }
        val nextAnalysis = analysisEngine.getCached(nextSong.id)
            ?: automix.nextMatchedAnalysis?.takeIf { it.songId == nextSong.id }
        val plan = if (curAnalysis != null && nextAnalysis != null)
            foregroundTransitionPlan(curAnalysis, nextAnalysis, automix.mode) else null
        val customOverride = state.currentSong?.let { activeCustomTransitions[SavedTransition.key(it.id, nextSong.id)] }
        val resolvedMode = curAnalysis?.resolveEffectiveMode(automix.mode, nextAnalysis) ?: automix.mode
        val mixOutMs = plan?.mixOutMs ?: customOverride?.mixOutMs ?: curAnalysis?.effectiveMixOutMs(automix.mode, nextAnalysis)
            ?: if (resolvedMode == AutomixMode.QUICK_MID_MIX) {
                (durationMs * 0.56f).toLong().coerceAtLeast(15_000L)
            } else {
                (durationMs - 14000L).coerceAtLeast((durationMs * 0.72f).toLong())
            }

        // Do not block a short/seeked track's outro indefinitely, while preserving
        // the 45-second requirement for automatic middle exits.
        if (!listeningGuard.allowsAutomaticTransition(durationMs - positionMs, preferences.minAutoTransitionPlayMs)) return

        if (durationMs < 20_000L) return // Skip Automix for very short audio clips

        // 1. Pre-buffer the inactive deck 12 seconds before the Automix Zone starts
        // even if the final foreground plan is still computing.
        if (positionMs >= (mixOutMs - 12_000L)) {
            prebufferInactiveDeck(nextIndex)
        }

        if (curAnalysis != null && nextAnalysis != null && plan == null) return

        // 2. Trigger the DJ Automix (High-Pass Blend -> Bass Swap -> Low-Pass Filter Sweep) when entering the Automix Zone
        if (positionMs >= mixOutMs - 900L && positionMs < durationMs - 2500L) {
            startCrossfadeTransition(nextIndex, nextSong)
        }
    }

    private var prebufferedSongId: Long? = null
    private var prebufferedCueInMs: Long = -1L

    private fun prebufferInactiveDeck(nextIndex: Int, isStandardCrossfade: Boolean = false) {
        if (nextIndex !in playlist.indices) return
        val nextSong = playlist[nextIndex]
        val nextAnalysis = if (isStandardCrossfade) null else analysisEngine.getCached(nextSong.id)
        val curAnalysis = if (isStandardCrossfade) null else _playerState.value.automix.currentAnalysis
        val curEnergy = curAnalysis?.energy ?: 0.6f
        val mode = _playerState.value.automix.mode
        val curSong = _playerState.value.currentSong
        val customOverride = if (isStandardCrossfade) null else curSong?.let { activeCustomTransitions[SavedTransition.key(it.id, nextSong.id)] }
        val plan = if (!isStandardCrossfade && curAnalysis != null && nextAnalysis != null)
            foregroundTransitionPlan(curAnalysis, nextAnalysis, mode)
                ?: TransitionPlanner.plan(curAnalysis, nextAnalysis, mode, entryPositionMs = listeningGuard.entryPositionMs,
                    preferences = preferences, previousTool = lastCompletedTransitionTool, override = customOverride)
        else null
        val cueInMs = if (isStandardCrossfade) 0L else {
            plan?.cueInMs ?: customOverride?.cueInMs ?: nextAnalysis?.effectiveCueInMs(
                mode, curEnergy, curAnalysis,
                avoidVocalClash = preferences.avoidVocalClash,
                maxIntroSkipMs = preferences.maxIntroSkipMs,
                minPlayedMs = preferences.minAutoTransitionPlayMs
            ) ?: 0L
        }
        val preInTempo = if (isStandardCrossfade) {
            userPlaybackSpeed.coerceIn(0.5f, 2.0f)
        } else {
            ((customOverride?.curves?.evalInTempoRatio(0f) ?: plan?.incomingTempoRatio ?: customOverride?.incomingSpeedRatio ?: 1f) * userPlaybackSpeed).coerceIn(0.5f, 2.0f)
        }
        val prePreservePitch = customOverride?.preservePitch ?: userPreservePitch
        val preNormGain = plan?.incomingGain ?: if (preferences.transitionLoudnessMatching) LoudnessNormalizer.gain(nextAnalysis) else 1f
        val expectedPrePitch = if (prePreservePitch) 1f else preInTempo

        // Reuse the prepared deck when the song and cue point haven't meaningfully changed;
        // plan duration/mixOut updates should never throw away an already-decoded buffer.
        if (isPrebufferedForIndex == nextIndex && prebufferedSongId == nextSong.id &&
            kotlin.math.abs(prebufferedCueInMs - cueInMs) <= 80L &&
            inactiveDeck.playbackState != Player.STATE_IDLE &&
            inactiveDeck.playerError == null
        ) {
            if (kotlin.math.abs(inactiveDeck.playbackParameters.speed - preInTempo) > 0.001f ||
                kotlin.math.abs(inactiveDeck.playbackParameters.pitch - expectedPrePitch) > 0.001f
            ) {
                inactiveDeck.playbackParameters = playbackParams(preInTempo, prePreservePitch)
            }
            getEqForDeck(inactiveDeck).setNormalizationGain(preNormGain, 0L)
            return
        }

        inactiveDeck.pause()
        inactiveDeck.volume = 0f
        if (kotlin.math.abs(inactiveDeck.playbackParameters.speed - preInTempo) > 0.001f ||
            kotlin.math.abs(inactiveDeck.playbackParameters.pitch - expectedPrePitch) > 0.001f
        ) {
            inactiveDeck.playbackParameters = playbackParams(preInTempo, prePreservePitch)
        }
        getEqForDeck(inactiveDeck).resetEq()
        getEqForDeck(inactiveDeck).setCrossfadeGain(0f, immediate = true)
        getEqForDeck(inactiveDeck).setNormalizationGain(preNormGain, 0L)

        // Reuse the existing timeline when only the cue point shifted for the same track.
        val canReuseTimeline = inactiveDeck.mediaItemCount == playlist.size &&
            inactiveDeck.playbackState != Player.STATE_IDLE &&
            inactiveDeck.playerError == null &&
            inactiveDeck.getMediaItemAt(nextIndex).mediaId == nextSong.id.toString()
        if (canReuseTimeline) {
            inactiveDeck.seekTo(nextIndex, cueInMs)
        } else {
            inactiveDeck.setMediaItems(buildMediaItems(playlist), nextIndex, cueInMs)
            inactiveDeck.prepare()
        }
        isPrebufferedForIndex = nextIndex
        prebufferedSongId = nextSong.id
        prebufferedCueInMs = cueInMs
    }

    private suspend fun awaitDeckReady(deck: ExoPlayer, timeoutMs: Long): Boolean {
        if (deck.playbackState == Player.STATE_READY) return true
        if (deck.playerError != null || deck.playbackState == Player.STATE_ENDED) return false
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val listener = object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) {
                            deck.removeListener(this)
                            if (cont.isActive) cont.resume(true)
                        } else if (playbackState == Player.STATE_ENDED) {
                            deck.removeListener(this)
                            if (cont.isActive) cont.resume(false)
                        }
                    }

                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        deck.removeListener(this)
                        if (cont.isActive) cont.resume(false)
                    }
                }
                deck.addListener(listener)
                cont.invokeOnCancellation { deck.removeListener(listener) }
                // Re-check after registering to avoid missing a state transition.
                when {
                    deck.playbackState == Player.STATE_READY -> {
                        deck.removeListener(listener)
                        if (cont.isActive) cont.resume(true)
                    }
                    deck.playerError != null || deck.playbackState == Player.STATE_ENDED -> {
                        deck.removeListener(listener)
                        if (cont.isActive) cont.resume(false)
                    }
                }
            }
        } == true
    }

    private suspend fun awaitDeckPlaying(deck: ExoPlayer, timeoutMs: Long): Boolean {
        if (deck.isPlaying) return true
        if (deck.playerError != null || deck.playbackState == Player.STATE_ENDED) return false
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val listener = object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (isPlaying) {
                            deck.removeListener(this)
                            if (cont.isActive) cont.resume(true)
                        }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_ENDED) {
                            deck.removeListener(this)
                            if (cont.isActive) cont.resume(false)
                        }
                    }

                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        deck.removeListener(this)
                        if (cont.isActive) cont.resume(false)
                    }
                }
                deck.addListener(listener)
                cont.invokeOnCancellation { deck.removeListener(listener) }
                when {
                    deck.isPlaying -> {
                        deck.removeListener(listener)
                        if (cont.isActive) cont.resume(true)
                    }
                    deck.playerError != null || deck.playbackState == Player.STATE_ENDED -> {
                        deck.removeListener(listener)
                        if (cont.isActive) cont.resume(false)
                    }
                }
            }
        } == true
    }

    private fun startCrossfadeTransition(
        nextIndex: Int,
        nextSong: Song,
        customDurationMs: Long? = null,
        isStandardCrossfade: Boolean = false
    ) {
        if (crossfadeJob?.isActive == true) return
        cancelTempoGlide()

        prebufferInactiveDeck(nextIndex, isStandardCrossfade = isStandardCrossfade)

        val outgoingDeck = activeDeck
        val incomingDeck = inactiveDeck
        val outgoingEq = getEqForDeck(outgoingDeck)
        val incomingEq = getEqForDeck(incomingDeck)

        val outgoingSong = _playerState.value.currentSong
        val curAnalysis = if (isStandardCrossfade) null else _playerState.value.automix.currentAnalysis?.takeIf { it.songId == outgoingSong?.id }
        val nextAnalysis = if (isStandardCrossfade) null else {
            analysisEngine.getCached(nextSong.id)
                ?: _playerState.value.automix.nextMatchedAnalysis?.takeIf { it.songId == nextSong.id }
        }
        // Release the background decoder and stop inference before running two playback decks.
        analysisJob?.cancel()
        analysisJob = null

        val activeMode = _playerState.value.automix.mode
        val curEnergy = curAnalysis?.energy ?: 0.6f
        val actualOutPos = if (customDurationMs != null) outgoingDeck.currentPosition else null
        val entryPos = listeningGuard.entryPositionMs
        val planningPrefs = preferences
        val prevTool = lastCompletedTransitionTool
        val customOverride = if (isStandardCrossfade) null else outgoingSong?.let { activeCustomTransitions[SavedTransition.key(it.id, nextSong.id)] }
        val cachedForegroundPlan = if (!isStandardCrossfade && customDurationMs == null && curAnalysis != null && nextAnalysis != null) {
            val source = TransitionSource(activeMode, curAnalysis, nextAnalysis, entryPos, planningPrefs, prevTool, customOverride)
            foregroundPlan?.takeIf { foregroundPlanSource?.matches(source) == true }
        } else null

        activeTransitionTargetIndex = nextIndex
        transitionIncomingDeck = incomingDeck

        // Prevent native auto-advance from racing the deck swap. Let the outgoing
        // item actually end, rather than pausing it before an unready incoming deck.
        echoTailDeck = outgoingDeck
        val firstUpcoming = outgoingDeck.currentMediaItemIndex + 1
        if (firstUpcoming < outgoingDeck.mediaItemCount) outgoingDeck.removeMediaItems(firstUpcoming, outgoingDeck.mediaItemCount)

        crossfadeJob = scope.launch {
            val plan = if (isStandardCrossfade) {
                TransitionPlan(
                    tool = AutomixTransitionTool.BEAT_CUT,
                    mixOutMs = outgoingDeck.currentPosition,
                    cueInMs = 0L,
                    durationMs = customDurationMs ?: (standardCrossfadeSeconds * 1000L).coerceAtLeast(1000L),
                    outgoingTempoRatio = 1f,
                    incomingTempoRatio = 1f,
                    outgoingGain = 1f,
                    incomingGain = 1f
                )
            } else cachedForegroundPlan ?: if (curAnalysis != null && nextAnalysis != null) {
                withContext(Dispatchers.Default) {
                    TransitionPlanner.plan(curAnalysis, nextAnalysis, activeMode, customDurationMs,
                        actualOutPos, entryPos, planningPrefs, previousTool = prevTool, override = customOverride)
                }
            } else TransitionPlan(
                tool = customOverride?.tool ?: AutomixTransitionTool.SILKY_WARM_ISOLATOR,
                mixOutMs = actualOutPos ?: customOverride?.mixOutMs ?: outgoingDeck.currentPosition,
                cueInMs = customOverride?.cueInMs ?: nextAnalysis?.effectiveCueInMs(activeMode, curEnergy, curAnalysis) ?: 0L,
                durationMs = customDurationMs ?: customOverride?.durationMs ?: planningPrefs.transitionDurationMs ?: 10_500L,
                outgoingTempoRatio = customOverride?.outgoingSpeedRatio?.takeIf { it.isFinite() }?.coerceIn(0.75f, 1.35f) ?: 1f,
                incomingTempoRatio = customOverride?.incomingSpeedRatio?.takeIf { it.isFinite() }?.coerceIn(0.75f, 1.35f) ?: 1f,
                outgoingGain = if (planningPrefs.transitionLoudnessMatching) LoudnessNormalizer.transitionGain(curAnalysis, null) else 1f,
                incomingGain = if (planningPrefs.transitionLoudnessMatching) LoudnessNormalizer.transitionGain(nextAnalysis, null) else 1f
            )
            val targetCueInMs = plan.cueInMs
            if (kotlin.math.abs(incomingDeck.currentPosition - targetCueInMs) > 80L) {
                incomingDeck.seekTo(nextIndex, targetCueInMs)
            }
            val crossfadeDurationMs = plan.durationMs
            android.util.Log.i("SonaAutomix", "transition from=${outgoingSong?.id} to=${nextSong.id} mode=$activeMode out=${outgoingDeck.currentPosition} cue=${plan.cueInMs} tool=${plan.tool} heard=${listeningGuard.playedMs} manual=${customDurationMs != null}")
            val selectedTool = plan.tool
            val customCurves = customOverride?.curves?.takeIf { !it.isEmpty }
            val outTempoRatio = customCurves?.evalOutTempoRatio(0f) ?: plan.outgoingTempoRatio
            val inTempoRatio = customCurves?.evalInTempoRatio(0f) ?: plan.incomingTempoRatio
            val effectivePreservePitch = customOverride?.preservePitch ?: userPreservePitch
            val effectiveOutTempo = (outTempoRatio * userPlaybackSpeed).coerceIn(0.5f, 2.0f)
            val effectiveInTempo = (inTempoRatio * userPlaybackSpeed).coerceIn(0.5f, 2.0f)

            // Lock this transition pair in savedTransitions so it is preserved
            if (outgoingSong != null && curAnalysis != null && nextAnalysis != null) {
                val key = SavedTransition.key(outgoingSong.id, nextSong.id)
                savedTransitions[key] = AutomixQueueSelector.buildSavedTransition(
                    fromSongId = outgoingSong.id,
                    toSongId = nextSong.id,
                    fromAnalysis = curAnalysis,
                    toAnalysis = nextAnalysis,
                    mode = activeMode,
                    isCompleted = false,
                    entryPositionMs = entryPos,
                    preferences = planningPrefs,
                    override = customOverride,
                    previousTool = prevTool
                ).copy(
                    transitionTool = selectedTool,
                    transitionStyle = selectedTool.displayName,
                    overlapDurationMs = plan.durationMs,
                    cueInMs = plan.cueInMs,
                    quality = plan.quality,
                    tempoSyncPercent = ((plan.incomingTempoRatio - 1f) * 100f).roundToInt()
                )
                // Mark as up to date so a background rebuild doesn't replace the live plan's details.
                transitionSources[key] = TransitionSource(activeMode, curAnalysis, nextAnalysis, entryPos, planningPrefs, prevTool, customOverride)
                userLockedNextForSongId.add(outgoingSong.id)
            }

            // Ensure transitionTargetSong & nextMatchedSong are explicitly set before transition starts
            _playerState.value = _playerState.value.copy(
                automix = _playerState.value.automix.copy(
                    isTransitioning = true,
                    isAnalyzing = false,
                    transitionProgress = 0f,
                    transitionTargetSong = nextSong,
                    transitionFromSongId = outgoingSong?.id,
                    activeTransitionTool = selectedTool,
                    nextMatchedSong = nextSong,
                    nextMatchedAnalysis = nextAnalysis,
                    activeTempoRatio = inTempoRatio,
                    analyzedTracks = analysisEngine.getAllCached(),
                    savedTransitions = savedTransitions.toMap()
                )
            )

            // Preparation/seek can still be pending, especially after a manual Next.
            // Keep the outgoing deck audible until the incoming decoder is ready.
            val ready = awaitDeckReady(incomingDeck, 8_000L)
            if (!ready) {
                lastManualSeekTimeMs = System.currentTimeMillis()
                recoverFailedCrossfade()
                return@launch
            }

            outgoingEq.configureEcho(plan.echoDelayMs)
            outgoingEq.setNormalizationGain(plan.outgoingGain)
            incomingEq.setNormalizationGain(plan.incomingGain, 0L)
            outgoingEq.updateOutgoingEq(0f, selectedTool, plan.vocalDuckingActive)
            incomingEq.updateIncomingEq(0f, selectedTool)
            outgoingEq.setCrossfadeGain(if (previewLoopJob?.isActive == true && previewMuteOutgoing) 0f else 1f, immediate = true)
            incomingEq.setCrossfadeGain(0f, immediate = true)
            // Keep one common tempo throughout the overlap. Changing Sonic parameters
            // every animation tick would repeatedly drain/flush the audio pipeline.
            val expectedInPitch = if (effectivePreservePitch) 1f else effectiveInTempo
            if (kotlin.math.abs(incomingDeck.playbackParameters.speed - effectiveInTempo) > 0.001f ||
                kotlin.math.abs(incomingDeck.playbackParameters.pitch - expectedInPitch) > 0.001f) {
                incomingDeck.playbackParameters = playbackParams(effectiveInTempo, effectivePreservePitch)
            }
            outgoingDeck.volume = effectiveDeckVolume(true)
            incomingDeck.volume = effectiveDeckVolume(false)
            if (kotlin.math.abs(effectiveOutTempo - userPlaybackSpeed) > 0.001f || kotlin.math.abs(effectiveOutTempo - 1f) > 0.001f || !effectivePreservePitch) {
                outgoingDeck.playbackParameters = playbackParams(effectiveOutTempo, effectivePreservePitch)
            }
            // Start on an exact mixer output frame aligned to a measured outgoing beat.
            // Both decks sum into the single AudioTrack sample clock, eliminating dual-track drift.
            val plannedMixOut = if (customDurationMs == null) {
                plan.mixOutMs
            } else outgoingDeck.currentPosition
            val preferDownbeat = nextAnalysis != null && MusicalCueSelector.isDownbeat(nextAnalysis, targetCueInMs)
            val beatStart = if (customOverride?.mixOutMs == null && curAnalysis != null && nextAnalysis != null &&
                MusicalCueSelector.isMeasuredBeat(nextAnalysis, targetCueInMs)
            ) MusicalCueSelector.nextBeatForStart(curAnalysis, outgoingDeck.currentPosition,
                maxOf(plannedMixOut, outgoingDeck.currentPosition + 100L), preferDownbeat) else null
            val scheduledStart = beatStart ?: plannedMixOut
            val incomingChannel = getChannelForDeck(incomingDeck)
            val remainingSourceMs = scheduledStart - outgoingDeck.currentPosition
            if (remainingSourceMs > 0L) {
                // Hold the gate closed while the incoming deck decodes its first frames into
                // the mixer ring buffer, then arm the exact beat frame once audio is ready.
                incomingChannel.armStartAtFrame(Long.MAX_VALUE)
                incomingDeck.play()
                val primeBudgetMs = (remainingSourceMs / effectiveOutTempo.coerceAtLeast(0.5f))
                    .toLong().coerceIn(50L, 600L)
                withTimeoutOrNull(primeBudgetMs) {
                    while (outgoingDeck.isPlaying && incomingChannel.availableFrames() <= 0 &&
                        incomingDeck.playerError == null && incomingDeck.playbackState != Player.STATE_ENDED
                    ) delay(5L)
                }
                val postPrimeSourceMs = scheduledStart - outgoingDeck.currentPosition
                if (postPrimeSourceMs > 0L && outgoingDeck.isPlaying) {
                    val remainingWallMs = (postPrimeSourceMs / effectiveOutTempo.coerceAtLeast(0.5f)).toLong().coerceAtMost(2400L)
                    val targetFrame = audioMixer.currentFrame +
                        (remainingWallMs * SingleAudioTrackMixer.SAMPLE_RATE / 1000L)
                    incomingChannel.armStartAtFrame(targetFrame)
                    withTimeoutOrNull(remainingWallMs + 300L) {
                        while (outgoingDeck.isPlaying && !incomingChannel.isGateOpen()) delay(5L)
                    }
                } else {
                    incomingChannel.clearStartGate()
                }
            } else {
                incomingChannel.clearStartGate()
                incomingDeck.play()
            }

            // Progress follows the wall clock, so main-thread jitter and delay() overshoot don't
            // stretch the fade. Time spent waiting on a buffering incoming deck is excluded.
            val hasTempoCurve = customCurves != null && (customCurves.outTempo.isNotEmpty() || customCurves.inTempo.isNotEmpty())
            val stepMs = if (customCurves != null) 25L else 50L
            var hasSwappedActiveDeck = false
            var loggedOutgoingDrop = false
            var elapsedMs = 0L
            var lastTickMs = android.os.SystemClock.elapsedRealtime()
            var lastTempoUpdateMs = -200L
            var lastAppliedOutSpeed = effectiveOutTempo
            var lastAppliedInSpeed = effectiveInTempo

            while (true) {
                if (!isActive) return@launch
                elapsedMs += android.os.SystemClock.elapsedRealtime() - lastTickMs
                // Buffering must not advance the fade or silently promote an unready deck.
                val playing = awaitDeckPlaying(incomingDeck, 8_000L)
                lastTickMs = android.os.SystemClock.elapsedRealtime()
                if (!playing) {
                    lastManualSeekTimeMs = System.currentTimeMillis()
                    recoverFailedCrossfade()
                    return@launch
                }
                val t = (elapsedMs.toFloat() / crossfadeDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)


                val activeUiTempo = if (t < 0.50f) outTempoRatio else inTempoRatio

                // Compute instantaneous local vocal clash when vocal ducking is active.
                var outVocalDuck: Float? = null
                var inVocalDuck = 0f
                if (plan.vocalDuckingActive && curAnalysis != null && nextAnalysis != null) {
                    val outPos = plan.mixOutMs + (elapsedMs * outTempoRatio).toLong()
                    val inPos = targetCueInMs + (elapsedMs * inTempoRatio).toLong()
                    val outV = MusicalCueSelector.vocalRisk(curAnalysis, outPos, outPos + 1000L) ?: 0.5f
                    val inV = MusicalCueSelector.vocalRisk(nextAnalysis, inPos, inPos + 1000L) ?: 0.5f
                    outVocalDuck = (outV * inV * 0.85f).coerceIn(0f, 0.70f)
                    if (t < plan.handoffFraction) {
                        inVocalDuck = (outV * inV * 0.45f).coerceIn(0f, 0.40f)
                    }
                }

                // EQ and crossfade envelopes run sample-accurately in DSP without Sonic flushes.
                outgoingEq.updateOutgoingEq(t, selectedTool, plan.vocalDuckingActive, vocalDuckAmount = outVocalDuck)
                incomingEq.updateIncomingEq(t, selectedTool, vocalDuckAmount = inVocalDuck)
                if (customCurves != null) {
                    outgoingEq.applyCustomCurveOverrides(
                        customCurves.evalOutBass(t),
                        customCurves.evalOutFilter(t),
                        hasCustomVolume = customCurves.outVolume.isNotEmpty()
                    )
                    incomingEq.applyCustomCurveOverrides(
                        customCurves.evalInBass(t),
                        customCurves.evalInFilter(t)
                    )
                    if (hasTempoCurve && elapsedMs - lastTempoUpdateMs >= 120L) {
                        val targetOut = ((customCurves.evalOutTempoRatio(t) ?: outTempoRatio) * userPlaybackSpeed).coerceIn(0.5f, 2.0f)
                        val targetIn = ((customCurves.evalInTempoRatio(t) ?: inTempoRatio) * userPlaybackSpeed).coerceIn(0.5f, 2.0f)
                        if (kotlin.math.abs(targetOut - lastAppliedOutSpeed) >= 0.015f) {
                            outgoingDeck.playbackParameters = playbackParams(targetOut, effectivePreservePitch)
                            lastAppliedOutSpeed = targetOut
                        }
                        if (kotlin.math.abs(targetIn - lastAppliedInSpeed) >= 0.015f) {
                            incomingDeck.playbackParameters = playbackParams(targetIn, effectivePreservePitch)
                            lastAppliedInSpeed = targetIn
                        }
                        lastTempoUpdateMs = elapsedMs
                    }
                }

                val (defaultOutGain, defaultInGain) = TransitionEnvelopes.gains(selectedTool, t, plan.handoffFraction)
                val outMuteMul = if (previewLoopJob?.isActive == true && previewMuteOutgoing) 0f else 1f
                val inMuteMul = if (previewLoopJob?.isActive == true && previewMuteIncoming) 0f else 1f
                val outGain = (customCurves?.evalOutVolume(t) ?: defaultOutGain) * outMuteMul
                val inGain = (customCurves?.evalInVolume(t) ?: defaultInGain) * inMuteMul

                if (outgoingDeck.isPlaying) {
                    outgoingEq.setCrossfadeGain(outGain)
                    outgoingDeck.volume = effectiveDeckVolume(true)
                } else if (t < 0.5f && !loggedOutgoingDrop) {
                    loggedOutgoingDrop = true
                    android.util.Log.w(
                        "SonaAutomix",
                        "Outgoing deck stopped early at t=$t state=${outgoingDeck.playbackState} pwr=${outgoingDeck.playWhenReady} err=${outgoingDeck.playerError} pos=${outgoingDeck.currentPosition}/${outgoingDeck.duration} tool=$selectedTool dur=$crossfadeDurationMs"
                    )
                }
                incomingEq.setCrossfadeGain(inGain)
                incomingDeck.volume = effectiveDeckVolume(false)

                // Right on the DJ Bass Swap (t >= 0.50f), swap active deck to incoming track AND
                // advance nextMatchedSong to (nextIndex + 1) so the banner never duplicates currentSong!
                if (t >= plan.handoffFraction && !hasSwappedActiveDeck) {
                    hasSwappedActiveDeck = true
                    activateDeck(incomingDeck, outgoingDeck, targetCueInMs)

                    val upcomingAfterNext = playlist.getOrNull(nextIndex + 1)
                    val upcomingAfterNextAnalysis = upcomingAfterNext?.let { analysisEngine.getCached(it.id) }
                    val newDuration = activeDeck.duration.takeIf { it > 0 } ?: nextSong.durationMs

                    _playerState.value = _playerState.value.copy(
                        currentSong = nextSong,
                        currentIndex = nextIndex,
                        durationMs = newDuration,
                        currentPositionMs = activeDeck.currentPosition.coerceAtLeast(0L),
                        automix = _playerState.value.automix.copy(
                            currentAnalysis = nextAnalysis,
                            transitionTargetSong = nextSong,
                            transitionFromSongId = outgoingSong?.id,
                            activeTransitionTool = selectedTool,
                            nextMatchedSong = upcomingAfterNext,
                            nextMatchedAnalysis = upcomingAfterNextAnalysis,
                            isTransitioning = true,
                            transitionProgress = t,
                            activeTempoRatio = activeUiTempo
                        )
                    )
                } else {
                    _playerState.value = _playerState.value.copy(
                        automix = _playerState.value.automix.copy(
                            isTransitioning = true,
                            transitionProgress = t,
                            transitionTargetSong = nextSong,
                            transitionFromSongId = outgoingSong?.id,
                            activeTransitionTool = selectedTool,
                            activeTempoRatio = activeUiTempo
                        )
                    )
                }

                if (t >= 1f) break
                delay(stepMs)
            }

            crossfadeJob = null
            finishCrossfade(incomingDeck, outgoingDeck, nextIndex, nextSong,
                incomingTempoRatio = lastAppliedInSpeed, entryPositionMs = targetCueInMs)
        }
    }

    private fun advanceAfterEnd() {
        val nextIndex = _playerState.value.currentIndex + 1
        if (nextIndex !in playlist.indices || activeDeck.repeatMode == Player.REPEAT_MODE_ONE) return
        android.util.Log.w("SonaAutomix", "Fallback advance after EOF index=$nextIndex")
        activeDeck.setMediaItems(buildMediaItems(playlist), nextIndex, 0L)
        activeDeck.prepare()
        play()
    }

    private fun recoverFailedCrossfade() {
        val resume = activeDeck.playWhenReady
        val ended = activeDeck.playbackState == Player.STATE_ENDED
        android.util.Log.w("SonaAutomix", "Crossfade preparation/playback failed; restore queue ended=$ended")
        cancelActiveCrossfade()
        cancelTempoGlide()
        listeningGuard.enter(0L)
        if (resume) {
            if ((ended && activeDeck.playbackState == Player.STATE_ENDED) || activeDeck.playerError != null) advanceAfterEnd()
            else play()
        }
    }

    private fun activateDeck(incoming: ExoPlayer, outgoing: ExoPlayer, entryPositionMs: Long = incoming.currentPosition) {
        if (activeDeck !== incoming) {
            listeningGuard.enter(entryPositionMs)
            _playerState.value = _playerState.value.copy(smartQueueUpdatedAtMs = 0L,
                automix = _playerState.value.automix.copy(entryPositionMs = listeningGuard.entryPositionMs, preferences = preferences))
        }
        activeDeck = incoming
        inactiveDeck = outgoing
        mediaSession?.player = sessionPlayer
        _playerState.value = _playerState.value.copy(isPlaying = incoming.isPlaying)
        // The incoming deck may already be playing, so no new listener event is guaranteed.
        if (incoming.isPlaying) startTrackingProgress()
    }

    private fun finishCrossfade(
        incoming: ExoPlayer,
        outgoing: ExoPlayer,
        targetIndex: Int,
        targetSong: Song,
        incomingTempoRatio: Float = 1f,
        immediateTempoReset: Boolean = false,
        entryPositionMs: Long = incoming.currentPosition
    ) {
        val fromId = _playerState.value.automix.transitionFromSongId
        outgoing.pause()
        outgoing.volume = duckMultiplier
        outgoing.playbackParameters = PlaybackParameters.DEFAULT
        restoreEchoQueue()
        getEqForDeck(outgoing).resetEq()
        getEqForDeck(incoming).releaseEq()
        incoming.volume = if (previewLoopJob?.isActive == true && previewMuteIncoming) 0f else duckMultiplier
        val targetSpeed = userPlaybackSpeed
        val needsTempoGlide = !immediateTempoReset && kotlin.math.abs(incomingTempoRatio - targetSpeed) > 0.004f
        if (!needsTempoGlide) {
            incoming.playbackParameters = playbackParams(targetSpeed, userPreservePitch)
        } else {
            incoming.playbackParameters = playbackParams(incomingTempoRatio, userPreservePitch)
        }
        applyTrackNormalization(incoming, targetSong.id)
        activateDeck(incoming, outgoing, entryPositionMs)
        isPrebufferedForIndex = -1
        activeTransitionTargetIndex = -1
        transitionIncomingDeck = null

        fromId?.let { id ->
            val key = SavedTransition.key(id, targetSong.id)
            savedTransitions[key]?.let {
                lastCompletedTransitionTool = it.transitionTool
                savedTransitions[key] = it.copy(isCompleted = true)
            }
        }
        rebuildSavedTransitions(targetIndex)
        val upcoming = playlist.getOrNull(targetIndex + 1)
        _playerState.value = _playerState.value.copy(
            currentSong = targetSong,
            currentIndex = targetIndex,
            durationMs = incoming.duration.takeIf { it > 0 } ?: targetSong.durationMs,
            currentPositionMs = incoming.currentPosition.coerceAtLeast(0L),
            automix = _playerState.value.automix.copy(
                currentAnalysis = analysisEngine.getCached(targetSong.id),
                transitionTargetSong = null,
                transitionFromSongId = null,
                nextMatchedSong = upcoming,
                nextMatchedAnalysis = upcoming?.let { analysisEngine.getCached(it.id) },
                isTransitioning = false,
                transitionProgress = 0f,
                activeTempoRatio = if (needsTempoGlide) incomingTempoRatio else targetSpeed,
                analyzedTracks = analysisEngine.getAllCached(),
                savedTransitions = savedTransitions.toMap()
            )
        )
        if (needsTempoGlide) {
            startTempoGlide(incoming, incomingTempoRatio)
        }
        triggerAnalysisAndSmartQueue(targetIndex)
        persistPlaybackState(force = true)
        scope.launch(Dispatchers.IO) {
            com.sona.player.data.database.UserLibraryDatabaseHelper.getInstance(context).recordPlay(targetSong.id)
        }
    }

    private fun startTempoGlide(deck: ExoPlayer, startRatio: Float) {
        cancelTempoGlide()
        tempoGlideJob = scope.launch {
            var current = startRatio
            while (isActive && deck === activeDeck && crossfadeJob?.isActive != true) {
                delay(300L)
                if (!isActive || deck !== activeDeck || crossfadeJob?.isActive == true) return@launch
                val delta = userPlaybackSpeed - current
                if (kotlin.math.abs(delta) <= 0.005f) {
                    val target = userPlaybackSpeed
                    deck.playbackParameters = playbackParams(target, userPreservePitch)
                    _playerState.value = _playerState.value.copy(
                        automix = _playerState.value.automix.copy(activeTempoRatio = target)
                    )
                    break
                }
                current += if (delta > 0f) 0.005f else -0.005f
                deck.playbackParameters = playbackParams(current, userPreservePitch)
                _playerState.value = _playerState.value.copy(
                    automix = _playerState.value.automix.copy(activeTempoRatio = current)
                )
            }
            tempoGlideJob = null
        }
    }

    private fun completeCrossfadeImmediately() {
        // Deck roles change halfway through the fade. Keep the actual incoming deck,
        // even if it is buffering or has already become active.
        val incoming = transitionIncomingDeck ?: return
        val targetIndex = activeTransitionTargetIndex
        val targetSong = playlist.getOrNull(targetIndex) ?: return
        val outgoing = if (incoming === deckA) deckB else deckA
        channelA.clearStartGate()
        channelB.clearStartGate()
        crossfadeJob?.cancel()
        crossfadeJob = null
        finishCrossfade(incoming, outgoing, targetIndex, targetSong, immediateTempoReset = true)
        play()
    }

    private fun cancelActiveCrossfade() {
        cancelTempoGlide()
        crossfadeJob?.cancel()
        crossfadeJob = null
        isPrebufferedForIndex = -1
        activeTransitionTargetIndex = -1
        transitionIncomingDeck = null

        channelA.clearStartGate()
        channelB.clearStartGate()
        eqProcessorA.resetEq()
        eqProcessorB.resetEq()

        inactiveDeck.pause()
        restoreEchoQueue()
        applyTrackNormalization(activeDeck, _playerState.value.currentSong?.id)
        inactiveDeck.volume = 1.0f * duckMultiplier
        inactiveDeck.playbackParameters = PlaybackParameters.DEFAULT

        activeDeck.volume = 1.0f * duckMultiplier
        activeDeck.playbackParameters = playbackParams(userPlaybackSpeed, userPreservePitch)

        val curIdx = _playerState.value.currentIndex
        val upcomingSong = playlist.getOrNull(curIdx + 1)
        val upcomingAnalysis = upcomingSong?.let { analysisEngine.getCached(it.id) }

        _playerState.value = _playerState.value.copy(
            automix = _playerState.value.automix.copy(
                isTransitioning = false,
                transitionProgress = 0f,
                transitionTargetSong = null,
                transitionFromSongId = null,
                nextMatchedSong = upcomingSong,
                nextMatchedAnalysis = upcomingAnalysis,
                activeTempoRatio = userPlaybackSpeed
            )
        )
    }

    private fun buildMediaItems(songs: List<Song>): List<MediaItem> {
        return songs.map { song ->
            val metadata = MediaMetadata.Builder()
                .setTitle(song.title)
                .setArtist(song.artist)
                .setAlbumTitle(song.album)
                .setArtworkUri(song.albumArtUri)
                .build()

            MediaItem.Builder()
                .setMediaId(song.id.toString())
                .setUri(song.contentUri)
                .setMediaMetadata(metadata)
                .build()
        }
    }
}
