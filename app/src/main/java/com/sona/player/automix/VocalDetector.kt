package com.sona.player.automix

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import kotlin.math.abs

/**
 * Offline frame-level vocal activity detector powered by FireRedVAD AED.
 * Extracts 80-bin Kaldi log-mel filterbanks at 10 ms hop, runs DFSMN inference,
 * and aggregates smoothed speech/singing probabilities into 250 ms sections.
 */
internal class VocalDetector(
    context: Context,
    threads: Int = minOf(4, maxOf(2, Runtime.getRuntime().availableProcessors() / 2))
) : Closeable {
    private val interpreter: Interpreter
    private val mutex = Mutex()
    private var allocatedFrames = -1
    private var inputBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    private var outputBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    private var outputFloats = FloatArray(0)

    init {
        val model = context.assets.openFd("models/fireredvad-aed.tflite").use { asset ->
            FileInputStream(asset.fileDescriptor).use { stream ->
                stream.channel.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.declaredLength)
            }
        }
        interpreter = Interpreter(model, Interpreter.Options().apply {
            setNumThreads(threads)
            // Benchmarked ~3.25x faster than XNNPACK on device for this DFSMN graph.
            setUseXNNPACK(false)
        })
        val inTensor = interpreter.getInputTensor(0)
        val outTensor = interpreter.getOutputTensor(0)
        require(inTensor.dataType() == DataType.FLOAT32 && outTensor.dataType() == DataType.FLOAT32)
        val inShape = inTensor.shape()
        val outShape = outTensor.shape()
        require(inShape.size == 3 && inShape[0] == 1 && inShape[2] == KaldiFbank.NUM_BINS)
        require(interpreter.outputTensorCount == 1 && outShape.size == 3 && outShape[0] == 1 && outShape[2] == OUTPUT_CLASSES)
    }

    suspend fun analyze(window: AudioWindow): List<VocalSection> {
        require(window.sampleRate == KaldiFbank.SAMPLE_RATE)
        if (window.samples.size < KaldiFbank.FRAME_LENGTH) return emptyList()

        val features = KaldiFbank.extract(window.samples)
        val numFrames = features.size / KaldiFbank.NUM_BINS
        if (numFrames <= 0) return emptyList()

        val rawScores = FloatArray(numFrames)
        var inferMs = 0L

        mutex.withLock {
            currentCoroutineContext().ensureActive()
            val started = SystemClock.elapsedRealtime()
            ensureCapacity(numFrames)
            val inBytes = numFrames * KaldiFbank.NUM_BINS * 4
            val outBytes = numFrames * OUTPUT_CLASSES * 4
            inputBuffer.clear()
            inputBuffer.limit(inBytes)
            val inSlice = inputBuffer.slice().order(ByteOrder.nativeOrder())
            inSlice.asFloatBuffer().put(features)
            outputBuffer.clear()
            outputBuffer.limit(outBytes)
            val outSlice = outputBuffer.slice().order(ByteOrder.nativeOrder())
            interpreter.run(inSlice, outSlice)
            outSlice.position(0)
            outSlice.asFloatBuffer().get(outputFloats, 0, numFrames * OUTPUT_CLASSES)
            inferMs = SystemClock.elapsedRealtime() - started

            for (f in 0 until numFrames) {
                val base = f * OUTPUT_CLASSES
                rawScores[f] = frameVocalScore(outputFloats[base], outputFloats[base + 1])
            }
        }

        val smoothed = smooth(rawScores, SMOOTH_WINDOW)
        val sections = aggregateSections(window.startMs, window.samples, smoothed, SECTION_MS)
        if (sections.isNotEmpty()) {
            Log.d(
                "SonaAnalysis",
                "FireRedVAD-AED startMs=${window.startMs} frames=$numFrames sections=${sections.size} " +
                    "inferMs=$inferMs meanScore=${sections.map { it.score }.average()} maxScore=${sections.maxOf { it.score }}"
            )
        }
        return sections
    }

    private fun ensureCapacity(numFrames: Int) {
        if (numFrames != allocatedFrames) {
            interpreter.resizeInput(0, intArrayOf(1, numFrames, KaldiFbank.NUM_BINS))
            interpreter.allocateTensors()
            allocatedFrames = numFrames
        }
        val inBytes = numFrames * KaldiFbank.NUM_BINS * 4
        if (inputBuffer.capacity() < inBytes) {
            inputBuffer = ByteBuffer.allocateDirect(inBytes).order(ByteOrder.nativeOrder())
        }
        val outFloatsNeeded = numFrames * OUTPUT_CLASSES
        val outBytes = outFloatsNeeded * 4
        if (outputBuffer.capacity() < outBytes) {
            outputBuffer = ByteBuffer.allocateDirect(outBytes).order(ByteOrder.nativeOrder())
        }
        if (outputFloats.size < outFloatsNeeded) {
            outputFloats = FloatArray(outFloatsNeeded)
        }
    }

    override fun close() = interpreter.close()

    companion object {
        private const val OUTPUT_CLASSES = 3 // [speech, singing, music]
        private const val SMOOTH_WINDOW = 5  // 50 ms moving average at 10 ms hop
        private const val SECTION_MS = 250L

        internal fun frameVocalScore(speech: Float, singing: Float): Float {
            val s = if (speech.isFinite()) speech else 0f
            val g = if (singing.isFinite()) singing else 0f
            return maxOf(s, g).coerceIn(0f, 1f)
        }

        internal fun smooth(values: FloatArray, width: Int = SMOOTH_WINDOW): FloatArray {
            if (values.isEmpty() || width <= 1) return values.copyOf()
            val half = width / 2
            return FloatArray(values.size) { i ->
                val lo = maxOf(0, i - half)
                val hi = minOf(values.lastIndex, i + half)
                var sum = 0f
                for (j in lo..hi) sum += values[j]
                sum / (hi - lo + 1)
            }
        }

        internal fun aggregateSections(
            startMs: Long,
            samples: FloatArray,
            frameScores: FloatArray,
            sectionMs: Long = SECTION_MS
        ): List<VocalSection> {
            val totalMs = samples.size.toLong() * 1000L / KaldiFbank.SAMPLE_RATE
            if (totalMs <= 0L || frameScores.isEmpty()) return emptyList()

            val result = ArrayList<VocalSection>(((totalMs + sectionMs - 1) / sectionMs).toInt())
            var relStartMs = 0L
            while (relStartMs < totalMs) {
                val relEndMs = minOf(totalMs, relStartMs + sectionMs)
                val s0 = (relStartMs * KaldiFbank.SAMPLE_RATE / 1000L).toInt().coerceIn(0, samples.size)
                val s1 = (relEndMs * KaldiFbank.SAMPLE_RATE / 1000L).toInt().coerceIn(s0, samples.size)
                if (s1 > s0) {
                    var squareSum = 0.0
                    for (i in s0 until s1) {
                        val v = samples[i].toDouble()
                        squareSum += v * v
                    }
                    val score = if (squareSum / (s1 - s0) < 1e-8) {
                        0f
                    } else {
                        val halfWin = KaldiFbank.FRAME_LENGTH / 2
                        val f0 = kotlin.math.ceil((s0 - halfWin).toDouble() / KaldiFbank.FRAME_SHIFT)
                            .toInt().coerceIn(0, frameScores.size)
                        val f1 = kotlin.math.floor((s1 - 1 - halfWin).toDouble() / KaldiFbank.FRAME_SHIFT)
                            .toInt().coerceIn(-1, frameScores.lastIndex)
                        if (f1 >= f0) {
                            var sum = 0.0
                            for (f in f0..f1) sum += frameScores[f]
                            (sum / (f1 - f0 + 1)).toFloat().coerceIn(0f, 1f)
                        } else {
                            // Short tail bucket past the last frame center: use nearest frame in O(1).
                            val mid = (s0 + s1) / 2
                            val nearest = kotlin.math.round((mid - halfWin).toDouble() / KaldiFbank.FRAME_SHIFT)
                                .toInt().coerceIn(0, frameScores.lastIndex)
                            frameScores[nearest].coerceIn(0f, 1f)
                        }
                    }
                    result += VocalSection(startMs + relStartMs, startMs + relEndMs, score)
                }
                relStartMs = relEndMs
            }
            return result
        }
    }
}
