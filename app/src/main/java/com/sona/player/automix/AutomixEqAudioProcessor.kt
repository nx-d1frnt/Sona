package com.sona.player.automix

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Stereo DJ DSP engine for Sona's Automix:
 * Tempo changes are handled separately by ExoPlayer's pitch-preserving Sonic processor.
 * - 2-Pole State-Variable Sub-Bass Isolator (< 240 Hz, 12 dB/oct) for tight DJ Bass Swaps.
 * - Exponential 2-Pole Low-Pass Filter Sweep (15 kHz -> 240 Hz) for warm "underwater" outro tails.
 * - High-Pass Tension Riser Sweep (< 650 Hz) for energy-lift drop transitions.
 * - Stereo Ping-Pong Dub Echo / Delay Wash (tempo-synced feedback loop) for atmospheric transitions.
 */
@OptIn(UnstableApi::class)
class AutomixEqAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var isDspActive: Boolean = false

    // 0.0f = full bass (no cut), 0.96f = deep 2-pole DJ isolator bass kill (-26 dB below 240 Hz)
    @Volatile
    private var targetBassCut: Float = 0f

    // Low-pass cutoff frequency in Hz (20000 Hz = open, 80 Hz = deep underwater filter sweep)
    @Volatile
    private var targetLpfCutoffHz: Float = 20000f

    @Volatile
    private var targetLpfQ: Float = 0.7071f

    // High-pass cut amount (0.0f = off, 0.90f = crisp DJ high-pass tension riser)
    @Volatile
    private var targetHighPassMix: Float = 0f

    @Volatile
    private var targetHpfQ: Float = 0.7071f

    // High-shelf cut amount (0.0f = off, 0.85f = warm -15 dB air roll-off)
    @Volatile
    private var targetHighCut: Float = 0f

    // Stereo ping-pong dub echo wet mix (0.0f = dry, 0.42f = lush rhythmic echo tail)
    @Volatile
    private var targetEchoMix: Float = 0f

    @Volatile
    private var targetEchoFeedback: Float = 0.38f

    // Target vocal band ducking (0.0f = off, up to 0.70f = ~12 dB cut in vocal presence 800-3500 Hz)
    @Volatile
    private var targetVocalDuck: Float = 0f

    @Volatile
    private var targetCrossfadeGain: Float = 1f

    @Volatile
    private var targetBrakeActive: Boolean = false

    @Volatile
    private var targetBrakeRate: Float = 1f

    @Volatile
    private var targetLoopDivisor: Int = 0

    @Volatile
    private var resetRequested = false

    @Volatile
    private var crossfadeSnapRequested = false

    private data class Normalization(val gain: Float, val rampMs: Long)
    @Volatile private var normalization = Normalization(1f, 0L)
    @Volatile private var targetEchoDelayMs = 320f
    @Volatile private var targetDryMix = 1f
    @Volatile private var targetEchoFeed = 1f
    @Volatile private var echoOutActive = false
    private var currentDryMix = 1f
    private var currentEchoFeed = 1f
    private var currentNormalizationGain = 1f
    private var appliedNormalization: Normalization? = null
    private var normalizationFramesRemaining = 0L
    private var normalizationStep = 0f
    private var limiterGain = 1f
    private var echoTailPending = false
    private var generatingTail = false
    private val frameOutput = FloatArray(2)

    fun setNormalizationGain(gain: Float, rampMs: Long = 1500L) {
        val safe = gain.takeIf { it.isFinite() }?.coerceIn(0.1f, 2f) ?: 1f
        if (safe != normalization.gain) normalization = Normalization(safe, rampMs.coerceAtLeast(0L))
    }

    fun configureEcho(delayMs: Float) {
        targetEchoDelayMs = delayMs.takeIf { it.isFinite() }?.coerceIn(100f, 1000f) ?: 320f
    }

    fun setCrossfadeGain(gain: Float, immediate: Boolean = false) {
        val safe = gain.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
        targetCrossfadeGain = safe
        if (immediate) crossfadeSnapRequested = true
        if (safe < 0.999f) isDspActive = true
    }

    /** Overrides bass-cut and/or filter sweeps from user-drawn transition automation curves. */
    fun applyCustomCurveOverrides(bass: Float?, filter: Float?, hasCustomVolume: Boolean = false) {
        if (hasCustomVolume) {
            targetDryMix = 1f
            targetBrakeActive = false
            targetBrakeRate = 1f
            targetLoopDivisor = 0
            echoOutActive = false
        }
        if (bass != null && bass.isFinite()) {
            val cut = ((1f - bass.coerceIn(0f, 1f)) * 0.96f)
            targetBassCut = cut
            if (cut > 0.01f) isDspActive = true
        }
        if (filter != null && filter.isFinite()) {
            val f = filter.coerceIn(0f, 1f)
            when {
                f < 0.45f -> {
                    val norm = f / 0.45f
                    targetLpfCutoffHz = (220f * (20000f / 220f).pow(norm)).coerceIn(220f, 20000f)
                    targetLpfQ = 1.15f
                    targetHighPassMix = 0f
                    targetHpfQ = 0.7071f
                    isDspActive = true
                }
                f > 0.55f -> {
                    val norm = (f - 0.55f) / 0.45f
                    targetHighPassMix = (norm * 0.90f).coerceIn(0f, 0.90f)
                    targetHpfQ = 1.15f
                    targetLpfCutoffHz = 20000f
                    targetLpfQ = 0.7071f
                    isDspActive = true
                }
                else -> {
                    targetLpfCutoffHz = 20000f
                    targetLpfQ = 0.7071f
                    targetHighPassMix = 0f
                    targetHpfQ = 0.7071f
                }
            }
        }
    }

    private var currentBassCut: Float = 0f
    private var currentLpfCutoffHz: Float = 20000f
    private var currentLpfLogHz: Float = ln(20000f)
    private var currentLpfQ: Float = 0.7071f
    private var currentHpfMix: Float = 0f
    private var currentHpfQ: Float = 0.7071f
    private var currentHighCut: Float = 0f
    private var currentEchoMix: Float = 0f
    private var currentEchoFeedback: Float = 0.38f
    private var currentVocalDuck: Float = 0f
    private var currentCrossfadeGain: Float = 1f
    private var processedFrames: Long = 0L

    private class Biquad {
        var b0 = 1f; var b1 = 0f; var b2 = 0f; var a1 = 0f; var a2 = 0f
        private val z1 = FloatArray(2)
        private val z2 = FloatArray(2)

        fun setUnity() {
            b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f
        }

        fun resetState() {
            z1[0] = 0f; z1[1] = 0f
            z2[0] = 0f; z2[1] = 0f
        }

        fun setLowPass(sampleRate: Float, cutoffHz: Float, q: Float) {
            val w0 = 2.0 * PI * cutoffHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = ((1.0 - cosW0) * 0.5 / a0).toFloat()
            b1 = ((1.0 - cosW0) / a0).toFloat()
            b2 = b0
            a1 = (-2.0 * cosW0 / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun setHighPass(sampleRate: Float, cutoffHz: Float, q: Float = 0.7071f) {
            val w0 = 2.0 * PI * cutoffHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = ((1.0 + cosW0) * 0.5 / a0).toFloat()
            b1 = (-(1.0 + cosW0) / a0).toFloat()
            b2 = b0
            a1 = (-2.0 * cosW0 / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun setLowShelf(sampleRate: Float, freqHz: Float, gainDb: Float) {
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freqHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / 2.0 * sqrt(2.0)
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
            b0 = (a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha) / a0).toFloat()
            b1 = (2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0) / a0).toFloat()
            b2 = (a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0).toFloat()
            a1 = (-2.0 * ((a - 1.0) + (a + 1.0) * cosW0) / a0).toFloat()
            a2 = (((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0).toFloat()
        }

        fun setPeaking(sampleRate: Float, freqHz: Float, q: Float, gainDb: Float) {
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freqHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha / a
            b0 = ((1.0 + alpha * a) / a0).toFloat()
            b1 = (-2.0 * cosW0 / a0).toFloat()
            b2 = ((1.0 - alpha * a) / a0).toFloat()
            a1 = (-2.0 * cosW0 / a0).toFloat()
            a2 = ((1.0 - alpha / a) / a0).toFloat()
        }

        fun setHighShelf(sampleRate: Float, freqHz: Float, gainDb: Float) {
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freqHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / 2.0 * sqrt(2.0)
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
            b0 = (a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha) / a0).toFloat()
            b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0) / a0).toFloat()
            b2 = (a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0).toFloat()
            a1 = (2.0 * ((a - 1.0) - (a + 1.0) * cosW0) / a0).toFloat()
            a2 = (((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0).toFloat()
        }

        fun process(ch: Int, x: Float): Float {
            val y = b0 * x + z1[ch]
            z1[ch] = b1 * x - a1 * y + z2[ch]
            z2[ch] = b2 * x - a2 * y
            return y
        }
    }

    private val lpfBiquad = Biquad()
    private val bassBiquad = Biquad()
    private val vocalBiquad = Biquad()
    private val hpfBiquad = Biquad()
    private val highShelfBiquad = Biquad()

    // Sized on the audio thread for up to 1 second of tempo-synced delay at the actual rate.
    private var delayFrames = 16384
    private var delayMask = delayFrames - 1
    private var echoBufferL = FloatArray(delayFrames)
    private var echoBufferR = FloatArray(delayFrames)
    private var echoWritePos: Int = 0
    private var echoLpL: Float = 0f
    private var echoLpR: Float = 0f
    private var echoHpL: Float = 0f
    private var echoHpR: Float = 0f
    private var echoHpPrevInL: Float = 0f
    private var echoHpPrevInR: Float = 0f

    // Varispeed / beat-roll ring buffer (up to ~2.1s at sampleRate)
    private var brakeFrames = 131072
    private var brakeMask = brakeFrames - 1
    private var brakeBufferL = FloatArray(brakeFrames)
    private var brakeBufferR = FloatArray(brakeFrames)
    private var brakeWritePos: Int = 0
    private var brakeReadPos: Double = 0.0
    private var brakeActive: Boolean = false
    private var currentBrakeRate: Float = 1f
    private var loopActive: Boolean = false
    private var loopStartPos: Int = 0
    private var loopOffset: Int = 0
    private var loopLength: Int = 0
    private var loopDivisor: Int = 0
    private var loopExitRemaining: Int = 0
    private var loopExitTotal: Int = 0

    /**
     * Updates the outgoing track's DSP parameters at normalized transition progress [0..1]
     * according to the automatically selected [AutomixTransitionTool].
     */
    fun updateOutgoingEq(
        progress: Float,
        tool: AutomixTransitionTool = AutomixTransitionTool.BASS_SWAP_DROP,
        vocalDucking: Boolean = false,
        vocalDuckAmount: Float? = null
    ) {
        val t = progress.coerceIn(0f, 1f)
        targetDryMix = 1f
        targetEchoFeed = 1f
        echoOutActive = tool == AutomixTransitionTool.ECHO_OUT || tool == AutomixTransitionTool.DOWNBEAT_DROP_CUT
        targetLpfQ = if (tool == AutomixTransitionTool.FILTER_ECHO_WASH) 1.45f else 0.7071f
        targetHpfQ = if (tool == AutomixTransitionTool.HIGH_PASS_RISER_SLAM || tool == AutomixTransitionTool.BEAT_ROLL_DROP) 1.45f else 0.7071f
        targetHighCut = 0f
        targetBrakeActive = false
        targetBrakeRate = 1f
        targetLoopDivisor = 0
        targetEchoFeedback = when (tool) {
            AutomixTransitionTool.ECHO_OUT, AutomixTransitionTool.DOWNBEAT_DROP_CUT -> 0.52f
            AutomixTransitionTool.FILTER_ECHO_WASH -> 0.44f
            AutomixTransitionTool.HIGH_PASS_RISER_SLAM,
            AutomixTransitionTool.HALF_DOUBLE_TIME_BRIDGE,
            AutomixTransitionTool.BEAT_ROLL_DROP -> 0.38f
            else -> 0.28f
        }

        targetVocalDuck = when {
            vocalDuckAmount != null -> vocalDuckAmount.coerceIn(0f, 0.70f)
            vocalDucking -> when {
                t < 0.15f -> (t / 0.15f) * 0.65f
                t < 0.70f -> 0.65f
                else -> 0.65f * ((1f - t) / 0.30f).coerceIn(0f, 1f)
            }
            else -> 0f
        }

        when (tool) {
            AutomixTransitionTool.VOCAL_HANDOFF, AutomixTransitionTool.BEAT_CUT -> {
                // Whole-track level envelopes preserve vocal timbre; no stems or deep filter sweep.
                targetBassCut = 0f
                targetHighPassMix = 0f
                targetLpfCutoffHz = 20000f
                targetEchoMix = 0f
            }
            AutomixTransitionTool.ECHO_OUT -> {
                targetBassCut = 0f
                targetHighPassMix = 0f
                targetLpfCutoffHz = 20000f
                targetDryMix = (1f - t / 0.40f).coerceIn(0f, 1f)
                targetEchoFeed = targetDryMix
                targetEchoMix = when {
                    t < 0.20f -> t / 0.20f * 0.60f
                    t < 0.55f -> 0.60f
                    else -> 0.60f * ((1f - t) / 0.45f).coerceIn(0f, 1f).pow(2)
                }
            }
            AutomixTransitionTool.DOWNBEAT_DROP_CUT -> {
                targetBassCut = 0f
                targetHighPassMix = 0f
                targetLpfCutoffHz = 20000f
                targetDryMix = if (t < 0.35f) 1f else (1f - (t - 0.35f) / 0.17f).coerceIn(0f, 1f)
                targetEchoFeed = targetDryMix
                targetEchoMix = when {
                    t < 0.25f -> 0f
                    t < 0.55f -> 0.50f
                    else -> 0.50f * ((1f - t) / 0.45f).coerceIn(0f, 1f).pow(2)
                }
            }
            AutomixTransitionTool.BEAT_ROLL_DROP -> {
                targetLoopDivisor = when {
                    t < 0.18f -> 0
                    t < 0.32f -> 1
                    t < 0.42f -> 2
                    t < 0.52f -> 4
                    else -> 0
                }
                targetDryMix = if (t < 0.52f) 1f else (1f - (t - 0.52f) / 0.10f).coerceIn(0f, 1f)
                targetEchoFeed = targetDryMix
                targetBassCut = (t / 0.45f).coerceIn(0f, 0.92f)
                targetHighPassMix = if (t < 0.15f) 0f else ((t - 0.15f) / 0.45f * 0.90f).coerceIn(0f, 0.90f)
                targetLpfCutoffHz = 20000f
                targetEchoMix = if (t > 0.30f) 0.32f else 0f
            }
            AutomixTransitionTool.HIGH_PASS_RISER_SLAM -> {
                // Sweeps outgoing track upward into an airy High-Pass Riser + Stereo Echo before the Beat Drop!
                targetBassCut = (t / 0.42f).coerceIn(0f, 0.96f)
                targetHighPassMix = when {
                    t < 0.15f -> 0f
                    else -> ((t - 0.15f) / 0.65f * 0.90f).coerceIn(0f, 0.90f)
                }
                targetLpfCutoffHz = if (t < 0.65f) 18000f else {
                    val frac = ((t - 0.65f) / 0.35f).coerceIn(0f, 1f)
                    (14000.0 * (800.0 / 14000.0).pow(frac.toDouble())).toFloat()
                }
                targetEchoMix = when {
                    t < 0.25f -> 0f
                    t < 0.65f -> ((t - 0.25f) / 0.40f) * 0.36f
                    else -> 0.36f
                }
            }

            AutomixTransitionTool.FILTER_ECHO_WASH -> {
                // Deep Resonant Low-Pass Sweep + Lush Stereo Ping-Pong Dub Echo tail
                targetBassCut = when {
                    t < 0.35f -> 0f
                    t < 0.56f -> ((t - 0.35f) / 0.21f) * 0.94f
                    else -> 0.94f
                }
                targetLpfCutoffHz = when {
                    t < 0.25f -> 18000f
                    else -> {
                        val frac = ((t - 0.25f) / 0.75f).coerceIn(0f, 1f)
                        (14000.0 * (240.0 / 14000.0).pow(frac.toDouble())).toFloat()
                    }
                }
                targetHighPassMix = 0f
                targetEchoMix = when {
                    t < 0.20f -> 0f
                    t < 0.55f -> ((t - 0.20f) / 0.35f) * 0.42f
                    else -> 0.42f
                }
            }

            AutomixTransitionTool.HALF_DOUBLE_TIME_BRIDGE -> {
                // Mid-focused band isolator + rhythmic stereo delay to lock 0.5x/2x grooves
                targetBassCut = when {
                    t < 0.40f -> 0f
                    t < 0.54f -> ((t - 0.40f) / 0.14f) * 0.94f
                    else -> 0.94f
                }
                targetHighPassMix = if (t < 0.35f) 0f else ((t - 0.35f) / 0.65f * 0.55f).coerceIn(0f, 0.55f)
                targetLpfCutoffHz = if (t < 0.42f) 18000f else {
                    val frac = ((t - 0.42f) / 0.58f).coerceIn(0f, 1f)
                    (14000.0 * (380.0 / 14000.0).pow(frac.toDouble())).toFloat()
                }
                targetEchoMix = if (t < 0.30f) 0f else 0.28f
            }

            AutomixTransitionTool.SILKY_WARM_ISOLATOR -> {
                // Staggered 3-band isolator morph: bass out, then air/highs out with gentle LPF
                targetBassCut = when {
                    t < 0.32f -> 0f
                    t < 0.66f -> ((t - 0.32f) / 0.34f) * 0.90f
                    else -> 0.90f
                }
                targetHighCut = when {
                    t < 0.55f -> 0f
                    t < 0.95f -> ((t - 0.55f) / 0.40f) * 0.85f
                    else -> 0.85f
                }
                targetLpfCutoffHz = when {
                    t < 0.45f -> 18000f
                    else -> {
                        val frac = ((t - 0.45f) / 0.55f).coerceIn(0f, 1f)
                        (18000.0 * (600.0 / 18000.0).pow(frac.toDouble())).toFloat()
                    }
                }
                targetHighPassMix = 0f
                targetEchoMix = 0.10f * t
            }

            AutomixTransitionTool.BASS_SWAP_DROP -> {
                // Classic Club Bass Swap at t=0.42..0.54 + Exponential LPF Sweep (15kHz -> 260Hz)
                targetBassCut = when {
                    t < 0.42f -> 0f
                    t < 0.54f -> ((t - 0.42f) / 0.12f) * 0.95f
                    else -> 0.95f
                }.coerceIn(0f, 0.96f)

                targetLpfCutoffHz = when {
                    t < 0.38f -> 18000f
                    else -> {
                        val frac = ((t - 0.38f) / 0.62f).coerceIn(0f, 1f)
                        (15000.0 * (260.0 / 15000.0).pow(frac.toDouble())).toFloat().coerceIn(260f, 18000f)
                    }
                }
                targetHighPassMix = 0f
                targetEchoMix = if (t > 0.45f) 0.16f else 0f
            }

            AutomixTransitionTool.VINYL_BRAKE -> {
                // Outgoing track: DSP varispeed turntable deceleration & steep LPF sweep down to 120 Hz
                if (t >= 0.58f) {
                    targetBrakeActive = true
                    val brakeFrac = ((t - 0.58f) / 0.42f).coerceIn(0f, 1f)
                    targetBrakeRate = (1f - brakeFrac).pow(1.4f).coerceIn(0.02f, 1f)
                } else {
                    targetBrakeActive = false
                    targetBrakeRate = 1f
                }
                targetBassCut = when {
                    t < 0.50f -> 0f
                    t < 0.75f -> ((t - 0.50f) / 0.25f) * 0.85f
                    else -> 0.85f
                }
                targetLpfCutoffHz = when {
                    t < 0.55f -> 18000f
                    else -> {
                        val frac = ((t - 0.55f) / 0.45f).coerceIn(0f, 1f)
                        (18000.0 * (120.0 / 18000.0).pow(frac.toDouble())).toFloat().coerceIn(120f, 18000f)
                    }
                }
                targetHighPassMix = 0f
                targetEchoMix = if (t > 0.60f) 0.18f * ((t - 0.60f) / 0.40f) else 0f
            }
        }

        isDspActive = true
    }

    /**
     * Updates the incoming track's DSP parameters at normalized transition progress [0..1]
     * according to the automatically selected [AutomixTransitionTool].
     */
    fun updateIncomingEq(
        progress: Float,
        tool: AutomixTransitionTool = AutomixTransitionTool.BASS_SWAP_DROP,
        vocalDuckAmount: Float = 0f
    ) {
        val t = progress.coerceIn(0f, 1f)
        targetEchoMix = 0f
        targetDryMix = 1f
        targetEchoFeed = 1f
        echoOutActive = false
        targetLpfQ = 0.7071f
        targetHpfQ = 0.7071f
        targetHighCut = 0f
        targetBrakeActive = false
        targetBrakeRate = 1f
        targetLoopDivisor = 0
        targetVocalDuck = vocalDuckAmount.coerceIn(0f, 0.45f)

        when (tool) {
            AutomixTransitionTool.VOCAL_HANDOFF, AutomixTransitionTool.BEAT_CUT,
            AutomixTransitionTool.ECHO_OUT, AutomixTransitionTool.DOWNBEAT_DROP_CUT -> {
                targetBassCut = 0f
                targetHighPassMix = 0f
                targetLpfCutoffHz = 20000f
            }
            AutomixTransitionTool.HIGH_PASS_RISER_SLAM, AutomixTransitionTool.BEAT_ROLL_DROP -> {
                val holdUntil = if (tool == AutomixTransitionTool.BEAT_ROLL_DROP) 0.48f else 0.46f
                // Holds bass back until drop, then SLAMS 100% full sub-bass & kick in over 0.06t!
                targetBassCut = when {
                    t < holdUntil -> 0.96f
                    t < holdUntil + 0.06f -> 0.96f * (1f - ((t - holdUntil) / 0.06f))
                    else -> 0f
                }
                targetHighPassMix = when {
                    t < 0.44f -> (1f - (t / 0.44f)) * 0.55f
                    else -> 0f
                }
                targetLpfCutoffHz = 20000f
            }

            AutomixTransitionTool.SILKY_WARM_ISOLATOR -> {
                // Staggered warm entry: highs/air open first, then bass swaps in
                targetHighCut = when {
                    t < 0.30f -> (1f - (t / 0.30f)) * 0.85f
                    else -> 0f
                }
                targetBassCut = when {
                    t < 0.32f -> 0.90f
                    t < 0.66f -> 0.90f * (1f - ((t - 0.32f) / 0.34f))
                    else -> 0f
                }
                targetHighPassMix = when {
                    t < 0.30f -> (1f - (t / 0.30f)) * 0.45f
                    else -> 0f
                }
                targetLpfCutoffHz = if (t < 0.25f) {
                    (3000.0 * (18000.0 / 3000.0).pow((t / 0.25f).toDouble())).toFloat()
                } else 20000f
            }

            AutomixTransitionTool.VINYL_BRAKE -> {
                // Incoming track enters clean, bass cut eases in gently before brake point, full power on drop!
                targetBassCut = when {
                    t < 0.55f -> 0.75f * (1f - (t / 0.55f))
                    else -> 0f
                }
                targetHighPassMix = 0f
                targetLpfCutoffHz = 20000f
            }

            else -> {
                // Phase 1 (0.0 .. 0.44): Enters with 94% bass kill + High-Pass so kicks never clash
                // Phase 2 (0.44 .. 0.54): DJ Bass Swap! Full bass drops in cleanly
                targetBassCut = when {
                    t < 0.44f -> 0.94f
                    t < 0.54f -> 0.94f * (1f - ((t - 0.44f) / 0.10f))
                    else -> 0f
                }.coerceIn(0f, 0.96f)

                targetHighPassMix = when {
                    t < 0.40f -> (1f - (t / 0.40f)) * 0.55f
                    else -> 0f
                }.coerceIn(0f, 0.55f)

                targetLpfCutoffHz = 20000f
            }
        }

        isDspActive = t < 0.98f
    }

    /**
     * Smoothly releases transition effects back to neutral without resetting active audio state.
     */
    fun releaseEq() {
        isDspActive = false
        targetBassCut = 0f
        targetLpfCutoffHz = 20000f
        targetLpfQ = 0.7071f
        targetHighPassMix = 0f
        targetHpfQ = 0.7071f
        targetHighCut = 0f
        targetEchoMix = 0f
        targetEchoFeedback = 0.38f
        targetVocalDuck = 0f
        targetCrossfadeGain = 1f
        targetBrakeActive = false
        targetBrakeRate = 1f
        targetLoopDivisor = 0
        targetDryMix = 1f
        targetEchoFeed = 1f
        echoOutActive = false
    }

    /**
     * Resets transition effects while keeping persistent per-track normalization.
     */
    fun resetEq() {
        releaseEq()
        // Normalization is a persistent track level, independent of transition EQ reset.
        // Mutable filter/delay history belongs to the audio thread.
        resetRequested = true
    }

    private fun resetSignalState() {
        currentBassCut = 0f
        currentLpfCutoffHz = 20000f
        currentLpfLogHz = ln(20000f)
        currentLpfQ = 0.7071f
        currentHpfMix = 0f
        currentHpfQ = 0.7071f
        currentHighCut = 0f
        currentEchoMix = 0f
        currentEchoFeedback = 0.38f
        currentVocalDuck = 0f
        currentCrossfadeGain = targetCrossfadeGain
        crossfadeSnapRequested = false
        currentDryMix = 1f
        currentEchoFeed = 1f
        processedFrames = 0L
        limiterGain = 1f
        echoTailPending = false
        lpfBiquad.setUnity(); lpfBiquad.resetState()
        bassBiquad.setUnity(); bassBiquad.resetState()
        vocalBiquad.setUnity(); vocalBiquad.resetState()
        hpfBiquad.setUnity(); hpfBiquad.resetState()
        highShelfBiquad.setUnity(); highShelfBiquad.resetState()
        echoLpL = 0f; echoLpR = 0f
        echoHpL = 0f; echoHpR = 0f
        echoHpPrevInL = 0f; echoHpPrevInR = 0f
        echoBufferL.fill(0f)
        echoBufferR.fill(0f)
        echoWritePos = 0
        brakeBufferL.fill(0f)
        brakeBufferR.fill(0f)
        brakeWritePos = 0
        brakeReadPos = 0.0
        brakeActive = false
        currentBrakeRate = 1f
        loopActive = false
        loopStartPos = 0
        loopOffset = 0
        loopLength = 0
        loopDivisor = 0
        loopExitRemaining = 0
        loopExitTotal = 0
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT &&
            inputAudioFormat.channelCount in 1..2
        ) {
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (resetRequested) {
            resetRequested = false
            resetSignalState()
        }
        if (crossfadeSnapRequested) {
            crossfadeSnapRequested = false
            currentCrossfadeGain = targetCrossfadeGain
        }
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        // Fast bit-perfect bypass when not in an active transition
        if (!isDspActive &&
            currentBassCut < 0.005f &&
            currentLpfCutoffHz > 19500f && targetLpfCutoffHz > 19500f &&
            currentHpfMix < 0.005f &&
            currentHighCut < 0.005f && targetHighCut < 0.005f &&
            currentEchoMix < 0.005f &&
            currentVocalDuck < 0.005f && targetVocalDuck < 0.005f &&
            currentCrossfadeGain > 0.999f && targetCrossfadeGain > 0.999f &&
            !brakeActive && !targetBrakeActive &&
            targetLoopDivisor == 0 && !loopActive && loopExitRemaining == 0 &&
            abs(normalization.gain - 1f) < 0.0001f && abs(currentNormalizationGain - 1f) < 0.0001f &&
            limiterGain > 0.9999f && currentDryMix > 0.9999f && targetDryMix > 0.9999f
        ) {
            val outputBuffer = replaceOutputBuffer(remaining)
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }

        val channels = inputAudioFormat.channelCount.coerceIn(1, 2)
        val frameSize = 2 * channels
        val frameCount = remaining / frameSize
        if (frameCount <= 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }

        val outputBuffer = replaceOutputBuffer(frameCount * frameSize).order(ByteOrder.nativeOrder())
        inputBuffer.order(ByteOrder.nativeOrder())

        val sampleRate = inputAudioFormat.sampleRate.toFloat().coerceAtLeast(8000f)
        val smoothAlpha = (1.0 - exp(-1.0 / (sampleRate * 0.006))).toFloat()
        val echoLpAlpha = (1.0 - exp(-2.0 * PI * 2400.0 / sampleRate)).toFloat()
        val echoHpAlpha = (sampleRate / (sampleRate + 2.0 * PI * 280.0)).toFloat()
        val targetCutoff = targetLpfCutoffHz.coerceIn(80f, 20000f)
        val targetLogLpf = ln(targetCutoff)
        val loopXfade = (sampleRate * 0.003f).toInt().coerceAtLeast(32)
        val targetQ = targetLpfQ.coerceIn(0.5f, 3.0f)
        val targetHq = targetHpfQ.coerceIn(0.5f, 3.0f)

        val delaySamples = (sampleRate * targetEchoDelayMs / 1000f).toInt().coerceIn(1, delayFrames - 1)
        val level = normalization
        if (level !== appliedNormalization) {
            appliedNormalization = level
            normalizationFramesRemaining = (sampleRate * level.rampMs / 1000.0).toLong()
            normalizationStep = if (normalizationFramesRemaining > 0L)
                (level.gain - currentNormalizationGain) / normalizationFramesRemaining else 0f
        }
        val limiterRelease = (1.0 - exp(-1.0 / (sampleRate * 0.12))).toFloat()
        val dryTarget = targetDryMix
        val feedTarget = targetEchoFeed

        val targetCut = targetBassCut
        val targetHpf = targetHighPassMix
        val targetHigh = targetHighCut
        val targetEcho = targetEchoMix
        val feedbackTarget = targetEchoFeedback.coerceIn(0f, 0.72f)
        val targetDuck = targetVocalDuck
        val fadeTarget = targetCrossfadeGain
        val wantBrake = targetBrakeActive
        val brakeRateTarget = targetBrakeRate.coerceIn(0.02f, 1f)
        val wantLoopDiv = targetLoopDivisor

        for (frame in 0 until frameCount) {
            if (processedFrames == 0L) currentEchoFeed = feedTarget
            currentBassCut += (targetCut - currentBassCut) * smoothAlpha
            // Smooth cutoff in log-frequency space so filter sweeps move evenly across octaves.
            currentLpfLogHz += (targetLogLpf - currentLpfLogHz) * smoothAlpha
            currentLpfQ += (targetQ - currentLpfQ) * smoothAlpha
            currentHpfMix += (targetHpf - currentHpfMix) * smoothAlpha
            currentHpfQ += (targetHq - currentHpfQ) * smoothAlpha
            currentHighCut += (targetHigh - currentHighCut) * smoothAlpha
            currentEchoMix += (targetEcho - currentEchoMix) * smoothAlpha
            currentEchoFeedback += (feedbackTarget - currentEchoFeedback) * smoothAlpha
            currentVocalDuck += (targetDuck - currentVocalDuck) * smoothAlpha
            currentCrossfadeGain += (fadeTarget - currentCrossfadeGain) * smoothAlpha
            currentDryMix += (dryTarget - currentDryMix) * smoothAlpha
            currentEchoFeed += (feedTarget - currentEchoFeed) * smoothAlpha
            if (normalizationFramesRemaining > 0L) {
                currentNormalizationGain += normalizationStep
                normalizationFramesRemaining--
                if (normalizationFramesRemaining == 0L) currentNormalizationGain = level.gain
            } else currentNormalizationGain = level.gain

            // Recompute biquad coefficients on a fixed sample-index cadence for buffer-boundary determinism.
            if ((processedFrames and 31L) == 0L) {
                currentLpfCutoffHz = exp(currentLpfLogHz)
                if (currentLpfCutoffHz >= 19000f) {
                    lpfBiquad.setUnity()
                } else {
                    lpfBiquad.setLowPass(sampleRate, currentLpfCutoffHz.coerceIn(80f, sampleRate * 0.45f), currentLpfQ)
                }
                if (currentBassCut < 0.002f) {
                    bassBiquad.setUnity()
                } else {
                    bassBiquad.setLowShelf(sampleRate, 240f, -26f * currentBassCut)
                }
                if (currentVocalDuck < 0.002f) {
                    vocalBiquad.setUnity()
                } else {
                    vocalBiquad.setPeaking(sampleRate, 1800f, 0.85f, -12f * (currentVocalDuck / 0.65f))
                }
                if (currentHpfMix < 0.002f) {
                    hpfBiquad.setUnity()
                } else {
                    val hpfHz = (20.0 * 180.0.pow(currentHpfMix.toDouble())).toFloat().coerceAtMost(sampleRate * 0.45f)
                    hpfBiquad.setHighPass(sampleRate, hpfHz, currentHpfQ)
                }
                if (currentHighCut < 0.002f) {
                    highShelfBiquad.setUnity()
                } else {
                    highShelfBiquad.setHighShelf(sampleRate, 4000f, -18f * currentHighCut)
                }
            }

            // Read delayed stereo samples for Ping-Pong Dub Echo, with 280 Hz HPF in feedback
            val readIdx = (echoWritePos - delaySamples) and delayMask
            val delayedL = echoBufferL[readIdx]
            val delayedR = echoBufferR[readIdx]
            echoLpL += echoLpAlpha * (delayedL - echoLpL)
            echoLpR += echoLpAlpha * (delayedR - echoLpR)
            echoHpL = echoHpAlpha * (echoHpL + echoLpL - echoHpPrevInL)
            echoHpPrevInL = echoLpL
            echoHpR = echoHpAlpha * (echoHpR + echoLpR - echoHpPrevInR)
            echoHpPrevInR = echoLpR

            val inL = inputBuffer.short * (1f / 32768f)
            val inR = if (channels == 2) inputBuffer.short * (1f / 32768f) else inL
            brakeBufferL[brakeWritePos] = inL
            brakeBufferR[brakeWritePos] = inR

            if (wantBrake && !brakeActive) {
                brakeActive = true
                brakeReadPos = brakeWritePos.toDouble()
                currentBrakeRate = 1f
            } else if (!wantBrake && brakeActive) {
                brakeActive = false
                currentBrakeRate = 1f
            }

            if (wantLoopDiv > 0 && (!loopActive || wantLoopDiv != loopDivisor)) {
                val len = (delaySamples / wantLoopDiv).coerceIn(64, brakeFrames / 2)
                loopActive = true
                loopExitRemaining = 0
                loopExitTotal = 0
                loopDivisor = wantLoopDiv
                loopLength = len
                loopStartPos = (brakeWritePos - len) and brakeMask
                loopOffset = 0
            } else if (wantLoopDiv == 0 && loopActive) {
                loopActive = false
                loopDivisor = 0
                loopExitTotal = loopXfade.coerceAtMost(loopLength.coerceAtLeast(1))
                loopExitRemaining = loopExitTotal
            }

            val srcL: Float
            val srcR: Float
            if (brakeActive) {
                currentBrakeRate += (brakeRateTarget - currentBrakeRate) * smoothAlpha
                val idx0 = brakeReadPos.toInt() and brakeMask
                val idx1 = (idx0 + 1) and brakeMask
                val frac = (brakeReadPos - kotlin.math.floor(brakeReadPos)).toFloat()
                srcL = brakeBufferL[idx0] + (brakeBufferL[idx1] - brakeBufferL[idx0]) * frac
                srcR = brakeBufferR[idx0] + (brakeBufferR[idx1] - brakeBufferR[idx0]) * frac
                brakeReadPos = (brakeReadPos + currentBrakeRate) % brakeFrames
            } else if (loopActive && loopLength > 0) {
                val pos = (loopStartPos + loopOffset) and brakeMask
                val wrapFade = loopXfade.coerceAtMost(loopLength / 2)
                if (loopOffset < wrapFade && loopLength > wrapFade * 2) {
                    val tailPos = (loopStartPos + loopLength + loopOffset) and brakeMask
                    val fade = loopOffset.toFloat() / wrapFade
                    srcL = brakeBufferL[tailPos] * (1f - fade) + brakeBufferL[pos] * fade
                    srcR = brakeBufferR[tailPos] * (1f - fade) + brakeBufferR[pos] * fade
                } else {
                    srcL = brakeBufferL[pos]
                    srcR = brakeBufferR[pos]
                }
                loopOffset = (loopOffset + 1) % loopLength
            } else if (loopExitRemaining > 0 && loopLength > 0) {
                val pos = (loopStartPos + loopOffset) and brakeMask
                val liveFade = 1f - loopExitRemaining.toFloat() / loopExitTotal
                srcL = brakeBufferL[pos] * (1f - liveFade) + inL * liveFade
                srcR = brakeBufferR[pos] * (1f - liveFade) + inR * liveFade
                loopOffset = (loopOffset + 1) % loopLength
                loopExitRemaining--
            } else {
                srcL = inL
                srcR = inR
            }
            brakeWritePos = (brakeWritePos + 1) and brakeMask

            var processedL = 0f
            var processedR = 0f
            val tailFade = if (generatingTail) {
                val rem = 1f - frame.toFloat() / frameCount
                rem * rem
            } else 1f

            for (ch in 0 until channels) {
                val x = if (ch == 0) srcL else srcR

                val lp = lpfBiquad.process(ch, x)
                val bassCut = bassBiquad.process(ch, lp)
                val vocalDucked = vocalBiquad.process(ch, bassCut)
                val hp = hpfBiquad.process(ch, vocalDucked)
                val y = highShelfBiquad.process(ch, hp)

                // Stage D: Add Stereo Ping-Pong Dub Echo Wash
                val echoSignal = if (ch == 0) echoHpL else echoHpR
                val withEcho = y * currentDryMix + currentEchoMix * echoSignal * tailFade

                val finalSample = withEcho * currentNormalizationGain * currentCrossfadeGain

                if (ch == 0) processedL = y else processedR = y

                frameOutput[ch] = finalSample
            }

            // Instant linked stereo attack + slow release catches unmeasured peaks without channel imbalance.
            var peak = 0f
            for (ch in 0 until channels) peak = max(peak, abs(frameOutput[ch]))
            val allowed = if (peak > 0.95f) 0.95f / peak else 1f
            limiterGain = if (allowed < limiterGain) allowed else if (allowed - limiterGain < 0.001f) allowed
                else limiterGain + (allowed - limiterGain) * limiterRelease
            for (ch in 0 until channels) {
                outputBuffer.putShort((frameOutput[ch] * limiterGain * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            }

            // Write into cross-stereo ping-pong delay line with filtered feedback
            if (channels == 1) processedR = processedL
            echoBufferL[echoWritePos] = (processedL * currentEchoFeed + echoHpR * currentEchoFeedback).coerceIn(-1.0f, 1.0f)
            echoBufferR[echoWritePos] = (processedR * currentEchoFeed + echoHpL * currentEchoFeedback).coerceIn(-1.0f, 1.0f)
            echoWritePos = (echoWritePos + 1) and delayMask
            processedFrames++
        }
        currentLpfCutoffHz = exp(currentLpfLogHz)

        // Consume any trailing odd bytes so DefaultAudioSink never stalls
        if (inputBuffer.hasRemaining()) {
            inputBuffer.position(inputBuffer.limit())
        }

        outputBuffer.flip()
    }

    override fun onQueueEndOfStream() {
        echoTailPending = echoOutActive && currentEchoMix > 0.01f
    }

    override fun getOutput(): ByteBuffer {
        // Preserve the last ordinary buffer before generating the finite zero-input echo tail.
        if (!hasPendingOutput() && echoTailPending) {
            echoTailPending = false
            if (echoOutActive) {
                val rate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
                val frames = (rate * (targetEchoDelayMs * 4).coerceAtMost(2000f) / 1000).toInt()
                val silence = ByteBuffer.allocateDirect(frames * inputAudioFormat.channelCount * 2)
                generatingTail = true
                try { queueInput(silence) } finally { generatingTail = false }
            }
        }
        return super.getOutput()
    }

    override fun isEnded(): Boolean = !echoTailPending && super.isEnded()

    override fun onFlush() {
        val rate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        val capacity = Integer.highestOneBit((rate * 1.1).toInt().coerceAtLeast(1)) shl 1
        if (capacity != delayFrames) {
            delayFrames = capacity
            delayMask = capacity - 1
            echoBufferL = FloatArray(capacity)
            echoBufferR = FloatArray(capacity)
        }
        val brakeCapacity = Integer.highestOneBit((rate * 2.1).toInt().coerceAtLeast(1)) shl 1
        if (brakeCapacity != brakeFrames) {
            brakeFrames = brakeCapacity
            brakeMask = brakeCapacity - 1
            brakeBufferL = FloatArray(brakeCapacity)
            brakeBufferR = FloatArray(brakeCapacity)
        }
        resetSignalState()
        appliedNormalization = null
    }

    override fun onReset() {
        resetEq()
        resetSignalState()
        resetRequested = false
        // Engine-supplied track gain survives decoder resets and sample-rate changes.
        currentNormalizationGain = normalization.gain
        appliedNormalization = null
    }
}
