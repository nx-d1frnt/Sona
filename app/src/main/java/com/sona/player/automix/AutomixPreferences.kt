package com.sona.player.automix

/** Controls which DJ transition tools the planner allows and prefers. */
enum class TransitionStylePreset { SMOOTH, BALANCED, CLUB }

/** Balances transition smoothness against queue variety in Smart Shuffle / Smart Mixes. */
enum class QueueBalance { TRANSITIONS, BALANCED, VARIETY }

/** Controls manual Next / Skip behavior while Automix is active. */
enum class ManualSkipStyle { FULL_TRANSITION, QUICK_FADE, INSTANT }

/** Immutable planning inputs shared by playback, queue ranking and previews. */
data class AutomixPreferences(
    val transitionDurationMs: Long? = null,
    val harmonicMixingStrict: Boolean = true,
    val avoidVocalClash: Boolean = true,
    val energyMatching: Boolean = true,
    val transitionStylePreset: TransitionStylePreset = TransitionStylePreset.BALANCED,
    val maxTempoShiftPercent: Int = 6,
    val quantizeTransitionsToBars: Boolean = true,
    val allowAutoMidMix: Boolean = true,
    val minAutoTransitionPlaySeconds: Int = 45,
    val maxIntroSkipSeconds: Int = 24,
    val avoidRepeatArtists: Boolean = true,
    val queueBalance: QueueBalance = QueueBalance.BALANCED,
    val timbreMatching: Boolean = true,
    val transitionLoudnessMatching: Boolean = true,
    val vocalDuckingEnabled: Boolean = true,
    val avoidRepeatedTransitionTools: Boolean = true
) {
    val minAutoTransitionPlayMs: Long
        get() = minAutoTransitionPlaySeconds.coerceIn(15, 90) * 1000L

    val maxIntroSkipMs: Long
        get() = maxIntroSkipSeconds.coerceIn(0, 24) * 1000L

    val maxTempoShiftFraction: Float
        get() = maxTempoShiftPercent.coerceIn(0, 6) / 100f
}

/** Frozen for a shuffle session so background batches and previews remain reproducible. */
data class SmartShuffleSession(
    val seed: Long = 0L,
    val recentlyPlayedIds: Set<Long> = emptySet()
)

enum class AutomationParameter { VOLUME, FILTER, BASS }

data class CurvePoint(val t: Float, val value: Float)

data class CustomTransitionCurves(
    val outVolume: List<CurvePoint> = emptyList(),
    val inVolume: List<CurvePoint> = emptyList(),
    val outFilter: List<CurvePoint> = emptyList(),
    val inFilter: List<CurvePoint> = emptyList(),
    val outBass: List<CurvePoint> = emptyList(),
    val inBass: List<CurvePoint> = emptyList(),
    val outTempo: List<CurvePoint> = emptyList(),
    val inTempo: List<CurvePoint> = emptyList()
) {
    val isEmpty: Boolean
        get() = outVolume.isEmpty() && inVolume.isEmpty() &&
            outFilter.isEmpty() && inFilter.isEmpty() &&
            outBass.isEmpty() && inBass.isEmpty() &&
            outTempo.isEmpty() && inTempo.isEmpty()

    fun evalOutVolume(t: Float): Float? = evaluate(outVolume, t)
    fun evalInVolume(t: Float): Float? = evaluate(inVolume, t)
    fun evalOutFilter(t: Float): Float? = evaluate(outFilter, t)
    fun evalInFilter(t: Float): Float? = evaluate(inFilter, t)
    fun evalOutBass(t: Float): Float? = evaluate(outBass, t)
    fun evalInBass(t: Float): Float? = evaluate(inBass, t)
    fun evalOutTempoRatio(t: Float): Float? = evaluate(outTempo, t)?.let { normalizedToRatio(it) }
    fun evalInTempoRatio(t: Float): Float? = evaluate(inTempo, t)?.let { normalizedToRatio(it) }

    fun serialize(): String? {
        if (isEmpty) return null
        fun enc(key: String, pts: List<CurvePoint>): String? =
            if (pts.isEmpty()) null
            else "$key=" + pts.joinToString(",") {
                "${"%.3f".format(java.util.Locale.US, it.t.coerceIn(0f, 1f))}:${"%.3f".format(java.util.Locale.US, it.value.coerceIn(0f, 1f))}"
            }
        return listOfNotNull(
            enc("ov", outVolume),
            enc("iv", inVolume),
            enc("of", outFilter),
            enc("if", inFilter),
            enc("ob", outBass),
            enc("ib", inBass),
            enc("ot", outTempo),
            enc("it", inTempo)
        ).joinToString(";").takeIf { it.isNotEmpty() }
    }

    companion object {
        fun evaluate(points: List<CurvePoint>, t: Float): Float? {
            if (points.isEmpty()) return null
            val clamped = t.coerceIn(0f, 1f)
            if (clamped <= points.first().t) return points.first().value.coerceIn(0f, 1f)
            if (clamped >= points.last().t) return points.last().value.coerceIn(0f, 1f)
            for (i in 0 until points.lastIndex) {
                val p0 = points[i]
                val p1 = points[i + 1]
                if (clamped in p0.t..p1.t) {
                    val span = p1.t - p0.t
                    if (span < 0.0001f) return p1.value.coerceIn(0f, 1f)
                    val frac = (clamped - p0.t) / span
                    return (p0.value + (p1.value - p0.value) * frac).coerceIn(0f, 1f)
                }
            }
            return points.last().value.coerceIn(0f, 1f)
        }

        fun normalizedToRatio(v: Float): Float {
            val clamped = v.coerceIn(0f, 1f)
            return if (clamped <= 0.5f) {
                0.75f + (clamped / 0.5f) * 0.25f
            } else {
                1.0f + ((clamped - 0.5f) / 0.5f) * 0.35f
            }
        }

        fun ratioToNormalized(ratio: Float): Float {
            val clamped = ratio.coerceIn(0.75f, 1.35f)
            return if (clamped <= 1.0f) {
                ((clamped - 0.75f) / 0.25f) * 0.5f
            } else {
                0.5f + ((clamped - 1.0f) / 0.35f) * 0.5f
            }.coerceIn(0f, 1f)
        }

        fun deserialize(raw: String?): CustomTransitionCurves? {
            if (raw.isNullOrBlank()) return null
            var ov = emptyList<CurvePoint>()
            var iv = emptyList<CurvePoint>()
            var of = emptyList<CurvePoint>()
            var inf = emptyList<CurvePoint>()
            var ob = emptyList<CurvePoint>()
            var ib = emptyList<CurvePoint>()
            var ot = emptyList<CurvePoint>()
            var itPts = emptyList<CurvePoint>()
            for (segment in raw.split(";")) {
                val eq = segment.indexOf('=')
                if (eq <= 0) continue
                val key = segment.substring(0, eq)
                val pts = segment.substring(eq + 1).split(",").mapNotNull { pair ->
                    val colon = pair.indexOf(':')
                    if (colon <= 0) return@mapNotNull null
                    val tVal = pair.substring(0, colon).toFloatOrNull() ?: return@mapNotNull null
                    val vVal = pair.substring(colon + 1).toFloatOrNull() ?: return@mapNotNull null
                    CurvePoint(tVal.coerceIn(0f, 1f), vVal.coerceIn(0f, 1f))
                }.sortedBy { it.t }
                when (key) {
                    "ov" -> ov = pts
                    "iv" -> iv = pts
                    "of" -> of = pts
                    "if" -> inf = pts
                    "ob" -> ob = pts
                    "ib" -> ib = pts
                    "ot" -> ot = pts
                    "it" -> itPts = pts
                }
            }
            return CustomTransitionCurves(ov, iv, of, inf, ob, ib, ot, itPts).takeIf { !it.isEmpty }
        }

        /** Alternating rhythmic chop/stutter where Deck A & Deck B trade off in-and-out. */
        fun stutterChop(cycles: Int = 8): Pair<List<CurvePoint>, List<CurvePoint>> {
            val count = cycles.coerceIn(2, 16)
            val outPts = mutableListOf<CurvePoint>()
            val inPts = mutableListOf<CurvePoint>()
            val step = 1f / (count * 2)
            for (i in 0 until count * 2) {
                val tStart = (i * step).coerceIn(0f, 1f)
                val tEnd = (((i + 1) * step) - 0.0002f).coerceIn(tStart, 1f)
                val outHigh = (i % 2 == 0)
                val outVal = if (outHigh) 1f else 0f
                val inVal = if (outHigh) 0f else 1f
                outPts += CurvePoint(tStart, outVal)
                outPts += CurvePoint(tEnd, outVal)
                inPts += CurvePoint(tStart, inVal)
                inPts += CurvePoint(tEnd, inVal)
            }
            outPts += CurvePoint(1f, 0f)
            inPts += CurvePoint(1f, 1f)
            return outPts to inPts
        }

        fun hardSwap(): Pair<List<CurvePoint>, List<CurvePoint>> =
            listOf(CurvePoint(0f, 1f), CurvePoint(0.499f, 1f), CurvePoint(0.500f, 0f), CurvePoint(1f, 0f)) to
                listOf(CurvePoint(0f, 0f), CurvePoint(0.499f, 0f), CurvePoint(0.500f, 1f), CurvePoint(1f, 1f))

        fun smoothFade(): Pair<List<CurvePoint>, List<CurvePoint>> =
            listOf(CurvePoint(0f, 1f), CurvePoint(1f, 0f)) to
                listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))
    }
}

object BpmMatcher {
    const val MIN_RATIO = 0.75f
    const val MAX_RATIO = 1.35f

    /** Closest ratio to match [sourceBpm] to [targetBpm] (including half/double-time). */
    fun matchRatio(sourceBpm: Float, targetBpm: Float): Float? {
        if (!sourceBpm.isFinite() || !targetBpm.isFinite() || sourceBpm <= 0f || targetBpm <= 0f) return null
        val candidates = listOf(targetBpm / sourceBpm, (targetBpm * 2f) / sourceBpm, (targetBpm * 0.5f) / sourceBpm)
        val best = candidates.minByOrNull { kotlin.math.abs(it - 1f) } ?: return null
        return best.coerceIn(MIN_RATIO, MAX_RATIO)
    }

    /** Computes (outRatio, inRatio) so both tracks meet at the midpoint BPM. */
    fun meetInMiddle(bpmA: Float, bpmB: Float): Pair<Float, Float>? {
        if (!bpmA.isFinite() || !bpmB.isFinite() || bpmA <= 0f || bpmB <= 0f) return null
        val octaveB = listOf(bpmB, bpmB * 2f, bpmB * 0.5f).minByOrNull { kotlin.math.abs(it - bpmA) } ?: bpmB
        val mid = (bpmA + octaveB) * 0.5f
        return (mid / bpmA).coerceIn(MIN_RATIO, MAX_RATIO) to (mid / octaveB).coerceIn(MIN_RATIO, MAX_RATIO)
    }
}

data class CustomTransitionOverride(
    val fromSongId: Long,
    val toSongId: Long,
    val tool: AutomixTransitionTool? = null,
    val durationMs: Long? = null,
    val mixOutMs: Long? = null,
    val cueInMs: Long? = null,
    val curves: CustomTransitionCurves? = null,
    val outgoingSpeedRatio: Float? = null,
    val incomingSpeedRatio: Float? = null,
    val preservePitch: Boolean = true
) {
    val isEmpty: Boolean
        get() = tool == null && durationMs == null && mixOutMs == null && cueInMs == null &&
            (curves == null || curves.isEmpty) &&
            outgoingSpeedRatio == null && incomingSpeedRatio == null && preservePitch
}

data class PlaylistPlaybackConfig(
    val playlistId: Long? = null,
    val automixModeOverride: AutomixMode? = null,
    val transitionDurationMsOverride: Long? = null,
    val customTransitions: Map<String, CustomTransitionOverride> = emptyMap()
)

fun com.sona.player.data.repository.UserSettings.automixPreferences() = AutomixPreferences(
    transitionDurationMs = transitionDurationSeconds.coerceIn(4, 16) * 1000L,
    harmonicMixingStrict = harmonicMixingStrict,
    avoidVocalClash = avoidVocalClash,
    energyMatching = energyMatching,
    transitionStylePreset = transitionStylePreset,
    maxTempoShiftPercent = maxTempoShiftPercent.coerceIn(0, 6),
    quantizeTransitionsToBars = quantizeTransitionsToBars,
    allowAutoMidMix = allowAutoMidMix,
    minAutoTransitionPlaySeconds = minAutoTransitionPlaySeconds.coerceIn(15, 90),
    maxIntroSkipSeconds = maxIntroSkipSeconds.coerceIn(0, 24),
    avoidRepeatArtists = avoidRepeatArtists,
    queueBalance = queueBalance,
    timbreMatching = timbreMatching,
    transitionLoudnessMatching = transitionLoudnessMatching,
    vocalDuckingEnabled = vocalDuckingEnabled,
    avoidRepeatedTransitionTools = avoidRepeatedTransitionTools
)
