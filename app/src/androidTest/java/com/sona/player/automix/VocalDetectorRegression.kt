package com.sona.player.automix

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import com.sona.player.data.model.Song
import kotlin.math.abs
import kotlin.math.sin

/** Real bundled-model checks; does not read or write the analysis cache. */
internal object VocalDetectorRegression {
    suspend fun run(context: Context, songId: Long): String {
        val report = StringBuilder()
        VocalDetector(context).use { detector ->
            val silence = detector.analyze(AudioWindow(0, FloatArray(96_000)))
            check(silence.isNotEmpty() && silence.all { it.score == 0f }) { "Silence detected as voice" }
            report.append("silence: 0% activity\n")
            val tone = detector.analyze(AudioWindow(0,
                FloatArray(96_000) { (0.2 * sin(2 * Math.PI * 440 * it / 16_000)).toFloat() }))
            check(VocalActivity.ratio(tone, 6000) == 0.0) { "Pure tone detected as voice" }
            report.append("440 Hz tone: 0% activity\n")
            val synth = FloatArray(96_000) { sample ->
                val time = sample / 16_000.0
                val envelope = 0.5 + 0.5 * sin(2 * Math.PI * 2 * time)
                (listOf(110.0, 138.59, 164.81).sumOf { frequency ->
                    (1..6).sumOf { harmonic ->
                        0.05 / harmonic * sin(2 * Math.PI * frequency * harmonic * time)
                    }
                } * envelope).toFloat()
            }
            val instrumental = detector.analyze(AudioWindow(0, synth))
            check(VocalActivity.ratio(instrumental, 6000) == 0.0) { "Synthetic chord detected as voice" }
            report.append("synthetic harmonic chord: 0% activity\n")
            val song = Song(songId, "Regression", "", "", 200_000,
                ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, songId))
            val decoded = AudioWindowDecoder(context).decode(song, 20_000, 12_000)
            check(decoded.samples.size >= 160_000) { "Not enough decoded music" }
            val first = detector.analyze(decoded)
            val second = detector.analyze(decoded)
            check(first.size == second.size && first.zip(second).all { (a, b) ->
                a.startMs == b.startMs && a.endMs == b.endMs && abs(a.score - b.score) < 0.0001f
            }) { "Repeated inference changed results" }
            check(first.first().startMs == decoded.startMs)
            check(first.last().endMs == decoded.startMs + decoded.samples.size * 1000L / 16_000)
            check(first.zipWithNext().all { (a, b) -> a.endMs == b.startMs })
            report.append("decoded music: repeatable, contiguous sections=${first.size}\n")
            val padded = FloatArray(192_000)
            decoded.samples.copyInto(padded, 64_000, 0, 64_000)
            val sections = detector.analyze(AudioWindow(0, padded))
            check(sections.filter { it.endMs <= 4000 || it.startMs >= 8000 }.all { it.score == 0f }) {
                "Music context leaked into surrounding silence"
            }
            report.append("music surrounded by silence: no activity in silent sections\n")
        }
        return report.toString()
    }
}
