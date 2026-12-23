package com.sona.player.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import com.sona.player.automix.TransitionPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.sona.player.automix.TransitionPlanner
import com.sona.player.automix.AutomixMode
import com.sona.player.automix.AutomixTransitionState
import com.sona.player.automix.ShuffleMode
import com.sona.player.data.model.Song
import com.sona.player.data.repository.PlayerBackdropStyle
import com.sona.player.data.repository.PlayerCoverLayout
import com.sona.player.data.repository.PlayerCoverMotion
import com.sona.player.data.repository.PlayerProgressStyle
import com.sona.player.lyrics.model.TrackLyrics
import com.sona.player.lyrics.network.LrclibResponse
import com.sona.player.ui.theme.ArtworkPalette
import com.sona.player.ui.theme.LocalExpressiveAnimations
import com.sona.player.ui.theme.SonaMotion
import com.sona.player.ui.theme.rememberArtworkPalette
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt

internal fun computeCoverParallaxBias(progress: Float): Float {
    if (!progress.isFinite()) return -0.85f
    return -0.85f + 1.70f * progress.coerceIn(0f, 1f)
}

internal fun computeCoverParallaxTranslationX(
    progress: Float,
    maxShiftPx: Float
): Float {
    if (!maxShiftPx.isFinite() || maxShiftPx <= 0f) return 0f
    return -computeCoverParallaxBias(progress) * maxShiftPx
}

internal fun computeCoverKenBurnsScale(progress: Float): Float {
    if (!progress.isFinite()) return 1f
    return 1f + 0.16f * progress.coerceIn(0f, 1f)
}

internal fun predictCoverProgress(
    anchorProgress: Float,
    elapsedSec: Float,
    durationMs: Long,
    playbackSpeed: Float
): Float {
    val base = if (anchorProgress.isFinite()) anchorProgress.coerceIn(0f, 1f) else 0f
    if (durationMs <= 0L || !elapsedSec.isFinite() || elapsedSec <= 0f || !playbackSpeed.isFinite()) {
        return base
    }
    val speed = playbackSpeed.coerceIn(0.25f, 4f)
    val durationSec = durationMs / 1000f
    return (base + (elapsedSec * speed) / durationSec).coerceIn(0f, 1f)
}

internal fun stepSmoothCoverProgress(
    current: Float,
    target: Float,
    dtSec: Float,
    smoothingRate: Float
): Float {
    val clampedTarget = if (target.isFinite()) target.coerceIn(0f, 1f) else 0f
    if (!current.isFinite() || !dtSec.isFinite() || dtSec <= 0f || !smoothingRate.isFinite() || smoothingRate <= 0f) {
        return clampedTarget
    }
    val alpha = 1f - exp(-dtSec.coerceAtMost(0.1f) * smoothingRate)
    val next = current + (clampedTarget - current) * alpha
    return if (abs(clampedTarget - next) < 1e-5f) clampedTarget else next.coerceIn(0f, 1f)
}

@Composable
private fun rememberSmoothCoverProgress(
    enabled: Boolean,
    rawProgress: Float,
    isPlaying: Boolean,
    durationMs: Long,
    playbackSpeed: Float,
    seekingProgress: Float
): FloatState {
    val displayed = remember { mutableFloatStateOf(rawProgress.coerceIn(0f, 1f)) }
    val latestRawProgress by rememberUpdatedState(rawProgress)
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestPlaybackSpeed by rememberUpdatedState(playbackSpeed)
    val latestSeekingProgress by rememberUpdatedState(seekingProgress)

    // Key on rawProgress only while paused so 200ms playback ticks don't restart the frame loop.
    LaunchedEffect(enabled, isPlaying, seekingProgress >= 0f, if (!isPlaying) rawProgress else 0f) {
        if (!enabled) {
            displayed.floatValue = latestRawProgress.coerceIn(0f, 1f)
            return@LaunchedEffect
        }
        var lastRaw = Float.NaN
        var anchorProgress = latestRawProgress.coerceIn(0f, 1f)
        var anchorFrameNanos = 0L
        var lastFrameNanos = 0L

        while (true) {
            var shouldBreak = false
            withFrameNanos { frameNanos ->
                val raw = latestRawProgress.coerceIn(0f, 1f)
                if (raw != lastRaw || anchorFrameNanos == 0L) {
                    lastRaw = raw
                    anchorProgress = raw
                    anchorFrameNanos = frameNanos
                }
                val dtSec = if (lastFrameNanos == 0L) 0f else (frameNanos - lastFrameNanos) / 1e9f
                lastFrameNanos = frameNanos

                val seeking = latestSeekingProgress
                val target = when {
                    seeking >= 0f -> seeking.coerceIn(0f, 1f)
                    latestIsPlaying -> predictCoverProgress(
                        anchorProgress = anchorProgress,
                        elapsedSec = (frameNanos - anchorFrameNanos) / 1e9f,
                        durationMs = latestDurationMs,
                        playbackSpeed = latestPlaybackSpeed
                    )
                    else -> raw
                }
                val next = stepSmoothCoverProgress(
                    current = displayed.floatValue,
                    target = target,
                    dtSec = dtSec,
                    smoothingRate = if (seeking >= 0f) 18f else 8f
                )
                displayed.floatValue = next
                if (!latestIsPlaying && seeking < 0f && next == target) {
                    shouldBreak = true
                }
            }
            if (shouldBreak) break
        }
    }
    return displayed
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    song: Song?,
    isPlaying: Boolean,
    currentPositionMs: Long,
    durationMs: Long,
    isShuffle: Boolean,
    shuffleMode: ShuffleMode = ShuffleMode.OFF,
    repeatMode: Int,
    playbackSpeed: Float = 1.0f,
    onPlaybackSpeedChange: (Float) -> Unit = {},
    preservePitch: Boolean = true,
    onPreservePitchChange: (Boolean) -> Unit = {},
    sleepTimerState: com.sona.player.playback.SleepTimerState = com.sona.player.playback.SleepTimerState(),
    onSleepTimerClick: () -> Unit = {},
    onSystemEqualizerClick: () -> Unit = {},
    queue: List<Song> = emptyList(),
    currentIndex: Int = 0,
    automixState: AutomixTransitionState = AutomixTransitionState(),
    smartQueueUpdatedAtMs: Long = 0L,
    showDiagnostics: Boolean = false,
    showTransitionBadges: Boolean = true,
    coverLayout: PlayerCoverLayout = PlayerCoverLayout.FULLSCREEN,
    coverMotion: PlayerCoverMotion = PlayerCoverMotion.STATIC,
    backdropStyle: PlayerBackdropStyle = PlayerBackdropStyle.PROGRESSIVE_BLUR,
    progressStyle: PlayerProgressStyle = PlayerProgressStyle.WAVE,
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    onMoreClick: () -> Unit = {},
    onShareClick: () -> Unit = {},
    onPlayPauseClick: () -> Unit,
    onNextClick: () -> Unit,
    onPreviousClick: () -> Unit,
    onShuffleClick: () -> Unit,
    onRepeatClick: () -> Unit,
    onAutomixClick: () -> Unit = {},
    onSelectAutomixMode: ((AutomixMode) -> Unit)? = null,
    onSelectShuffleMode: ((ShuffleMode) -> Unit)? = null,
    onArtistAlbumClick: (() -> Unit)? = null,
    onQueueItemClick: (Int) -> Unit = {},
    onMoveQueueItem: (Int, Int) -> Unit = { _, _ -> },
    onRemoveQueueItem: (Int) -> Unit = {},
    onSeek: (Long) -> Unit,
    onDismiss: () -> Unit,
    onSaveQueueAsPlaylist: (() -> Unit)? = null,
    lyrics: TrackLyrics? = null,
    isLyricsLoading: Boolean = false,
    onLyricsOffsetChange: (Long) -> Unit = {},
    onResetLyricsOffset: () -> Unit = {},
    onSearchOnlineLyrics: (suspend (String) -> List<LrclibResponse>)? = null,
    onApplyManualLyrics: ((LrclibResponse) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (song == null) return

    // Динамическое извлечение палитры Monet прямо из обложки текущего трека
    val palette = rememberArtworkPalette(song.albumArtUri, forceDark = true)
    val targetTrack = automixState.transitionTargetSong ?: automixState.nextMatchedSong
    val targetPalette = rememberArtworkPalette(targetTrack?.albumArtUri, forceDark = true)

    var isQueueSheetOpen by remember { mutableStateOf(false) }
    var isLyricsOpen by remember { mutableStateOf(false) }
    var showManualSearchDialog by remember { mutableStateOf(false) }
    var isUserSeeking by remember { mutableFloatStateOf(-1f) }

    val rawProgress = if (durationMs > 0) {
        (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val progressMotion = rememberAutomixProgressMotion(
        progress = rawProgress,
        primaryColor = palette.primaryAccent,
        isTransitioning = automixState.isTransitioning,
        targetSongId = targetTrack?.id
    )
    val coverProgressState = rememberSmoothCoverProgress(
        enabled = coverLayout != PlayerCoverLayout.CARD && coverMotion != PlayerCoverMotion.STATIC && !isLyricsOpen,
        rawProgress = rawProgress,
        isPlaying = isPlaying,
        durationMs = durationMs,
        playbackSpeed = playbackSpeed * automixState.activeTempoRatio,
        seekingProgress = isUserSeeking
    )
    val progress = if (isUserSeeking >= 0f) isUserSeeking else rawProgress

    val activeTrackAnalysis = automixState.currentAnalysis?.takeIf { it.songId == song.id }
        ?: automixState.analyzedTracks[song.id]
    val nextId = automixState.nextMatchedSong?.id
    val activeNextAnalysis = automixState.nextMatchedAnalysis?.takeIf { it.songId == nextId }
        ?: nextId?.let { automixState.analyzedTracks[it] }
    val transitionPreview by produceState<TransitionPlan?>(null,
        activeTrackAnalysis, activeNextAnalysis, automixState.mode, automixState.entryPositionMs,
        automixState.preferences, automixState.customTransitions) {
        value = null
        if (activeTrackAnalysis != null && activeNextAnalysis != null) {
            val override = automixState.customTransitions[
                com.sona.player.automix.SavedTransition.key(activeTrackAnalysis.songId, activeNextAnalysis.songId)
            ]
            value = withContext(Dispatchers.Default) {
                TransitionPlanner.plan(activeTrackAnalysis, activeNextAnalysis, automixState.mode,
                    entryPositionMs = automixState.entryPositionMs, preferences = automixState.preferences,
                    override = override)
            }
        }
    }
    val displayedMixOutMs = transitionPreview?.mixOutMs?.let { planned ->
        if (automixState.manualSeek) planned else maxOf(planned, com.sona.player.automix.TrackListeningGuard.earliestPosition(
            currentPositionMs, durationMs, automixState.playedMs, automixState.activeTempoRatio,
            automixState.preferences.minAutoTransitionPlayMs))
    }
    val targetZoneFraction = if (automixState.isEnabled) {
        displayedMixOutMs?.let { (it.toFloat() / activeTrackAnalysis!!.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f) }
            ?: activeTrackAnalysis?.effectiveZoneFraction(automixState.mode, activeNextAnalysis)
            ?: if (automixState.mode == AutomixMode.QUICK_MID_MIX) 0.56f else 0.82f
    } else {
        1.0f
    }
    val automixZoneFraction by animateFloatAsState(
        targetValue = targetZoneFraction,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "AutomixZoneFraction"
    )

    // Animated blur, scale, and scrim for lyrics view entry
    val lyricsBlurRadius by animateDpAsState(
        targetValue = if (isLyricsOpen) 36.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "LyricsBlurRadius"
    )
    val lyricsArtScale by animateFloatAsState(
        targetValue = if (isLyricsOpen) 1.08f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "LyricsArtScale"
    )
    val lyricsScrimAlpha by animateFloatAsState(
        targetValue = if (isLyricsOpen) 0.55f else 0.0f,
        animationSpec = tween(durationMillis = 350),
        label = "LyricsScrimAlpha"
    )

    BackHandler(onBack = {
        if (isQueueSheetOpen) {
            isQueueSheetOpen = false
        } else if (isLyricsOpen) {
            isLyricsOpen = false
        } else {
            onDismiss()
        }
    })

    var dismissOffsetY by remember { mutableFloatStateOf(0f) }
    val animatedDismissY by animateFloatAsState(
        targetValue = dismissOffsetY,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "NowPlayingDismissY"
    )
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val expressiveAnimations = LocalExpressiveAnimations.current
    val isLandscapeExpanded = configuration.screenWidthDp >= 560 && configuration.screenWidthDp > configuration.screenHeightDp

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { translationY = animatedDismissY.coerceAtLeast(0f) }
            .background(Color.Black)
            .pointerInput(isLyricsOpen, isQueueSheetOpen) {
                if (isLyricsOpen || isQueueSheetOpen) return@pointerInput
                val dismissThreshold = with(density) { 120.dp.toPx() }
                detectVerticalDragGestures(
                    onDragEnd = {
                        if (dismissOffsetY > dismissThreshold) {
                            dismissOffsetY = 0f
                            onDismiss()
                        } else {
                            dismissOffsetY = 0f
                        }
                    },
                    onDragCancel = { dismissOffsetY = 0f },
                    onVerticalDrag = { change, dragAmount ->
                        if (dismissOffsetY > 0f || dragAmount > 0f) {
                            change.consume()
                            dismissOffsetY = (dismissOffsetY + dragAmount).coerceAtLeast(0f)
                        }
                    }
                )
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { /* Consume touches so taps on cover art don't pass through to SongList/MiniPlayer */ }
            )
    ) {
        NowPlayingBackdrop(
            albumArtUri = song.albumArtUri,
            palette = palette,
            coverLayout = coverLayout,
            coverMotion = coverMotion,
            backdropStyle = backdropStyle,
            isLyricsOpen = isLyricsOpen,
            coverProgress = { coverProgressState.floatValue },
            lyricsArtScale = lyricsArtScale,
            lyricsBlurRadius = lyricsBlurRadius,
            lyricsScrimAlpha = lyricsScrimAlpha
        )

        // 3. UI элементы
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            NowPlayingHeaderBar(
                isLyricsOpen = isLyricsOpen,
                onToggleLyrics = { isLyricsOpen = it },
                palette = palette,
                onDismiss = onDismiss
            )

            val middleContent: @Composable (Modifier) -> Unit = { boxModifier ->
                Box(
                    modifier = boxModifier
                        .pointerInput(song.id, isLyricsOpen, showDiagnostics) {
                            if (isLyricsOpen || showDiagnostics) return@pointerInput
                            var totalDx = 0f
                            val skipThreshold = with(density) { 72.dp.toPx() }
                            detectHorizontalDragGestures(
                                onDragStart = { totalDx = 0f },
                                onDragEnd = {
                                    if (totalDx < -skipThreshold) onNextClick()
                                    else if (totalDx > skipThreshold) onPreviousClick()
                                    totalDx = 0f
                                },
                                onDragCancel = { totalDx = 0f },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    totalDx += dragAmount
                                }
                            )
                        }
                ) {
                    if (!isLyricsOpen && !showDiagnostics && (isLandscapeExpanded || coverLayout == PlayerCoverLayout.CARD)) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                val cardSizeModifier = if (isLandscapeExpanded) {
                                    Modifier.fillMaxHeight(0.88f).aspectRatio(1f)
                                } else {
                                    Modifier.fillMaxWidth(0.88f).aspectRatio(1f)
                                }
                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = palette.primaryContainer,
                                    shadowElevation = 12.dp,
                                    modifier = cardSizeModifier
                                ) {
                                    Crossfade(
                                        targetState = song.albumArtUri,
                                        animationSpec = tween(durationMillis = if (expressiveAnimations) 450 else 200),
                                        label = "CardCoverCrossfade"
                                    ) { targetArtUri ->
                                        if (targetArtUri != null) {
                                            AsyncImage(
                                                model = targetArtUri,
                                                contentDescription = song.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier.fillMaxSize(),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.MusicNote,
                                                    contentDescription = null,
                                                    tint = palette.onPrimaryContainer,
                                                    modifier = Modifier.size(64.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = isLyricsOpen,
                        enter = fadeIn(tween(220)) + if (expressiveAnimations) {
                            slideInVertically(SonaMotion.defaultSpatial(true)) { it / 12 }
                        } else {
                            androidx.compose.animation.EnterTransition.None
                        },
                        exit = fadeOut(tween(150))
                    ) {
                        LyricsView(
                            lyrics = lyrics,
                            isLoading = isLyricsLoading,
                            currentPositionMs = currentPositionMs,
                            palette = palette,
                            onSeekTo = onSeek,
                            onOffsetChange = onLyricsOffsetChange,
                            onResetOffset = onResetLyricsOffset,
                            onOpenManualSearch = { showManualSearchDialog = true },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    if (!isLyricsOpen && showDiagnostics) {
                        androidx.compose.runtime.key(song.id) {
                            PlayerTrackDiagnostics(
                                song = song,
                                analysis = activeTrackAnalysis,
                                automix = automixState,
                                plan = transitionPreview,
                                displayedMixOutMs = displayedMixOutMs,
                                positionMs = currentPositionMs,
                                durationMs = durationMs,
                                isPlaying = isPlaying,
                                queueIndex = currentIndex,
                                queueSize = queue.size,
                                shuffleMode = shuffleMode,
                                repeatMode = repeatMode,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }

            val controlsContent: @Composable (Modifier) -> Unit = { colModifier ->
                Column(modifier = colModifier) {
                    NowPlayingTrackInfoRow(
                        song = song,
                        isFavorite = isFavorite,
                        palette = palette,
                        onShareClick = onShareClick,
                        onToggleFavorite = onToggleFavorite,
                        onArtistAlbumClick = onArtistAlbumClick
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    val nextQueueTrack = when {
                        repeatMode == Player.REPEAT_MODE_ONE -> song
                        currentIndex !in queue.indices -> null
                        currentIndex + 1 < queue.size -> queue[currentIndex + 1]
                        repeatMode == Player.REPEAT_MODE_ALL -> queue.firstOrNull()
                        else -> null
                    }
                    val canMixNext = automixState.isEnabled &&
                        repeatMode != Player.REPEAT_MODE_ONE &&
                        currentIndex in queue.indices && currentIndex + 1 < queue.size &&
                        durationMs >= 20_000L
                    val plannedMixOutMs = displayedMixOutMs
                        ?: activeTrackAnalysis?.effectiveMixOutMs(automixState.mode, activeNextAnalysis)
                        ?: if (automixState.mode == AutomixMode.QUICK_MID_MIX) {
                            (durationMs * 0.56f).toLong().coerceAtLeast(15_000L)
                        } else {
                            (durationMs - 14_000L).coerceAtLeast((durationMs * 0.72f).toLong())
                        }
                    val guardedMixOutMs = if (automixState.manualSeek) plannedMixOutMs else maxOf(
                        plannedMixOutMs,
                        com.sona.player.automix.TrackListeningGuard.earliestPosition(
                            currentPositionMs, durationMs, automixState.playedMs, automixState.activeTempoRatio,
                            automixState.preferences.minAutoTransitionPlayMs
                        )
                    )
                    val nextChangeAtMs = if (canMixNext && guardedMixOutMs < durationMs - 2_500L) {
                        guardedMixOutMs
                    } else durationMs
                    SonaLiveBanner(
                        songId = song.id,
                        showUpcoming = isSonaLiveUpcoming(
                            currentPositionMs, nextChangeAtMs, automixState.activeTempoRatio
                        ),
                        isPlaying = isPlaying,
                        isTransitioning = automixState.isTransitioning,
                        transitionTitle = automixState.transitionTargetSong?.title
                            ?: automixState.nextMatchedSong?.title,
                        nextTitle = nextQueueTrack?.title,
                        repeatOne = repeatMode == Player.REPEAT_MODE_ONE,
                        smartShuffleEnabled = shuffleMode == ShuffleMode.SMART,
                        isAnalyzing = automixState.isAnalyzing,
                        smartQueueUpdatedAtMs = smartQueueUpdatedAtMs,
                        containerColor = palette.secondaryContainer.copy(alpha = 0.72f),
                        accentColor = palette.secondaryAccent,
                        onClick = { isQueueSheetOpen = true },
                        modifier = Modifier.padding(bottom = 8.dp)
                    )

                    // Вариант 2: Фирменный волновой прогресс-бар Sona с реальной точкой аутро (automixZoneStartFraction)
                    ExpressiveWaveSlider(
                        progress = progress,
                        animatedProgress = if (isUserSeeking >= 0f) null else progressMotion.progress,
                        isPlaying = isPlaying,
                        primaryColor = progressMotion.outgoingColor,
                        automixAccentColor = palette.secondaryAccent,
                        automixZoneStartFraction = automixZoneFraction,
                        isTransitioning = automixState.isTransitioning,
                        transitionProgress = automixState.transitionProgress,
                        targetPrimaryColor = targetTrack?.let { targetPalette.primaryAccent },
                        bpm = activeTrackAnalysis?.bpm,
                        activeTempoRatio = automixState.activeTempoRatio,
                        waveEnabled = progressStyle == PlayerProgressStyle.WAVE,
                        contentDescription = androidx.compose.ui.res.stringResource(com.sona.player.R.string.content_desc_playback_progress),
                        onValueChange = { fraction ->
                            isUserSeeking = fraction
                        },
                        onValueChangeFinished = { finalFraction ->
                            val newPosition = (finalFraction.coerceIn(0f, 1f) * durationMs).toLong()
                            onSeek(newPosition)
                            isUserSeeking = -1f
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    NowPlayingTimeAndBpmRow(
                        isUserSeeking = isUserSeeking,
                        currentPositionMs = currentPositionMs,
                        durationMs = durationMs,
                        automixState = automixState,
                        activeTrackAnalysis = activeTrackAnalysis,
                        activeNextAnalysis = activeNextAnalysis,
                        displayedMixOutMs = displayedMixOutMs,
                        palette = palette
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    // Вариант 1: Ансамбль кнопок с живым морфингом формы (M3 Expressive Shape Morphing) и пружинной физикой
                    ExpressiveTransportControls(
                        isPlaying = isPlaying,
                        primaryAccent = palette.primaryAccent,
                        onPrimaryAccent = palette.onPrimaryAccent,
                        secondaryAccent = palette.secondaryAccent,
                        onPlayPauseClick = onPlayPauseClick,
                        onPreviousClick = onPreviousClick,
                        onNextClick = onNextClick,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    NowPlayingBottomControlsRow(
                        palette = palette,
                        automixState = automixState,
                        shuffleMode = shuffleMode,
                        isShuffle = isShuffle,
                        repeatMode = repeatMode,
                        playbackSpeed = playbackSpeed,
                        preservePitch = preservePitch,
                        sleepTimerState = sleepTimerState,
                        onSleepTimerClick = onSleepTimerClick,
                        onSystemEqualizerClick = onSystemEqualizerClick,
                        smartQueueUpdatedAtMs = smartQueueUpdatedAtMs,
                        isQueueSheetOpen = isQueueSheetOpen,
                        onToggleQueueSheet = { isQueueSheetOpen = !isQueueSheetOpen },
                        onAutomixClick = onAutomixClick,
                        onSelectAutomixMode = onSelectAutomixMode,
                        onShuffleClick = onShuffleClick,
                        onSelectShuffleMode = onSelectShuffleMode,
                        onRepeatClick = onRepeatClick,
                        onPlaybackSpeedChange = onPlaybackSpeedChange,
                        onPreservePitchChange = onPreservePitchChange,
                        onMoreClick = onMoreClick
                    )
                }
            }

            if (isLandscapeExpanded) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    middleContent(
                        Modifier
                            .weight(0.95f)
                            .fillMaxHeight()
                    )
                    controlsContent(
                        Modifier
                            .weight(1.05f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 4.dp)
                    )
                }
            } else {
                middleContent(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                )
                controlsContent(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
        }

        // Выдвижное меню очереди треков с сохранёнными DJ-переходами
        if (isQueueSheetOpen) {
            AutomixQueueSheet(
                queue = queue,
                currentIndex = currentIndex,
                currentSong = song,
                automixState = automixState,
                palette = palette,
                onTrackClick = { idx -> onQueueItemClick(idx) },
                onMoveTrack = { from, to -> onMoveQueueItem(from, to) },
                onRemoveTrack = { idx -> onRemoveQueueItem(idx) },
                onToggleAutomix = onAutomixClick,
                onDismiss = { isQueueSheetOpen = false },
                onSaveAsSmartPlaylist = onSaveQueueAsPlaylist,
                showTransitionBadges = showTransitionBadges
            )
        }

        if (showManualSearchDialog && onSearchOnlineLyrics != null && onApplyManualLyrics != null) {
            LyricsManualSearchDialog(
                initialQuery = "${song.title} ${song.artist}",
                onDismissRequest = { showManualSearchDialog = false },
                onSearch = onSearchOnlineLyrics,
                onSelectLyrics = onApplyManualLyrics
            )
        }
    }
}

@Composable
private fun NowPlayingBackdrop(
    albumArtUri: android.net.Uri?,
    palette: ArtworkPalette,
    coverLayout: PlayerCoverLayout,
    coverMotion: PlayerCoverMotion,
    backdropStyle: PlayerBackdropStyle,
    isLyricsOpen: Boolean,
    coverProgress: () -> Float,
    lyricsArtScale: Float,
    lyricsBlurRadius: androidx.compose.ui.unit.Dp,
    lyricsScrimAlpha: Float
) {
    val expressiveAnimations = LocalExpressiveAnimations.current
    val crossfadeDuration = if (expressiveAnimations) 900 else 250
    val activeMotion = if (isLyricsOpen) PlayerCoverMotion.STATIC else coverMotion

    Box(modifier = Modifier.fillMaxSize()) {
        if (coverLayout == PlayerCoverLayout.CARD) {
            if (backdropStyle == PlayerBackdropStyle.PROGRESSIVE_BLUR && albumArtUri != null) {
                Crossfade(
                    targetState = albumArtUri,
                    animationSpec = tween(durationMillis = crossfadeDuration),
                    label = "CardBlurBackdropCrossfade"
                ) { targetArtUri ->
                    AsyncImage(
                        model = targetArtUri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .scale(1.1f)
                            .blur(40.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f))
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    palette.primaryContainer,
                                    palette.surfaceContainerTint,
                                    Color(0xFF0B0B0F)
                                )
                            )
                        )
                )
            }
        } else {
            // 1. Четкая полноэкранная обложка с плавным растворением (Crossfade) в пике Automix-перехода
            Crossfade(
                targetState = albumArtUri,
                animationSpec = tween(durationMillis = crossfadeDuration),
                label = "FullScreenCoverCrossfade"
            ) { targetArtUri ->
                if (targetArtUri != null) {
                    MotionCoverImage(
                        albumArtUri = targetArtUri,
                        coverMotion = activeMotion,
                        coverProgress = coverProgress,
                        baseScale = lyricsArtScale,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (lyricsBlurRadius > 0.dp) Modifier.blur(lyricsBlurRadius) else Modifier)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            modifier = Modifier.size(120.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                    }
                }
            }

            // 2. Прогрессивный блюр обложки: размытая полноэкранная копия с альфа-маской (BlendMode.DstIn)
            if (backdropStyle == PlayerBackdropStyle.PROGRESSIVE_BLUR) {
                Crossfade(
                    targetState = albumArtUri,
                    animationSpec = tween(durationMillis = crossfadeDuration),
                    label = "ProgressiveBlurCrossfade"
                ) { targetArtUri ->
                    if (targetArtUri != null) {
                        MotionCoverImage(
                            albumArtUri = targetArtUri,
                            coverMotion = activeMotion,
                            coverProgress = coverProgress,
                            baseScale = 1f,
                            modifier = Modifier
                                .fillMaxSize()
                                .blur(30.dp)
                                .graphicsLayer(alpha = 0.99f)
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            0.0f to Color.Transparent,
                                            0.35f to Color.Transparent,
                                            0.60f to Color.Black.copy(alpha = 0.5f),
                                            0.85f to Color.Black
                                        ),
                                        blendMode = BlendMode.DstIn
                                    )
                                }
                        )
                    }
                }
            }

            // 3. Мягкое затемнение сверху (чтобы статус-бар и иконка закрытия читались на светлых обложках)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(130.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.5f),
                                Color.Transparent
                            )
                        )
                    )
            )

            // 4. Плавное градиентное затемнение под элементами управления
            val bottomGradient = if (backdropStyle == PlayerBackdropStyle.GRADIENT) {
                Brush.verticalGradient(
                    0.0f to Color.Transparent,
                    0.32f to Color.Transparent,
                    0.58f to Color.Black.copy(alpha = 0.40f),
                    0.78f to Color.Black.copy(alpha = 0.78f),
                    1.0f to Color.Black.copy(alpha = 0.94f)
                )
            } else {
                Brush.verticalGradient(
                    0.0f to Color.Transparent,
                    0.35f to Color.Transparent,
                    0.58f to Color.Black.copy(alpha = 0.25f),
                    0.78f to Color.Black.copy(alpha = 0.65f),
                    1.0f to Color.Black.copy(alpha = 0.90f)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bottomGradient)
            )
        }

        // 5. Полноэкранный темный ским при открытии текста песни
        if (lyricsScrimAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = lyricsScrimAlpha))
            )
        }
    }
}

@Composable
private fun MotionCoverImage(
    albumArtUri: android.net.Uri,
    coverMotion: PlayerCoverMotion,
    coverProgress: () -> Float,
    baseScale: Float,
    modifier: Modifier = Modifier
) {
    var imageSize by remember(albumArtUri) { mutableStateOf(Size.Unspecified) }

    Box(modifier = modifier.clipToBounds()) {
        AsyncImage(
            model = albumArtUri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.Center,
            onSuccess = { state ->
                val drawable = state.result.drawable
                if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
                    imageSize = Size(
                        drawable.intrinsicWidth.toFloat(),
                        drawable.intrinsicHeight.toFloat()
                    )
                }
            },
            modifier = Modifier.layout { measurable, constraints ->
                val containerW = constraints.maxWidth
                val containerH = constraints.maxHeight
                val useParallaxLayout = coverMotion == PlayerCoverMotion.PROGRESS_PARALLAX &&
                    constraints.hasBoundedWidth && constraints.hasBoundedHeight &&
                    imageSize != Size.Unspecified && imageSize.width > 0f && imageSize.height > 0f

                val (childConstraints, maxShiftPx) = if (useParallaxLayout) {
                    val cropScale = maxOf(
                        containerW.toFloat() / imageSize.width,
                        containerH.toFloat() / imageSize.height
                    )
                    val drawnW = ceil(imageSize.width * cropScale).toInt().coerceAtLeast(containerW)
                    val drawnH = ceil(imageSize.height * cropScale).toInt().coerceAtLeast(containerH)
                    Constraints.fixed(drawnW, drawnH) to ((drawnW - containerW) / 2f).coerceAtLeast(0f)
                } else {
                    constraints to 0f
                }

                val placeable = measurable.measure(childConstraints)
                val layoutW = if (constraints.hasBoundedWidth) containerW else placeable.width
                val layoutH = if (constraints.hasBoundedHeight) containerH else placeable.height
                val offsetX = (layoutW - placeable.width) / 2
                val offsetY = (layoutH - placeable.height) / 2

                layout(layoutW, layoutH) {
                    // Read progress in the layer block so parallax runs on the GPU with sub-pixel precision.
                    placeable.placeWithLayer(offsetX, offsetY) {
                        val motionScale = if (coverMotion == PlayerCoverMotion.KEN_BURNS) {
                            computeCoverKenBurnsScale(coverProgress())
                        } else {
                            1f
                        }
                        val totalScale = baseScale * motionScale
                        scaleX = totalScale
                        scaleY = totalScale
                        translationX = if (coverMotion == PlayerCoverMotion.PROGRESS_PARALLAX) {
                            computeCoverParallaxTranslationX(coverProgress(), maxShiftPx)
                        } else {
                            0f
                        }
                    }
                }
            }
        )
    }
}

@Composable
private fun NowPlayingHeaderBar(
    isLyricsOpen: Boolean,
    onToggleLyrics: (Boolean) -> Unit,
    palette: com.sona.player.ui.theme.ArtworkPalette,
    onDismiss: () -> Unit
) {
    // Верхняя панель (Header bar)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onDismiss) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = androidx.compose.ui.res.stringResource(com.sona.player.R.string.action_collapse_player),
                tint = Color.White,
                modifier = Modifier.size(32.dp)
            )
        }

        Text(
            text = androidx.compose.ui.res.stringResource(com.sona.player.R.string.now_playing_title),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
            color = Color.White.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f)
        )

        // Lyrics toggle button in header
        FilledIconToggleButton(
            checked = isLyricsOpen,
            onCheckedChange = onToggleLyrics,
            colors = IconButtonDefaults.filledIconToggleButtonColors(
                containerColor = Color.White.copy(alpha = 0.14f),
                contentColor = Color.White,
                checkedContainerColor = palette.primaryAccent,
                checkedContentColor = palette.onPrimaryAccent
            ),
            shape = CircleShape,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Lyrics,
                contentDescription = androidx.compose.ui.res.stringResource(com.sona.player.R.string.action_lyrics),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun NowPlayingTrackInfoRow(
    song: Song,
    isFavorite: Boolean,
    palette: com.sona.player.ui.theme.ArtworkPalette,
    onShareClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onArtistAlbumClick: (() -> Unit)? = null
) {
    val expressiveAnimations = LocalExpressiveAnimations.current
    val favScale = remember { Animatable(1f) }
    var favInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(isFavorite) {
        if (!favInitialized) {
            favInitialized = true
            return@LaunchedEffect
        }
        if (expressiveAnimations && isFavorite) {
            favScale.snapTo(1.24f)
            favScale.animateTo(1f, animationSpec = SonaMotion.fastSpatial(true))
        } else {
            favScale.snapTo(1f)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        AnimatedContent(
            targetState = song,
            contentKey = { it.id },
            transitionSpec = {
                if (expressiveAnimations) {
                    (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 5 })
                        .togetherWith(fadeOut(tween(140)))
                } else {
                    fadeIn(tween(150)).togetherWith(fadeOut(tween(120)))
                }
            },
            label = "NowPlayingTrackMeta",
            modifier = Modifier.weight(1f)
        ) { targetSong ->
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = targetSong.title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = "${targetSong.artist} • ${targetSong.album}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.70f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (onArtistAlbumClick != null) {
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onArtistAlbumClick)
                            .padding(vertical = 2.dp)
                    } else Modifier
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        // Expressive action pills (Share & Like) с динамическими цветами от обложки и M3 accessibility
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalIconButton(
                onClick = onShareClick,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = Color.White.copy(alpha = 0.14f),
                    contentColor = Color.White
                ),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = androidx.compose.ui.res.stringResource(com.sona.player.R.string.action_share),
                    modifier = Modifier.size(20.dp)
                )
            }

            FilledIconToggleButton(
                checked = isFavorite,
                onCheckedChange = { onToggleFavorite() },
                colors = IconButtonDefaults.filledIconToggleButtonColors(
                    containerColor = Color.White.copy(alpha = 0.14f),
                    contentColor = Color.White,
                    checkedContainerColor = palette.primaryAccent,
                    checkedContentColor = palette.onPrimaryAccent
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = androidx.compose.ui.res.stringResource(com.sona.player.R.string.action_favorite),
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer {
                            scaleX = favScale.value
                            scaleY = favScale.value
                        }
                )
            }
        }
    }
}

@Composable
private fun NowPlayingTimeAndBpmRow(
    isUserSeeking: Float,
    currentPositionMs: Long,
    durationMs: Long,
    automixState: AutomixTransitionState,
    activeTrackAnalysis: com.sona.player.automix.TrackAnalysis?,
    activeNextAnalysis: com.sona.player.automix.TrackAnalysis?,
    displayedMixOutMs: Long?,
    palette: com.sona.player.ui.theme.ArtworkPalette
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val currentDisplayMs = if (isUserSeeking >= 0f) {
            (isUserSeeking * durationMs).toLong()
        } else {
            currentPositionMs
        }
        Text(
            text = formatTime(currentDisplayMs),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = Color.White.copy(alpha = 0.65f)
        )

        // Ненавязчивый индикатор текущего BPM, режима Automix (вкл. решение AUTO) и точного таймкода точки перехода
        val curBpm = activeTrackAnalysis?.bpm?.roundToInt()
        if (automixState.isEnabled && curBpm != null) {
            val tempoTag = if (automixState.isTransitioning && automixState.activeTempoRatio != 1.0f) {
                val pct = ((automixState.activeTempoRatio - 1.0f) * 100f).roundToInt()
                val sign = if (pct > 0) "+" else ""
                " ($sign$pct%)"
            } else ""
            val resolvedMode = activeTrackAnalysis.resolveEffectiveMode(automixState.mode, activeNextAnalysis)
            val mixPointMs = displayedMixOutMs
                ?: activeTrackAnalysis.effectiveMixOutMs(automixState.mode, activeNextAnalysis)
            val mixPointTag = when (automixState.mode) {
                AutomixMode.AUTO_DJ -> {
                    val autoKind = if (resolvedMode == AutomixMode.QUICK_MID_MIX) "MID" else "Mix"
                    " • AUTO ($autoKind @ ${formatTime(mixPointMs)})"
                }
                AutomixMode.QUICK_MID_MIX -> " • MID @ ${formatTime(mixPointMs)}"
                else -> " • Mix @ ${formatTime(mixPointMs)}"
            }
            Text(
                text = "$curBpm BPM$tempoTag$mixPointTag",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = if (automixState.isTransitioning || resolvedMode == AutomixMode.QUICK_MID_MIX) {
                    palette.secondaryAccent
                } else {
                    Color.White.copy(alpha = 0.60f)
                }
            )
        } else {
            Spacer(modifier = Modifier.height(14.dp))
        }

        Text(
            text = formatTime(durationMs),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = Color.White.copy(alpha = 0.65f)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NowPlayingBottomControlsRow(
    palette: com.sona.player.ui.theme.ArtworkPalette,
    automixState: AutomixTransitionState,
    shuffleMode: ShuffleMode,
    isShuffle: Boolean,
    repeatMode: Int,
    playbackSpeed: Float,
    preservePitch: Boolean,
    sleepTimerState: com.sona.player.playback.SleepTimerState = com.sona.player.playback.SleepTimerState(),
    onSleepTimerClick: () -> Unit = {},
    onSystemEqualizerClick: () -> Unit = {},
    smartQueueUpdatedAtMs: Long,
    isQueueSheetOpen: Boolean,
    onToggleQueueSheet: () -> Unit,
    onAutomixClick: () -> Unit,
    onSelectAutomixMode: ((AutomixMode) -> Unit)? = null,
    onShuffleClick: () -> Unit,
    onSelectShuffleMode: ((ShuffleMode) -> Unit)? = null,
    onRepeatClick: () -> Unit,
    onPlaybackSpeedChange: (Float) -> Unit,
    onPreservePitchChange: (Boolean) -> Unit,
    onMoreClick: () -> Unit
) {
    // Дополнительный нижний ряд Material 3 Expressive в виде капсул (как на референсе)
    val isAutomixEnabled = automixState.isEnabled
    var showAutomixPicker by remember { mutableStateOf(false) }
    var showShufflePicker by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Группа режимов слева (Queue, Automix, Shuffle, Repeat)
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Queue pill (opens Queue & Automix Chain sheet) with M3 touch target >= 48dp
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (isQueueSheetOpen) palette.primaryContainer.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.12f),
                modifier = Modifier.size(width = 48.dp, height = 48.dp)
            ) {
                IconButton(
                    onClick = onToggleQueueSheet,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = androidx.compose.ui.res.stringResource(com.sona.player.R.string.action_queue),
                        tint = if (isQueueSheetOpen) palette.onPrimaryContainer else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Automix Expressive Mode Pill: cycles AUTO -> OUTRO -> MID DJ -> OFF
            val automixBg by animateColorAsState(
                targetValue = when (automixState.mode) {
                    AutomixMode.AUTO_DJ -> palette.secondaryContainer.copy(alpha = 0.90f)
                    AutomixMode.QUICK_MID_MIX -> palette.secondaryAccent.copy(alpha = 0.28f)
                    AutomixMode.CLASSIC_OUTRO -> palette.secondaryContainer.copy(alpha = 0.78f)
                    AutomixMode.OFF -> Color.White.copy(alpha = 0.12f)
                },
                label = "AutomixBg"
            )
            val automixBadgeText = when (automixState.mode) {
                AutomixMode.AUTO_DJ -> "AUTO"
                AutomixMode.CLASSIC_OUTRO -> "OUTRO"
                AutomixMode.QUICK_MID_MIX -> "MID"
                AutomixMode.OFF -> null
            }
            val automixStateLabel = when (automixState.mode) {
                AutomixMode.AUTO_DJ -> "Auto"
                AutomixMode.CLASSIC_OUTRO -> "Outro"
                AutomixMode.QUICK_MID_MIX -> "Mid"
                AutomixMode.OFF -> "Off"
            }
            NeuralExpressivePill(
                active = isAutomixEnabled,
                working = automixState.isTransitioning,
                burstKey = automixState.mode,
                primaryColor = palette.secondaryAccent,
                secondaryColor = palette.primaryAccent,
                containerColor = automixBg,
                onClick = onAutomixClick,
                onLongClick = if (onSelectAutomixMode != null) {
                    { showAutomixPicker = true }
                } else null,
                modifier = Modifier
                    .height(48.dp)
                    .semantics { stateDescription = automixStateLabel }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = androidx.compose.ui.res.stringResource(com.sona.player.R.string.action_automix_mode),
                        tint = if (isAutomixEnabled) palette.secondaryAccent else Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp)
                    )
                    if (automixBadgeText != null) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = automixBadgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = palette.secondaryAccent
                        )
                    }
                }
            }

            // Shuffle Expressive Mode Pill: cycles OFF -> RANDOM -> SMART (Harmonic DJ Shuffle)
            val isSmartShuffle = shuffleMode == ShuffleMode.SMART
            val isAnyShuffle = shuffleMode != ShuffleMode.OFF || isShuffle
            val shuffleBg by animateColorAsState(
                targetValue = when (shuffleMode) {
                    ShuffleMode.SMART -> palette.primaryAccent.copy(alpha = 0.28f)
                    ShuffleMode.RANDOM -> palette.primaryContainer.copy(alpha = 0.85f)
                    ShuffleMode.OFF -> if (isShuffle) palette.primaryContainer.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.12f)
                },
                label = "ShuffleBg"
            )
            val shuffleTint = when (shuffleMode) {
                ShuffleMode.SMART -> palette.primaryAccent
                ShuffleMode.RANDOM -> palette.onPrimaryContainer
                ShuffleMode.OFF -> if (isShuffle) palette.onPrimaryContainer else Color.White.copy(alpha = 0.85f)
            }
            val shuffleStateLabel = when (shuffleMode) {
                ShuffleMode.SMART -> "Smart"
                ShuffleMode.RANDOM -> "Random"
                ShuffleMode.OFF -> if (isShuffle) "Random" else "Off"
            }
            NeuralExpressivePill(
                active = isSmartShuffle,
                working = automixState.isAnalyzing,
                burstKey = shuffleMode to smartQueueUpdatedAtMs,
                primaryColor = palette.primaryAccent,
                secondaryColor = palette.secondaryAccent,
                containerColor = shuffleBg,
                onClick = onShuffleClick,
                onLongClick = if (onSelectShuffleMode != null) {
                    { showShufflePicker = true }
                } else null,
                modifier = Modifier
                    .height(48.dp)
                    .semantics { stateDescription = shuffleStateLabel }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = androidx.compose.ui.res.stringResource(com.sona.player.R.string.action_shuffle_mode),
                        tint = shuffleTint,
                        modifier = Modifier.size(19.dp)
                    )
                    if (isSmartShuffle) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "SMART",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = palette.primaryAccent
                        )
                    }
                }
            }

            // Repeat pill (Monet PrimaryContainer & OnPrimaryContainer) with M3 touch target >= 48dp
            val isRepeatActive = repeatMode != Player.REPEAT_MODE_OFF
            val repeatStateLabel = when (repeatMode) {
                Player.REPEAT_MODE_ONE -> "Repeat One"
                Player.REPEAT_MODE_ALL -> "Repeat All"
                else -> "Off"
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (isRepeatActive) palette.primaryContainer.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.12f),
                modifier = Modifier.size(width = 48.dp, height = 48.dp)
            ) {
                IconButton(
                    onClick = onRepeatClick,
                    modifier = Modifier
                        .size(48.dp)
                        .semantics { stateDescription = repeatStateLabel }
                ) {
                    val icon = if (repeatMode == Player.REPEAT_MODE_ONE) {
                        Icons.Rounded.RepeatOne
                    } else {
                        Icons.Rounded.Repeat
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = androidx.compose.ui.res.stringResource(com.sona.player.R.string.action_repeat),
                        tint = if (isRepeatActive) palette.onPrimaryContainer else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        var showSpeedDialog by remember { mutableStateOf(false) }

        // Speed pill
        val isCustomSpeed = kotlin.math.abs(playbackSpeed - 1f) > 0.01f
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (isCustomSpeed) palette.primaryContainer.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.12f),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(16.dp))
                .clickable { showSpeedDialog = true }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                val speedText = if (kotlin.math.abs(playbackSpeed - 1f) <= 0.01f) "1x" else "%.2gx".format(playbackSpeed)
                Text(
                    text = speedText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (isCustomSpeed) palette.onPrimaryContainer else Color.White.copy(alpha = 0.85f)
                )
            }
        }

        if (showSpeedDialog) {
            AlertDialog(
                onDismissRequest = { showSpeedDialog = false },
                title = {
                    Text(
                        text = androidx.compose.ui.res.stringResource(com.sona.player.R.string.playback_speed_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "%.2fx".format(playbackSpeed),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(0.75f, 0.9f, 1.0f, 1.1f, 1.25f, 1.5f).forEach { preset ->
                                FilterChip(
                                    selected = kotlin.math.abs(playbackSpeed - preset) < 0.02f,
                                    onClick = { onPlaybackSpeedChange(preset) },
                                    label = { Text("${preset}x") }
                                )
                            }
                        }
                        Slider(
                            value = playbackSpeed.coerceIn(0.5f, 2.0f),
                            onValueChange = onPlaybackSpeedChange,
                            valueRange = 0.5f..2.0f
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = androidx.compose.ui.res.stringResource(com.sona.player.R.string.tempo_preserve_pitch),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            androidx.compose.material3.Switch(
                                checked = preservePitch,
                                onCheckedChange = onPreservePitchChange
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSpeedDialog = false }) {
                        Text(androidx.compose.ui.res.stringResource(com.sona.player.R.string.action_done))
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        onPlaybackSpeedChange(1.0f)
                        showSpeedDialog = false
                    }) {
                        Text(androidx.compose.ui.res.stringResource(com.sona.player.R.string.action_reset))
                    }
                }
            )
        }

        Spacer(modifier = Modifier.width(6.dp))

        // Sleep timer shortcut
        val sleepActive = sleepTimerState.isActive
        Surface(
            shape = CircleShape,
            color = if (sleepActive) palette.primaryContainer.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.12f),
            modifier = Modifier.size(48.dp)
        ) {
            IconButton(
                onClick = onSleepTimerClick,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bedtime,
                    contentDescription = androidx.compose.ui.res.stringResource(com.sona.player.R.string.sleep_timer_title),
                    tint = if (sleepActive) palette.onPrimaryContainer else Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        // System equalizer shortcut
        Surface(
            shape = CircleShape,
            color = Color.White.copy(alpha = 0.12f),
            modifier = Modifier.size(48.dp)
        ) {
            IconButton(
                onClick = onSystemEqualizerClick,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Equalizer,
                    contentDescription = androidx.compose.ui.res.stringResource(com.sona.player.R.string.system_eq_title),
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        // Кнопка меню (More) справа
        Surface(
            shape = CircleShape,
            color = Color.White.copy(alpha = 0.12f),
            modifier = Modifier.size(48.dp)
        ) {
            IconButton(
                onClick = onMoreClick,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = androidx.compose.ui.res.stringResource(com.sona.player.R.string.action_more),
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }

    if (showAutomixPicker && onSelectAutomixMode != null) {
        val options = listOf(
            Triple(AutomixMode.AUTO_DJ, automixState.mode == AutomixMode.AUTO_DJ, com.sona.player.R.string.automix_mode_auto_desc),
            Triple(AutomixMode.CLASSIC_OUTRO, automixState.mode == AutomixMode.CLASSIC_OUTRO, com.sona.player.R.string.automix_mode_outro_desc),
            Triple(AutomixMode.QUICK_MID_MIX, automixState.mode == AutomixMode.QUICK_MID_MIX, com.sona.player.R.string.automix_mode_mid_desc),
            Triple(AutomixMode.OFF, automixState.mode == AutomixMode.OFF, com.sona.player.R.string.automix_mode_off_desc)
        )
        ModalBottomSheet(
            onDismissRequest = { showAutomixPicker = false },
            containerColor = palette.surfaceContainerTint
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = androidx.compose.ui.res.stringResource(com.sona.player.R.string.automix_picker_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                options.forEach { (mode, selected, descRes) ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) palette.secondaryContainer.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.08f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                onSelectAutomixMode(mode)
                                showAutomixPicker = false
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mode.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Text(
                                    text = androidx.compose.ui.res.stringResource(descRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.72f)
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = palette.secondaryAccent
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    if (showShufflePicker && onSelectShuffleMode != null) {
        val options = listOf(
            Triple(ShuffleMode.SMART, "Smart", com.sona.player.R.string.shuffle_mode_smart_desc),
            Triple(ShuffleMode.RANDOM, "Random", com.sona.player.R.string.shuffle_mode_random_desc),
            Triple(ShuffleMode.OFF, "Off", com.sona.player.R.string.shuffle_mode_off_desc)
        )
        ModalBottomSheet(
            onDismissRequest = { showShufflePicker = false },
            containerColor = palette.surfaceContainerTint
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = androidx.compose.ui.res.stringResource(com.sona.player.R.string.shuffle_picker_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                options.forEach { (mode, title, descRes) ->
                    val selected = shuffleMode == mode
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) palette.primaryContainer.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.08f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                onSelectShuffleMode(mode)
                                showShufflePicker = false
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Text(
                                    text = androidx.compose.ui.res.stringResource(descRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.72f)
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = palette.primaryAccent
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

private fun formatTime(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}
