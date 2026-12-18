package com.sona.player.automix

import android.content.ContentUris
import android.content.Context
import android.os.SystemClock
import android.provider.MediaStore
import com.sona.player.data.model.Song
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.abs
import org.tensorflow.lite.Interpreter

/** Compares CPU kernels on the same decoded audio, without changing the analysis cache. */
internal object VocalInferenceBenchmark {
    suspend fun run(context: Context, songId: Long): String {
        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, songId)
        val song = Song(songId, "Benchmark", "", "", 200_000, uri)
        val window = AudioWindowDecoder(context).decode(song, 20_000, 4000)
        val features = KaldiFbank.extract(window.samples)
        val numFrames = minOf(400, features.size / KaldiFbank.NUM_BINS)
        check(numFrames >= 100) { "Not enough benchmark frames: $numFrames" }
        val report = StringBuilder()
        val model = context.assets.openFd("models/fireredvad-aed.tflite").use { asset ->
            FileInputStream(asset.fileDescriptor).use {
                it.channel.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.declaredLength)
            }
        }
        var reference: FloatArray? = null
        for ((mode, threads) in listOf("cpu" to 2, "cpu" to 4, "xnnpack" to 2, "xnnpack" to 4)) {
            Interpreter(model, Interpreter.Options().apply {
                setNumThreads(threads)
                setUseXNNPACK(mode == "xnnpack")
                setUseNNAPI(mode == "nnapi")
            }).use { interpreter ->
                interpreter.resizeInput(0, intArrayOf(1, numFrames, KaldiFbank.NUM_BINS))
                interpreter.allocateTensors()
                val input = ByteBuffer.allocateDirect(numFrames * KaldiFbank.NUM_BINS * 4).order(ByteOrder.nativeOrder())
                input.asFloatBuffer().put(features, 0, numFrames * KaldiFbank.NUM_BINS)
                val output = ByteBuffer.allocateDirect(interpreter.getOutputTensor(0).numBytes()).order(ByteOrder.nativeOrder())
                val times = mutableListOf<Double>()
                repeat(8) { iteration ->
                    input.rewind()
                    output.rewind()
                    val start = SystemClock.elapsedRealtimeNanos()
                    interpreter.run(input, output)
                    if (iteration >= 3) times += (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
                }
                val scores = FloatArray(interpreter.getOutputTensor(0).numElements())
                output.rewind()
                output.asFloatBuffer().get(scores)
                val previous = reference
                if (previous == null) reference = scores
                val difference = previous?.indices?.maxOf { abs(previous[it] - scores[it]) } ?: 0f
                if (difference >= 0.02f) report.append("WARNING fireredvad-aed $mode kernel output changed by $difference\n")
                report.append("fireredvad-aed frames=$numFrames mode=$mode threads=$threads " +
                    "medianMs=${times.sorted()[times.size / 2]} maxScoreDelta=$difference\n")
            }
        }
        return report.toString()
    }
}
