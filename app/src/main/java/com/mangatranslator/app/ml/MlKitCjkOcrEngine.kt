package com.mangatranslator.app.ml

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.mangatranslator.app.domain.engine.SfxOnomatopoeiaLexicon
import com.mangatranslator.app.domain.model.OcrTextBlock
import com.mangatranslator.app.domain.model.SourceLanguage
import com.mangatranslator.app.domain.model.TextType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Offline bundled CJK OCR engine powered by Google ML Kit Text Recognition v2
 * (Japanese, Korean, and Chinese bundled models — zero network latency).
 */
class MlKitCjkOcrEngine {

    private val ocrSemaphore = Semaphore(3)
    private val cropPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private val japaneseRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }
    private val koreanRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }
    private val chineseRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    data class OcrBatchResult(
        val blocks: List<OcrTextBlock>,
        val detectedScriptHint: String,
        val elapsedMs: Long
    )

    suspend fun recognizeRegions(
        pageBitmap: Bitmap,
        orderedRegions: List<PairedTextRegion>,
        sourceLanguage: SourceLanguage
    ): OcrBatchResult = withContext(Dispatchers.Default) {
        val startNs = System.nanoTime()
        if (orderedRegions.isEmpty()) {
            return@withContext OcrBatchResult(emptyList(), "NONE", 0L)
        }

        // Pre-prepare padded, minimum-sized crops on CPU
        val preparedCrops = orderedRegions.mapIndexed { index, paired ->
            val crop = extractPaddedCrop(pageBitmap, paired.textBox)
            Triple(index + 1, paired, crop)
        }

        // Resolve page script on the largest/highest-confidence crop if AUTO (reusing probe Text result)
        val probeResult = when (sourceLanguage) {
            SourceLanguage.JAPANESE -> ProbeScriptResult(ScriptKind.JP, -1, null)
            SourceLanguage.KOREAN -> ProbeScriptResult(ScriptKind.KR, -1, null)
            SourceLanguage.CHINESE -> ProbeScriptResult(ScriptKind.ZH, -1, null)
            SourceLanguage.AUTO -> detectDominantScript(preparedCrops)
        }
        val resolvedScript = probeResult.script

        val recognizer = when (resolvedScript) {
            ScriptKind.JP -> japaneseRecognizer
            ScriptKind.KR -> koreanRecognizer
            ScriptKind.ZH -> chineseRecognizer
        }

        val ocrBlocks = coroutineScope {
            preparedCrops.map { (id, paired, crop) ->
                async {
                    var rawText = if (id == probeResult.probeId && probeResult.reusableText != null) {
                        formatOrderedText(probeResult.reusableText, paired.isVertical)
                    } else {
                        recognizeSingleCrop(recognizer, crop, paired.isVertical)
                    }
                    var usedRetryPass = false
                    if (rawText.isBlank() || (paired.textType == TextType.SFX && !SfxOnomatopoeiaLexicon.isPlausibleSfxText(rawText))) {
                        val enhanced = createHighContrastSfxBitmap(crop)
                        val retryText = recognizeSingleCrop(recognizer, enhanced, paired.isVertical)
                        if (enhanced !== crop) enhanced.recycle()
                        if (retryText.isNotBlank() && (paired.textType != TextType.SFX || SfxOnomatopoeiaLexicon.isPlausibleSfxText(retryText))) {
                            rawText = retryText
                            usedRetryPass = true
                        }
                    }
                    if (crop !== pageBitmap) {
                        crop.recycle()
                    }
                    val validText = if (paired.textType == TextType.SFX) {
                        SfxOnomatopoeiaLexicon.isPlausibleSfxText(rawText)
                    } else {
                        rawText.isNotBlank()
                    }
                    if (!validText) null else {
                        val b = paired.textBox
                        val pb = paired.parentBubble
                        val ocrConf = computeOcrConfidence(rawText, b.confidence, usedRetryPass)
                        OcrTextBlock(
                            id = id,
                            textBox2d = listOf(b.ymin, b.xmin, b.ymax, b.xmax),
                            parentBubbleBox2d = pb?.let { listOf(it.ymin, it.xmin, it.ymax, it.xmax) },
                            originalText = rawText,
                            textType = paired.textType,
                            isVertical = paired.isVertical,
                            confidence = b.confidence,
                            detectedScriptHint = resolvedScript.code,
                            ocrConfidence = ocrConf
                        )
                    }
                }
            }.awaitAll().filterNotNull()
        }

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        OcrBatchResult(
            blocks = ocrBlocks,
            detectedScriptHint = resolvedScript.code,
            elapsedMs = elapsedMs
        )
    }

    suspend fun recognizeManualCrop(
        pageBitmap: Bitmap,
        box2d: List<Int>,
        sourceLanguage: SourceLanguage
    ): String = withContext(Dispatchers.Default) {
        if (box2d.size < 4) return@withContext ""
        val box = RawDetectorBox(
            classId = ReadingOrderSorter.CLASS_TEXT_BUBBLE,
            confidence = 1.0f,
            ymin = box2d[0],
            xmin = box2d[1],
            ymax = box2d[2],
            xmax = box2d[3]
        )
        val crop = extractPaddedCrop(pageBitmap, box)
        val isVert = (box.ymax - box.ymin) > (box.xmax - box.xmin) * 1.15f
        val (recognizer, precomputed) = when (sourceLanguage) {
            SourceLanguage.JAPANESE -> japaneseRecognizer to null
            SourceLanguage.KOREAN -> koreanRecognizer to null
            SourceLanguage.CHINESE -> chineseRecognizer to null
            SourceLanguage.AUTO -> {
                val probe = detectDominantScript(listOf(Triple(1, PairedTextRegion(box, null, TextType.DIALOGUE, isVert), crop)))
                val rec = when (probe.script) {
                    ScriptKind.JP -> japaneseRecognizer
                    ScriptKind.KR -> koreanRecognizer
                    ScriptKind.ZH -> chineseRecognizer
                }
                rec to probe.reusableText
            }
        }
        var text = if (precomputed != null) {
            formatOrderedText(precomputed, isVert)
        } else {
            recognizeSingleCrop(recognizer, crop, isVert)
        }
        if (text.isBlank()) {
            val enhanced = createHighContrastSfxBitmap(crop)
            text = recognizeSingleCrop(recognizer, enhanced, isVert)
            if (enhanced !== crop) enhanced.recycle()
        }
        if (crop !== pageBitmap) crop.recycle()
        text
    }

    private fun computeOcrConfidence(text: String, detectorConfidence: Float, usedRetryPass: Boolean): Float {
        var score = detectorConfidence.coerceIn(0.25f, 1.0f)
        if (usedRetryPass) score *= 0.72f
        if (text.trim().length <= 1) score *= 0.65f
        return score.coerceIn(0.15f, 1.0f)
    }

    private data class ProbeScriptResult(
        val script: ScriptKind,
        val probeId: Int,
        val reusableText: Text?
    )

    private suspend fun detectDominantScript(
        crops: List<Triple<Int, PairedTextRegion, Bitmap>>
    ): ProbeScriptResult {
        // Probe the largest text crop using JP + KR first (covers Kana, Kanji, and Hangul)
        val probeItem = crops.maxByOrNull { it.second.textBox.area }
            ?: return ProbeScriptResult(ScriptKind.JP, -1, null)
        val probeId = probeItem.first
        val probeBitmap = probeItem.third

        val jpRes = runCatching {
            ocrSemaphore.withPermit {
                japaneseRecognizer.process(InputImage.fromBitmap(probeBitmap, 0)).await()
            }
        }.getOrNull()
        val jpText = jpRes?.text.orEmpty()
        if (containsJapaneseKana(jpText)) return ProbeScriptResult(ScriptKind.JP, probeId, jpRes)

        val krRes = runCatching {
            ocrSemaphore.withPermit {
                koreanRecognizer.process(InputImage.fromBitmap(probeBitmap, 0)).await()
            }
        }.getOrNull()
        val krText = krRes?.text.orEmpty()
        if (containsHangul(krText)) return ProbeScriptResult(ScriptKind.KR, probeId, krRes)

        // Check Chinese if pure Hanzi/Latin without Kana or Hangul
        val zhRes = runCatching {
            ocrSemaphore.withPermit {
                chineseRecognizer.process(InputImage.fromBitmap(probeBitmap, 0)).await()
            }
        }.getOrNull()
        val zhText = zhRes?.text.orEmpty()

        // If vertical text is prominent across crops, lean JP unless pure Chinese characters strongly win
        val hasVerticalCrops = crops.any { it.second.isVertical }
        return when {
            zhText.length > jpText.length && !hasVerticalCrops -> ProbeScriptResult(ScriptKind.ZH, probeId, zhRes)
            jpText.isNotBlank() -> ProbeScriptResult(ScriptKind.JP, probeId, jpRes)
            zhText.isNotBlank() -> ProbeScriptResult(ScriptKind.ZH, probeId, zhRes)
            krText.isNotBlank() -> ProbeScriptResult(ScriptKind.KR, probeId, krRes)
            else -> ProbeScriptResult(ScriptKind.JP, -1, null)
        }
    }

    private suspend fun recognizeSingleCrop(
        recognizer: TextRecognizer,
        crop: Bitmap,
        isVertical: Boolean
    ): String {
        val result: Text = runCatching {
            ocrSemaphore.withPermit {
                recognizer.process(InputImage.fromBitmap(crop, 0)).await()
            }
        }.getOrNull() ?: return ""
        return formatOrderedText(result, isVertical)
    }

    private fun formatOrderedText(result: Text, isVertical: Boolean): String {
        if (result.textBlocks.isEmpty()) return ""

        // For vertical manga bubbles, sort text blocks right-to-left by boundingBox centerX
        val orderedBlocks = if (isVertical) {
            result.textBlocks.sortedWith(
                compareByDescending<Text.TextBlock> { it.boundingBox?.centerX() ?: 0 }
                    .thenBy { it.boundingBox?.top ?: 0 }
            )
        } else {
            result.textBlocks.sortedWith(
                compareBy<Text.TextBlock> { it.boundingBox?.top ?: 0 }
                    .thenBy { it.boundingBox?.left ?: 0 }
            )
        }

        val joined = orderedBlocks.joinToString(separator = if (isVertical) "" else " ") { block ->
            val lines = if (isVertical) {
                block.lines.sortedByDescending { it.boundingBox?.centerX() ?: 0 }
            } else {
                block.lines.sortedBy { it.boundingBox?.top ?: 0 }
            }
            lines.joinToString(separator = if (isVertical) "" else " ") { it.text.trim() }
        }
        return joined.trim().replace(WHITESPACE_REGEX, " ")
    }

    /**
     * Crops each text box with margin padding directly into a single border-padded bitmap
     * ensuring minimum 112px side length so ML Kit handles tiny text and vertical furigana reliably.
     */
    private fun extractPaddedCrop(source: Bitmap, box: RawDetectorBox): Bitmap {
        val w = source.width
        val h = source.height
        val padX = ((box.xmax - box.xmin) / 1000f * w * 0.10f).roundToInt().coerceAtLeast(8)
        val padY = ((box.ymax - box.ymin) / 1000f * h * 0.10f).roundToInt().coerceAtLeast(8)

        val left = ((box.xmin / 1000f) * w).roundToInt().minus(padX).coerceIn(0, max(0, w - 2))
        val top = ((box.ymin / 1000f) * h).roundToInt().minus(padY).coerceIn(0, max(0, h - 2))
        val right = ((box.xmax / 1000f) * w).roundToInt().plus(padX).coerceIn(left + 2, w)
        val bottom = ((box.ymax / 1000f) * h).roundToInt().plus(padY).coerceIn(top + 2, h)

        val cropW = (right - left).coerceAtLeast(1)
        val cropH = (bottom - top).coerceAtLeast(1)
        val minTargetDim = 112
        val scale = if (min(cropW, cropH) < minTargetDim) {
            minTargetDim.toFloat() / min(cropW, cropH).coerceAtLeast(1)
        } else {
            1f
        }
        val scaledW = (cropW * scale).roundToInt().coerceAtLeast(cropW)
        val scaledH = (cropH * scale).roundToInt().coerceAtLeast(cropH)

        val borderPad = 16
        val padded = Bitmap.createBitmap(scaledW + borderPad * 2, scaledH + borderPad * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(padded)
        // Fill border with sampled edge pixel tone to avoid confusing black/white comic margins
        canvas.drawColor(sampleCornerLuminanceColor(source, left, top))
        canvas.drawBitmap(
            source,
            Rect(left, top, right, bottom),
            Rect(borderPad, borderPad, borderPad + scaledW, borderPad + scaledH),
            cropPaint
        )
        return padded
    }

    private fun sampleCornerLuminanceColor(bmp: Bitmap, x: Int, y: Int): Int {
        val c1 = bmp.getPixel(x.coerceIn(0, bmp.width - 1), y.coerceIn(0, bmp.height - 1))
        val lum = 0.299 * Color.red(c1) + 0.587 * Color.green(c1) + 0.114 * Color.blue(c1)
        return if (lum > 140) Color.WHITE else Color.BLACK
    }

    /**
     * Stretches contrast into sharp monochrome black-on-white strokes so ML Kit reads stylized,
     * outlined, or halftone-textured Japanese SFX lettering far more reliably.
     */
    private fun createHighContrastSfxBitmap(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        var minLum = 255
        var maxLum = 0
        for (p in pixels) {
            val lum = (((p ushr 16) and 0xFF) * 30 + ((p ushr 8) and 0xFF) * 59 + (p and 0xFF) * 11) / 100
            if (lum < minLum) minLum = lum
            if (lum > maxLum) maxLum = lum
        }
        val range = (maxLum - minLum).coerceAtLeast(1)
        val mid = minLum + range * 0.48f
        val p0 = pixels[0]
        val cornerLum = (((p0 ushr 16) and 0xFF) * 30 + ((p0 ushr 8) and 0xFF) * 59 + (p0 and 0xFF) * 11) / 100f
        val invert = cornerLum < mid

        for (i in pixels.indices) {
            val p = pixels[i]
            val lum = (((p ushr 16) and 0xFF) * 30 + ((p ushr 8) and 0xFF) * 59 + (p and 0xFF) * 11) / 100f
            val normalized = ((lum - minLum) * 255f / range).coerceIn(0f, 255f)
            val darkInk = if (invert) normalized > 145f else normalized < 115f
            pixels[i] = if (darkInk) Color.BLACK else Color.WHITE
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun containsJapaneseKana(text: String): Boolean =
        text.any { ch -> ch in '\u3040'..'\u309F' || ch in '\u30A0'..'\u30FF' }

    private fun containsHangul(text: String): Boolean =
        text.any { ch -> ch in '\uAC00'..'\uD7AF' || ch in '\u3130'..'\u318F' }

    fun close() {
        runCatching { japaneseRecognizer.close() }
        runCatching { koreanRecognizer.close() }
        runCatching { chineseRecognizer.close() }
    }

    private enum class ScriptKind(val code: String) {
        JP("JP"),
        KR("KR"),
        ZH("ZH")
    }

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
    }
}
