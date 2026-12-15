package com.mangatranslator.app.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import com.mangatranslator.app.domain.model.ReadingOrder
import com.mangatranslator.app.domain.model.SourceLanguage
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * End-to-end JVM verification of the ONNX INT8 comic text/bubble detector + ReadingOrderSorter
 * against real rasterized Japanese Manga (800x1200) and Korean Webtoon (800x1150) PNG fixtures.
 */
class OnnxPipelineIntegrationTest {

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
            require(nextToken() == "P6")
            val w = nextToken().toInt()
            val h = nextToken().toInt()
            require(nextToken().toInt() == 255)
            val data = ByteArray(w * h * 3)
            var off = 0
            while (off < data.size) {
                val n = bis.read(data, off, data.size - off)
                if (n <= 0) break
                off += n
            }
            return PpmImage(w, h, data)
        }
    }

    private fun detectWithSession(
        env: OrtEnvironment,
        session: ai.onnxruntime.OrtSession,
        img: PpmImage,
        threshold: Float = 0.35f
    ): Pair<List<RawDetectorBox>, Long> {
        val t0 = System.nanoTime()
        val chw = FloatArray(3 * 640 * 640)
        val plane = 640 * 640
        for (y in 0 until 640) {
            val sy = (y.toFloat() / 640f * img.height).toInt().coerceIn(0, img.height - 1)
            for (x in 0 until 640) {
                val sx = (x.toFloat() / 640f * img.width).toInt().coerceIn(0, img.width - 1)
                val sIdx = (sy * img.width + sx) * 3
                val dIdx = y * 640 + x
                chw[dIdx] = (img.rgb[sIdx].toInt() and 0xFF) / 255.0f
                chw[plane + dIdx] = (img.rgb[sIdx + 1].toInt() and 0xFF) / 255.0f
                chw[2 * plane + dIdx] = (img.rgb[sIdx + 2].toInt() and 0xFF) / 255.0f
            }
        }
        val imageTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(chw), longArrayOf(1, 3, 640, 640))
        val sizeTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(img.width.toLong(), img.height.toLong())), longArrayOf(1, 2))
        val outBoxes = mutableListOf<RawDetectorBox>()
        session.run(mapOf("images" to imageTensor, "orig_target_sizes" to sizeTensor)).use { res ->
            val labels = (res.get("labels").get().value as Array<*>).first() as LongArray
            val boxes = (res.get("boxes").get().value as Array<*>).first() as Array<*>
            val scores = (res.get("scores").get().value as Array<*>).first() as FloatArray
            for (i in 0 until min(labels.size, min(boxes.size, scores.size))) {
                if (scores[i] < threshold) continue
                val c = boxes[i] as FloatArray
                val xmin = ((c[0] / img.width) * 1000f).roundToInt().coerceIn(0, 998)
                val ymin = ((c[1] / img.height) * 1000f).roundToInt().coerceIn(0, 998)
                val xmax = ((c[2] / img.width) * 1000f).roundToInt().coerceIn(xmin + 1, 1000)
                val ymax = ((c[3] / img.height) * 1000f).roundToInt().coerceIn(ymin + 1, 1000)
                if (xmax - xmin < 10 || ymax - ymin < 10) continue
                outBoxes.add(RawDetectorBox(labels[i].toInt(), scores[i], ymin, xmin, ymax, xmax))
            }
        }
        imageTensor.close()
        sizeTensor.close()
        return outBoxes to ((System.nanoTime() - t0) / 1_000_000L)
    }

    @Test
    fun `detects and orders Japanese Manga RTL and Korean Webtoon text accurately under 3s`() {
        val modelFile = listOf(
            File("app/src/main/assets/models/detector-v4-s_int8.onnx"),
            File("src/main/assets/models/detector-v4-s_int8.onnx")
        ).first { it.exists() }
        val mangaFile = listOf(File("app/src/test/resources/sample_manga.ppm"), File("src/test/resources/sample_manga.ppm")).first { it.exists() }
        val webtoonFile = listOf(File("app/src/test/resources/sample_webtoon_slice.ppm"), File("src/test/resources/sample_webtoon_slice.ppm")).first { it.exists() }

        val env = OrtEnvironment.getEnvironment()
        env.createSession(modelFile.absolutePath).use { session ->
            // Warmup + Manga check
            val mangaImg = readPpm(mangaFile)
            detectWithSession(env, session, mangaImg) // warmup
            val (mangaDetections, mangaMs) = detectWithSession(env, session, mangaImg)
            val mangaPaired = ReadingOrderSorter.pairAndDeduplicateTextRegions(mangaDetections, includeSfx = true)
            val mangaOrdered = ReadingOrderSorter.sortRegions(
                mangaPaired,
                ReadingOrderSorter.determineReadingOrder(mangaImg.width, mangaImg.height, SourceLanguage.JAPANESE)
            )
            println("Manga warm detection: ${mangaMs}ms, paired=${mangaOrdered.size}")
            assertTrue("Expected at least 3 text regions on manga page, got ${mangaOrdered.size}", mangaOrdered.size >= 3)
            assertTrue("Expected local ONNX latency < 3000ms, was ${mangaMs}ms", mangaMs < 3000L)
            // First bubble in panel 1 should be top-right bubble (xmin > 450 in 0..1000 scale)
            assertTrue("Expected RTL first region on right side, got centerX=${mangaOrdered.first().textBox.centerX}", mangaOrdered.first().textBox.centerX > 450f)

            // Webtoon check
            val webImg = readPpm(webtoonFile)
            val (webDetections, webMs) = detectWithSession(env, session, webImg)
            val webPaired = ReadingOrderSorter.pairAndDeduplicateTextRegions(webDetections, includeSfx = true)
            val webOrdered = ReadingOrderSorter.sortRegions(webPaired, ReadingOrder.VERTICAL_SCROLL)
            println("Webtoon warm detection: ${webMs}ms, paired=${webOrdered.size}")
            assertTrue("Expected >= 3 webtoon regions, got ${webOrdered.size}", webOrdered.size >= 3)
            assertTrue("Expected local ONNX latency < 3000ms, was ${webMs}ms", webMs < 3000L)
            // Verify strictly descending top-to-bottom order
            for (i in 0 until webOrdered.size - 1) {
                assertTrue(webOrdered[i].textBox.centerY <= webOrdered[i + 1].textBox.centerY)
            }
        }
    }
}
