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
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.mangatranslator.app.domain.engine.SfxOnomatopoeiaLexicon
import com.mangatranslator.app.domain.model.OcrTextBlock
import com.mangatranslator.app.domain.model.SfxTranslationMode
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
 * Offline bundled CJK and Latin OCR engine powered by Google ML Kit Text Recognition v2
 * (Japanese, Korean, Chinese, and Latin bundled models, zero network latency).
 */
class MlKitCjkOcrEngine {

    private val ocrSemaphore = Semaphore(3)
    private val cropPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private val latinRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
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

    internal data class SupplementalBlockCandidate(
        val text: String,
        val box: RawDetectorBox
    )

    suspend fun recognizeRegions(
        pageBitmap: Bitmap,
        orderedRegions: List<PairedTextRegion>,
        sourceLanguage: SourceLanguage,
        sfxMode: SfxTranslationMode = SfxTranslationMode.IMPORTANT_ONLY
    ): OcrBatchResult = withContext(Dispatchers.Default) {
        val startNs = System.nanoTime()
        if (orderedRegions.isEmpty() && pageBitmap.width <= 0) {
            return@withContext OcrBatchResult(emptyList(), "NONE", 0L)
        }


        val probeResult = when (sourceLanguage) {
            SourceLanguage.ENGLISH -> ProbeScriptResult(ScriptKind.EN, -1, null)
            SourceLanguage.JAPANESE -> ProbeScriptResult(ScriptKind.JP, -1, null)
            SourceLanguage.KOREAN -> ProbeScriptResult(ScriptKind.KR, -1, null)
            SourceLanguage.CHINESE -> ProbeScriptResult(ScriptKind.ZH, -1, null)
            SourceLanguage.AUTO -> {
                val probes = orderedRegions.withIndex().sortedByDescending { it.value.textBox.area }.take(2)
                    .map { (index, paired) -> Triple(index + 1, paired, extractPaddedCrop(pageBitmap, paired.textBox)) }
                try {
                    detectDominantScript(probes, orderedRegions.any { it.isVertical })
                } finally {
                    probes.forEach { if (it.third !== pageBitmap) it.third.recycle() }
                }
            }
        }
        val resolvedScript = probeResult.script
        val recognizer = recognizerForScript(resolvedScript)

        val primaryBlocks = coroutineScope {
            orderedRegions.withIndex().chunked(3).flatMap { batch ->
                batch.map { (index, paired) -> async {
                    val id = index + 1
                    val crop = extractPaddedCrop(pageBitmap, paired.textBox)
                    try {
                        val isVert = if (resolvedScript == ScriptKind.EN) false else paired.isVertical
                        val isFreeText = paired.parentBubble == null && paired.textBox.classId == ReadingOrderSorter.CLASS_TEXT_FREE

                        var rawText = if (id == probeResult.probeId && probeResult.reusableText != null) {
                            formatOrderedText(probeResult.reusableText, isVert)
                        } else {
                            recognizeSingleCrop(recognizer, crop, isVert)
                        }
                        var usedRetryPass = false

                        // Retry weak/empty crops (especially white-on-black titles or outlined free text)
                        if (needsRetryOcr(rawText, paired.textBox)) {
                            val (retryText, retried) = retryCropWithContrastAndSibling(
                                crop = crop,
                                isVertical = isVert,
                                primaryScript = resolvedScript,
                                sourceLanguage = sourceLanguage,
                                currentText = rawText
                            )
                            if (retried) {
                                rawText = retryText
                                usedRetryPass = true
                            }
                        } else if (sourceLanguage == SourceLanguage.AUTO && !containsJapaneseKana(rawText) && !containsHangul(rawText)) {
                            // On mixed JP/ZH pages, cross-check pure-Hanzi dialogue/captions with Chinese OCR if JP read awkwardly
                            if (resolvedScript == ScriptKind.JP && paired.textBox.area >= 3000) {
                                val zhCandidate = recognizeSingleCrop(chineseRecognizer, crop, isVert)
                                if (cjkReadabilityScore(zhCandidate) > cjkReadabilityScore(rawText) + 1) {
                                    rawText = zhCandidate
                                }
                            }
                        }


                        val b = paired.textBox
                        val resolvedType = if (isFreeText) {
                            SfxOnomatopoeiaLexicon.classifyFreeTextType(rawText, b.area)
                        } else {
                            paired.textType
                        }

                        if (sfxMode == SfxTranslationMode.OFF && resolvedType == TextType.SFX) {
                            return@async null
                        }

                        val validText = if (resolvedType == TextType.SFX) {
                            SfxOnomatopoeiaLexicon.isPlausibleSfxText(rawText)
                        } else {
                            hasUsefulText(rawText)
                        }
                        if (!validText) return@async null

                        val pb = paired.parentBubble
                        OcrTextBlock(
                            id = id,
                            textBox2d = listOf(b.ymin, b.xmin, b.ymax, b.xmax),
                            parentBubbleBox2d = pb?.let { listOf(it.ymin, it.xmin, it.ymax, it.xmax) },
                            originalText = rawText,
                            textType = resolvedType,
                            isVertical = isVert,
                            confidence = b.confidence,
                            detectedScriptHint = resolvedScript.code,
                            ocrConfidence = computeOcrConfidence(rawText, b.confidence, usedRetryPass)
                        )
                    } finally {
                        if (crop !== pageBitmap) crop.recycle()
                    }
                } }.awaitAll().filterNotNull()
            }
        }

        // Supplemental offline pass: catch tiny breath/moan bubbles, floating notes, and outlined brush SFX missed by ONNX
        val existingZones = orderedRegions.flatMap { reg ->
            listOfNotNull(reg.textBox, reg.parentBubble)
        }
        val supplemental = discoverSupplementalBlocks(
            pageBitmap = pageBitmap,
            recognizer = recognizer,
            resolvedScript = resolvedScript,
            existingBoxes = existingZones,
            sfxMode = sfxMode,
            startId = primaryBlocks.size + 1
        )

        val mergedBlocks = (primaryBlocks + supplemental).mapIndexed { index, block ->
            block.copy(id = index + 1)
        }

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        OcrBatchResult(
            blocks = mergedBlocks,
            detectedScriptHint = resolvedScript.code,
            elapsedMs = elapsedMs
        )
    }

    private suspend fun retryCropWithContrastAndSibling(
        crop: Bitmap,
        isVertical: Boolean,
        primaryScript: ScriptKind,
        sourceLanguage: SourceLanguage,
        currentText: String
    ): Pair<String, Boolean> {
        var bestText = currentText
        var bestScore = cjkReadabilityScore(currentText)
        val primaryRec = recognizerForScript(primaryScript)

        // 1. Inverted grayscale pass (fixes white text inside black banners like chapter titles)
        val inverted = createInvertedBitmap(crop)
        val invText = recognizeSingleCrop(primaryRec, inverted, isVertical)
        val invScore = cjkReadabilityScore(invText)
        if (invScore > bestScore) {
            bestText = invText
            bestScore = invScore
        }

        // 2. High-contrast monochrome binarization (fixes stylized outlined lettering over screentones)
        val highContrast = createHighContrastSfxBitmap(crop)
        val hcText = recognizeSingleCrop(primaryRec, highContrast, isVertical)
        if (cjkReadabilityScore(hcText) > bestScore) {
            bestText = hcText
            bestScore = cjkReadabilityScore(hcText)
        }

        // 3. In AUTO mode, try sibling CJK recognizer (JP <-> ZH) on crop & inverted crop for mixed pages
        if (sourceLanguage == SourceLanguage.AUTO && (bestScore < 2 || (!containsJapaneseKana(bestText) && !containsHangul(bestText)))) {
            val siblingRec = when (primaryScript) {
                ScriptKind.JP -> chineseRecognizer
                ScriptKind.ZH -> japaneseRecognizer
                ScriptKind.KR, ScriptKind.EN -> null
            }
            if (siblingRec != null) {
                val sibText = recognizeSingleCrop(siblingRec, crop, isVertical)
                if (cjkReadabilityScore(sibText) > bestScore) {
                    bestText = sibText
                    bestScore = cjkReadabilityScore(sibText)
                }
                val sibInv = recognizeSingleCrop(siblingRec, inverted, isVertical)
                if (cjkReadabilityScore(sibInv) > bestScore) {
                    bestText = sibInv
                    bestScore = cjkReadabilityScore(sibInv)
                }
            }
        }

        if (inverted !== crop) inverted.recycle()
        if (highContrast !== crop) highContrast.recycle()
        return bestText to (bestText != currentText && hasUsefulText(bestText))
    }

    private suspend fun discoverSupplementalBlocks(
        pageBitmap: Bitmap,
        recognizer: TextRecognizer,
        resolvedScript: ScriptKind,
        existingBoxes: List<RawDetectorBox>,
        sfxMode: SfxTranslationMode,
        startId: Int
    ): List<OcrTextBlock> {
        if (resolvedScript == ScriptKind.EN) return emptyList()
        val w = pageBitmap.width
        val h = pageBitmap.height
        if (w < 120 || h < 120) return emptyList()

        // Scan overlapping top/bottom slices (and whole frame when small) at native resolution
        val sliceDefs = if (h > 700) {
            val sh = (h * 0.58f).roundToInt().coerceAtLeast(1)
            listOf(0 to sh, (h - sh).coerceAtLeast(0) to sh)
        } else {
            listOf(0 to h)
        }

        val rawCandidates = mutableListOf<SupplementalBlockCandidate>()
        for ((yOff, sliceH) in sliceDefs) {
            val sliceBmp = if (yOff == 0 && sliceH == h) {
                pageBitmap
            } else {
                Bitmap.createBitmap(pageBitmap, 0, yOff, w, sliceH)
            }
            scanSliceForSupplementalBlocks(recognizer, sliceBmp, yOff, w, h, confidence = 0.40f, out = rawCandidates)
            if (sfxMode != SfxTranslationMode.OFF && sliceBmp.width * sliceBmp.height <= 2_500_000) {
                val invSlice = createInvertedBitmap(sliceBmp)
                scanSliceForSupplementalBlocks(recognizer, invSlice, yOff, w, h, confidence = 0.34f, out = rawCandidates)
                invSlice.recycle()
            }
            if (sliceBmp !== pageBitmap) sliceBmp.recycle()
        }

        val accepted = filterSupplementalCandidates(rawCandidates, existingBoxes)
        var nextId = startId
        return accepted.mapNotNull { cand ->
            val type = SfxOnomatopoeiaLexicon.classifyFreeTextType(cand.text, cand.box.area)
            if (sfxMode == SfxTranslationMode.OFF && type == TextType.SFX) return@mapNotNull null
            if (type == TextType.SFX && !SfxOnomatopoeiaLexicon.isPlausibleSfxText(cand.text)) return@mapNotNull null
            val b = cand.box
            val isVert = b.height > b.width * 1.15f
            OcrTextBlock(
                id = nextId++,
                textBox2d = listOf(b.ymin, b.xmin, b.ymax, b.xmax),
                parentBubbleBox2d = null,
                originalText = cand.text,
                textType = type,
                isVertical = isVert,
                confidence = b.confidence,
                detectedScriptHint = resolvedScript.code,
                ocrConfidence = computeOcrConfidence(cand.text, b.confidence, usedRetryPass = false)
            )
        }
    }

    private suspend fun scanSliceForSupplementalBlocks(
        recognizer: TextRecognizer,
        sliceBmp: Bitmap,
        yOff: Int,
        pageW: Int,
        pageH: Int,
        confidence: Float,
        out: MutableList<SupplementalBlockCandidate>
    ) {
        val textRes = runCatching {
            ocrSemaphore.withPermit {
                recognizer.process(InputImage.fromBitmap(sliceBmp, 0)).await()
            }
        }.getOrNull() ?: return

        textRes.textBlocks.forEach { block ->
            val rect = block.boundingBox ?: return@forEach
            val cleanText = block.lines.joinToString("") { it.text.trim() }.trim()
            if (cleanText.isBlank()) return@forEach

            val nxmin = ((rect.left.toFloat() / pageW) * 1000f).roundToInt().coerceIn(0, 995)
            val nxmax = ((rect.right.toFloat() / pageW) * 1000f).roundToInt().coerceIn(nxmin + 1, 1000)
            val nymin = (((yOff + rect.top).toFloat() / pageH) * 1000f).roundToInt().coerceIn(0, 995)
            val nymax = (((yOff + rect.bottom).toFloat() / pageH) * 1000f).roundToInt().coerceIn(nymin + 1, 1000)

            out += SupplementalBlockCandidate(
                text = cleanText,
                box = RawDetectorBox(
                    classId = ReadingOrderSorter.CLASS_TEXT_FREE,
                    confidence = confidence,
                    ymin = nymin,
                    xmin = nxmin,
                    ymax = nymax,
                    xmax = nxmax
                )
            )
        }
    }

    private fun needsRetryOcr(rawText: String, box: RawDetectorBox): Boolean {
        if (rawText.isBlank()) return true
        if (!hasUsefulText(rawText)) return true
        // Large banners/blocks reading only 1 noisy character almost always failed on dark/outlined inversion
        val cjkLen = rawText.count { !it.isWhitespace() }
        return box.area >= 8000 && cjkLen <= 1
    }

    private fun recognizerForScript(script: ScriptKind): TextRecognizer = when (script) {
        ScriptKind.JP -> japaneseRecognizer
        ScriptKind.KR -> koreanRecognizer
        ScriptKind.ZH -> chineseRecognizer
        ScriptKind.EN -> latinRecognizer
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
        val boxVert = (box.ymax - box.ymin) > (box.xmax - box.xmin) * 1.15f
        val (script, precomputed) = when (sourceLanguage) {
            SourceLanguage.ENGLISH -> ScriptKind.EN to null
            SourceLanguage.JAPANESE -> ScriptKind.JP to null
            SourceLanguage.KOREAN -> ScriptKind.KR to null
            SourceLanguage.CHINESE -> ScriptKind.ZH to null
            SourceLanguage.AUTO -> {
                val probe = detectDominantScript(listOf(Triple(1, PairedTextRegion(box, null, TextType.DIALOGUE, boxVert), crop)))
                probe.script to probe.reusableText
            }
        }
        val isVert = if (script == ScriptKind.EN) false else boxVert
        val recognizer = recognizerForScript(script)
        var text = if (precomputed != null) {
            formatOrderedText(precomputed, isVert)
        } else {
            recognizeSingleCrop(recognizer, crop, isVert)
        }
        if (needsRetryOcr(text, box)) {
            val (retryText, retried) = retryCropWithContrastAndSibling(crop, isVert, script, sourceLanguage, text)
            if (retried) text = retryText
        }
        if (crop !== pageBitmap) crop.recycle()
        text
    }

    private fun computeOcrConfidence(text: String, detectorConfidence: Float, usedRetryPass: Boolean): Float {
        var score = detectorConfidence.coerceIn(0.25f, 1.0f)
        if (usedRetryPass) score *= 0.80f
        if (text.trim().length <= 1) score *= 0.65f
        return score.coerceIn(0.15f, 1.0f)
    }

    private data class ProbeScriptResult(
        val script: ScriptKind,
        val probeId: Int,
        val reusableText: Text?
    )

    private suspend fun detectDominantScript(
        crops: List<Triple<Int, PairedTextRegion, Bitmap>>,
        hasVerticalCrops: Boolean = crops.any { it.second.isVertical }
    ): ProbeScriptResult {
        if (crops.isEmpty()) return ProbeScriptResult(ScriptKind.JP, -1, null)
        // Inspect up to top 2 distinct largest crops so one Chinese scan bubble doesn't hide Japanese Kana elsewhere
        val rankedCrops = crops.sortedByDescending { it.second.textBox.area }.take(2)
        var firstJpRes: Text? = null
        var firstJpText = ""
        var firstProbeId = -1

        for ((idx, item) in rankedCrops.withIndex()) {
            val probeId = item.first
            val probeBitmap = item.third
            val jpRes = runCatching {
                ocrSemaphore.withPermit {
                    japaneseRecognizer.process(InputImage.fromBitmap(probeBitmap, 0)).await()
                }
            }.getOrNull()
            val jpText = jpRes?.text.orEmpty()
            if (idx == 0) {
                firstJpRes = jpRes
                firstJpText = jpText
                firstProbeId = probeId
            }
            if (containsJapaneseKana(jpText)) {
                return ProbeScriptResult(ScriptKind.JP, probeId, jpRes)
            }

            val krRes = runCatching {
                ocrSemaphore.withPermit {
                    koreanRecognizer.process(InputImage.fromBitmap(probeBitmap, 0)).await()
                }
            }.getOrNull()
            val krText = krRes?.text.orEmpty()
            if (containsHangul(krText)) {
                return ProbeScriptResult(ScriptKind.KR, probeId, krRes)
            }
        }

        val primaryBitmap = rankedCrops.first().third
        val zhRes = runCatching {
            ocrSemaphore.withPermit {
                chineseRecognizer.process(InputImage.fromBitmap(primaryBitmap, 0)).await()
            }
        }.getOrNull()
        val zhText = zhRes?.text.orEmpty()

        val hasHanzi = containsHanzi(firstJpText) || containsHanzi(zhText)
        if (!hasHanzi) {
            val latinRes = runCatching {
                ocrSemaphore.withPermit {
                    latinRecognizer.process(InputImage.fromBitmap(primaryBitmap, 0)).await()
                }
            }.getOrNull()
            val latinText = latinRes?.text.orEmpty()
            if (containsLatinLetter(latinText)) {
                return ProbeScriptResult(ScriptKind.EN, firstProbeId, latinRes)
            }
            if (containsLatinLetter(firstJpText)) {
                return ProbeScriptResult(ScriptKind.EN, -1, null)
            }
        }

        return when {
            zhText.length > firstJpText.length && !hasVerticalCrops -> ProbeScriptResult(ScriptKind.ZH, firstProbeId, zhRes)
            firstJpText.isNotBlank() -> ProbeScriptResult(ScriptKind.JP, firstProbeId, firstJpRes)
            zhText.isNotBlank() -> ProbeScriptResult(ScriptKind.ZH, firstProbeId, zhRes)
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
     * Crops each text box with bounded padding (6..16px) and upscales tiny regions to >=112px
     * so wide banners don't drag distant sky/artwork into the OCR crop margin.
     */
    private fun extractPaddedCrop(source: Bitmap, box: RawDetectorBox): Bitmap {
        val w = source.width
        val h = source.height
        val padX = ((box.xmax - box.xmin) / 1000f * w * 0.04f).roundToInt().coerceIn(6, 16)
        val padY = ((box.ymax - box.ymin) / 1000f * h * 0.04f).roundToInt().coerceIn(6, 16)

        val left = ((box.xmin / 1000f) * w).roundToInt().minus(padX).coerceIn(0, max(0, w - 2))
        val top = ((box.ymin / 1000f) * h).roundToInt().minus(padY).coerceIn(0, max(0, h - 2))
        val right = ((box.xmax / 1000f) * w).roundToInt().plus(padX).coerceIn(left + 2, w)
        val bottom = ((box.ymax / 1000f) * h).roundToInt().plus(padY).coerceIn(top + 2, h)

        val cropW = (right - left).coerceAtLeast(1)
        val cropH = (bottom - top).coerceAtLeast(1)
        val minTargetDim = 112
        val maxTargetDim = 1600
        val minDim = min(cropW, cropH).coerceAtLeast(1)
        val maxDim = max(cropW, cropH).coerceAtLeast(1)
        val scale = when {
            maxDim > maxTargetDim -> maxTargetDim.toFloat() / maxDim
            minDim < minTargetDim -> minTargetDim.toFloat() / minDim
            else -> 1f
        }
        val scaledW = (cropW * scale).roundToInt().coerceIn(1, maxTargetDim)
        val scaledH = (cropH * scale).roundToInt().coerceIn(1, maxTargetDim)

        val borderPad = 14
        val padded = Bitmap.createBitmap(scaledW + borderPad * 2, scaledH + borderPad * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(padded)
        canvas.drawColor(sampleBorderMedianColor(source, left, top, right, bottom))
        canvas.drawBitmap(
            source,
            Rect(left, top, right, bottom),
            Rect(borderPad, borderPad, borderPad + scaledW, borderPad + scaledH),
            cropPaint
        )
        return padded
    }

    private fun sampleBorderMedianColor(bmp: Bitmap, left: Int, top: Int, right: Int, bottom: Int): Int {
        val sx1 = left.coerceIn(0, bmp.width - 1)
        val sx2 = (right - 1).coerceIn(0, bmp.width - 1)
        val sy1 = top.coerceIn(0, bmp.height - 1)
        val sy2 = (bottom - 1).coerceIn(0, bmp.height - 1)
        val mx = ((sx1 + sx2) / 2).coerceIn(0, bmp.width - 1)
        val my = ((sy1 + sy2) / 2).coerceIn(0, bmp.height - 1)
        val samples = intArrayOf(
            bmp.getPixel(sx1, sy1),
            bmp.getPixel(mx, sy1),
            bmp.getPixel(sx2, sy1),
            bmp.getPixel(sx1, my),
            bmp.getPixel(sx2, my),
            bmp.getPixel(sx1, sy2),
            bmp.getPixel(mx, sy2),
            bmp.getPixel(sx2, sy2)
        )
        var darkCount = 0
        for (c in samples) {
            val lum = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
            if (lum < 128.0) darkCount++
        }
        return if (darkCount > samples.size / 2) Color.BLACK else Color.WHITE
    }

    private fun createInvertedBitmap(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val lum = (((p ushr 16) and 0xFF) * 30 + ((p ushr 8) and 0xFF) * 59 + (p and 0xFF) * 11) / 100
            val inv = (255 - lum).coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (inv shl 16) or (inv shl 8) or inv
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Stretches contrast into sharp monochrome black-on-white strokes using majority background polarity
     * instead of a single corner pixel so dark banners and outlined SFX binarize reliably.
     */
    private fun createHighContrastSfxBitmap(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        var minLum = 255
        var maxLum = 0
        var darkSamples = 0
        var brightSamples = 0
        for (i in pixels.indices step 2) {
            val p = pixels[i]
            val lum = (((p ushr 16) and 0xFF) * 30 + ((p ushr 8) and 0xFF) * 59 + (p and 0xFF) * 11) / 100
            if (lum < minLum) minLum = lum
            if (lum > maxLum) maxLum = lum
            if (lum < 128) darkSamples++ else brightSamples++
        }
        val range = (maxLum - minLum).coerceAtLeast(1)
        val invert = darkSamples > brightSamples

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

    private fun containsHanzi(text: String): Boolean =
        text.any { ch -> ch in '\u4E00'..'\u9FFF' || ch in '\u3400'..'\u4DBF' || ch in '\uF900'..'\uFAFF' }

    private fun containsLatinLetter(text: String): Boolean =
        text.any { ch -> ch in 'A'..'Z' || ch in 'a'..'z' }

    fun close() {
        runCatching { latinRecognizer.close() }
        runCatching { japaneseRecognizer.close() }
        runCatching { koreanRecognizer.close() }
        runCatching { chineseRecognizer.close() }
    }

    private enum class ScriptKind(val code: String) {
        JP("JP"),
        KR("KR"),
        ZH("ZH"),
        EN("EN")
    }

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")

        internal fun hasUsefulText(raw: String): Boolean {
            val cleaned = raw.trim()
            if (cleaned.isEmpty()) return false
            return cleaned.any { it.isLetterOrDigit() || SfxOnomatopoeiaLexicon.hasCjkScriptGlyph(it.toString()) }
        }

        internal fun cjkReadabilityScore(raw: String): Int {
            val cleaned = raw.trim()
            if (cleaned.isEmpty()) return 0
            var score = 0
            for (ch in cleaned) {
                score += when {
                    ch in '\u3040'..'\u30FF' || ch in '\u4E00'..'\u9FFF' || ch in '\uAC00'..'\uD7AF' -> 3
                    ch.isLetter() -> 1
                    else -> 0
                }
            }
            return score
        }

        /**
         * Filters ML Kit supplemental text blocks so only genuine missed CJK regions outside
         * existing ONNX boxes are added, ignoring background English labels or overlapping duplicates.
         */
        internal fun filterSupplementalCandidates(
            candidates: List<SupplementalBlockCandidate>,
            existingBoxes: List<RawDetectorBox>
        ): List<SupplementalBlockCandidate> {
            val kept = mutableListOf<SupplementalBlockCandidate>()
            for (cand in candidates.sortedByDescending { it.box.confidence }) {
                val b = cand.box
                if (!SfxOnomatopoeiaLexicon.hasCjkScriptGlyph(cand.text)) continue
                if (b.width < 12 || b.height < 12 || b.area < 240) continue
                if (b.width > 750 && b.height > 450) continue

                val overlapsExisting = existingBoxes.any { ex ->
                    ReadingOrderSorter.computeIoU(ex, b) > 0.16f ||
                        isCenterInside(b, ex) ||
                        boxContainment(b, ex) >= 0.45f ||
                        boxContainment(ex, b) >= 0.55f
                }
                if (overlapsExisting) continue

                val duplicatesKept = kept.any { prev ->
                    ReadingOrderSorter.computeIoU(prev.box, b) > 0.32f ||
                        isCenterInside(b, prev.box) ||
                        boxContainment(b, prev.box) >= 0.50f
                }
                if (!duplicatesKept) {
                    kept += cand
                }
            }
            return kept
        }

        private fun isCenterInside(inner: RawDetectorBox, outer: RawDetectorBox): Boolean =
            inner.centerX >= outer.xmin && inner.centerX <= outer.xmax &&
                inner.centerY >= outer.ymin && inner.centerY <= outer.ymax

        private fun boxContainment(inner: RawDetectorBox, outer: RawDetectorBox): Float {
            val ix1 = max(inner.xmin, outer.xmin)
            val iy1 = max(inner.ymin, outer.ymin)
            val ix2 = min(inner.xmax, outer.xmax)
            val iy2 = min(inner.ymax, outer.ymax)
            val iw = (ix2 - ix1).coerceAtLeast(0)
            val ih = (iy2 - iy1).coerceAtLeast(0)
            return (iw * ih).toFloat() / inner.area.coerceAtLeast(1)
        }
    }
}
