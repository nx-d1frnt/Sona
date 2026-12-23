package com.sona.player.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sona.player.R
import com.sona.player.data.repository.LyricsAnimationStyle
import com.sona.player.lyrics.model.LyricLine
import com.sona.player.lyrics.model.LyricSource
import com.sona.player.lyrics.model.LyricWord
import com.sona.player.lyrics.model.TrackLyrics
import com.sona.player.ui.theme.ArtworkPalette
import com.sona.player.ui.theme.LocalExpressiveAnimations
import com.sona.player.ui.theme.SonaMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val WORD_GRAD_STEPS = 6

/**
 * Single constant-width Roboto Flex grade ladder (`GRAD` -55 -> +110) shared across active and
 * inactive lyric lines and karaoke words. Because `GRAD` never alters glyph advance widths,
 * line breaks and heights stay 100% identical across state transitions (zero spacing jumps or relayout).
 */
@OptIn(ExperimentalTextApi::class)
private val LyricGradeFontSteps: List<FontFamily> by lazy {
    (0..WORD_GRAD_STEPS).map { step ->
        val t = step / WORD_GRAD_STEPS.toFloat()
        val grade = -55f + 165f * t
        FontFamily(
            Font(
                resId = R.font.roboto_flex,
                weight = FontWeight(740),
                variationSettings = FontVariation.Settings(
                    FontVariation.weight(740),
                    FontVariation.width(112f),
                    FontVariation.Setting("GRAD", grade),
                    FontVariation.opticalSizing(30.sp)
                )
            )
        )
    }
}

private fun isCjkToken(text: String): Boolean {
    val first = text.firstOrNull { !it.isWhitespace() } ?: return false
    val block = Character.UnicodeBlock.of(first)
    return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
        block == Character.UnicodeBlock.HIRAGANA ||
        block == Character.UnicodeBlock.KATAKANA ||
        block == Character.UnicodeBlock.HANGUL_SYLLABLES
}

@Composable
fun LyricsView(
    lyrics: TrackLyrics?,
    isLoading: Boolean,
    currentPositionMs: Long,
    palette: ArtworkPalette,
    onSeekTo: (Long) -> Unit,
    onOffsetChange: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onOpenManualSearch: () -> Unit,
    modifier: Modifier = Modifier,
    animationStyle: LyricsAnimationStyle = LyricsAnimationStyle.KINETIC
) {
    var showOffsetControls by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(24.dp))
    ) {
        when {
            isLoading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            color = palette.primaryAccent,
                            modifier = Modifier.size(36.dp),
                            strokeWidth = 3.dp
                        )
                        Text(
                            text = stringResource(R.string.lyrics_searching),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.7f)
                        )
                    }
                }
            }

            lyrics == null || lyrics.isEmpty -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_not_found),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.8f),
                            textAlign = TextAlign.Center
                        )
                        Surface(
                            shape = CircleShape,
                            color = palette.primaryAccent.copy(alpha = 0.22f),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable(role = Role.Button, onClick = onOpenManualSearch)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = palette.primaryAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.lyrics_manual_search),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }

            !lyrics.isSynced -> {
                // Plain unsynced lyrics display
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        LyricsHeaderBar(
                            lyrics = lyrics,
                            palette = palette,
                            onToggleOffset = { showOffsetControls = !showOffsetControls },
                            onOpenManualSearch = onOpenManualSearch
                        )
                    }
                    item {
                        Text(
                            text = lyrics.plainLyrics.orEmpty(),
                            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 28.sp),
                            color = Color.White.copy(alpha = 0.9f)
                        )
                    }
                }
            }

            else -> {
                // Synced Lyrics (Apple Music interactive style)
                SyncedLyricsContent(
                    lyrics = lyrics,
                    currentPositionMs = currentPositionMs,
                    palette = palette,
                    animationStyle = animationStyle,
                    showOffsetControls = showOffsetControls,
                    onSeekTo = onSeekTo,
                    onToggleOffset = { showOffsetControls = !showOffsetControls },
                    onOffsetChange = onOffsetChange,
                    onResetOffset = onResetOffset,
                    onOpenManualSearch = onOpenManualSearch
                )
            }
        }
    }
}

@Composable
private fun SyncedLyricsContent(
    lyrics: TrackLyrics,
    currentPositionMs: Long,
    palette: ArtworkPalette,
    animationStyle: LyricsAnimationStyle,
    showOffsetControls: Boolean,
    onSeekTo: (Long) -> Unit,
    onToggleOffset: () -> Unit,
    onOffsetChange: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onOpenManualSearch: () -> Unit
) {
    val listState = rememberLazyListState()
    val expressive = LocalExpressiveAnimations.current
    val activeIndex = remember(currentPositionMs, lyrics) {
        lyrics.findActiveLineIndex(currentPositionMs)
    }

    val isUserDragging by listState.interactionSource.collectIsDraggedAsState()
    var userScrolledAway by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(isUserDragging) {
        if (isUserDragging) {
            userScrolledAway = true
        }
    }

    // Auto-scroll spring tuned per animation style
    LaunchedEffect(activeIndex, userScrolledAway, animationStyle) {
        if (!userScrolledAway && activeIndex in lyrics.lines.indices) {
            val targetItem = listState.layoutInfo.visibleItemsInfo.find { it.index == activeIndex }
            if (targetItem != null) {
                val delta = (targetItem.offset - 220).toFloat()
                if (kotlin.math.abs(delta) > 4f) {
                    val scrollSpec = when {
                        !expressive || animationStyle == LyricsAnimationStyle.MINIMAL ->
                            spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 220f)
                        animationStyle == LyricsAnimationStyle.SMOOTH ->
                            spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 180f)
                        animationStyle == LyricsAnimationStyle.WAVE ->
                            spring<Float>(dampingRatio = 0.84f, stiffness = 170f)
                        else ->
                            spring<Float>(dampingRatio = 0.62f, stiffness = 300f)
                    }
                    listState.animateScrollBy(
                        value = delta,
                        animationSpec = scrollSpec
                    )
                }
            } else {
                listState.animateScrollToItem(
                    index = activeIndex,
                    scrollOffset = -220
                )
            }
        }
    }

    val isCurrentLineVisible = remember(listState.layoutInfo, activeIndex) {
        listState.layoutInfo.visibleItemsInfo.any { it.index == activeIndex }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LyricsHeaderBar(
            lyrics = lyrics,
            palette = palette,
            onToggleOffset = onToggleOffset,
            onOpenManualSearch = onOpenManualSearch
        )

        AnimatedVisibility(
            visible = showOffsetControls,
            enter = fadeIn() + androidx.compose.animation.expandVertically(),
            exit = fadeOut() + androidx.compose.animation.shrinkVertically()
        ) {
            LyricsOffsetControlBar(
                offsetMs = lyrics.userOffsetMs,
                palette = palette,
                onOffsetChange = onOffsetChange,
                onResetOffset = onResetOffset
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 220.dp)
            ) {
                itemsIndexed(
                    items = lyrics.lines,
                    key = { index, line -> "${line.startMs}_$index" }
                ) { index, line ->
                    val isActive = index == activeIndex
                    val isPast = index < activeIndex

                    LyricLineItem(
                        line = line,
                        isActive = isActive,
                        isPast = isPast,
                        distanceFromActive = kotlin.math.abs(index - activeIndex),
                        currentPositionMs = if (isActive) currentPositionMs - lyrics.userOffsetMs else 0L,
                        palette = palette,
                        animationStyle = animationStyle,
                        onClick = {
                            userScrolledAway = false
                            onSeekTo(line.startMs + lyrics.userOffsetMs)
                        }
                    )
                }
            }

            // Floating "Jump to current lyric" pill ONLY when user has dragged away and active line is not visible
            androidx.compose.animation.AnimatedVisibility(
                visible = userScrolledAway && !isCurrentLineVisible && activeIndex in lyrics.lines.indices,
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = palette.primaryContainer,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable(
                            role = Role.Button,
                            onClick = {
                                userScrolledAway = false
                                scope.launch {
                                    listState.animateScrollToItem(activeIndex, scrollOffset = -220)
                                }
                            }
                        )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null,
                            tint = palette.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.lyrics_jump_to_current),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = palette.onPrimaryContainer
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LyricLineItem(
    line: LyricLine,
    isActive: Boolean,
    isPast: Boolean,
    distanceFromActive: Int,
    currentPositionMs: Long,
    palette: ArtworkPalette,
    animationStyle: LyricsAnimationStyle,
    onClick: () -> Unit
) {
    val expressive = LocalExpressiveAnimations.current
    val density = LocalDensity.current
    val isMinimal = animationStyle == LyricsAnimationStyle.MINIMAL || !expressive
    val isSecondary = line.isSecondaryVoice
    val isBgLine = line.isBackground

    val activeSpring = when {
        isMinimal -> spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 300f)
        animationStyle == LyricsAnimationStyle.SMOOTH -> spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 260f)
        animationStyle == LyricsAnimationStyle.WAVE -> spring<Float>(dampingRatio = 0.82f, stiffness = 220f)
        else -> spring<Float>(dampingRatio = 0.52f, stiffness = 480f)
    }
    val activeProgress by animateFloatAsState(
        targetValue = if (isActive) 1f else 0f,
        animationSpec = activeSpring,
        label = "LyricActiveProgress"
    )
    val clampedProgress = activeProgress.coerceIn(0f, 1f)

    // GPU-only scale & cascade translation per style (zero relayout)
    val (lineScaleX, lineScaleY, cascadeTranslateYPx) = when {
        isMinimal -> Triple(1f, 1f, 0f)
        animationStyle == LyricsAnimationStyle.SMOOTH ->
            Triple(0.95f + 0.05f * activeProgress, 0.95f + 0.05f * activeProgress, 0f)
        animationStyle == LyricsAnimationStyle.WAVE ->
            Triple(0.94f + 0.07f * activeProgress, 0.94f + 0.07f * activeProgress, 0f)
        else ->
            Triple(0.84f + 0.22f * activeProgress, 0.84f + 0.19f * activeProgress, 0f)
    }

    // Crisp depth alpha hierarchy (softer for backing vocal lines)
    val alpha by animateFloatAsState(
        targetValue = when {
            isBgLine && isActive -> 0.82f
            isBgLine -> 0.36f
            isActive -> 1.0f
            distanceFromActive == 1 -> 0.50f
            else -> 0.30f
        },
        animationSpec = SonaMotion.defaultEffects(),
        label = "LyricAlpha"
    )

    val maxGradeStep = if (isMinimal) 4 else WORD_GRAD_STEPS
    val fontStep = (clampedProgress * maxGradeStep).roundToInt().coerceIn(0, WORD_GRAD_STEPS)
    val lineFont = LyricGradeFontSteps[fontStep]
    val mainFontSize = if (isBgLine) 16.sp else 23.sp
    val mainLineHeight = if (isBgLine) 22.sp else 31.sp
    val baseWordStyle = MaterialTheme.typography.headlineSmall.copy(
        fontFamily = LyricGradeFontSteps[0],
        fontSize = mainFontSize,
        fontWeight = FontWeight(740),
        letterSpacing = 0.sp,
        lineHeight = mainLineHeight
    )

    val hasWords = line.words.isNotEmpty()
    val hasBgWords = line.backgroundWords.isNotEmpty()
    val needsSmoothClock = isActive && (hasWords || hasBgWords)
    // Preserve last active timestamp across deactivation so outgoing words stay sung while settling
    var smoothPositionMs by remember { mutableLongStateOf(currentPositionMs) }
    LaunchedEffect(currentPositionMs, isActive, needsSmoothClock) {
        if (!isActive) return@LaunchedEffect
        smoothPositionMs = currentPositionMs
        if (!needsSmoothClock) return@LaunchedEffect
        var startNanos = -1L
        while (true) {
            withFrameNanos { frameNanos ->
                if (startNanos < 0L) startNanos = frameNanos
                val deltaMs = ((frameNanos - startNanos) / 1_000_000L).coerceIn(0L, 260L)
                smoothPositionMs = currentPositionMs + deltaMs
            }
        }
    }

    // Brief vibrant accent flash on line-synced entry for KINETIC only (WAVE uses smooth sheen)
    var justActivated by remember { mutableStateOf(false) }
    LaunchedEffect(isActive, hasWords, animationStyle) {
        if (isActive && !hasWords && animationStyle == LyricsAnimationStyle.KINETIC) {
            justActivated = true
            delay(260L)
            justActivated = false
        } else {
            justActivated = false
        }
    }
    val lineColor by animateColorAsState(
        targetValue = when {
            justActivated && !isMinimal -> lerp(palette.primaryAccent, Color.White, 0.25f)
            isActive -> Color.White
            else -> Color.White.copy(alpha = 0.72f)
        },
        animationSpec = SonaMotion.defaultEffects(),
        label = "LyricLineColor"
    )
    val lineGlowAlpha by animateFloatAsState(
        targetValue = if (!hasWords && !isMinimal &&
            (animationStyle == LyricsAnimationStyle.KINETIC || animationStyle == LyricsAnimationStyle.WAVE) &&
            isActive
        ) 1f else 0f,
        animationSpec = tween(durationMillis = 520, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "LyricLineGlow"
    )

    // Single off-screen-to-off-screen gradient sheen when a line-synced line activates in WAVE mode
    var waveLineSweep by remember { mutableStateOf(-0.35f) }
    LaunchedEffect(isActive, hasWords, animationStyle) {
        if (isActive && !hasWords && animationStyle == LyricsAnimationStyle.WAVE && !isMinimal) {
            val anim = androidx.compose.animation.core.Animatable(-0.35f)
            anim.animateTo(
                targetValue = 1.35f,
                animationSpec = tween(durationMillis = 2200, easing = androidx.compose.animation.core.FastOutSlowInEasing)
            ) { waveLineSweep = value }
        }
    }

    val lineBrush = if (!hasWords && !isMinimal && animationStyle == LyricsAnimationStyle.WAVE && clampedProgress > 0.02f) {
        val sheenPos = waveLineSweep
        val c1 = lerp(Color.White, lerp(palette.primaryAccent, Color.White, 0.28f), clampedProgress)
        val c2 = lerp(Color.White, lerp(palette.secondaryAccent, Color.White, 0.20f), clampedProgress)
        val band = 0.28f
        val start = (sheenPos - band).coerceIn(0f, 1f)
        val center = sheenPos.coerceIn(0f, 1f)
        val end = (sheenPos + band).coerceIn(0f, 1f)
        if (sheenPos <= -band || sheenPos >= 1f + band) {
            null
        } else {
            Brush.horizontalGradient(
                0f to Color.White,
                start to Color.White,
                center to lerp(c1, c2, center),
                end to Color.White,
                1f to Color.White
            )
        }
    } else null

    val horizontalAlign = if (isSecondary) Alignment.End else Alignment.Start
    val flowArrangement = if (isSecondary) Arrangement.End else Arrangement.Start
    val textAlign = if (isSecondary) TextAlign.End else TextAlign.Start
    val pivotX = if (isSecondary) 1f else 0f

    val bgEnter = expandVertically(
        animationSpec = SonaMotion.defaultSpatial<IntSize>(!isMinimal),
        expandFrom = Alignment.Top
    ) + fadeIn(tween(220)) + if (!isMinimal) {
        scaleIn(
            initialScale = 0.94f,
            transformOrigin = TransformOrigin(pivotX, 0.5f),
            animationSpec = SonaMotion.defaultSpatial(true)
        )
    } else {
        androidx.compose.animation.EnterTransition.None
    }
    val bgExit = shrinkVertically(
        animationSpec = SonaMotion.defaultEffects<IntSize>(),
        shrinkTowards = Alignment.Top
    ) + fadeOut(tween(180)) + if (!isMinimal) {
        scaleOut(
            targetScale = 0.94f,
            transformOrigin = TransformOrigin(pivotX, 0.5f),
            animationSpec = SonaMotion.defaultEffects()
        )
    } else {
        androidx.compose.animation.ExitTransition.None
    }

    val showStandaloneBg = !isBgLine || (isActive && (!hasWords || run {
        val firstStart = line.words.first().startMs
        val lastEnd = line.words.last().endMs
        smoothPositionMs >= firstStart - 250L && smoothPositionMs <= lastEnd + 350L
    }))

    val showAttachedBg = isActive && (!hasBgWords || run {
        val firstStart = line.backgroundWords.first().startMs
        val lastEnd = line.backgroundWords.last().endMs
        smoothPositionMs >= firstStart - 250L && smoothPositionMs <= lastEnd + 350L
    })

    val lineContent: @Composable () -> Unit = {
        Column(
            horizontalAlignment = horizontalAlign,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    this.alpha = alpha
                    this.scaleX = lineScaleX
                    this.scaleY = lineScaleY
                    this.translationY = cascadeTranslateYPx
                    this.transformOrigin = TransformOrigin(pivotX, 0.5f)
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.lyrics_tap_to_seek),
                    onClick = onClick
                )
                .padding(vertical = 11.dp)
        ) {
            if (hasWords) {
                val hasExplicitSpaces = remember(line.words) { line.words.any { it.text.endsWith(" ") } }
                val isCjkLine = remember(line.words) { line.words.any { isCjkToken(it.text) } }
                val wordGap = if (hasExplicitSpaces || isCjkLine) 0.dp else 5.dp

                val showAnimatedWords = isActive || clampedProgress > 0.02f
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (wordGap == 0.dp) flowArrangement else Arrangement.spacedBy(wordGap, horizontalAlign),
                    verticalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    val waveCrestIndex = if (showAnimatedWords && animationStyle == LyricsAnimationStyle.WAVE) {
                        computeWaveCrestIndex(line.words, smoothPositionMs)
                    } else -10f
                    line.words.forEachIndexed { idx, word ->
                        if (showAnimatedWords) {
                            KaraokeWord(
                                word = word,
                                wordIndex = idx,
                                waveCrestIndex = waveCrestIndex,
                                currentPositionMs = smoothPositionMs,
                                palette = palette,
                                animationStyle = animationStyle,
                                expressive = expressive,
                                lineActiveFactor = clampedProgress,
                                fontSizeSp = if (isBgLine) 16f else 23f,
                                lineHeightSp = if (isBgLine) 22f else 31f
                            )
                        } else {
                            Text(
                                text = word.text,
                                style = baseWordStyle,
                                color = Color.White.copy(alpha = 0.72f)
                            )
                        }
                    }
                }
            } else {
                val fgStyle = if (lineBrush != null) {
                    baseWordStyle.copy(fontFamily = lineFont, brush = lineBrush)
                } else {
                    baseWordStyle.copy(fontFamily = lineFont)
                }
                val tintedLineColor = if (animationStyle == LyricsAnimationStyle.WAVE && !isMinimal && lineGlowAlpha > 0.001f) {
                    lerp(lineColor, lerp(palette.primaryAccent, Color.White, 0.72f), lineGlowAlpha * 0.65f)
                } else {
                    lineColor
                }
                Text(
                    text = line.text,
                    style = fgStyle,
                    textAlign = textAlign,
                    color = if (lineBrush != null) Color.Unspecified else tintedLineColor,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Attached backing vocal sub-line — hidden until its turn, animated reveal/hide
            val bgText = line.backgroundText
            if (!bgText.isNullOrBlank()) {
                AnimatedVisibility(
                    visible = showAttachedBg,
                    enter = bgEnter,
                    exit = bgExit
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        val bgStyle = baseWordStyle.copy(fontSize = 16.sp, lineHeight = 22.sp)
                        val bgAlpha = 0.80f
                        if (hasBgWords) {
                            val hasBgSpaces = remember(line.backgroundWords) { line.backgroundWords.any { it.text.endsWith(" ") } }
                            val isBgCjk = remember(line.backgroundWords) { line.backgroundWords.any { isCjkToken(it.text) } }
                            val bgGap = if (hasBgSpaces || isBgCjk) 0.dp else 4.dp
                            FlowRow(
                                modifier = Modifier.fillMaxWidth().graphicsLayer { this.alpha = bgAlpha },
                                horizontalArrangement = if (bgGap == 0.dp) flowArrangement else Arrangement.spacedBy(bgGap, horizontalAlign),
                                verticalArrangement = Arrangement.spacedBy(0.dp)
                            ) {
                                val bgCrestIndex = if (animationStyle == LyricsAnimationStyle.WAVE) {
                                    computeWaveCrestIndex(line.backgroundWords, smoothPositionMs)
                                } else -10f
                                line.backgroundWords.forEachIndexed { idx, word ->
                                    KaraokeWord(
                                        word = word,
                                        wordIndex = idx,
                                        waveCrestIndex = bgCrestIndex,
                                        currentPositionMs = smoothPositionMs,
                                        palette = palette,
                                        animationStyle = animationStyle,
                                        expressive = expressive,
                                        lineActiveFactor = clampedProgress,
                                        fontSizeSp = 16f,
                                        lineHeightSp = 22f
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = bgText,
                                style = bgStyle,
                                textAlign = textAlign,
                                color = Color.White.copy(alpha = bgAlpha),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }

    if (isBgLine) {
        AnimatedVisibility(
            visible = showStandaloneBg,
            enter = bgEnter,
            exit = bgExit
        ) {
            lineContent()
        }
    } else {
        lineContent()
    }
}

private fun computeWaveCrestIndex(words: List<LyricWord>, positionMs: Long): Float {
    if (words.isEmpty()) return -10f
    if (positionMs < words.first().startMs) return -2f
    for (i in words.indices) {
        val w = words[i]
        val dur = (w.endMs - w.startMs).coerceAtLeast(80L)
        if (positionMs <= w.endMs) {
            val t = ((positionMs - w.startMs).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
            return i + t
        }
    }
    return words.size + 1.5f
}

@Composable
private fun KaraokeWord(
    word: LyricWord,
    wordIndex: Int,
    waveCrestIndex: Float,
    currentPositionMs: Long,
    palette: ArtworkPalette,
    animationStyle: LyricsAnimationStyle,
    expressive: Boolean,
    lineActiveFactor: Float = 1f,
    fontSizeSp: Float = 23f,
    lineHeightSp: Float = 31f
) {
    val isMinimal = animationStyle == LyricsAnimationStyle.MINIMAL || !expressive
    val isWave = animationStyle == LyricsAnimationStyle.WAVE && !isMinimal
    val wordDuration = (word.endMs - word.startMs).coerceAtLeast(80L)
    val rawProgress = ((currentPositionMs - word.startMs).toFloat() / wordDuration.toFloat()).coerceIn(0f, 1f)
    val isCurrentlySung = currentPositionMs >= word.startMs && currentPositionMs < word.endMs
    val isSung = currentPositionMs >= word.endMs

    val wordSpring = when {
        isMinimal -> spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 400f)
        animationStyle == LyricsAnimationStyle.SMOOTH -> spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 320f)
        isWave -> spring<Float>(dampingRatio = 0.78f, stiffness = 260f)
        else -> spring<Float>(dampingRatio = 0.44f, stiffness = 620f)
    }

    val springEmphasis by animateFloatAsState(
        targetValue = when {
            isCurrentlySung -> 1f * lineActiveFactor
            isSung -> (if (animationStyle == LyricsAnimationStyle.KINETIC) 0.16f else 0.04f) * lineActiveFactor
            else -> 0f
        },
        animationSpec = wordSpring,
        label = "WordSpatialEmphasis"
    )

    val distFromCrest = wordIndex - waveCrestIndex
    val rawRipple = if (isWave) kotlin.math.exp(-(distFromCrest * distFromCrest) / 1.4f) else 0f
    val waveRipple by animateFloatAsState(
        targetValue = if (isWave) rawRipple * lineActiveFactor else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 260f),
        label = "WordWaveRipple"
    )

    val glowStrength by animateFloatAsState(
        targetValue = when {
            isMinimal -> 0f
            isWave -> waveRipple
            animationStyle == LyricsAnimationStyle.KINETIC && isCurrentlySung -> 1f * lineActiveFactor
            else -> 0f
        },
        animationSpec = SonaMotion.defaultEffects(),
        label = "WordGlow"
    )

    val gradeT = (if (isSung) 0.75f else rawProgress * 0.85f + glowStrength * 0.15f).coerceIn(0f, 1f)
    val gradeStep = (gradeT * WORD_GRAD_STEPS).roundToInt().coerceIn(0, WORD_GRAD_STEPS)
    val wordFont = LyricGradeFontSteps[gradeStep]

    val density = LocalDensity.current
    val liftPx: Float
    val wordScaleX: Float
    val wordScaleY: Float
    val wordRotationZ: Float
    when {
        isMinimal -> {
            liftPx = 0f; wordScaleX = 1f; wordScaleY = 1f; wordRotationZ = 0f
        }
        animationStyle == LyricsAnimationStyle.SMOOTH -> {
            liftPx = with(density) { (-2.5.dp).toPx() } * springEmphasis
            wordScaleX = 1f + 0.025f * springEmphasis
            wordScaleY = 1f + 0.025f * springEmphasis
            wordRotationZ = 0f
        }
        isWave -> {
            liftPx = with(density) { (-9.dp).toPx() } * waveRipple
            wordScaleX = 1f + 0.035f * waveRipple
            wordScaleY = 1f + 0.035f * waveRipple
            wordRotationZ = (distFromCrest * -2.2f * waveRipple).coerceIn(-3f, 3f)
        }
        else -> {
            // KINETIC: tight punchy bounce with strong horizontal stretch
            liftPx = with(density) { (-3.dp).toPx() } * springEmphasis
            wordScaleX = 1f + 0.14f * springEmphasis
            wordScaleY = 1f + 0.08f * springEmphasis
            wordRotationZ = 0f
        }
    }

    val sungColor = Color.White
    val unsungColor = Color.White.copy(alpha = 0.30f)

    val sweepBrush = when {
        rawProgress <= 0.001f -> Brush.horizontalGradient(listOf(unsungColor, unsungColor))
        rawProgress >= 0.999f -> Brush.horizontalGradient(listOf(sungColor, sungColor))
        animationStyle == LyricsAnimationStyle.SMOOTH || animationStyle == LyricsAnimationStyle.MINIMAL -> {
            val feather = if (animationStyle == LyricsAnimationStyle.SMOOTH) 0.18f else 0.08f
            val leadStart = (rawProgress - feather).coerceIn(0f, 1f)
            val trailEnd = (rawProgress + feather).coerceIn(0f, 1f)
            Brush.horizontalGradient(
                0f to sungColor,
                leadStart to sungColor,
                trailEnd to unsungColor,
                1f to unsungColor
            )
        }
        isWave -> {
            val leadStart = (rawProgress - 0.35f).coerceIn(0f, 1f)
            val trailEnd = (rawProgress + 0.22f).coerceIn(0f, 1f)
            val c1 = lerp(palette.primaryAccent, Color.White, 0.2f)
            val c2 = lerp(palette.secondaryAccent, Color.White, 0.15f)
            Brush.horizontalGradient(
                0f to sungColor,
                leadStart to c1,
                rawProgress to c2,
                trailEnd to unsungColor,
                1f to unsungColor
            )
        }
        else -> {
            // KINETIC: sharp high-contrast snap into crisp white with vibrant accent edge
            val vibrantAccent = lerp(palette.primaryAccent, Color.White, 0.18f)
            val leadStart = (rawProgress - 0.06f).coerceIn(0f, 1f)
            val trailEnd = (rawProgress + 0.05f).coerceIn(0f, 1f)
            Brush.horizontalGradient(
                0f to sungColor,
                leadStart to sungColor,
                rawProgress to vibrantAccent,
                trailEnd to unsungColor,
                1f to unsungColor
            )
        }
    }

    val wordShadow = if (glowStrength > 0.02f) {
        Shadow(
            color = palette.primaryAccent.copy(alpha = (if (isWave) 0.45f else 0.65f) * glowStrength),
            offset = Offset.Zero,
            blurRadius = with(density) { (if (isWave) 10.dp else 16.dp).toPx() } * glowStrength
        )
    } else null

    Text(
        text = word.text,
        style = MaterialTheme.typography.headlineSmall.copy(
            fontFamily = wordFont,
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight(740),
            letterSpacing = 0.sp,
            lineHeight = lineHeightSp.sp,
            brush = sweepBrush,
            shadow = wordShadow
        ),
        modifier = Modifier.graphicsLayer {
            this.scaleX = wordScaleX
            this.scaleY = wordScaleY
            this.translationY = liftPx
            this.rotationZ = wordRotationZ
            this.transformOrigin = TransformOrigin(0.5f, 0.72f)
        }
    )
}

@Composable
private fun LyricsHeaderBar(
    lyrics: TrackLyrics,
    palette: ArtworkPalette,
    onToggleOffset: () -> Unit,
    onOpenManualSearch: () -> Unit
) {
    val sourceLabel = when (lyrics.source) {
        LyricSource.LOCAL_FILE -> stringResource(R.string.lyrics_source_local)
        LyricSource.EMBEDDED -> stringResource(R.string.lyrics_source_embedded)
        LyricSource.LRCLIB -> stringResource(R.string.lyrics_source_online)
        LyricSource.QQ_MUSIC -> stringResource(R.string.lyrics_source_qq_music)
        LyricSource.KUGOU -> stringResource(R.string.lyrics_source_kugou)
        LyricSource.NETEASE -> stringResource(R.string.lyrics_source_netease)
        LyricSource.MANUAL -> stringResource(R.string.lyrics_source_manual)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Informational source badge (M3 Suggestion Chip geometry)
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = Color.White.copy(alpha = 0.12f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(palette.primaryAccent, CircleShape)
                )
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.85f)
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Offset Adjuster Toggle Button (Accessible M3 Pill with >= 48dp target)
            Surface(
                shape = CircleShape,
                color = if (lyrics.userOffsetMs != 0L) palette.primaryContainer else Color.White.copy(alpha = 0.14f),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable(role = Role.Button, onClick = onToggleOffset)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = stringResource(R.string.lyrics_offset_adjust),
                        tint = if (lyrics.userOffsetMs != 0L) palette.onPrimaryContainer else Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    if (lyrics.userOffsetMs != 0L) {
                        Text(
                            text = stringResource(R.string.lyrics_offset_ms, lyrics.userOffsetMs),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.onPrimaryContainer
                        )
                    }
                }
            }

            // Manual Search Button (48dp touch target)
            IconButton(
                onClick = onOpenManualSearch,
                modifier = Modifier.size(48.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.14f),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.lyrics_manual_search),
                            tint = Color.White,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsOffsetControlBar(
    offsetMs: Long,
    palette: ArtworkPalette,
    onOffsetChange: (Long) -> Unit,
    onResetOffset: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.primaryContainer.copy(alpha = 0.92f),
        tonalElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${stringResource(R.string.lyrics_offset_adjust)}: ${stringResource(R.string.lyrics_offset_ms, offsetMs)}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = palette.onPrimaryContainer
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { onOffsetChange(-500L) },
                    modifier = Modifier.size(48.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = palette.onPrimaryContainer.copy(alpha = 0.12f),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "-.5s",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = palette.onPrimaryContainer
                            )
                        }
                    }
                }

                IconButton(
                    onClick = { onOffsetChange(500L) },
                    modifier = Modifier.size(48.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = palette.onPrimaryContainer.copy(alpha = 0.12f),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "+.5s",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = palette.onPrimaryContainer
                            )
                        }
                    }
                }

                if (offsetMs != 0L) {
                    IconButton(
                        onClick = onResetOffset,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = palette.onPrimaryContainer.copy(alpha = 0.12f),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.lyrics_offset_reset),
                                    tint = palette.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
