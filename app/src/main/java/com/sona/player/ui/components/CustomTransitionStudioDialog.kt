package com.sona.player.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.sona.player.R
import com.sona.player.automix.AutomixTransitionTool
import com.sona.player.automix.BpmMatcher
import com.sona.player.automix.CurvePoint
import com.sona.player.automix.CustomTransitionCurves
import com.sona.player.automix.CustomTransitionOverride
import com.sona.player.automix.TrackAnalysis
import com.sona.player.automix.TransitionEnvelopes
import com.sona.player.data.model.Song
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class StudioEditMode { ALIGN, TEMPO, VOLUME, FILTER, BASS }

@Composable
fun CustomTransitionStudioDialog(
    fromSong: Song,
    toSong: Song,
    fromAnalysis: TrackAnalysis?,
    toAnalysis: TrackAnalysis?,
    existingOverride: CustomTransitionOverride?,
    isPreviewPlaying: Boolean,
    previewPositionMs: Long,
    previewSongId: Long?,
    onPreviewToggle: (CustomTransitionOverride) -> Unit,
    onStopPreview: () -> Unit,
    onPreviewMuteChange: (Boolean, Boolean) -> Unit = { _, _ -> },
    onSave: (CustomTransitionOverride) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    DisposableEffect(Unit) {
        onDispose {
            onPreviewMuteChange(false, false)
            onStopPreview()
        }
    }

    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    var selectedTool by remember(fromSong.id, toSong.id) { mutableStateOf(existingOverride?.tool) }
    var durationMsOverride by remember(fromSong.id, toSong.id) { mutableStateOf(existingOverride?.durationMs) }

    val fromMaxMs = (fromSong.durationMs - 1000L).coerceAtLeast(1000L)
    val toMaxMs = minOf(90_000L, (toSong.durationMs - 1000L).coerceAtLeast(1000L))

    var useCustomCues by remember(fromSong.id, toSong.id) {
        mutableStateOf(existingOverride?.mixOutMs != null || existingOverride?.cueInMs != null)
    }
    var mixOutMs by remember(fromSong.id, toSong.id) {
        val defaultOut = existingOverride?.mixOutMs
            ?: fromAnalysis?.mixOutMs?.coerceIn(0L, fromMaxMs)
            ?: (fromSong.durationMs * 0.82f).toLong().coerceIn(0L, fromMaxMs)
        mutableFloatStateOf(defaultOut.toFloat())
    }
    var cueInMs by remember(fromSong.id, toSong.id) {
        val defaultCue = existingOverride?.cueInMs
            ?: toAnalysis?.cueInMs?.coerceIn(0L, toMaxMs)
            ?: 0L
        mutableFloatStateOf(defaultCue.toFloat())
    }

    var moreMenuExpanded by remember { mutableStateOf(false) }
    var barsMenuExpanded by remember { mutableStateOf(false) }
    var showCueSlidersDialog by remember { mutableStateOf(false) }
    var editMode by remember { mutableStateOf(StudioEditMode.ALIGN) }
    var isBottomPanelExpanded by remember { mutableStateOf(false) }
    var curves by remember(fromSong.id, toSong.id) {
        mutableStateOf(existingOverride?.curves ?: CustomTransitionCurves())
    }
    var outSpeedRatio by remember(fromSong.id, toSong.id) {
        mutableStateOf(existingOverride?.outgoingSpeedRatio)
    }
    var inSpeedRatio by remember(fromSong.id, toSong.id) {
        mutableStateOf(existingOverride?.incomingSpeedRatio)
    }
    var preservePitch by remember(fromSong.id, toSong.id) {
        mutableStateOf(existingOverride?.preservePitch ?: true)
    }
    var muteOutgoing by remember(fromSong.id, toSong.id) { mutableStateOf(false) }
    var muteIncoming by remember(fromSong.id, toSong.id) { mutableStateOf(false) }

    // Drag feedback states
    var isDraggingOut by remember { mutableStateOf(false) }
    var isDraggingIn by remember { mutableStateOf(false) }
    var outSnappedToBeat by remember { mutableStateOf(false) }
    var inSnappedToBeat by remember { mutableStateOf(false) }
    var lastSnappedBeatOutMs by remember { mutableStateOf<Long?>(null) }
    var lastSnappedBeatInMs by remember { mutableStateOf<Long?>(null) }

    // Node drag state: which lane & index is currently held
    var draggedOutNodeIndex by remember { mutableIntStateOf(-1) }
    var draggedInNodeIndex by remember { mutableIntStateOf(-1) }
    var lastSnappedGridStep by remember { mutableIntStateOf(-1) }

    fun currentOverride() = CustomTransitionOverride(
        fromSongId = fromSong.id,
        toSongId = toSong.id,
        tool = selectedTool,
        durationMs = durationMsOverride,
        mixOutMs = if (useCustomCues) mixOutMs.toLong().coerceIn(0L, fromMaxMs) else null,
        cueInMs = if (useCustomCues) cueInMs.toLong().coerceIn(0L, toMaxMs) else null,
        curves = curves.takeIf { !it.isEmpty },
        outgoingSpeedRatio = outSpeedRatio,
        incomingSpeedRatio = inSpeedRatio,
        preservePitch = preservePitch
    )

    fun activePoints(isOutgoing: Boolean): List<CurvePoint> = when (editMode) {
        StudioEditMode.VOLUME -> if (isOutgoing) curves.outVolume else curves.inVolume
        StudioEditMode.FILTER -> if (isOutgoing) curves.outFilter else curves.inFilter
        StudioEditMode.BASS -> if (isOutgoing) curves.outBass else curves.inBass
        StudioEditMode.TEMPO -> if (isOutgoing) curves.outTempo else curves.inTempo
        StudioEditMode.ALIGN -> emptyList()
    }

    fun setActivePoints(isOutgoing: Boolean, pts: List<CurvePoint>) {
        curves = when (editMode) {
            StudioEditMode.VOLUME -> if (isOutgoing) curves.copy(outVolume = pts) else curves.copy(inVolume = pts)
            StudioEditMode.FILTER -> if (isOutgoing) curves.copy(outFilter = pts) else curves.copy(inFilter = pts)
            StudioEditMode.BASS -> if (isOutgoing) curves.copy(outBass = pts) else curves.copy(inBass = pts)
            StudioEditMode.TEMPO -> if (isOutgoing) curves.copy(outTempo = pts) else curves.copy(inTempo = pts)
            StudioEditMode.ALIGN -> curves
        }
    }

    fun defaultEndpoints(isOutgoing: Boolean): List<CurvePoint> = when (editMode) {
        StudioEditMode.VOLUME -> if (isOutgoing) {
            listOf(CurvePoint(0f, 1f), CurvePoint(1f, 0f))
        } else {
            listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))
        }
        StudioEditMode.FILTER -> listOf(CurvePoint(0f, 0.5f), CurvePoint(1f, 0.5f))
        StudioEditMode.BASS -> listOf(CurvePoint(0f, 1f), CurvePoint(1f, 1f))
        StudioEditMode.TEMPO -> listOf(
            CurvePoint(0f, CustomTransitionCurves.ratioToNormalized(if (isOutgoing) (outSpeedRatio ?: 1f) else (inSpeedRatio ?: 1f))),
            CurvePoint(1f, CustomTransitionCurves.ratioToNormalized(if (isOutgoing) (outSpeedRatio ?: 1f) else (inSpeedRatio ?: 1f)))
        )
        StudioEditMode.ALIGN -> emptyList()
    }

    fun laneCoordsToTV(rawX: Float, rawY: Float, totalW: Float, laneH: Float, isOutgoing: Boolean): Pair<Float, Float> {
        val winLeft = totalW * 0.14f
        val winRight = totalW * 0.86f
        val winW = (winRight - winLeft).coerceAtLeast(1f)
        val padTop = with(density) { if (isOutgoing) 14.dp.toPx() else 6.dp.toPx() }
        val padBottom = with(density) { if (isOutgoing) 6.dp.toPx() else 14.dp.toPx() }
        val usableH = (laneH - padTop - padBottom).coerceAtLeast(1f)
        val t = ((rawX - winLeft) / winW).coerceIn(0f, 1f)
        val v = (1f - ((rawY - padTop) / usableH)).coerceIn(0f, 1f)
        return t to v
    }

    fun tvToLaneCoords(pt: CurvePoint, totalW: Float, laneH: Float, isOutgoing: Boolean): Offset {
        val winLeft = totalW * 0.14f
        val winRight = totalW * 0.86f
        val winW = (winRight - winLeft).coerceAtLeast(1f)
        val padTop = with(density) { if (isOutgoing) 14.dp.toPx() else 6.dp.toPx() }
        val padBottom = with(density) { if (isOutgoing) 6.dp.toPx() else 14.dp.toPx() }
        val usableH = (laneH - padTop - padBottom).coerceAtLeast(1f)
        val x = winLeft + pt.t.coerceIn(0f, 1f) * winW
        val y = padTop + (1f - pt.value.coerceIn(0f, 1f)) * usableH
        return Offset(x, y)
    }

    fun snapGridAndLevel(t: Float, v: Float, allowSnapT: Boolean): Pair<Float, Float> {
        var finalT = t
        if (allowSnapT) {
            val gridStep = (t * 8f).roundToInt()
            val gridT = gridStep / 8f
            if (abs(t - gridT) < 0.025f) {
                finalT = gridT
                if (lastSnappedGridStep != gridStep) {
                    lastSnappedGridStep = gridStep
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
        }
        val finalV = when {
            v < 0.04f -> 0f
            v > 0.96f -> 1f
            abs(v - 0.5f) < 0.04f -> 0.5f
            else -> v
        }
        return finalT to finalV
    }

    val effectiveBpm = fromAnalysis?.bpm?.takeIf { it.isFinite() && it > 0f }
        ?: toAnalysis?.bpm?.takeIf { it.isFinite() && it > 0f }
    val activeDurationMs = durationMsOverride ?: 8000L
    val barsLabel = if (durationMsOverride == null) {
        stringResource(R.string.transition_auto)
    } else if (effectiveBpm != null) {
        val bars = ((activeDurationMs / 1000f) * (effectiveBpm / 60f) / 4f).roundToInt().coerceAtLeast(1)
        stringResource(R.string.transition_bars_format, bars)
    } else {
        "${(activeDurationMs / 1000L).coerceAtLeast(1L)}s"
    }

    val hostView = LocalView.current
    val realNavBarBottomDp = remember(hostView, density) {
        val bottomPx = androidx.core.view.ViewCompat.getRootWindowInsets(hostView)
            ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
            ?.bottom ?: 0
        with(density) { bottomPx.toDp() }.coerceAtLeast(28.dp)
    }

    Dialog(
        onDismissRequest = {
            onStopPreview()
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = true
        )
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 640.dp)
                ) {
                    // 1. Top Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = {
                                onStopPreview()
                                onDismiss()
                            },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_cancel)
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box {
                                FilledTonalIconButton(
                                    onClick = { moreMenuExpanded = true },
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ),
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreHoriz,
                                        contentDescription = stringResource(R.string.action_reset)
                                    )
                                }
                                DropdownMenu(
                                    expanded = moreMenuExpanded,
                                    onDismissRequest = { moreMenuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.transition_custom_cues_label)) },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.Tune, contentDescription = null)
                                        },
                                        onClick = {
                                            moreMenuExpanded = false
                                            showCueSlidersDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_reset)) },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.RestartAlt, contentDescription = null)
                                        },
                                        onClick = {
                                            moreMenuExpanded = false
                                            onStopPreview()
                                            onReset()
                                            onDismiss()
                                        }
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    onStopPreview()
                                    onSave(currentOverride())
                                    onDismiss()
                                },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.action_save),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // 2. Outgoing Track Row
                    StudioTrackRow(
                        song = fromSong,
                        analysis = fromAnalysis,
                        speedRatio = outSpeedRatio,
                        isMuted = muteOutgoing,
                        onToggleMute = {
                            muteOutgoing = !muteOutgoing
                            onPreviewMuteChange(muteOutgoing, muteIncoming)
                        },
                        onBpmClick = {
                            editMode = StudioEditMode.TEMPO
                            isBottomPanelExpanded = true
                        },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )

                    // 3. Interactive Dual-Track Waveform & Node Automation Canvas
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                val effectiveTool = selectedTool ?: AutomixTransitionTool.SILKY_WARM_ISOLATOR
                                val windowBg = MaterialTheme.colorScheme.surfaceContainerHigh
                                val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f)
                                val startLineColor = MaterialTheme.colorScheme.primary
                                val outWavePrimary = MaterialTheme.colorScheme.tertiary.let { if (muteOutgoing) it.copy(alpha = 0.25f) else it }
                                val outWaveSecondary = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (muteOutgoing) 0.18f else 0.52f)
                                val inWavePrimary = MaterialTheme.colorScheme.primary.let { if (muteIncoming) it.copy(alpha = 0.25f) else it }
                                val inWaveSecondary = MaterialTheme.colorScheme.secondary.copy(alpha = if (muteIncoming) 0.18f else 0.60f)
                                val outCurveColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f)
                                val inCurveColor = MaterialTheme.colorScheme.primary
                                val nodeHaloColor = MaterialTheme.colorScheme.surface
                                val playheadColor = MaterialTheme.colorScheme.onSurface

                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val w = size.width
                                    val h = size.height
                                    val midY = h * 0.5f

                                    val winLeft = w * 0.14f
                                    val winRight = w * 0.86f
                                    val winWidth = winRight - winLeft

                                    drawRoundRect(
                                        color = windowBg,
                                        topLeft = Offset(winLeft, 6.dp.toPx()),
                                        size = Size(winWidth, h - 12.dp.toPx()),
                                        cornerRadius = CornerRadius(18.dp.toPx())
                                    )

                                    // 8-step beat-grid lines inside overlap window
                                    val gridSteps = 8
                                    for (i in 1 until gridSteps) {
                                        val gx = winLeft + (winWidth * i / gridSteps.toFloat())
                                        drawLine(
                                            color = gridColor,
                                            start = Offset(gx, 10.dp.toPx()),
                                            end = Offset(gx, h - 10.dp.toPx()),
                                            strokeWidth = 1.dp.toPx()
                                        )
                                    }

                                    // Center divider
                                    drawLine(
                                        color = gridColor,
                                        start = Offset(0f, midY),
                                        end = Offset(w, midY),
                                        strokeWidth = 1.dp.toPx()
                                    )

                                    // Mix-Out start indicator
                                    drawLine(
                                        color = startLineColor,
                                        start = Offset(winLeft, 6.dp.toPx()),
                                        end = Offset(winLeft, h - 6.dp.toPx()),
                                        strokeWidth = 3.dp.toPx(),
                                        cap = StrokeCap.Round
                                    )

                                    // Dual Waveforms
                                    val barCount = 96
                                    val barStep = w / barCount
                                    val barW = (barStep * 0.65f).coerceAtLeast(1.5.dp.toPx())
                                    val topCenterY = h * 0.25f
                                    val bottomCenterY = h * 0.75f
                                    val maxAmp = h * 0.19f

                                    val viewSpanMs = (activeDurationMs / 0.72f).toLong().coerceAtLeast(4000L)
                                    val outStartMs = mixOutMs.toLong() - (viewSpanMs * 0.14f).toLong()
                                    val inStartMs = cueInMs.toLong() - (viewSpanMs * 0.14f).toLong()

                                    for (i in 0 until barCount) {
                                        val x = i * barStep + (barStep - barW) * 0.5f
                                        val frac = i / barCount.toFloat()

                                        val outTimeMs = outStartMs + (frac * viewSpanMs).toLong()
                                        val outAmp = sampleWaveformAmplitude(
                                            songId = fromSong.id,
                                            timeMs = outTimeMs,
                                            durationMs = fromSong.durationMs,
                                            analysis = fromAnalysis
                                        )
                                        val outHalf = (outAmp * maxAmp).coerceAtLeast(2.dp.toPx())
                                        drawRect(
                                            color = if (outTimeMs in mixOutMs.toLong()..(mixOutMs.toLong() + activeDurationMs)) outWavePrimary else outWaveSecondary,
                                            topLeft = Offset(x, topCenterY - outHalf),
                                            size = Size(barW, outHalf * 2f)
                                        )

                                        val inTimeMs = inStartMs + (frac * viewSpanMs).toLong()
                                        val inAmp = sampleWaveformAmplitude(
                                            songId = toSong.id,
                                            timeMs = inTimeMs,
                                            durationMs = toSong.durationMs,
                                            analysis = toAnalysis
                                        )
                                        val inHalf = (inAmp * maxAmp).coerceAtLeast(2.dp.toPx())
                                        drawRect(
                                            color = if (inTimeMs in cueInMs.toLong()..(cueInMs.toLong() + activeDurationMs)) inWavePrimary else inWaveSecondary,
                                            topLeft = Offset(x, bottomCenterY - inHalf),
                                            size = Size(barW, inHalf * 2f)
                                        )
                                    }

                                    // Measured Beat & Downbeat Markers on both waveforms
                                    fun drawTrackBeats(
                                        analysis: TrackAnalysis?,
                                        startMs: Long,
                                        laneTop: Float,
                                        laneBottom: Float,
                                        accentColor: Color,
                                        dotAtTop: Boolean
                                    ) {
                                        if (analysis == null) return
                                        val endMs = startMs + viewSpanMs
                                        val laneMid = (laneTop + laneBottom) * 0.5f
                                        for (section in analysis.beatSections) {
                                            if (section.confidence < 0.45f) continue
                                            val downbeats = section.downbeatsMs.toHashSet()
                                            for (beat in section.beatsMs) {
                                                if (beat !in startMs..endMs) continue
                                                val bx = ((beat - startMs).toFloat() / viewSpanMs.toFloat()) * w
                                                if (beat in downbeats) {
                                                    drawLine(
                                                        color = accentColor.copy(alpha = 0.55f),
                                                        start = Offset(bx, laneTop),
                                                        end = Offset(bx, laneBottom),
                                                        strokeWidth = 1.5.dp.toPx()
                                                    )
                                                    drawCircle(
                                                        color = accentColor,
                                                        radius = 2.5.dp.toPx(),
                                                        center = Offset(bx, if (dotAtTop) laneTop + 3.dp.toPx() else laneBottom - 3.dp.toPx())
                                                    )
                                                } else {
                                                    val tickStart = (laneMid - (laneBottom - laneTop) * 0.25f)
                                                    val tickEnd = (laneMid + (laneBottom - laneTop) * 0.25f)
                                                    drawLine(
                                                        color = accentColor.copy(alpha = 0.24f),
                                                        start = Offset(bx, tickStart),
                                                        end = Offset(bx, tickEnd),
                                                        strokeWidth = 1.dp.toPx()
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    drawTrackBeats(fromAnalysis, outStartMs, 10.dp.toPx(), midY - 4.dp.toPx(), outWavePrimary, dotAtTop = true)
                                    drawTrackBeats(toAnalysis, inStartMs, midY + 4.dp.toPx(), h - 10.dp.toPx(), inWavePrimary, dotAtTop = false)

                                    // Automation Curves
                                    val outPath = Path()
                                    val inPath = Path()
                                    val topBaseY = midY - 6.dp.toPx()
                                    val topPeakY = 14.dp.toPx()
                                    val bottomBaseY = h - 14.dp.toPx()
                                    val bottomPeakY = midY + 6.dp.toPx()

                                    if (editMode == StudioEditMode.FILTER || editMode == StudioEditMode.TEMPO) {
                                        val topMid = (topBaseY + topPeakY) * 0.5f
                                        val botMid = (bottomBaseY + bottomPeakY) * 0.5f
                                        drawLine(gridColor, Offset(winLeft, topMid), Offset(winRight, topMid), 1.dp.toPx())
                                        drawLine(gridColor, Offset(winLeft, botMid), Offset(winRight, botMid), 1.dp.toPx())
                                    }

                                    val curveSteps = 64
                                    for (s in 0..curveSteps) {
                                        val t = s / curveSteps.toFloat()
                                        val cx = winLeft + t * winWidth
                                        val (gOutDefault, gInDefault) = TransitionEnvelopes.gains(effectiveTool, t)
                                        val outVal = when (editMode) {
                                            StudioEditMode.ALIGN, StudioEditMode.VOLUME -> curves.evalOutVolume(t) ?: gOutDefault
                                            StudioEditMode.FILTER -> curves.evalOutFilter(t) ?: 0.5f
                                            StudioEditMode.BASS -> curves.evalOutBass(t) ?: 1f
                                            StudioEditMode.TEMPO -> CustomTransitionCurves.evaluate(curves.outTempo, t)
                                                ?: CustomTransitionCurves.ratioToNormalized(outSpeedRatio ?: 1f)
                                        }
                                        val inVal = when (editMode) {
                                            StudioEditMode.ALIGN, StudioEditMode.VOLUME -> curves.evalInVolume(t) ?: gInDefault
                                            StudioEditMode.FILTER -> curves.evalInFilter(t) ?: 0.5f
                                            StudioEditMode.BASS -> curves.evalInBass(t) ?: 1f
                                            StudioEditMode.TEMPO -> CustomTransitionCurves.evaluate(curves.inTempo, t)
                                                ?: CustomTransitionCurves.ratioToNormalized(inSpeedRatio ?: 1f)
                                        }
                                        val oy = topBaseY - outVal.coerceIn(0f, 1f) * (topBaseY - topPeakY)
                                        val iy = bottomBaseY - inVal.coerceIn(0f, 1f) * (bottomBaseY - bottomPeakY)
                                        if (s == 0) {
                                            if (editMode == StudioEditMode.ALIGN || editMode == StudioEditMode.VOLUME) {
                                                outPath.moveTo(0f, topPeakY)
                                                outPath.lineTo(winLeft, oy)
                                            } else {
                                                outPath.moveTo(winLeft, oy)
                                            }
                                            inPath.moveTo(cx, iy)
                                        } else {
                                            outPath.lineTo(cx, oy)
                                            inPath.lineTo(cx, iy)
                                        }
                                    }
                                    if (editMode == StudioEditMode.ALIGN || editMode == StudioEditMode.VOLUME) {
                                        inPath.lineTo(w, bottomPeakY)
                                    }

                                    val activeOutColor = if (editMode == StudioEditMode.FILTER || editMode == StudioEditMode.BASS || editMode == StudioEditMode.TEMPO) {
                                        outWavePrimary
                                    } else outCurveColor

                                    drawPath(
                                        path = outPath,
                                        color = activeOutColor,
                                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                                    )
                                    drawPath(
                                        path = inPath,
                                        color = inCurveColor,
                                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                                    )

                                    // Draggable Control Node Handles in Tempo / Volume / Filter / Bass modes
                                    if (editMode != StudioEditMode.ALIGN) {
                                        val outNodes = activePoints(true).ifEmpty { defaultEndpoints(true) }
                                        val inNodes = activePoints(false).ifEmpty { defaultEndpoints(false) }

                                        outNodes.forEachIndexed { idx, pt ->
                                            val px = winLeft + pt.t * winWidth
                                            val py = topBaseY - pt.value.coerceIn(0f, 1f) * (topBaseY - topPeakY)
                                            val isHeld = idx == draggedOutNodeIndex
                                            if (isHeld) {
                                                drawCircle(color = activeOutColor.copy(alpha = 0.25f), radius = 16.dp.toPx(), center = Offset(px, py))
                                            }
                                            drawCircle(color = nodeHaloColor, radius = if (isHeld) 9.dp.toPx() else 7.dp.toPx(), center = Offset(px, py))
                                            drawCircle(color = activeOutColor, radius = if (isHeld) 7.dp.toPx() else 5.dp.toPx(), center = Offset(px, py))
                                        }

                                        inNodes.forEachIndexed { idx, pt ->
                                            val px = winLeft + pt.t * winWidth
                                            val py = bottomBaseY - pt.value.coerceIn(0f, 1f) * (bottomBaseY - bottomPeakY)
                                            val isHeld = idx == draggedInNodeIndex
                                            if (isHeld) {
                                                drawCircle(color = inCurveColor.copy(alpha = 0.25f), radius = 16.dp.toPx(), center = Offset(px, py))
                                            }
                                            drawCircle(color = nodeHaloColor, radius = if (isHeld) 9.dp.toPx() else 7.dp.toPx(), center = Offset(px, py))
                                            drawCircle(color = inCurveColor, radius = if (isHeld) 7.dp.toPx() else 5.dp.toPx(), center = Offset(px, py))
                                        }
                                    }

                                    // Live Playhead during Preview
                                    if (isPreviewPlaying && (previewSongId == fromSong.id || previewSongId == toSong.id)) {
                                        val playFrac = if (previewSongId == fromSong.id) {
                                            (previewPositionMs - outStartMs).toFloat() / viewSpanMs.toFloat()
                                        } else {
                                            (previewPositionMs - inStartMs).toFloat() / viewSpanMs.toFloat()
                                        }
                                        if (playFrac in 0f..1f) {
                                            val px = playFrac * w
                                            drawLine(
                                                color = playheadColor,
                                                start = Offset(px, 6.dp.toPx()),
                                                end = Offset(px, h - 6.dp.toPx()),
                                                strokeWidth = 2.dp.toPx()
                                            )
                                        }
                                    }
                                }

                                // Gesture Layers: Top half = Outgoing, Bottom half = Incoming
                                val hitRadiusPx = with(density) { 36.dp.toPx() }
                                Column(modifier = Modifier.fillMaxSize()) {
                                    // Top Lane (Outgoing)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                            .pointerInput(fromSong.id, activeDurationMs, editMode) {
                                                if (editMode == StudioEditMode.ALIGN) {
                                                    detectHorizontalDragGestures(
                                                        onDragStart = { isDraggingOut = true },
                                                        onDragEnd = { isDraggingOut = false },
                                                        onDragCancel = { isDraggingOut = false }
                                                    ) { change, dragAmount ->
                                                        change.consume()
                                                        val msPerPx = (activeDurationMs / 0.72f) / size.width.coerceAtLeast(1)
                                                        useCustomCues = true
                                                        val rawNext = (mixOutMs - dragAmount * msPerPx).coerceIn(0f, fromMaxMs.toFloat())
                                                        val (snapped, didSnap) = snapToNearestBeat(rawNext.toLong(), fromAnalysis)
                                                        outSnappedToBeat = didSnap
                                                        if (didSnap && lastSnappedBeatOutMs != snapped) {
                                                            lastSnappedBeatOutMs = snapped
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        } else if (!didSnap) {
                                                            lastSnappedBeatOutMs = null
                                                        }
                                                        mixOutMs = snapped.toFloat()
                                                    }
                                                } else {
                                                    detectTapGestures(
                                                        onTap = { pos ->
                                                            val w = size.width.toFloat()
                                                            val h = size.height.toFloat()
                                                            val base = activePoints(true).ifEmpty { defaultEndpoints(true) }
                                                            val hitIdx = base.indexOfFirst {
                                                                val c = tvToLaneCoords(it, w, h, true)
                                                                hypot(c.x - pos.x, c.y - pos.y) <= hitRadiusPx
                                                            }
                                                            if (hitIdx < 0) {
                                                                val (rawT, rawV) = laneCoordsToTV(pos.x, pos.y, w, h, true)
                                                                val (t, v) = snapGridAndLevel(rawT, rawV, true)
                                                                val updated = (base.filterNot { abs(it.t - t) < 0.02f } + CurvePoint(t, v)).sortedBy { it.t }
                                                                setActivePoints(true, updated)
                                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            }
                                                        },
                                                        onDoubleTap = { pos ->
                                                            val w = size.width.toFloat()
                                                            val h = size.height.toFloat()
                                                            val base = activePoints(true)
                                                            val hitIdx = base.indexOfFirst {
                                                                val c = tvToLaneCoords(it, w, h, true)
                                                                hypot(c.x - pos.x, c.y - pos.y) <= hitRadiusPx
                                                            }
                                                            if (hitIdx in 1 until base.lastIndex && base.size > 2) {
                                                                setActivePoints(true, base.filterIndexed { idx, _ -> idx != hitIdx })
                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            }
                                                        }
                                                    )
                                                }
                                            }
                                            .pointerInput(fromSong.id, editMode) {
                                                if (editMode != StudioEditMode.ALIGN) {
                                                    detectDragGestures(
                                                        onDragStart = { startOffset ->
                                                            val w = size.width.toFloat()
                                                            val h = size.height.toFloat()
                                                            val base = activePoints(true).ifEmpty { defaultEndpoints(true) }
                                                            val hitIdx = base.indexOfFirst {
                                                                val c = tvToLaneCoords(it, w, h, true)
                                                                hypot(c.x - startOffset.x, c.y - startOffset.y) <= hitRadiusPx
                                                            }
                                                            if (hitIdx >= 0) {
                                                                if (activePoints(true).isEmpty()) setActivePoints(true, base)
                                                                draggedOutNodeIndex = hitIdx
                                                            } else {
                                                                val (rawT, rawV) = laneCoordsToTV(startOffset.x, startOffset.y, w, h, true)
                                                                val (t, v) = snapGridAndLevel(rawT, rawV, true)
                                                                val inserted = (base.filterNot { abs(it.t - t) < 0.02f } + CurvePoint(t, v)).sortedBy { it.t }
                                                                setActivePoints(true, inserted)
                                                                draggedOutNodeIndex = inserted.indexOfFirst { abs(it.t - t) < 0.001f }
                                                            }
                                                        },
                                                        onDragEnd = { draggedOutNodeIndex = -1; lastSnappedGridStep = -1 },
                                                        onDragCancel = { draggedOutNodeIndex = -1; lastSnappedGridStep = -1 }
                                                    ) { change, _ ->
                                                        change.consume()
                                                        val idx = draggedOutNodeIndex
                                                        val current = activePoints(true)
                                                        if (idx in current.indices) {
                                                            val w = size.width.toFloat()
                                                            val h = size.height.toFloat()
                                                            val (rawT, rawV) = laneCoordsToTV(change.position.x, change.position.y, w, h, true)
                                                            val isEndpoint = idx == 0 || idx == current.lastIndex
                                                            val minT = if (idx == 0) 0f else current[idx - 1].t + 0.01f
                                                            val maxT = if (idx == current.lastIndex) 1f else current[idx + 1].t - 0.01f
                                                            val (snappedT, snappedV) = snapGridAndLevel(rawT, rawV, !isEndpoint)
                                                            val clampedT = when {
                                                                idx == 0 -> 0f
                                                                idx == current.lastIndex -> 1f
                                                                else -> snappedT.coerceIn(minT, maxT.coerceAtLeast(minT))
                                                            }
                                                            val updated = current.toMutableList()
                                                            updated[idx] = CurvePoint(clampedT, snappedV)
                                                            setActivePoints(true, updated)
                                                        }
                                                    }
                                                }
                                            }
                                    )

                                    // Bottom Lane (Incoming)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                            .pointerInput(toSong.id, activeDurationMs, editMode) {
                                                if (editMode == StudioEditMode.ALIGN) {
                                                    detectHorizontalDragGestures(
                                                        onDragStart = { isDraggingIn = true },
                                                        onDragEnd = { isDraggingIn = false },
                                                        onDragCancel = { isDraggingIn = false }
                                                    ) { change, dragAmount ->
                                                        change.consume()
                                                        val msPerPx = (activeDurationMs / 0.72f) / size.width.coerceAtLeast(1)
                                                        useCustomCues = true
                                                        val rawNext = (cueInMs - dragAmount * msPerPx).coerceIn(0f, toMaxMs.toFloat())
                                                        val (snapped, didSnap) = snapToNearestBeat(rawNext.toLong(), toAnalysis)
                                                        inSnappedToBeat = didSnap
                                                        if (didSnap && lastSnappedBeatInMs != snapped) {
                                                            lastSnappedBeatInMs = snapped
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        } else if (!didSnap) {
                                                            lastSnappedBeatInMs = null
                                                        }
                                                        cueInMs = snapped.toFloat()
                                                    }
                                                } else {
                                                    detectTapGestures(
                                                        onTap = { pos ->
                                                            val w = size.width.toFloat()
                                                            val h = size.height.toFloat()
                                                            val base = activePoints(false).ifEmpty { defaultEndpoints(false) }
                                                            val hitIdx = base.indexOfFirst {
                                                                val c = tvToLaneCoords(it, w, h, false)
                                                                hypot(c.x - pos.x, c.y - pos.y) <= hitRadiusPx
                                                            }
                                                            if (hitIdx < 0) {
                                                                val (rawT, rawV) = laneCoordsToTV(pos.x, pos.y, w, h, false)
                                                                val (t, v) = snapGridAndLevel(rawT, rawV, true)
                                                                val updated = (base.filterNot { abs(it.t - t) < 0.02f } + CurvePoint(t, v)).sortedBy { it.t }
                                                                setActivePoints(false, updated)
                                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            }
                                                        },
                                                        onDoubleTap = { pos ->
                                                            val w = size.width.toFloat()
                                                            val h = size.height.toFloat()
                                                            val base = activePoints(false)
                                                            val hitIdx = base.indexOfFirst {
                                                                val c = tvToLaneCoords(it, w, h, false)
                                                                hypot(c.x - pos.x, c.y - pos.y) <= hitRadiusPx
                                                            }
                                                            if (hitIdx in 1 until base.lastIndex && base.size > 2) {
                                                                setActivePoints(false, base.filterIndexed { idx, _ -> idx != hitIdx })
                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            }
                                                        }
                                                    )
                                                }
                                            }
                                            .pointerInput(toSong.id, editMode) {
                                                if (editMode != StudioEditMode.ALIGN) {
                                                    detectDragGestures(
                                                        onDragStart = { startOffset ->
                                                            val w = size.width.toFloat()
                                                            val h = size.height.toFloat()
                                                            val base = activePoints(false).ifEmpty { defaultEndpoints(false) }
                                                            val hitIdx = base.indexOfFirst {
                                                                val c = tvToLaneCoords(it, w, h, false)
                                                                hypot(c.x - startOffset.x, c.y - startOffset.y) <= hitRadiusPx
                                                            }
                                                            if (hitIdx >= 0) {
                                                                if (activePoints(false).isEmpty()) setActivePoints(false, base)
                                                                draggedInNodeIndex = hitIdx
                                                            } else {
                                                                val (rawT, rawV) = laneCoordsToTV(startOffset.x, startOffset.y, w, h, false)
                                                                val (t, v) = snapGridAndLevel(rawT, rawV, true)
                                                                val inserted = (base.filterNot { abs(it.t - t) < 0.02f } + CurvePoint(t, v)).sortedBy { it.t }
                                                                setActivePoints(false, inserted)
                                                                draggedInNodeIndex = inserted.indexOfFirst { abs(it.t - t) < 0.001f }
                                                            }
                                                        },
                                                        onDragEnd = { draggedInNodeIndex = -1; lastSnappedGridStep = -1 },
                                                        onDragCancel = { draggedInNodeIndex = -1; lastSnappedGridStep = -1 }
                                                    ) { change, _ ->
                                                        change.consume()
                                                        val idx = draggedInNodeIndex
                                                        val current = activePoints(false)
                                                        if (idx in current.indices) {
                                                            val w = size.width.toFloat()
                                                            val h = size.height.toFloat()
                                                            val (rawT, rawV) = laneCoordsToTV(change.position.x, change.position.y, w, h, false)
                                                            val isEndpoint = idx == 0 || idx == current.lastIndex
                                                            val minT = if (idx == 0) 0f else current[idx - 1].t + 0.01f
                                                            val maxT = if (idx == current.lastIndex) 1f else current[idx + 1].t - 0.01f
                                                            val (snappedT, snappedV) = snapGridAndLevel(rawT, rawV, !isEndpoint)
                                                            val clampedT = when {
                                                                idx == 0 -> 0f
                                                                idx == current.lastIndex -> 1f
                                                                else -> snappedT.coerceIn(minT, maxT.coerceAtLeast(minT))
                                                            }
                                                            val updated = current.toMutableList()
                                                            updated[idx] = CurvePoint(clampedT, snappedV)
                                                            setActivePoints(false, updated)
                                                        }
                                                    }
                                                }
                                            }
                                    )
                                }

                                // Live Floating Time Pill while aligning waveforms
                                if (isDraggingOut || isDraggingIn) {
                                    val label = if (isDraggingOut) {
                                        val base = formatStudioTimeMs(mixOutMs.toLong())
                                        if (outSnappedToBeat) "$base • ${stringResource(R.string.transition_beat_snap_badge)}" else base
                                    } else {
                                        val base = formatStudioTimeMs(cueInMs.toLong())
                                        if (inSnappedToBeat) "$base • ${stringResource(R.string.transition_beat_snap_badge)}" else base
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.inverseSurface,
                                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                                        modifier = Modifier
                                            .align(if (isDraggingOut) Alignment.TopCenter else Alignment.BottomCenter)
                                            .padding(vertical = 12.dp)
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }

                                // Center Preview Play / Stop Pill
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    tonalElevation = 4.dp,
                                    shadowElevation = 4.dp,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .size(width = 60.dp, height = 48.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            if (isPreviewPlaying) {
                                                onStopPreview()
                                            } else {
                                                onPreviewMuteChange(muteOutgoing, muteIncoming)
                                                onPreviewToggle(currentOverride())
                                            }
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (isPreviewPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                            contentDescription = stringResource(
                                                if (isPreviewPlaying) R.string.transition_preview_stop else R.string.transition_preview_play
                                            ),
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                }

                                // Bottom-Center Bars / Duration Pill
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 8.dp)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        tonalElevation = 3.dp,
                                        modifier = Modifier
                                            .heightIn(min = 40.dp)
                                            .clip(CircleShape)
                                            .clickable { barsMenuExpanded = true }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = barsLabel,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                                contentDescription = stringResource(R.string.transition_duration_label),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }

                                    DropdownMenu(
                                        expanded = barsMenuExpanded,
                                        onDismissRequest = { barsMenuExpanded = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.transition_auto)) },
                                            trailingIcon = {
                                                if (durationMsOverride == null) Icon(Icons.Rounded.Check, contentDescription = null)
                                            },
                                            onClick = {
                                                durationMsOverride = null
                                                barsMenuExpanded = false
                                            }
                                        )
                                        if (effectiveBpm != null) {
                                            listOf(2, 4, 8, 16).forEach { bars ->
                                                val ms = ((bars * 4f * 60_000f) / effectiveBpm).roundToLongCompat()
                                                    .coerceIn(1500L, 16_000L)
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.transition_bars_format, bars)) },
                                                    onClick = {
                                                        durationMsOverride = ms
                                                        barsMenuExpanded = false
                                                    }
                                                )
                                            }
                                        } else {
                                            listOf(2, 4, 6, 8, 12, 16).forEach { secs ->
                                                DropdownMenuItem(
                                                    text = { Text("${secs}s") },
                                                    onClick = {
                                                        durationMsOverride = secs * 1000L
                                                        barsMenuExpanded = false
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. Incoming Track Row
                    StudioTrackRow(
                        song = toSong,
                        analysis = toAnalysis,
                        speedRatio = inSpeedRatio,
                        isMuted = muteIncoming,
                        onToggleMute = {
                            muteIncoming = !muteIncoming
                            onPreviewMuteChange(muteOutgoing, muteIncoming)
                        },
                        onBpmClick = {
                            editMode = StudioEditMode.TEMPO
                            isBottomPanelExpanded = true
                        },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )

                    // 5. Pull-Up M3 Bottom Drawer (swipe up handle or tap any tab to expand)
                    Surface(
                        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 3.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            // Drag Handle + Expand/Collapse Header
                            var panelDragAccum by remember { mutableFloatStateOf(0f) }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pointerInput(Unit) {
                                        detectVerticalDragGestures(
                                            onDragStart = { panelDragAccum = 0f },
                                            onDragEnd = { panelDragAccum = 0f },
                                            onDragCancel = { panelDragAccum = 0f }
                                        ) { _, dragAmount ->
                                            panelDragAccum += dragAmount
                                            if (panelDragAccum < -28f) {
                                                isBottomPanelExpanded = true
                                                panelDragAccum = 0f
                                            } else if (panelDragAccum > 28f) {
                                                isBottomPanelExpanded = false
                                                panelDragAccum = 0f
                                            }
                                        }
                                    }
                                    .clickable { isBottomPanelExpanded = !isBottomPanelExpanded }
                                    .padding(top = 10.dp, bottom = 4.dp, start = 16.dp, end = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 36.dp, height = 4.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = when (editMode) {
                                            StudioEditMode.ALIGN -> stringResource(R.string.studio_mode_presets)
                                            StudioEditMode.TEMPO -> stringResource(R.string.studio_mode_tempo)
                                            StudioEditMode.VOLUME -> stringResource(R.string.studio_mode_volume)
                                            StudioEditMode.FILTER -> stringResource(R.string.studio_mode_filter)
                                            StudioEditMode.BASS -> stringResource(R.string.studio_mode_bass)
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = if (selectedTool != null || useCustomCues || !curves.isEmpty || outSpeedRatio != null || inSpeedRatio != null || !preservePitch) {
                                                stringResource(R.string.transition_custom_label)
                                            } else {
                                                stringResource(R.string.transition_auto)
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Icon(
                                            imageVector = if (isBottomPanelExpanded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }

                            // Mode Tabs Row (tapping any tab selects & expands drawer)
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                item {
                                    StudioModeTab(
                                        label = stringResource(R.string.studio_mode_presets),
                                        selected = editMode == StudioEditMode.ALIGN,
                                        hasCustomData = selectedTool != null || useCustomCues,
                                        onClick = { editMode = StudioEditMode.ALIGN; isBottomPanelExpanded = true },
                                        modifier = Modifier.widthIn(min = 76.dp)
                                    )
                                }
                                item {
                                    StudioModeTab(
                                        label = stringResource(R.string.studio_mode_tempo),
                                        selected = editMode == StudioEditMode.TEMPO,
                                        hasCustomData = outSpeedRatio != null || inSpeedRatio != null || curves.outTempo.isNotEmpty() || curves.inTempo.isNotEmpty() || !preservePitch,
                                        onClick = { editMode = StudioEditMode.TEMPO; isBottomPanelExpanded = true },
                                        modifier = Modifier.widthIn(min = 76.dp)
                                    )
                                }
                                item {
                                    StudioModeTab(
                                        label = stringResource(R.string.studio_mode_volume),
                                        selected = editMode == StudioEditMode.VOLUME,
                                        hasCustomData = curves.outVolume.isNotEmpty() || curves.inVolume.isNotEmpty(),
                                        onClick = { editMode = StudioEditMode.VOLUME; isBottomPanelExpanded = true },
                                        modifier = Modifier.widthIn(min = 76.dp)
                                    )
                                }
                                item {
                                    StudioModeTab(
                                        label = stringResource(R.string.studio_mode_filter),
                                        selected = editMode == StudioEditMode.FILTER,
                                        hasCustomData = curves.outFilter.isNotEmpty() || curves.inFilter.isNotEmpty(),
                                        onClick = { editMode = StudioEditMode.FILTER; isBottomPanelExpanded = true },
                                        modifier = Modifier.widthIn(min = 76.dp)
                                    )
                                }
                                item {
                                    StudioModeTab(
                                        label = stringResource(R.string.studio_mode_bass),
                                        selected = editMode == StudioEditMode.BASS,
                                        hasCustomData = curves.outBass.isNotEmpty() || curves.inBass.isNotEmpty(),
                                        onClick = { editMode = StudioEditMode.BASS; isBottomPanelExpanded = true },
                                        modifier = Modifier.widthIn(min = 76.dp)
                                    )
                                }
                            }

                            // Expandable Drawer Body
                            AnimatedVisibility(visible = isBottomPanelExpanded) {
                                AnimatedContent(
                                    targetState = editMode,
                                    label = "StudioDrawerBody",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 340.dp)
                                        .verticalScroll(rememberScrollState())
                                        .padding(bottom = 8.dp)
                                ) { mode ->
                                    if (mode == StudioEditMode.ALIGN) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                item {
                                                    StudioPresetCard(
                                                        label = stringResource(R.string.transition_auto),
                                                        selected = selectedTool == null,
                                                        isAuto = true,
                                                        onClick = { selectedTool = null }
                                                    )
                                                }
                                                items(AutomixTransitionTool.entries, key = { it.name }) { tool ->
                                                    StudioPresetCard(
                                                        label = tool.shortBadge,
                                                        selected = selectedTool == tool,
                                                        isAuto = false,
                                                        onClick = { selectedTool = tool }
                                                    )
                                                }
                                            }
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.transition_custom_cues_label),
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                    Switch(
                                                        checked = useCustomCues,
                                                        onCheckedChange = { useCustomCues = it }
                                                    )
                                                }
                                                Text(
                                                    text = stringResource(R.string.transition_mix_out_label, formatStudioTimeMs(mixOutMs.toLong())),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Slider(
                                                    value = mixOutMs.coerceIn(0f, fromMaxMs.toFloat()),
                                                    onValueChange = {
                                                        useCustomCues = true
                                                        mixOutMs = it
                                                    },
                                                    valueRange = 0f..fromMaxMs.toFloat().coerceAtLeast(1000f)
                                                )
                                                Text(
                                                    text = stringResource(R.string.transition_cue_in_label, formatStudioTimeMs(cueInMs.toLong())),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Slider(
                                                    value = cueInMs.coerceIn(0f, toMaxMs.toFloat()),
                                                    onValueChange = {
                                                        useCustomCues = true
                                                        cueInMs = it
                                                    },
                                                    valueRange = 0f..toMaxMs.toFloat().coerceAtLeast(1000f)
                                                )
                                            }
                                        }
                                    } else if (mode == StudioEditMode.TEMPO) {
                                        val bpmA = fromAnalysis?.bpm?.takeIf { it.isFinite() && it > 0f }
                                        val bpmB = toAnalysis?.bpm?.takeIf { it.isFinite() && it > 0f }
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 4.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            LazyRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                if (bpmA != null && bpmB != null) {
                                                    item {
                                                        FilterChip(
                                                            selected = false,
                                                            onClick = {
                                                                val ratio = BpmMatcher.matchRatio(bpmA, bpmB)
                                                                if (ratio != null) {
                                                                    outSpeedRatio = null
                                                                    curves = curves.copy(
                                                                        outTempo = listOf(
                                                                            CurvePoint(0f, 0.5f),
                                                                            CurvePoint(1f, CustomTransitionCurves.ratioToNormalized(ratio))
                                                                        )
                                                                    )
                                                                }
                                                            },
                                                            label = { Text(stringResource(R.string.bpm_ramp_a_to_b)) }
                                                        )
                                                    }
                                                    item {
                                                        FilterChip(
                                                            selected = false,
                                                            onClick = {
                                                                outSpeedRatio = BpmMatcher.matchRatio(bpmA, bpmB)
                                                                inSpeedRatio = null
                                                            },
                                                            label = { Text(stringResource(R.string.bpm_match_a_to_b)) }
                                                        )
                                                    }
                                                    item {
                                                        FilterChip(
                                                            selected = false,
                                                            onClick = {
                                                                inSpeedRatio = BpmMatcher.matchRatio(bpmB, bpmA)
                                                                outSpeedRatio = null
                                                            },
                                                            label = { Text(stringResource(R.string.bpm_match_b_to_a)) }
                                                        )
                                                    }
                                                    item {
                                                        FilterChip(
                                                            selected = false,
                                                            onClick = {
                                                                BpmMatcher.meetInMiddle(bpmA, bpmB)?.let { (rA, rB) ->
                                                                    outSpeedRatio = rA
                                                                    inSpeedRatio = rB
                                                                }
                                                            },
                                                            label = { Text(stringResource(R.string.bpm_match_mid)) }
                                                        )
                                                    }
                                                }
                                                item {
                                                    FilterChip(
                                                        selected = outSpeedRatio == null && inSpeedRatio == null && curves.outTempo.isEmpty() && curves.inTempo.isEmpty(),
                                                        onClick = {
                                                            outSpeedRatio = null
                                                            inSpeedRatio = null
                                                            curves = curves.copy(outTempo = emptyList(), inTempo = emptyList())
                                                        },
                                                        label = { Text(stringResource(R.string.transition_auto)) }
                                                    )
                                                }
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.tempo_preserve_pitch),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Switch(
                                                    checked = preservePitch,
                                                    onCheckedChange = { preservePitch = it }
                                                )
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                val rA = outSpeedRatio ?: 1f
                                                val rB = inSpeedRatio ?: 1f
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = if (bpmA != null) "A: ${"%.2fx".format(rA)} (${(bpmA * rA).roundToInt()})" else "A: ${"%.2fx".format(rA)}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                    Slider(
                                                        value = rA,
                                                        onValueChange = { outSpeedRatio = if (abs(it - 1f) < 0.01f) null else it },
                                                        valueRange = BpmMatcher.MIN_RATIO..BpmMatcher.MAX_RATIO
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = if (bpmB != null) "B: ${"%.2fx".format(rB)} (${(bpmB * rB).roundToInt()})" else "B: ${"%.2fx".format(rB)}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                    Slider(
                                                        value = rB,
                                                        onValueChange = { inSpeedRatio = if (abs(it - 1f) < 0.01f) null else it },
                                                        valueRange = BpmMatcher.MIN_RATIO..BpmMatcher.MAX_RATIO
                                                    )
                                                }
                                            }
                                        }
                                    } else {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 16.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                item {
                                                    FilterChip(
                                                        selected = false,
                                                        onClick = {
                                                            val (outP, inP) = CustomTransitionCurves.stutterChop(8)
                                                            setActivePoints(true, outP)
                                                            setActivePoints(false, inP)
                                                        },
                                                        label = { Text(stringResource(R.string.curve_preset_chop)) }
                                                    )
                                                }
                                                item {
                                                    FilterChip(
                                                        selected = false,
                                                        onClick = {
                                                            val (outP, inP) = CustomTransitionCurves.hardSwap()
                                                            setActivePoints(true, outP)
                                                            setActivePoints(false, inP)
                                                        },
                                                        label = { Text(stringResource(R.string.curve_preset_swap)) }
                                                    )
                                                }
                                                item {
                                                    FilterChip(
                                                        selected = false,
                                                        onClick = {
                                                            val (outP, inP) = CustomTransitionCurves.smoothFade()
                                                            setActivePoints(true, outP)
                                                            setActivePoints(false, inP)
                                                        },
                                                        label = { Text(stringResource(R.string.curve_preset_fade)) }
                                                    )
                                                }
                                                item {
                                                    FilterChip(
                                                        selected = false,
                                                        onClick = {
                                                            setActivePoints(true, emptyList())
                                                            setActivePoints(false, emptyList())
                                                        },
                                                        label = { Text(stringResource(R.string.curve_clear)) }
                                                    )
                                                }
                                            }
                                            Text(
                                                text = stringResource(R.string.transition_nodes_hint),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(realNavBarBottomDp + 16.dp))
                        }
                    }
                }
            }
        }
    }

    if (showCueSlidersDialog) {
        AlertDialog(
            onDismissRequest = { showCueSlidersDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.transition_custom_cues_label),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.transition_custom_cues_label),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Switch(
                            checked = useCustomCues,
                            onCheckedChange = { useCustomCues = it }
                        )
                    }
                    Text(
                        text = stringResource(R.string.transition_mix_out_label, formatStudioTimeMs(mixOutMs.toLong())),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = mixOutMs.coerceIn(0f, fromMaxMs.toFloat()),
                        onValueChange = {
                            useCustomCues = true
                            mixOutMs = it
                        },
                        valueRange = 0f..fromMaxMs.toFloat().coerceAtLeast(1000f)
                    )
                    Text(
                        text = stringResource(R.string.transition_cue_in_label, formatStudioTimeMs(cueInMs.toLong())),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = cueInMs.coerceIn(0f, toMaxMs.toFloat()),
                        onValueChange = {
                            useCustomCues = true
                            cueInMs = it
                        },
                        valueRange = 0f..toMaxMs.toFloat().coerceAtLeast(1000f)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showCueSlidersDialog = false }) {
                    Text(stringResource(R.string.action_save))
                }
            }
        )
    }
}

@Composable
private fun StudioModeTab(
    label: String,
    selected: Boolean,
    hasCustomData: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (hasCustomData) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.primary)
                )
                Spacer(modifier = Modifier.width(5.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StudioTrackRow(
    song: Song,
    analysis: TrackAnalysis?,
    speedRatio: Float? = null,
    isMuted: Boolean = false,
    onToggleMute: (() -> Unit)? = null,
    onBpmClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.size(44.dp)
        ) {
            AsyncImage(
                model = song.albumArtUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = song.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Column(
            horizontalAlignment = Alignment.End,
            modifier = if (onBpmClick != null) Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onBpmClick).padding(horizontal = 4.dp, vertical = 2.dp) else Modifier
        ) {
            val ratio = speedRatio ?: 1f
            if (analysis != null && analysis.bpm.isFinite() && analysis.bpm > 0f) {
                val adjBpm = (analysis.bpm * ratio).roundToInt()
                val prefix = when {
                    ratio > 1.005f -> "▲ "
                    ratio < 0.995f -> "▼ "
                    else -> ""
                }
                Text(
                    text = "$prefix$adjBpm BPM",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (abs(ratio - 1f) > 0.005f) FontWeight.Bold else FontWeight.Normal,
                    color = if (abs(ratio - 1f) > 0.005f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (abs(ratio - 1f) > 0.005f) {
                Text(
                    text = "${"%.2fx".format(ratio)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                analysis?.musicalKey?.camelotLabel?.let { key ->
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = key,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = formatStudioTimeMs(song.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (onToggleMute != null) {
            IconButton(
                onClick = onToggleMute,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = stringResource(
                        if (isMuted) R.string.transition_unmute_track else R.string.transition_mute_track
                    ),
                    tint = if (isMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun StudioPresetCard(
    label: String,
    selected: Boolean,
    isAuto: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier
            .heightIn(min = 52.dp)
            .widthIn(min = 88.dp, max = 148.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (isAuto) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            } else if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun snapToNearestBeat(
    rawMs: Long,
    analysis: TrackAnalysis?,
    thresholdMs: Long = 140L
): Pair<Long, Boolean> {
    if (analysis == null) return rawMs to false
    var bestBeat: Long? = null
    var bestDist = Long.MAX_VALUE
    for (section in analysis.beatSections) {
        if (section.confidence < 0.45f) continue
        for (beat in section.beatsMs) {
            val d = abs(beat - rawMs)
            if (d <= thresholdMs && d < bestDist) {
                bestDist = d
                bestBeat = beat
            }
        }
    }
    return if (bestBeat != null) bestBeat to true else rawMs to false
}

private fun sampleWaveformAmplitude(
    songId: Long,
    timeMs: Long,
    durationMs: Long,
    analysis: TrackAnalysis?
): Float {
    if (timeMs < 0L || timeMs > durationMs) return 0.08f
    val loudnessFactor = analysis?.loudnessSections?.firstOrNull {
        timeMs in it.startMs..it.endMs
    }?.let { ((it.lufs + 36f) / 28f).coerceIn(0.25f, 1f) }
        ?: analysis?.energy?.coerceIn(0.30f, 0.95f)
        ?: 0.58f
    val vocalBoost = analysis?.vocalSections?.firstOrNull {
        timeMs in it.startMs..it.endMs
    }?.let { 0.15f * it.score.coerceIn(0f, 1f) } ?: 0f

    val bucket = (timeMs / 280L)
    val phase = ((songId * 31L + bucket * 17L) % 997L) / 997f
    val wave = 0.45f + 0.55f * abs(sin((phase * Math.PI * 3.0) + (bucket % 7) * 0.4).toFloat())
    return ((loudnessFactor + vocalBoost) * wave).coerceIn(0.12f, 1f)
}

private fun Float.roundToLongCompat(): Long = roundToInt().toLong()

private fun formatStudioTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}
