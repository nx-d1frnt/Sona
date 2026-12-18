package com.sona.player.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.sona.player.automix.AutomixTransitionState
import com.sona.player.data.model.Song
import com.sona.player.ui.theme.LocalExpressiveAnimations
import com.sona.player.ui.theme.SonaMotion
import com.sona.player.ui.theme.rememberArtworkPalette
import kotlin.math.abs

@Composable
fun MiniPlayer(
    song: Song?,
    isPlaying: Boolean,
    progress: Float,
    onPlayPauseClick: () -> Unit,
    onNextClick: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onPreviousClick: (() -> Unit)? = null,
    automixState: AutomixTransitionState? = null
) {
    val expressiveAnimations = LocalExpressiveAnimations.current
    AnimatedVisibility(
        visible = song != null,
        enter = slideInVertically(
            animationSpec = SonaMotion.defaultSpatial(expressiveAnimations),
            initialOffsetY = { it }
        ) + fadeIn(tween(180)),
        exit = slideOutVertically(
            animationSpec = SonaMotion.fastSpatial(false),
            targetOffsetY = { it }
        ) + fadeOut(tween(140)),
        modifier = modifier
    ) {
        if (song == null) return@AnimatedVisibility

        val palette = rememberArtworkPalette(song.albumArtUri)
        val targetSong = automixState?.let { it.transitionTargetSong ?: it.nextMatchedSong }
        val targetPalette = rememberArtworkPalette(targetSong?.albumArtUri)

        val progressMotion = rememberAutomixProgressMotion(
            progress = progress,
            primaryColor = palette.primaryAccent,
            isTransitioning = automixState?.isTransitioning == true,
            targetSongId = targetSong?.id
        )

        val density = LocalDensity.current
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(
                containerColor = palette.surfaceContainerTint
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .pointerInput(song.id) {
                    var totalDx = 0f
                    var totalDy = 0f
                    var handled = false
                    val upThreshold = with(density) { 48.dp.toPx() }
                    val horizThreshold = with(density) { 64.dp.toPx() }
                    detectDragGestures(
                        onDragStart = {
                            totalDx = 0f
                            totalDy = 0f
                            handled = false
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            totalDx += dragAmount.x
                            totalDy += dragAmount.y
                        },
                        onDragEnd = {
                            if (handled) return@detectDragGestures
                            if (totalDy < -upThreshold && abs(totalDy) > abs(totalDx)) {
                                handled = true
                                onClick()
                            } else if (abs(totalDx) > horizThreshold && abs(totalDx) > abs(totalDy)) {
                                handled = true
                                if (totalDx < 0f) onNextClick() else onPreviousClick?.invoke()
                            }
                        }
                    )
                }
                .clickable(onClick = onClick)
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        if (song.albumArtUri != null) {
                            AsyncImage(
                                model = song.albumArtUri,
                                contentDescription = androidx.compose.ui.res.stringResource(com.sona.player.R.string.content_desc_album_art),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(48.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = palette.onPrimaryContainer,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    AnimatedContent(
                        targetState = song,
                        contentKey = { it.id },
                        transitionSpec = {
                            if (expressiveAnimations) {
                                (fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 4 })
                                    .togetherWith(fadeOut(tween(130)))
                            } else {
                                fadeIn(tween(150)).togetherWith(fadeOut(tween(120)))
                            }
                        },
                        label = "MiniPlayerTrackText",
                        modifier = Modifier.weight(1f)
                    ) { targetSongItem ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = targetSongItem.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = targetSongItem.artist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    FilledIconButton(
                        onClick = onPlayPauseClick,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = palette.primaryAccent,
                            contentColor = palette.onPrimaryAccent
                        ),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = androidx.compose.ui.res.stringResource(if (isPlaying) com.sona.player.R.string.action_pause else com.sona.player.R.string.action_play)
                        )
                    }

                    IconButton(onClick = onNextClick) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = androidx.compose.ui.res.stringResource(com.sona.player.R.string.action_next_track)
                        )
                    }
                }

                val mixProgress by animateFloatAsState(
                    targetValue = if (automixState?.isTransitioning == true) {
                        automixState.transitionProgress.coerceIn(0f, 1f)
                    } else 0f,
                    animationSpec = spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow),
                    label = "MiniMixProgress"
                )
                val incomingColor = if (automixState?.isTransitioning == true && targetSong != null) targetPalette.primaryAccent else palette.primaryAccent
                val startColor by animateColorAsState(
                    targetValue = lerp(progressMotion.outgoingColor, incomingColor, mixProgress),
                    animationSpec = spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow),
                    label = "MiniMixStart"
                )
                val endColor by animateColorAsState(
                    targetValue = incomingColor,
                    animationSpec = spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow),
                    label = "MiniMixEnd"
                )
                Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    val radius = CornerRadius(size.height / 2f)
                    drawRoundRect(palette.primaryContainer.copy(alpha = 0.5f), cornerRadius = radius)
                    val activeWidth = size.width * progressMotion.progress.value.coerceIn(0f, 1f)
                    if (activeWidth > 0f) {
                        drawRoundRect(
                            brush = Brush.horizontalGradient(listOf(startColor, endColor), endX = activeWidth),
                            topLeft = Offset.Zero,
                            size = Size(activeWidth, size.height),
                            cornerRadius = radius
                        )
                    }
                }
            }
        }
    }
}
