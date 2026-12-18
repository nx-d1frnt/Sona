package com.sona.player.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.sona.player.R
import com.sona.player.automix.AutomixTransitionTool
import com.sona.player.automix.CurvePoint
import com.sona.player.automix.CustomTransitionCurves
import com.sona.player.automix.CustomTransitionOverride
import com.sona.player.automix.TrackAnalysis
import com.sona.player.automix.TransitionEnvelopes
import com.sona.player.data.model.Song
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class StudioEditMode { ALIGN, VOLUME, FILTER, BASS }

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
    onSave: (CustomTransitionOverride) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    DisposableEffect(Unit) {
        onDispose { onStopPreview() }
    }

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
    var detailsExpanded by remember { mutableStateOf(false) }
    var editMode by remember { mutableStateOf(StudioEditMode.ALIGN) }
    var curves by remember(fromSong.id, toSong.id) {
        mutableStateOf(existingOverride?.curves ?: CustomTransitionCurves())
    }

    fun currentOverride() = CustomTransitionOverride(
        fromSongId = fromSong.id,
        toSongId = toSong.id,
        tool = selectedTool,
        durationMs = durationMsOverride,
        mixOutMs = if (useCustomCues) mixOutMs.toLong().coerceIn(0L, fromMaxMs) else null,
        cueInMs = if (useCustomCues) cueInMs.toLong().coerceIn(0L, toMaxMs) else null,
        curves = curves.takeIf { !it.isEmpty }
    )

    fun updateCurvePoint(isOutgoing: Boolean, rawX: Float, rawY: Float, totalW: Float, laneH: Float) {
        val winLeft = totalW * 0.14f
        val winRight = totalW * 0.86f
        val winW = (winRight - winLeft).coerceAtLeast(1f)
        val t = (((rawX - winLeft) / winW).coerceIn(0f, 1f) * 32f).roundToInt() / 32f
        val v = (1f - (rawY / laneH.coerceAtLeast(1f))).coerceIn(0f, 1f)

        fun upsert(existing: List<CurvePoint>, defaultStart: Float, defaultEnd: Float): List<CurvePoint> {
            val base = if (existing.isEmpty()) {
                listOf(CurvePoint(0f, defaultStart), CurvePoint(1f, defaultEnd))
            } else existing
            val filtered = base.filterNot { abs(it.t - t) < 0.015f }.toMutableList()
            filtered += CurvePoint(t, v)
            return filtered.sortedBy { it.t }
        }

        curves = when (editMode) {
            StudioEditMode.VOLUME -> if (isOutgoing) {
                curves.copy(outVolume = upsert(curves.outVolume, 1f, 0f))
            } else {
                curves.copy(inVolume = upsert(curves.inVolume, 0f, 1f))
            }
            StudioEditMode.FILTER -> if (isOutgoing) {
                curves.copy(outFilter = upsert(curves.outFilter, 0.5f, 0.5f))
            } else {
                curves.copy(inFilter = upsert(curves.inFilter, 0.5f, 0.5f))
            }
            StudioEditMode.BASS -> if (isOutgoing) {
                curves.copy(outBass = upsert(curves.outBass, 1f, 1f))
            } else {
                curves.copy(inBass = upsert(curves.inBass, 1f, 1f))
            }
            StudioEditMode.ALIGN -> curves
        }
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

    Dialog(
        onDismissRequest = {
            onStopPreview()
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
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
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )

                    // 3. Interactive Dual-Track Waveform & Envelope Canvas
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
                                val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                val startLineColor = MaterialTheme.colorScheme.primary
                                val outWavePrimary = MaterialTheme.colorScheme.tertiary
                                val outWaveSecondary = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                val inWavePrimary = MaterialTheme.colorScheme.primary
                                val inWaveSecondary = MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
                                val outCurveColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                                val inCurveColor = MaterialTheme.colorScheme.primary
                                val playheadColor = MaterialTheme.colorScheme.onSurface

                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val w = size.width
                                    val h = size.height
                                    val midY = h * 0.5f

                                    // Central Transition Overlap Window (14% .. 86% horizontally)
                                    val winLeft = w * 0.14f
                                    val winRight = w * 0.86f
                                    val winWidth = winRight - winLeft

                                    drawRoundRect(
                                        color = windowBg,
                                        topLeft = Offset(winLeft, 6.dp.toPx()),
                                        size = Size(winWidth, h - 12.dp.toPx()),
                                        cornerRadius = CornerRadius(18.dp.toPx())
                                    )

                                    // Beat grid lines inside overlap window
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

                                    // Center divider between Deck A and Deck B
                                    drawLine(
                                        color = gridColor,
                                        start = Offset(0f, midY),
                                        end = Offset(w, midY),
                                        strokeWidth = 1.dp.toPx()
                                    )

                                    // Prominent Mix-Out Start Line
                                    drawLine(
                                        color = startLineColor,
                                        start = Offset(winLeft, 6.dp.toPx()),
                                        end = Offset(winLeft, h - 6.dp.toPx()),
                                        strokeWidth = 3.dp.toPx(),
                                        cap = StrokeCap.Round
                                    )

                                    // Draw Top (Outgoing) & Bottom (Incoming) Waveforms
                                    val barCount = 96
                                    val barStep = w / barCount
                                    val barW = (barStep * 0.65f).coerceAtLeast(1.5.dp.toPx())
                                    val topCenterY = h * 0.25f
                                    val bottomCenterY = h * 0.75f
                                    val maxAmp = h * 0.20f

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

                                    // Automation Envelope Curves inside the overlap window
                                    val outPath = Path()
                                    val inPath = Path()
                                    val topBaseY = midY - 6.dp.toPx()
                                    val topPeakY = 14.dp.toPx()
                                    val bottomBaseY = h - 14.dp.toPx()
                                    val bottomPeakY = midY + 6.dp.toPx()

                                    // Draw neutral 0.5 midline when editing Filter
                                    if (editMode == StudioEditMode.FILTER) {
                                        val topMid = (topBaseY + topPeakY) * 0.5f
                                        val botMid = (bottomBaseY + bottomPeakY) * 0.5f
                                        drawLine(gridColor, Offset(winLeft, topMid), Offset(winRight, topMid), 1.dp.toPx())
                                        drawLine(gridColor, Offset(winLeft, botMid), Offset(winRight, botMid), 1.dp.toPx())
                                    }

                                    val activeOutPts = when (editMode) {
                                        StudioEditMode.ALIGN, StudioEditMode.VOLUME -> curves.outVolume
                                        StudioEditMode.FILTER -> curves.outFilter
                                        StudioEditMode.BASS -> curves.outBass
                                    }
                                    val activeInPts = when (editMode) {
                                        StudioEditMode.ALIGN, StudioEditMode.VOLUME -> curves.inVolume
                                        StudioEditMode.FILTER -> curves.inFilter
                                        StudioEditMode.BASS -> curves.inBass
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
                                        }
                                        val inVal = when (editMode) {
                                            StudioEditMode.ALIGN, StudioEditMode.VOLUME -> curves.evalInVolume(t) ?: gInDefault
                                            StudioEditMode.FILTER -> curves.evalInFilter(t) ?: 0.5f
                                            StudioEditMode.BASS -> curves.evalInBass(t) ?: 1f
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

                                    val activeOutColor = when (editMode) {
                                        StudioEditMode.FILTER -> outWavePrimary
                                        StudioEditMode.BASS -> outWavePrimary
                                        else -> outCurveColor
                                    }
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

                                    if (editMode != StudioEditMode.ALIGN) {
                                        activeOutPts.forEach { pt ->
                                            val px = winLeft + pt.t * winWidth
                                            val py = topBaseY - pt.value.coerceIn(0f, 1f) * (topBaseY - topPeakY)
                                            drawCircle(color = activeOutColor, radius = 3.5.dp.toPx(), center = Offset(px, py))
                                        }
                                        activeInPts.forEach { pt ->
                                            val px = winLeft + pt.t * winWidth
                                            val py = bottomBaseY - pt.value.coerceIn(0f, 1f) * (bottomBaseY - bottomPeakY)
                                            drawCircle(color = inCurveColor, radius = 3.5.dp.toPx(), center = Offset(px, py))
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

                                // Drag / Draw zones: Align shifts waveforms; Volume/Filter/Bass draws curves
                                Column(modifier = Modifier.fillMaxSize()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                            .pointerInput(fromSong.id, activeDurationMs, editMode) {
                                                if (editMode == StudioEditMode.ALIGN) {
                                                    detectHorizontalDragGestures { change, dragAmount ->
                                                        change.consume()
                                                        val msPerPx = (activeDurationMs / 0.72f) / size.width.coerceAtLeast(1)
                                                        useCustomCues = true
                                                        mixOutMs = (mixOutMs - dragAmount * msPerPx).coerceIn(0f, fromMaxMs.toFloat())
                                                    }
                                                } else {
                                                    detectTapGestures { pos ->
                                                        updateCurvePoint(true, pos.x, pos.y, size.width.toFloat(), size.height.toFloat())
                                                    }
                                                }
                                            }
                                            .pointerInput(fromSong.id, editMode) {
                                                if (editMode != StudioEditMode.ALIGN) {
                                                    detectDragGestures { change, _ ->
                                                        change.consume()
                                                        updateCurvePoint(true, change.position.x, change.position.y, size.width.toFloat(), size.height.toFloat())
                                                    }
                                                }
                                            }
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f)
                                            .pointerInput(toSong.id, activeDurationMs, editMode) {
                                                if (editMode == StudioEditMode.ALIGN) {
                                                    detectHorizontalDragGestures { change, dragAmount ->
                                                        change.consume()
                                                        val msPerPx = (activeDurationMs / 0.72f) / size.width.coerceAtLeast(1)
                                                        useCustomCues = true
                                                        cueInMs = (cueInMs - dragAmount * msPerPx).coerceIn(0f, toMaxMs.toFloat())
                                                    }
                                                } else {
                                                    detectTapGestures { pos ->
                                                        updateCurvePoint(false, pos.x, pos.y, size.width.toFloat(), size.height.toFloat())
                                                    }
                                                }
                                            }
                                            .pointerInput(toSong.id, editMode) {
                                                if (editMode != StudioEditMode.ALIGN) {
                                                    detectDragGestures { change, _ ->
                                                        change.consume()
                                                        updateCurvePoint(false, change.position.x, change.position.y, size.width.toFloat(), size.height.toFloat())
                                                    }
                                                }
                                            }
                                    )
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
                                            if (isPreviewPlaying) onStopPreview()
                                            else onPreviewToggle(currentOverride())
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
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )

                    // 5. Presets Section
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HorizontalDivider(
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        Text(
                            text = stringResource(R.string.transition_presets_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        HorizontalDivider(
                            modifier = Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                    }

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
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

                    Spacer(modifier = Modifier.height(6.dp))

                    // Curve Mode Selector & Quick Templates
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        item {
                            FilterChip(
                                selected = editMode == StudioEditMode.ALIGN,
                                onClick = { editMode = StudioEditMode.ALIGN },
                                label = { Text(stringResource(R.string.studio_mode_align)) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = editMode == StudioEditMode.VOLUME,
                                onClick = { editMode = StudioEditMode.VOLUME },
                                leadingIcon = if (curves.outVolume.isNotEmpty() || curves.inVolume.isNotEmpty()) {
                                    { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else null,
                                label = { Text(stringResource(R.string.studio_mode_volume)) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = editMode == StudioEditMode.FILTER,
                                onClick = { editMode = StudioEditMode.FILTER },
                                leadingIcon = if (curves.outFilter.isNotEmpty() || curves.inFilter.isNotEmpty()) {
                                    { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else null,
                                label = { Text(stringResource(R.string.studio_mode_filter)) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = editMode == StudioEditMode.BASS,
                                onClick = { editMode = StudioEditMode.BASS },
                                leadingIcon = if (curves.outBass.isNotEmpty() || curves.inBass.isNotEmpty()) {
                                    { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else null,
                                label = { Text(stringResource(R.string.studio_mode_bass)) }
                            )
                        }
                    }

                    AnimatedVisibility(visible = editMode != StudioEditMode.ALIGN) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            item {
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        val (outP, inP) = CustomTransitionCurves.stutterChop(8)
                                        curves = when (editMode) {
                                            StudioEditMode.VOLUME -> curves.copy(outVolume = outP, inVolume = inP)
                                            StudioEditMode.FILTER -> curves.copy(outFilter = outP, inFilter = inP)
                                            StudioEditMode.BASS -> curves.copy(outBass = outP, inBass = inP)
                                            StudioEditMode.ALIGN -> curves
                                        }
                                    },
                                    label = { Text(stringResource(R.string.curve_preset_chop)) }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        val (outP, inP) = CustomTransitionCurves.hardSwap()
                                        curves = when (editMode) {
                                            StudioEditMode.VOLUME -> curves.copy(outVolume = outP, inVolume = inP)
                                            StudioEditMode.FILTER -> curves.copy(outFilter = outP, inFilter = inP)
                                            StudioEditMode.BASS -> curves.copy(outBass = outP, inBass = inP)
                                            StudioEditMode.ALIGN -> curves
                                        }
                                    },
                                    label = { Text(stringResource(R.string.curve_preset_swap)) }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        val (outP, inP) = CustomTransitionCurves.smoothFade()
                                        curves = when (editMode) {
                                            StudioEditMode.VOLUME -> curves.copy(outVolume = outP, inVolume = inP)
                                            StudioEditMode.FILTER -> curves.copy(outFilter = outP, inFilter = inP)
                                            StudioEditMode.BASS -> curves.copy(outBass = outP, inBass = inP)
                                            StudioEditMode.ALIGN -> curves
                                        }
                                    },
                                    label = { Text(stringResource(R.string.curve_preset_fade)) }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        curves = when (editMode) {
                                            StudioEditMode.VOLUME -> curves.copy(outVolume = emptyList(), inVolume = emptyList())
                                            StudioEditMode.FILTER -> curves.copy(outFilter = emptyList(), inFilter = emptyList())
                                            StudioEditMode.BASS -> curves.copy(outBass = emptyList(), inBass = emptyList())
                                            StudioEditMode.ALIGN -> curves
                                        }
                                    },
                                    label = { Text(stringResource(R.string.curve_clear)) }
                                )
                            }
                        }
                    }

                    // 6. Bottom Expandable Volume & Cues Drawer
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { detailsExpanded = !detailsExpanded }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.transition_volume_cues_label),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (editMode != StudioEditMode.ALIGN) {
                                        stringResource(R.string.transition_draw_curve_hint)
                                    } else if (useCustomCues) {
                                        "${formatStudioTimeMs(mixOutMs.toLong())} → ${formatStudioTimeMs(cueInMs.toLong())}"
                                    } else {
                                        stringResource(R.string.transition_drag_hint)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Icon(
                                imageVector = if (detailsExpanded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                                contentDescription = stringResource(R.string.transition_custom_cues_label),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Spacer(modifier = Modifier.width(12.dp))

                            Text(
                                text = if (selectedTool != null || durationMsOverride != null || useCustomCues || !curves.isEmpty) {
                                    stringResource(R.string.transition_custom_label)
                                } else {
                                    stringResource(R.string.transition_auto)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        AnimatedVisibility(visible = detailsExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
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
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioTrackRow(
    song: Song,
    analysis: TrackAnalysis?,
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

        Column(horizontalAlignment = Alignment.End) {
            if (analysis != null && analysis.bpm.isFinite() && analysis.bpm > 0f) {
                Text(
                    text = "${analysis.bpm.roundToInt()} BPM",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
