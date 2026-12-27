package com.mng.graphics

import android.graphics.Bitmap
import android.graphics.Color
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.roundToInt

class ImageUpscaler(modelFile: File) : AutoCloseable {
    private var gpu: GpuDelegate? = null
    private val interpreter: Interpreter
    val backendName: String

    init {
        val modelOptions = Interpreter.Options().setNumThreads(4)
        var candidate: GpuDelegate? = null
        var instance: Interpreter? = null
        var backend = "CPU"
        try {
            candidate = GpuDelegate()
            instance = Interpreter(modelFile, Interpreter.Options().setNumThreads(4).addDelegate(candidate))
            backend = "GPU Delegate"
            gpu = candidate
        } catch (_: Exception) {
            try { candidate?.close() } catch (_: Exception) {}
            instance = Interpreter(modelFile, modelOptions)
        }
        interpreter = instance ?: error("تعذر تهيئة محرك التحسين")
        backendName = backend
        val inShape = interpreter.getInputTensor(0).shape()
        val outShape = interpreter.getOutputTensor(0).shape()
        require(inShape.contentEquals(intArrayOf(1, TILE, TILE, 3))) { "شكل إدخال النموذج غير متوافق: ${inShape.contentToString()}" }
        require(outShape.contentEquals(intArrayOf(1, TILE * SCALE, TILE * SCALE, 3))) { "شكل إخراج النموذج غير متوافق: ${outShape.contentToString()}" }
    }

    fun upscale(source: Bitmap, progress: (Int) -> Unit): Bitmap {
        require(!source.isRecycled && source.width > 0 && source.height > 0)
        val w = source.width
        val h = source.height
        val sourcePixels = IntArray(w * h)
        source.getPixels(sourcePixels, 0, w, 0, 0, w, h)
        val outW = w * SCALE
        val outH = h * SCALE
        val outputPixels = IntArray(outW * outH)
        val xs = starts(w)
        val ys = starts(h)
        val total = xs.size * ys.size
        val input = ByteBuffer.allocateDirect(TILE * TILE * 3 * 4).order(ByteOrder.nativeOrder())
        val output = Array(1) { FloatArray(TILE * SCALE * TILE * SCALE * 3) }
        var done = 0

        for (yi in ys.indices) for (xi in xs.indices) {
            val sx0 = xs[xi]
            val sy0 = ys[yi]
            input.clear()
            for (y in 0 until TILE) {
                val sy = (sy0 + y).coerceAtMost(h - 1)
                for (x in 0 until TILE) {
                    val sx = (sx0 + x).coerceAtMost(w - 1)
                    val color = sourcePixels[sy * w + sx]
                    input.putFloat(Color.red(color) / 255f)
                    input.putFloat(Color.green(color) / 255f)
                    input.putFloat(Color.blue(color) / 255f)
                }
            }
            input.rewind()
            interpreter.run(input, output)

            val left = if (xi == 0) 0 else ((xs[xi - 1] + TILE + sx0) / 2 - sx0).coerceAtLeast(0)
            val right = if (xi == xs.lastIndex) minOf(TILE, w - sx0) else ((sx0 + TILE + xs[xi + 1]) / 2 - sx0).coerceAtMost(TILE)
            val top = if (yi == 0) 0 else ((ys[yi - 1] + TILE + sy0) / 2 - sy0).coerceAtLeast(0)
            val bottom = if (yi == ys.lastIndex) minOf(TILE, h - sy0) else ((sy0 + TILE + ys[yi + 1]) / 2 - sy0).coerceAtMost(TILE)

            for (y in top until bottom) for (x in left until right) {
                val destBase = ((sy0 + y) * SCALE * outW) + (sx0 + x) * SCALE
                val srcBase = (y * SCALE * TILE * SCALE + x * SCALE) * 3
                for (dy in 0 until SCALE) for (dx in 0 until SCALE) {
                    val si = srcBase + (dy * TILE * SCALE + dx) * 3
                    val di = (destBase + dy * outW + dx) * 1
                    outputPixels[di] = Color.rgb(
                        (output[0][si].coerceIn(0f, 1f) * 255).roundToInt(),
                        (output[0][si + 1].coerceIn(0f, 1f) * 255).roundToInt(),
                        (output[0][si + 2].coerceIn(0f, 1f) * 255).roundToInt()
                    )
                }
            }
            done++
            progress((done * 100f / total).roundToInt())
        }
        return Bitmap.createBitmap(outputPixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    private fun starts(length: Int): List&lt;Int> {
        if (length &lt;= TILE) return listOf(0)
        val count = ceil((length - TILE).toDouble() / (TILE - OVERLAP)).toInt() + 1
        return (0 until count).map { ((length - TILE).toDouble() * it / (count - 1)).roundToInt() }.distinct()
    }

    override fun close() {
        try { interpreter.close() } catch (_: Exception) {}
        try { gpu?.close() } catch (_: Exception) {}
    }

    companion object {
        private const val TILE = 128
        private const val SCALE = 4
        private const val OVERLAP = 16
    }
}
