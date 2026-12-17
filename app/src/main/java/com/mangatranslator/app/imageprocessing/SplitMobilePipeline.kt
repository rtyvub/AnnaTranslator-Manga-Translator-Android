package com.mangatranslator.app.imageprocessing

import android.graphics.Bitmap
import com.mangatranslator.app.core.NetworkResult
import com.mangatranslator.app.domain.engine.TextBatchTranslator
import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.OcrTextBlock
import com.mangatranslator.app.domain.model.PageTranslationResponse
import com.mangatranslator.app.domain.model.PipelineMetrics
import com.mangatranslator.app.domain.model.ReadingOrder
import com.mangatranslator.app.domain.model.SfxTranslationMode
import com.mangatranslator.app.domain.model.TextType
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.ml.ComicDetector
import com.mangatranslator.app.ml.MlKitCjkOcrEngine
import com.mangatranslator.app.ml.PairedTextRegion
import com.mangatranslator.app.ml.RawDetectorBox
import com.mangatranslator.app.ml.ReadingOrderSorter

/**
 * Orchestrates the 5-stage Split Mobile Pipeline:
 * 1. On-device INT8 ONNX Comic Text & Bubble Detector (`detector-v4-s_int8.onnx` with Vertical Strip Slicing)
 * 2. Reading-order geometric sort & bubble-to-text pairing
 * 3. Offline Bundled CJK OCR (ML Kit Japanese / Korean / Chinese)
 * 4. Pure text-only LLM contextual translation (Gemini / OpenAI)
 * 5. Adaptive stroke-aware inpainting + dynamic comic typesetting
 *
 * Returns BOTH the clean inpainted base bitmap (for instant <20ms offline re-editing)
 * and the final rendered translated bitmap, plus exact per-stage latency telemetry.
 */
class SplitMobilePipeline(
    private val detector: ComicDetector,
    private val ocrEngine: MlKitCjkOcrEngine,
    private val textTranslator: TextBatchTranslator,
    private val inpainter: BubbleInpainter,
    private val typesetter: CanvasTypesetter
) {
    data class SplitPipelineResult(
        val response: PageTranslationResponse,
        val inpaintedBaseBitmap: Bitmap,
        val finalRenderedBitmap: Bitmap,
        val metrics: PipelineMetrics,
        val extractedLinesForContext: List<String>,
        val glossaryUpdates: List<TextBatchTranslator.SeriesGlossaryEntry> = emptyList()
    )

    suspend fun processPage(
        originalBitmap: Bitmap,
        config: TranslationConfig,
        previousPageContext: List<String> = emptyList(),
        seriesCastContext: String = "",
        onBeforeRemoteCall: suspend () -> Unit = {},
        onStageProgress: (String) -> Unit = {}
    ): NetworkResult<SplitPipelineResult> {
        val totalStartNs = System.nanoTime()

        // Stage 1: On-device ONNX Detection
        onStageProgress("Detecting speech bubbles & text (ONNX INT8)…")
        val detOut = try {
            detector.detectRegions(
                bitmap = originalBitmap,
                confidenceThreshold = config.detectionConfidenceThreshold,
                useHardwareAccel = config.enableOnnxHardwareAccel
            )
        } catch (e: Exception) {
            return NetworkResult.Error("On-device ONNX detector failed: ${e.localizedMessage}", e)
        }

        val pairedRegions = ReadingOrderSorter.pairAndDeduplicateTextRegions(
            detections = detOut.detections,
            includeSfx = config.sfxTranslationMode != SfxTranslationMode.OFF,
            sfxMode = config.sfxTranslationMode
        )

        if (pairedRegions.isEmpty()) {
            return NetworkResult.Error("NO_LOCAL_DETECTIONS")
        }

        // Sort coarsely first to help OCR & then refine reading order once script is resolved
        val provisionalOrder = ReadingOrderSorter.determineReadingOrder(
            imageWidth = originalBitmap.width,
            imageHeight = originalBitmap.height,
            sourceLanguage = config.sourceLanguage,
            readingDirectionMode = config.readingDirectionMode
        )
        val orderedRegions = ReadingOrderSorter.sortRegions(pairedRegions, provisionalOrder)

        // Stage 2: On-device Offline CJK OCR + supplemental missed CJK discovery
        onStageProgress("Reading CJK text offline (ML Kit)…")
        val rawOcrOut = ocrEngine.recognizeRegions(
            pageBitmap = originalBitmap,
            orderedRegions = orderedRegions,
            sourceLanguage = config.sourceLanguage,
            sfxMode = config.sfxTranslationMode
        )

        if (rawOcrOut.blocks.isEmpty()) {
            return NetworkResult.Error("NO_LOCAL_OCR_TEXT")
        }

        val finalReadingOrder = ReadingOrderSorter.determineReadingOrder(
            imageWidth = originalBitmap.width,
            imageHeight = originalBitmap.height,
            sourceLanguage = config.sourceLanguage,
            scriptHint = rawOcrOut.detectedScriptHint,
            readingDirectionMode = config.readingDirectionMode
        )
        val sortedOcrBlocks = sortOcrBlocks(rawOcrOut.blocks, finalReadingOrder)
        val ocrOut = rawOcrOut.copy(blocks = sortedOcrBlocks)

        // Pause checkpoint before remote network translation if user requested pause
        onBeforeRemoteCall()

        // Stage 3: Fast Text-Only AI Contextual Translation
        onStageProgress("Translating ${ocrOut.blocks.size} regions (${config.modelName})…")
        val translationResult = textTranslator.translateBlocks(
            blocks = ocrOut.blocks,
            readingOrder = finalReadingOrder,
            config = config,
            previousPageContext = previousPageContext,
            seriesCastContext = seriesCastContext
        )

        val batchResult = when (translationResult) {
            is NetworkResult.Error -> return translationResult
            is NetworkResult.Loading -> return NetworkResult.Loading
            is NetworkResult.Success -> translationResult.data
        }

        val detectedRegions = ocrOut.blocks.mapNotNull { block ->
            val rawTrans = batchResult.itemsById[block.id]?.englishText?.trim().orEmpty()
            // Gracefully preserve untouched artwork if an SFX came back uncertain/unrecognized
            if (block.textType == TextType.SFX && (rawTrans == "_UNCERTAIN_" || rawTrans == "?")) {
                return@mapNotNull null
            }
            val translatedText = rawTrans.takeIf { it.isNotBlank() } ?: block.originalText
            DetectedRegion(
                id = block.id,
                box2d = block.textBox2d,
                originalText = block.originalText,
                englishTranslation = translatedText,
                textType = block.textType,
                backgroundColorHint = "white",
                bubbleBox2d = block.parentBubbleBox2d,
                isVertical = block.isVertical,
                confidence = block.confidence,
                ocrConfidence = block.ocrConfidence
            )
        }

        // Stage 4: Adaptive Inpainting
        onStageProgress("Cleaning original text…")
        val inpaintStartNs = System.nanoTime()
        val (inpaintedBitmap, updatedRegions) = inpainter.inpaintRegions(originalBitmap, detectedRegions)
        val inpaintMs = (System.nanoTime() - inpaintStartNs) / 1_000_000L

        // Stage 5: Comic Typesetting
        onStageProgress("Typesetting translated page…")
        val renderStartNs = System.nanoTime()
        val renderedBitmap = typesetter.renderTypesetText(inpaintedBitmap, updatedRegions, config)
        val renderMs = (System.nanoTime() - renderStartNs) / 1_000_000L

        val totalMs = (System.nanoTime() - totalStartNs) / 1_000_000L

        return NetworkResult.Success(
            SplitPipelineResult(
                response = PageTranslationResponse(
                    readingOrder = finalReadingOrder,
                    blocks = updatedRegions
                ),
                inpaintedBaseBitmap = inpaintedBitmap,
                finalRenderedBitmap = renderedBitmap,
                metrics = PipelineMetrics(
                    detectMs = detOut.elapsedMs,
                    ocrMs = ocrOut.elapsedMs,
                    translateMs = batchResult.elapsedMs,
                    inpaintMs = inpaintMs,
                    renderMs = renderMs,
                    totalMs = totalMs,
                    backendLabel = "Split Mobile (${ocrOut.detectedScriptHint}·${detOut.sliceCount}x)",
                    acceleratorLabel = detOut.acceleratorUsed,
                    modelUsed = config.modelName,
                    imageWidth = originalBitmap.width,
                    imageHeight = originalBitmap.height,
                    regionCount = updatedRegions.size,
                    estimatedCostUsd = batchResult.estimatedCostUsd
                ),
                extractedLinesForContext = formatCarryoverDialogueLines(updatedRegions),
                glossaryUpdates = batchResult.glossaryUpdates
            )
        )
    }

    companion object {
        internal fun sortOcrBlocks(
            blocks: List<OcrTextBlock>,
            readingOrder: ReadingOrder
        ): List<OcrTextBlock> {
            if (blocks.size <= 1) return blocks.mapIndexed { idx, b -> b.copy(id = idx + 1) }
            val tempPaired = blocks.map { b ->
                val y1 = b.textBox2d.getOrElse(0) { 0 }
                val x1 = b.textBox2d.getOrElse(1) { 0 }
                val y2 = b.textBox2d.getOrElse(2) { y1 + 1 }
                val x2 = b.textBox2d.getOrElse(3) { x1 + 1 }
                PairedTextRegion(
                    textBox = RawDetectorBox(
                        classId = ReadingOrderSorter.CLASS_TEXT_FREE,
                        confidence = b.confidence,
                        ymin = y1,
                        xmin = x1,
                        ymax = y2,
                        xmax = x2
                    ),
                    parentBubble = null,
                    textType = b.textType,
                    isVertical = b.isVertical
                ) to b
            }
            val blockByPaired = tempPaired.toMap()
            val sortedPaired = ReadingOrderSorter.sortRegions(tempPaired.map { it.first }, readingOrder)
            return sortedPaired.mapIndexedNotNull { idx, paired ->
                blockByPaired[paired]?.copy(id = idx + 1)
            }
        }

        internal fun formatCarryoverDialogueLines(regions: List<DetectedRegion>): List<String> {
            return regions
                .filter { it.textType != TextType.SFX && !it.isHidden && it.englishTranslation.isNotBlank() }
                .map { r ->
                    val src = r.originalText.trim().replace(Regex("\\s+"), " ").take(75)
                    val tr = r.englishTranslation.trim().replace(Regex("\\s+"), " ").take(95)
                    if (src.isNotBlank() && src != tr) "$src -> $tr" else tr
                }
        }
    }
}
