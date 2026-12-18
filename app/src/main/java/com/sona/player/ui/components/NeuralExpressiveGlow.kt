package com.sona.player.ui.components

import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sona.player.ui.theme.LocalExpressiveAnimations
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal enum class NeuralGlowStyle {
    TAP_BLOOM,
    HORIZON_WAVES
}

internal fun neuralActivationEnvelope(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    if (p <= 0f || p >= 1f) return 0f
    return when {
        p < 0.16f -> {
            val u = p / 0.16f
            1f - (1f - u) * (1f - u) * (1f - u)
        }
        p < 0.68f -> {
            val holdU = (p - 0.16f) / 0.52f
            val base = 1f - 0.14f * holdU
            val swell = 1f - 0.10f * (0.5f - 0.5f * cos(holdU * 2f * PI.toFloat() * 2.5f))
            base * swell
        }
        else -> {
            val u = (p - 0.68f) / 0.32f
            val s = 1f - u * u * (3f - 2f * u)
            0.86f * s
        }
    }
}

internal fun neuralGlowColors(primary: Color, secondary: Color): List<Color> {
    val p = primary.copy(alpha = 1f)
    val s = secondary.copy(alpha = 1f)
    val luminousHighlight = lerp(lerp(p, s, 0.5f), Color.White, 0.35f).copy(alpha = 1f)
    val hueBridge = shiftHuePure(s, degrees = 45f, minSaturation = 0.55f, targetLightness = 0.72f)
    return listOf(p, luminousHighlight, s, hueBridge, p)
}

/**
 * Pure Kotlin RGB <-> HSL hue shifter so color math stays testable on the JVM without android.graphics.
 */
private fun shiftHuePure(
    color: Color,
    degrees: Float,
    minSaturation: Float,
    targetLightness: Float
): Color {
    val r = color.red.coerceIn(0f, 1f)
    val g = color.green.coerceIn(0f, 1f)
    val b = color.blue.coerceIn(0f, 1f)

    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC

    var h = when {
        delta <= 1e-5f -> 0f
        maxC == r -> 60f * (((g - b) / delta) % 6f)
        maxC == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }
    if (h < 0f) h += 360f

    val l = (maxC + minC) * 0.5f
    val s = if (delta <= 1e-5f) 0f else delta / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-5f)

    val newH = ((h + degrees) % 360f + 360f) % 360f
    val newS = max(s, minSaturation).coerceIn(0f, 1f)
    val newL = targetLightness.coerceIn(0f, 1f)

    val c = (1f - abs(2f * newL - 1f)) * newS
    val x = c * (1f - abs((newH / 60f) % 2f - 1f))
    val m = newL - c * 0.5f

    val (r1, g1, b1) = when {
        newH < 60f -> Triple(c, x, 0f)
        newH < 120f -> Triple(x, c, 0f)
        newH < 180f -> Triple(0f, c, x)
        newH < 240f -> Triple(0f, x, c)
        newH < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }

    return Color(
        red = (r1 + m).coerceIn(0f, 1f),
        green = (g1 + m).coerceIn(0f, 1f),
        blue = (b1 + m).coerceIn(0f, 1f),
        alpha = 1f
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NeuralExpressivePill(
    active: Boolean,
    burstKey: Any,
    primaryColor: Color,
    secondaryColor: Color,
    containerColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    working: Boolean = false,
    style: NeuralGlowStyle = NeuralGlowStyle.TAP_BLOOM,
    cornerRadius: Dp = 16.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val expressiveAnimations = LocalExpressiveAnimations.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var lastPressOffset by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Press) {
                lastPressOffset = interaction.pressPosition
            }
        }
    }

    val pressScale by animateFloatAsState(
        targetValue = if (expressiveAnimations && isPressed) 0.93f else 1f,
        animationSpec = spring(
            dampingRatio = 0.6f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "NeuralPillPressScale"
    )

    val workAlpha by animateFloatAsState(
        targetValue = if (expressiveAnimations && active && working) 1f else 0f,
        animationSpec = tween(durationMillis = 320),
        label = "NeuralPillWorkAlpha"
    )

    val waveProgress = remember { Animatable(1f) }
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(active, burstKey, style, expressiveAnimations) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        if (active && expressiveAnimations) {
            val durationMs = if (style == NeuralGlowStyle.TAP_BLOOM) 680 else 2400
            waveProgress.snapTo(0f)
            waveProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = durationMs, easing = LinearEasing)
            )
        } else {
            waveProgress.snapTo(1f)
        }
    }

    val activationProgress = waveProgress.value
    val activationEnv = if (expressiveAnimations) neuralActivationEnvelope(activationProgress) else 0f
    val env = max(activationEnv, workAlpha)
    var wavePhase by remember { mutableFloatStateOf(0f) }
    val shouldAnimateWave = expressiveAnimations && when (style) {
        NeuralGlowStyle.TAP_BLOOM -> workAlpha > 0.005f
        NeuralGlowStyle.HORIZON_WAVES -> env > 0.005f
    }
    LaunchedEffect(shouldAnimateWave, style) {
        if (!shouldAnimateWave) return@LaunchedEffect
        val durationScale = coroutineContext[MotionDurationScale]
        val cycleSec = if (style == NeuralGlowStyle.TAP_BLOOM) 1.7f else 2.4f
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                val scale = durationScale?.scaleFactor ?: 1f
                if (lastNanos != 0L && scale > 0f) {
                    val dtSec = ((frameNanos - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                    wavePhase = (wavePhase + dtSec / (cycleSec * scale)) % 1f
                }
                lastNanos = frameNanos
            }
        }
    }

    val glowColors = remember(primaryColor, secondaryColor) {
        neuralGlowColors(primaryColor, secondaryColor)
    }
    val glowPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            setStyle(Paint.Style.STROKE)
        }
    }
    val shape = RoundedCornerShape(cornerRadius)

    Surface(
        shape = shape,
        color = containerColor,
        modifier = modifier.graphicsLayer {
            scaleX = pressScale
            scaleY = pressScale
        }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxHeight()
                .clip(shape)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true, color = primaryColor),
                    role = Role.Button,
                    onClick = onClick,
                    onLongClick = onLongClick
                )
                .drawWithContent {
                    when (style) {
                        NeuralGlowStyle.TAP_BLOOM -> drawTapBloomGlow(
                            activationProgress = activationProgress,
                            workAlpha = workAlpha,
                            wavePhase = wavePhase,
                            lastPressOffset = lastPressOffset,
                            glowColors = glowColors,
                            glowPaint = glowPaint,
                            cornerRadius = cornerRadius
                        )
                        NeuralGlowStyle.HORIZON_WAVES -> drawHorizonWaveGlow(
                            env = env,
                            wavePhase = wavePhase,
                            lastPressOffset = lastPressOffset,
                            glowColors = glowColors,
                            cornerRadius = cornerRadius
                        )
                    }
                },
            content = content
        )
    }
}

private fun ContentDrawScope.drawTapBloomGlow(
    activationProgress: Float,
    workAlpha: Float,
    wavePhase: Float,
    lastPressOffset: Offset?,
    glowColors: List<Color>,
    glowPaint: Paint,
    cornerRadius: Dp
) {
    val p = activationProgress.coerceIn(0f, 1f)
    val bloomCurve = sin(p * PI.toFloat())
    val breath = 0.55f + 0.45f * (0.5f + 0.5f * sin(wavePhase * 2f * PI.toFloat()))
    val edgeAlpha = max(bloomCurve, workAlpha * breath)

    if (bloomCurve > 0.005f) {
        val tapCenter = lastPressOffset ?: center
        val rFrac = 1f - (1f - p) * (1f - p)
        val bloomRadius = max(1f, size.maxDimension * (0.12f + 1.15f * rFrac))
        val flashAlpha = (1f - p) * 0.65f
        drawRect(
            brush = Brush.radialGradient(
                0.0f to Color.White.copy(alpha = flashAlpha),
                0.32f to glowColors[1].copy(alpha = flashAlpha * 0.85f),
                0.68f to glowColors[0].copy(alpha = flashAlpha * 0.40f),
                1.0f to Color.Transparent,
                center = tapCenter,
                radius = bloomRadius
            )
        )
    }

    if (edgeAlpha > 0.005f) {
        val cr = cornerRadius.toPx()
        drawIntoCanvas { canvas ->
            // Pass 1: wide velvety colored inner aura
            glowPaint.strokeWidth = 9.dp.toPx()
            glowPaint.shader = LinearGradient(
                0f, 0f, size.width, size.height,
                intArrayOf(glowColors[0].toArgb(), glowColors[1].toArgb(), glowColors[3].toArgb()),
                null,
                Shader.TileMode.CLAMP
            )
            glowPaint.maskFilter = BlurMaskFilter(11.dp.toPx().coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
            glowPaint.alpha = (edgeAlpha * 235f).toInt().coerceIn(0, 255)
            canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, cr, cr, glowPaint)

            // Pass 2: tight luminous white-hot inner edge
            glowPaint.strokeWidth = 3.dp.toPx()
            glowPaint.shader = LinearGradient(
                0f, 0f, size.width, size.height,
                intArrayOf(Color.White.toArgb(), glowColors[1].toArgb(), Color.White.toArgb()),
                null,
                Shader.TileMode.CLAMP
            )
            glowPaint.maskFilter = BlurMaskFilter(4.5.dp.toPx().coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
            glowPaint.alpha = (edgeAlpha * 215f).toInt().coerceIn(0, 255)
            canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, cr, cr, glowPaint)
        }
    }

    drawContent()

    if (edgeAlpha > 0.005f) {
        val strokePx = 1.25.dp.toPx()
        val inset = strokePx * 0.5f
        val cr = (cornerRadius.toPx() - inset).coerceAtLeast(0f)
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color.White, glowColors[1], Color.White)
            ),
            topLeft = Offset(inset, inset),
            size = Size(
                width = (size.width - strokePx).coerceAtLeast(0f),
                height = (size.height - strokePx).coerceAtLeast(0f)
            ),
            cornerRadius = CornerRadius(cr, cr),
            alpha = 0.65f * edgeAlpha,
            style = Stroke(width = strokePx)
        )
    }
}

private fun ContentDrawScope.drawHorizonWaveGlow(
    env: Float,
    wavePhase: Float,
    lastPressOffset: Offset?,
    glowColors: List<Color>,
    cornerRadius: Dp
) {
    if (env > 0.005f) {
        // 1. Deep bottom ambient aura
        drawRect(
            brush = Brush.verticalGradient(
                0.0f to Color.Transparent,
                0.36f to Color.Transparent,
                0.72f to glowColors[2].copy(alpha = 0.42f * env),
                1.0f to glowColors[0].copy(alpha = 0.72f * env)
            )
        )

        // 2. Curving corner lobes undulating gently along the bottom rounded edges
        val w1 = sin(wavePhase * 2f * PI.toFloat() * 2f)
        val w2 = sin(wavePhase * 2f * PI.toFloat() * 2f + 1.8f)
        val w3 = sin(wavePhase * 2f * PI.toFloat() * 2f + 0.7f)
        val lobeRadius = max(1f, size.width * 0.56f)
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    glowColors[3].copy(alpha = (0.48f + 0.14f * (0.5f + 0.5f * w1)) * env),
                    glowColors[0].copy(alpha = 0.20f * env),
                    Color.Transparent
                ),
                center = Offset(
                    x = size.width * (0.08f + 0.12f * (0.5f + 0.5f * w1)),
                    y = size.height * (1.08f - 0.16f * (0.5f + 0.5f * w1))
                ),
                radius = lobeRadius
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    glowColors[0].copy(alpha = (0.48f + 0.14f * (0.5f + 0.5f * w2)) * env),
                    glowColors[2].copy(alpha = 0.20f * env),
                    Color.Transparent
                ),
                center = Offset(
                    x = size.width * (0.92f - 0.12f * (0.5f + 0.5f * w2)),
                    y = size.height * (1.08f - 0.16f * (0.5f + 0.5f * w2))
                ),
                radius = lobeRadius
            )
        )

        // 3. Gently swaying bright horizontal horizon core along the bottom arc
        val tapX = (lastPressOffset?.x ?: center.x).coerceIn(0f, size.width)
        val startSign = if (tapX <= center.x) -1f else 1f
        val coreX = center.x + startSign * cos(wavePhase * 2f * PI.toFloat()) * (size.width * 0.24f)
        val coreRadius = max(1f, size.height * 1.15f)
        scale(
            scaleX = 1.65f,
            scaleY = 0.42f + 0.14f * (0.5f + 0.5f * w3),
            pivot = Offset(coreX, size.height)
        ) {
            drawRect(
                brush = Brush.radialGradient(
                    0.0f to Color.White.copy(alpha = 0.90f * env),
                    0.35f to glowColors[1].copy(alpha = 0.75f * env),
                    0.70f to glowColors[0].copy(alpha = 0.32f * env),
                    1.0f to Color.Transparent,
                    center = Offset(coreX, size.height * 1.02f),
                    radius = coreRadius
                )
            )
        }
    }

    drawContent()

    if (env > 0.005f) {
        // 4. Soft bottom inner lip gleam
        val strokePx = 1.5.dp.toPx()
        val inset = strokePx * 0.5f
        val cr = (cornerRadius.toPx() - inset).coerceAtLeast(0f)
        drawRoundRect(
            brush = Brush.verticalGradient(
                0.45f to Color.Transparent,
                0.82f to glowColors[1].copy(alpha = 0.55f * env),
                1.0f to Color.White.copy(alpha = 0.85f * env)
            ),
            topLeft = Offset(inset, inset),
            size = Size(
                width = (size.width - strokePx).coerceAtLeast(0f),
                height = (size.height - strokePx).coerceAtLeast(0f)
            ),
            cornerRadius = CornerRadius(cr, cr),
            style = Stroke(width = strokePx)
        )
    }
}
