package com.mangatranslator.app.ml

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.TensorInfo
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.FloatBuffer
import java.nio.LongBuffer

class OnnxModelInspectorTest {

    private data class PpmImage(val width: Int, val height: Int, val rgb: ByteArray)

    private fun readPpm(file: File): PpmImage {
        BufferedInputStream(FileInputStream(file)).use { bis ->
            fun nextToken(): String {
                val sb = StringBuilder()
                var b = bis.read()
                while (b != -1 && b <= 32) b = bis.read()
                while (b != -1 && b > 32) {
                    sb.append(b.toChar())
                    b = bis.read()
                }
                return sb.toString()
            }
            val magic = nextToken()
            require(magic == "P6") { "Unsupported PPM magic: $magic" }
            val w = nextToken().toInt()
            val h = nextToken().toInt()
            val maxVal = nextToken().toInt()
            require(maxVal == 255) { "Expected maxVal 255, got $maxVal" }
            val data = ByteArray(w * h * 3)
            var offset = 0
            while (offset < data.size) {
                val n = bis.read(data, offset, data.size - offset)
                if (n <= 0) break
                offset += n
            }
            return PpmImage(w, h, data)
        }
    }

    private fun resizeToChw640(img: PpmImage): FloatArray {
        val out = FloatArray(3 * 640 * 640)
        val plane = 640 * 640
        for (y in 0 until 640) {
            val srcY = (y.toFloat() / 640f * img.height).toInt().coerceIn(0, img.height - 1)
            for (x in 0 until 640) {
                val srcX = (x.toFloat() / 640f * img.width).toInt().coerceIn(0, img.width - 1)
                val srcIdx = (srcY * img.width + srcX) * 3
                val r = (img.rgb[srcIdx].toInt() and 0xFF) / 255.0f
                val g = (img.rgb[srcIdx + 1].toInt() and 0xFF) / 255.0f
                val b = (img.rgb[srcIdx + 2].toInt() and 0xFF) / 255.0f
                val dstIdx = y * 640 + x
                out[dstIdx] = r
                out[plane + dstIdx] = g
                out[2 * plane + dstIdx] = b
            }
        }
        return out
    }

    @Test
    fun inspectDetectorModelMetadataAndRunRealSampleInference() {
        val modelFile = listOf(
            File("app/src/main/assets/models/detector-v4-s_int8.onnx"),
            File("src/main/assets/models/detector-v4-s_int8.onnx")
        ).firstOrNull { it.exists() }
            ?: error("Could not find detector-v4-s_int8.onnx in ${File(".").absolutePath}")

        val mangaPpm = listOf(
            File("app/src/test/resources/sample_manga.ppm"),
            File("src/test/resources/sample_manga.ppm")
        ).first { it.exists() }

        val webtoonPpm = listOf(
            File("app/src/test/resources/sample_webtoon_slice.ppm"),
            File("src/test/resources/sample_webtoon_slice.ppm")
        ).first { it.exists() }

        val env = OrtEnvironment.getEnvironment()
        env.createSession(modelFile.absolutePath).use { session ->
            println("=== MODEL INPUTS ===")
            session.inputInfo.forEach { (name, info) -> println("INPUT '$name': ${info.info}") }
            println("=== MODEL OUTPUTS ===")
            session.outputInfo.forEach { (name, info) -> println("OUTPUT '$name': ${info.info}") }

            listOf("sample_manga" to mangaPpm, "sample_webtoon" to webtoonPpm).forEach { (label, file) ->
                val img = readPpm(file)
                val chw = resizeToChw640(img)
                val inputs = mutableMapOf<String, OnnxTensor>()
                for ((name, info) in session.inputInfo) {
                    val tInfo = info.info as TensorInfo
                    if (tInfo.type == OnnxJavaType.FLOAT) {
                        inputs[name] = OnnxTensor.createTensor(env, FloatBuffer.wrap(chw), longArrayOf(1, 3, 640, 640))
                    } else if (tInfo.type == OnnxJavaType.INT64) {
                        inputs[name] = OnnxTensor.createTensor(
                            env,
                            LongBuffer.wrap(longArrayOf(img.width.toLong(), img.height.toLong())),
                            longArrayOf(1, 2)
                        )
                    }
                }

                // Run cold + warm
                repeat(2) { runIdx ->
                    val t0 = System.nanoTime()
                    session.run(inputs).use { results ->
                        val ms = (System.nanoTime() - t0) / 1_000_000L
                        println("[$label] run#$runIdx inference: ${ms}ms (${img.width}x${img.height})")
                        if (runIdx == 1) {
                            for (entry in results) {
                                val raw = entry.value.value
                                println("  out[${entry.key}] -> type=${raw?.javaClass?.simpleName}")
                                when (raw) {
                                    is Array<*> -> {
                                        val row0 = raw.firstOrNull()
                                        when (row0) {
                                            is LongArray -> println("    first 15 labels: ${row0.take(15)}")
                                            is FloatArray -> println("    first 15 scores: ${row0.take(15)}")
                                            is Array<*> -> {
                                                val preview = row0.take(10).map { el ->
                                                    (el as? FloatArray)?.toList() ?: el.toString()
                                                }
                                                println("    first 10 boxes: $preview")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        assertTrue(results.size() > 0)
                    }
                }
                inputs.values.forEach { it.close() }
            }
        }
    }
}
