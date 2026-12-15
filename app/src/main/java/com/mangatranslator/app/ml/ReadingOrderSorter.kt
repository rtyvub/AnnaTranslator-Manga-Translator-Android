package com.mangatranslator.app.ml

import com.mangatranslator.app.domain.model.ReadingDirectionMode
import com.mangatranslator.app.domain.model.ReadingOrder
import com.mangatranslator.app.domain.model.SfxTranslationMode
import com.mangatranslator.app.domain.model.SourceLanguage
import com.mangatranslator.app.domain.model.TextType
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Raw bounding-box prediction produced by the on-device ONNX detector before OCR.
 * Coordinates are normalized in 0..1000 scale: [ymin, xmin, ymax, xmax].
 */
data class RawDetectorBox(
    val classId: Int, // 0 = bubble, 1 = text_bubble, 2 = text_free
    val confidence: Float,
    val ymin: Int,
    val xmin: Int,
    val ymax: Int,
    val xmax: Int
) {
    val width: Int get() = (xmax - xmin).coerceAtLeast(1)
    val height: Int get() = (ymax - ymin).coerceAtLeast(1)
    val centerX: Float get() = (xmin + xmax) / 2f
    val centerY: Float get() = (ymin + ymax) / 2f
    val area: Int get() = width * height
}

data class PairedTextRegion(
    val textBox: RawDetectorBox,
    val parentBubble: RawDetectorBox?,
    val textType: TextType,
    val isVertical: Boolean
)

/**
 * Handles NMS deduplication, pairing text boxes inside parent speech bubbles,
 * determining page reading direction (RTL manga vs vertical scroll vs LTR),
 * and ordering dialogue blocks naturally for sequential contextual translation.
 */
object ReadingOrderSorter {

    fun determineReadingOrder(
        imageWidth: Int,
        imageHeight: Int,
        sourceLanguage: SourceLanguage,
        scriptHint: String = "",
        readingDirectionMode: ReadingDirectionMode = ReadingDirectionMode.AUTO
    ): ReadingOrder {
        when (readingDirectionMode) {
            ReadingDirectionMode.MANGA_RTL -> return ReadingOrder.RTL
            ReadingDirectionMode.WEBTOON_VERTICAL -> return ReadingOrder.VERTICAL_SCROLL
            ReadingDirectionMode.COMIC_LTR -> return ReadingOrder.LTR
            ReadingDirectionMode.AUTO -> Unit
        }

        val aspectRatio = if (imageWidth > 0) imageHeight.toFloat() / imageWidth else 1.4f
        if (aspectRatio >= 1.85f) return ReadingOrder.VERTICAL_SCROLL

        return when (sourceLanguage) {
            SourceLanguage.KOREAN -> ReadingOrder.VERTICAL_SCROLL
            SourceLanguage.JAPANESE -> ReadingOrder.RTL
            SourceLanguage.CHINESE -> ReadingOrder.LTR
            SourceLanguage.AUTO -> when {
                scriptHint.contains("KR", ignoreCase = true) -> ReadingOrder.VERTICAL_SCROLL
                scriptHint.contains("ZH", ignoreCase = true) -> ReadingOrder.LTR
                else -> ReadingOrder.RTL
            }
        }
    }

    /**
     * Class-aware Non-Maximum Suppression to remove duplicate boxes (especially across webtoon strip overlaps).
     */
    fun applyNms(boxes: List<RawDetectorBox>, iouThreshold: Float = 0.45f): List<RawDetectorBox> {
        val grouped = boxes.groupBy { it.classId }
        val kept = mutableListOf<RawDetectorBox>()

        for ((classId, group) in grouped) {
            // Preserve overlapping outer/inner bubble boxes so text pairs with tightest enclosing contour
            val effectiveThreshold = if (classId == CLASS_BUBBLE) 0.72f else iouThreshold
            val sorted = group.sortedByDescending { it.confidence }.toMutableList()
            while (sorted.isNotEmpty()) {
                val best = sorted.removeAt(0)
                kept.add(best)
                sorted.removeAll { candidate ->
                    computeIoU(best, candidate) > effectiveThreshold
                }
            }
        }
        return kept
    }

    /**
     * Pairs detected `text_bubble` (class 1) and `text_free` (class 2) regions
     * with enclosing `bubble` (class 0) contours so inpainting preserves bubble borders.
     */
    fun pairAndDeduplicateTextRegions(
        detections: List<RawDetectorBox>,
        includeSfx: Boolean,
        sfxMode: SfxTranslationMode = if (includeSfx) SfxTranslationMode.IMPORTANT_ONLY else SfxTranslationMode.OFF
    ): List<PairedTextRegion> {
        val nmsDetections = applyNms(detections, iouThreshold = 0.45f)
        val bubbles = nmsDetections.filter { it.classId == CLASS_BUBBLE }
        val rawTexts = nmsDetections.filter { box ->
            when (box.classId) {
                CLASS_TEXT_BUBBLE -> true
                CLASS_TEXT_FREE -> isSfxIncluded(box, sfxMode)
                else -> false
            }
        }

        // Deduplicate text boxes against each other regardless of text_bubble vs text_free class
        val dedupedTexts = mutableListOf<RawDetectorBox>()
        for (candidate in rawTexts.sortedByDescending { it.confidence }) {
            val overlapsExisting = dedupedTexts.any { existing ->
                computeIoU(existing, candidate) > 0.45f || containmentRatio(candidate, existing) > 0.80f
            }
            if (!overlapsExisting) {
                dedupedTexts.add(candidate)
            }
        }

        // Pair each text box with its tightest enclosing speech bubble (if inside one)
        return dedupedTexts.map { textBox ->
            val parent = if (textBox.classId == CLASS_TEXT_BUBBLE) {
                bubbles
                    .filter { bubble -> containmentRatio(textBox, bubble) >= 0.45f }
                    .minByOrNull { it.area }
            } else null

            val isVert = textBox.height > textBox.width * 1.15f
            val type = when {
                textBox.classId == CLASS_TEXT_FREE -> TextType.SFX
                parent != null -> TextType.DIALOGUE
                else -> TextType.DIALOGUE
            }
            PairedTextRegion(
                textBox = textBox,
                parentBubble = parent,
                textType = type,
                isVertical = isVert
            )
        }
    }

    /**
     * Sorts paired regions into true comic reading order:
     * - RTL: horizontal panel bands top-to-bottom; within each band, right-to-left.
     * - LTR: horizontal panel bands top-to-bottom; within each band, left-to-right.
     * - VERTICAL_SCROLL: strict top-to-bottom by ymin / centerY.
     */
    fun sortRegions(
        regions: List<PairedTextRegion>,
        readingOrder: ReadingOrder
    ): List<PairedTextRegion> {
        if (regions.size <= 1) return regions

        if (readingOrder == ReadingOrder.VERTICAL_SCROLL) {
            return regions.sortedWith(compareBy<PairedTextRegion> { it.textBox.centerY }.thenBy { it.textBox.centerX })
        }

        // Band-based panel clustering for 2D manga/manhua pages:
        // Two regions share a reading band if their vertical ranges overlap substantially
        val topSorted = regions.sortedBy { it.textBox.ymin }
        val bands = mutableListOf<MutableList<PairedTextRegion>>()

        for (region in topSorted) {
            val matchingBand = bands.lastOrNull()?.let { currentBand ->
                val bandMinY = currentBand.minOf { it.textBox.ymin }
                val bandMaxY = currentBand.maxOf { it.textBox.ymax }
                val overlap = min(bandMaxY, region.textBox.ymax) - max(bandMinY, region.textBox.ymin)
                val minHeight = min(bandMaxY - bandMinY, region.textBox.height).coerceAtLeast(1)
                val verticalTolerance = abs(region.textBox.centerY - currentBand.map { it.textBox.centerY }.average()) < 140
                if (overlap > 0 || (overlap.toFloat() / minHeight > -0.15f && verticalTolerance)) currentBand else null
            }
            if (matchingBand != null) {
                matchingBand.add(region)
            } else {
                bands.add(mutableListOf(region))
            }
        }

        val ordered = mutableListOf<PairedTextRegion>()
        for (band in bands) {
            val sortedBand = if (readingOrder == ReadingOrder.RTL) {
                band.sortedWith(compareByDescending<PairedTextRegion> { it.textBox.centerX }.thenBy { it.textBox.centerY })
            } else {
                band.sortedWith(compareBy<PairedTextRegion> { it.textBox.centerX }.thenBy { it.textBox.centerY })
            }
            ordered.addAll(sortedBand)
        }
        return ordered
    }

    fun computeIoU(a: RawDetectorBox, b: RawDetectorBox): Float {
        val ix1 = max(a.xmin, b.xmin)
        val iy1 = max(a.ymin, b.ymin)
        val ix2 = min(a.xmax, b.xmax)
        val iy2 = min(a.ymax, b.ymax)
        val iw = (ix2 - ix1).coerceAtLeast(0)
        val ih = (iy2 - iy1).coerceAtLeast(0)
        val inter = (iw * ih).toFloat()
        if (inter <= 0f) return 0f
        val union = (a.area + b.area - inter).coerceAtLeast(1f)
        return inter / union
    }

    private fun containmentRatio(inner: RawDetectorBox, outer: RawDetectorBox): Float {
        val ix1 = max(inner.xmin, outer.xmin)
        val iy1 = max(inner.ymin, outer.ymin)
        val ix2 = min(inner.xmax, outer.xmax)
        val iy2 = min(inner.ymax, outer.ymax)
        val iw = (ix2 - ix1).coerceAtLeast(0)
        val ih = (iy2 - iy1).coerceAtLeast(0)
        return (iw * ih).toFloat() / inner.area.coerceAtLeast(1)
    }

    internal fun isSfxIncluded(box: RawDetectorBox, sfxMode: SfxTranslationMode): Boolean {
        return when (sfxMode) {
            SfxTranslationMode.OFF -> false
            SfxTranslationMode.TRANSLATE_ALL -> box.area >= 144
            SfxTranslationMode.IMPORTANT_ONLY -> {
                val maxDim = max(box.width, box.height)
                box.area >= 1600 || maxDim >= 56 || box.confidence >= 0.42f
            }
        }
    }

    const val CLASS_BUBBLE = 0
    const val CLASS_TEXT_BUBBLE = 1
    const val CLASS_TEXT_FREE = 2
}
