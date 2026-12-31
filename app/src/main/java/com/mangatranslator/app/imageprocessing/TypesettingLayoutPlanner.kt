package com.mangatranslator.app.imageprocessing

import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.TextType
import kotlin.math.max
import kotlin.math.min

/**
 * Pure JVM-testable text measurement abstraction so intelligent word wrapping
 * and page typography consistency can be verified in unit tests as well as on Android Canvas.
 */
interface WordTextMeasurer {
    fun measureWidth(text: String, textSizePx: Float, boldItalic: Boolean): Float
    fun measureLineHeight(textSizePx: Float, lineSpacingMult: Float, boldItalic: Boolean): Float
}

data class TypographyPlan(
    val regionId: Int,
    val displayText: String,
    val lines: List<String>,
    val fontSizePx: Float,
    val lineSpacingMult: Float,
    val isExpressive: Boolean,
    val boldItalic: Boolean,
    val isAdjacentCaption: Boolean,
    val targetLeft: Float,
    val targetTop: Float,
    val targetWidth: Int,
    val targetHeight: Int,
    val totalHeightPx: Float
)

/**
 * Computes word-aware, region-bounded, typography-consistent layouts across an entire comic page:
 * - Never splits English words mid-word as long as a readable font size allows the whole token to fit.
 * - Normalizes ordinary dialogue sizing across a page to avoid jarring large/tiny dialogue swings.
 * - Preserves dramatic larger sizing for expressive lettering (SFX, shouts, short exclamations).
 * - Balances multi-line breaks evenly to sit cleanly inside oval speech bubbles.
 */
class TypesettingLayoutPlanner(
    private val measurer: WordTextMeasurer,
    val imageDpi: Float = 160f
) {
    private data class CandidateBox(
        val region: DetectedRegion,
        val displayText: String,
        val isExpressive: Boolean,
        val boldItalic: Boolean,
        val left: Float,
        val top: Float,
        val targetWidth: Int,
        val targetHeight: Int,
        val lineSpacingMult: Float,
        val maxCandidateSize: Float,
        val minReadableSize: Float,
        val unconstrainedFit: FitResult
    )

    private data class WrapUnit(
        val text: String,
        val spaceBefore: Boolean
    )

    private data class FitResult(
        val fontSizePx: Float,
        val lines: List<String>,
        val totalHeightPx: Float,
        val unbrokenWords: Boolean
    )

    fun planPage(
        pageWidth: Int,
        pageHeight: Int,
        regions: List<DetectedRegion>,
        allCapsEnglish: Boolean = false,
        targetLanguage: String = "English"
    ): List<TypographyPlan> {
        val visible = regions.filter { !it.isHidden && it.englishTranslation.trim().isNotBlank() }
        if (visible.isEmpty() || pageWidth < 16 || pageHeight < 16) return emptyList()

        val pageMinDim = min(pageWidth, pageHeight).toFloat()
        val dialogueCapBase = (pageMinDim * 0.032f).coerceIn(16f, 44f)
        val expressiveCapBase = (pageMinDim * 0.088f).coerceIn(28f, 92f)
        val minDialogueFloor = (pageMinDim * 0.011f).coerceIn(9.5f, 14f)

        val candidates = visible.mapNotNull { region ->
            val rawText = region.englishTranslation.trim()
            val expressive = isExpressiveLettering(region, rawText, pageWidth, pageHeight)
            val boldItalic = region.textType == TextType.SFX || region.textType == TextType.THOUGHT
            val hasNonLatinScript = targetLanguage in NON_UPPERCASE_LANGUAGES ||
                containsArabicScript(rawText) ||
                containsCjkScript(rawText) ||
                rawText.any { ch -> ch in '\u0900'..'\u097F' }
            val shouldUppercase = !hasNonLatinScript && (
                region.textType == TextType.SFX ||
                    (expressive && rawText.length <= 20) ||
                    (allCapsEnglish && region.textType == TextType.DIALOGUE)
                )
            val displayText = when {
                !shouldUppercase -> rawText
                targetLanguage == "Turkish" -> rawText.uppercase(java.util.Locale.forLanguageTag("tr"))
                else -> rawText.uppercase()
            }

            val box = region.toNormalizedBox()
            val shiftX = region.offsetXNorm * pageWidth
            val shiftY = region.offsetYNorm * pageHeight

            var left = (box.xmin * pageWidth + shiftX).coerceIn(0f, pageWidth.toFloat() - 16f)
            var top = (box.ymin * pageHeight + shiftY).coerceIn(0f, pageHeight.toFloat() - 16f)
            var right = (box.xmax * pageWidth + shiftX).coerceIn(left + 8f, pageWidth.toFloat())
            var bottom = (box.ymax * pageHeight + shiftY).coerceIn(top + 8f, pageHeight.toFloat())

            // When preserving original complex SFX lettering, anchor caption neatly adjacent without colliding with neighbor boxes
            val adjacentCaption = region.preserveOriginalArtwork
            if (adjacentCaption) {
                val origLeft = left
                val origTop = top
                val origRight = right
                val origBottom = bottom
                val origW = origRight - origLeft
                val captionW = max(origW, pageMinDim * 0.16f).coerceAtMost(pageWidth - 12f)
                val centerX = (origLeft + origRight) / 2f
                left = (centerX - captionW / 2f).coerceIn(6f, max(6f, pageWidth - captionW - 6f))
                right = left + captionW
                val captionH = (pageMinDim * 0.045f).coerceIn(24f, 56f)

                val candidatePositions = buildList {
                    if (origBottom + captionH + 6f <= pageHeight) {
                        add((origBottom + 4f) to (origBottom + 4f + captionH))
                    }
                    if (origTop - 4f - captionH >= 4f) {
                        add((origTop - 4f - captionH) to (origTop - 4f))
                    }
                    val midY = ((origTop + origBottom - captionH) / 2f).coerceIn(4f, max(4f, pageHeight - captionH - 4f))
                    add(midY to (midY + captionH))
                }
                val otherRects = visible.filter { it.id != region.id }.map { other ->
                    val ob = other.toNormalizedBox()
                    floatArrayOf(ob.xmin * pageWidth, ob.ymin * pageHeight, ob.xmax * pageWidth, ob.ymax * pageHeight)
                }
                val bestPos = candidatePositions.minByOrNull { (ct, cb) ->
                    otherRects.sumOf { r ->
                        val ox = (min(right, r[2]) - max(left, r[0])).coerceAtLeast(0f)
                        val oy = (min(cb, r[3]) - max(ct, r[1])).coerceAtLeast(0f)
                        (ox * oy).toDouble()
                    }
                } ?: candidatePositions.first()

                top = bestPos.first
                bottom = bestPos.second
            }

            val boxW = right - left
            val boxH = bottom - top
            if (boxW < 8f || boxH < 8f) return@mapNotNull null

            val isNarrowVertical = !adjacentCaption && (region.isVertical || boxW < boxH * 0.72f)
            val hPad = if (isNarrowVertical) {
                (boxW * 0.035f).coerceIn(2f, 7f)
            } else {
                (boxW * 0.065f).coerceIn(3f, 14f)
            }
            val vPad = if (isNarrowVertical) {
                (boxH * 0.08f).coerceIn(4f, 14f)
            } else {
                (boxH * 0.06f).coerceIn(2f, 10f)
            }

            val targetWidth = max(14, (boxW - 2f * hPad).toInt())
            val targetHeight = max(12, (boxH - 2f * vPad).toInt())
            val lineSpacingMult = if (expressive) 0.96f else 1.04f

            val userScale = region.fontScale.coerceIn(0.6f, 1.8f)
            val maxCandidate = when {
                adjacentCaption -> (pageMinDim * 0.026f).coerceIn(13f, 26f) * userScale
                expressive -> min(expressiveCapBase, max(targetWidth, targetHeight) * 0.46f) * userScale
                else -> min(dialogueCapBase, max(targetWidth * 0.34f, targetHeight * 0.25f)) * userScale
            }.coerceAtLeast(minDialogueFloor)

            val minSize = if (expressive && !adjacentCaption) minDialogueFloor else (minDialogueFloor * 0.85f).coerceAtLeast(7.0f)
            val fit = findLargestValidFit(
                text = displayText,
                targetWidth = targetWidth,
                targetHeight = targetHeight,
                maxFontSize = maxCandidate,
                minFontSize = minSize,
                lineSpacingMult = lineSpacingMult,
                boldItalic = boldItalic
            )

            CandidateBox(
                region = region,
                displayText = displayText,
                isExpressive = expressive,
                boldItalic = boldItalic,
                left = left + hPad,
                top = top + vPad,
                targetWidth = targetWidth,
                targetHeight = targetHeight,
                lineSpacingMult = lineSpacingMult,
                maxCandidateSize = maxCandidate,
                minReadableSize = minSize,
                unconstrainedFit = fit
            )
        }

        if (candidates.isEmpty()) return emptyList()

        // Compute cohesive page-wide baseline size from multi-word normal dialogue boxes
        val dialogueSizes = candidates
            .filter { !it.isExpressive && it.region.fontScale in 0.9f..1.1f }
            .map { it.unconstrainedFit.fontSizePx }
            .sorted()

        val pageDialogueBaseline = if (dialogueSizes.isNotEmpty()) {
            // 55th percentile balances short vs dense dialogue cleanly without blowing up 1-word bubbles
            dialogueSizes[(dialogueSizes.size * 0.55f).toInt().coerceIn(0, dialogueSizes.lastIndex)]
        } else {
            dialogueCapBase * 0.72f
        }

        return candidates.map { cand ->
            val finalFit = if (cand.isExpressive) {
                cand.unconstrainedFit
            } else {
                val userScaledCap = pageDialogueBaseline * 1.16f * cand.region.fontScale.coerceIn(0.6f, 1.8f)
                if (cand.unconstrainedFit.fontSizePx > userScaledCap) {
                    findLargestValidFit(
                        text = cand.displayText,
                        targetWidth = cand.targetWidth,
                        targetHeight = cand.targetHeight,
                        maxFontSize = max(cand.minReadableSize, userScaledCap),
                        minFontSize = cand.minReadableSize,
                        lineSpacingMult = cand.lineSpacingMult,
                        boldItalic = cand.boldItalic
                    )
                } else {
                    cand.unconstrainedFit
                }
            }

            TypographyPlan(
                regionId = cand.region.id,
                displayText = cand.displayText,
                lines = finalFit.lines,
                fontSizePx = finalFit.fontSizePx,
                lineSpacingMult = cand.lineSpacingMult,
                isExpressive = cand.isExpressive,
                boldItalic = cand.boldItalic,
                isAdjacentCaption = cand.region.preserveOriginalArtwork,
                targetLeft = cand.left,
                targetTop = cand.top,
                targetWidth = cand.targetWidth,
                targetHeight = cand.targetHeight,
                totalHeightPx = finalFit.totalHeightPx
            )
        }
    }

    private fun findLargestValidFit(
        text: String,
        targetWidth: Int,
        targetHeight: Int,
        maxFontSize: Float,
        minFontSize: Float,
        lineSpacingMult: Float,
        boldItalic: Boolean
    ): FitResult {
        // Minimum readable font size floor: 9.5sp equivalent (density-aware)
        val minFontPx = 9.5f * (imageDpi / 160f).coerceAtLeast(1f)
        val emergencyMin = max(minFontPx, 9.0f)
        val maxSize = max(maxFontSize, minFontSize)
        val widthFloat = targetWidth.toFloat()
        val parsedParagraphs = text.split('\n')
            .map { para -> parseParagraphToUnits(para) }
            .filter { it.isNotEmpty() }

        fun tryFit(candidateSize: Float, heightSlack: Float): FitResult? {
            val wrapped = wrapParagraphsWithoutBreakingWords(
                parsedParagraphs = parsedParagraphs,
                maxWidth = widthFloat,
                fontSizePx = candidateSize,
                boldItalic = boldItalic
            ) ?: return null
            val lineH = measurer.measureLineHeight(candidateSize, lineSpacingMult, boldItalic)
            val totalH = lineH * wrapped.size
            return if (totalH <= targetHeight + heightSlack) {
                FitResult(candidateSize, wrapped, totalH, unbrokenWords = true)
            } else {
                null
            }
        }

        fun binarySearchLargestFit(low: Float, high: Float, heightSlack: Float): FitResult? {
            if (high < low) return null
            tryFit(high, heightSlack)?.let { return it }
            val lowFit = tryFit(low, heightSlack) ?: return null
            var lo = low
            var hi = high
            var best = lowFit
            repeat(10) {
                if (hi - lo <= 0.4f) return best
                val mid = (lo + hi) * 0.5f
                val fit = tryFit(mid, heightSlack)
                if (fit != null) {
                    best = fit
                    lo = mid
                } else {
                    hi = mid
                }
            }
            return best
        }

        // Pass 1: Strict fit down to minFontSize with zero mid-word splitting
        binarySearchLargestFit(minFontSize, maxSize, heightSlack = 1f)?.let { return it }

        // Pass 2: Step down to emergencyMin before ever considering splitting a long token
        val pass2High = minFontSize - 0.5f
        if (pass2High >= emergencyMin) {
            binarySearchLargestFit(emergencyMin, pass2High, heightSlack = 2f)?.let { return it }
        }

        // Pass 3: Even if box height is tight, prefer intact words at emergencyMin if each token fits width
        val wholeWordsLines = wrapParagraphsWithoutBreakingWords(
            parsedParagraphs = parsedParagraphs,
            maxWidth = widthFloat,
            fontSizePx = emergencyMin,
            boldItalic = boldItalic
        )
        if (wholeWordsLines != null) {
            val lineH = measurer.measureLineHeight(emergencyMin, lineSpacingMult, boldItalic)
            return FitResult(emergencyMin, wholeWordsLines, lineH * wholeWordsLines.size, unbrokenWords = true)
        }

        // Last resort for pathologically narrow box: split oversized tokens cleanly without throwing
        // Clamp to minimum font size floor - allow slight overflow rather than shrinking further
        val clampedMin = emergencyMin.coerceAtLeast(minFontPx)
        val fallbackLines = wrapWithForcedTokenSplit(text, widthFloat, clampedMin, boldItalic)
        val lineH = measurer.measureLineHeight(clampedMin, lineSpacingMult, boldItalic)
        return FitResult(clampedMin, fallbackLines, lineH * fallbackLines.size, unbrokenWords = false)
    }

    /**
     * Wraps text cleanly across lines:
     * - Word-level non-breaking wrapping for English, Indonesian, Hindi, Arabic, and spaced Korean.
     * - Character/cluster-level wrapping with basic kinsoku rules for spaceless Japanese/Chinese text,
     *   keeping attached ASCII words/numbers together as single units.
     * Rebalances line breaks across the minimum feasible line count for oval manga bubble symmetry.
     * Returns null if any single indivisible unit is wider than [maxWidth].
     */
    internal fun wrapLinesWithoutBreakingWords(
        text: String,
        maxWidth: Float,
        fontSizePx: Float,
        boldItalic: Boolean
    ): List<String>? {
        val parsedParagraphs = text.split('\n')
            .map { para -> parseParagraphToUnits(para) }
            .filter { it.isNotEmpty() }
        return wrapParagraphsWithoutBreakingWords(parsedParagraphs, maxWidth, fontSizePx, boldItalic)
    }

    private fun parseParagraphToUnits(paragraph: String): List<WrapUnit> {
        val trimmed = paragraph.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (containsJapaneseOrChineseNoSpaceScript(trimmed)) {
            return tokenizeCjkParagraph(trimmed)
        }
        return trimmed.split(WHITESPACE_REGEX)
            .filter { it.isNotEmpty() }
            .mapIndexed { idx, token -> WrapUnit(text = token, spaceBefore = idx > 0) }
    }

    private fun tokenizeCjkParagraph(paragraph: String): List<WrapUnit> {
        val raw = mutableListOf<WrapUnit>()
        var i = 0
        var pendingSpace = false
        while (i < paragraph.length) {
            val ch = paragraph[i]
            if (ch.isWhitespace()) {
                pendingSpace = raw.isNotEmpty()
                i++
                continue
            }
            if (isAsciiWordChar(ch)) {
                val start = i
                i++
                while (i < paragraph.length) {
                    val cur = paragraph[i]
                    if (isAsciiWordChar(cur) ||
                        ((cur == '\'' || cur == '-') && i + 1 < paragraph.length && isAsciiWordChar(paragraph[i + 1]))
                    ) {
                        i++
                    } else {
                        break
                    }
                }
                raw += WrapUnit(paragraph.substring(start, i), spaceBefore = pendingSpace)
                pendingSpace = false
            } else {
                raw += WrapUnit(ch.toString(), spaceBefore = pendingSpace)
                pendingSpace = false
                i++
            }
        }
        if (raw.isEmpty()) return emptyList()

        // Attach opening brackets forward so a line never ends with an opening bracket
        val forwardMerged = mutableListOf<WrapUnit>()
        var idx = 0
        while (idx < raw.size) {
            if (raw[idx].text.length == 1 && raw[idx].text[0] in KINSOKU_NO_END && idx + 1 < raw.size) {
                val prefix = StringBuilder(raw[idx].text)
                val firstSpace = raw[idx].spaceBefore
                idx++
                while (idx < raw.size && raw[idx].text.length == 1 && raw[idx].text[0] in KINSOKU_NO_END && idx + 1 < raw.size) {
                    prefix.append(raw[idx].text)
                    idx++
                }
                prefix.append(raw[idx].text)
                forwardMerged += WrapUnit(prefix.toString(), spaceBefore = firstSpace)
                idx++
            } else {
                forwardMerged += raw[idx]
                idx++
            }
        }

        // Attach closing/trailing punctuation and small kana backward so a line never starts with them
        val result = mutableListOf<WrapUnit>()
        for (unit in forwardMerged) {
            val isNoStart = unit.text.length == 1 && unit.text[0] in KINSOKU_NO_START
            if (isNoStart && result.isNotEmpty()) {
                val prev = result.removeAt(result.lastIndex)
                result += prev.copy(text = prev.text + unit.text)
            } else {
                result += unit
            }
        }
        return result
    }

    private fun isAsciiWordChar(ch: Char): Boolean =
        ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9'

    private fun joinUnits(units: List<WrapUnit>, start: Int, end: Int): String {
        if (end <= start) return ""
        val sb = StringBuilder()
        for (idx in start until end) {
            if (idx > start && units[idx].spaceBefore) sb.append(' ')
            sb.append(units[idx].text)
        }
        return sb.toString()
    }

    private fun wrapParagraphsWithoutBreakingWords(
        parsedParagraphs: List<List<WrapUnit>>,
        maxWidth: Float,
        fontSizePx: Float,
        boldItalic: Boolean
    ): List<String>? {
        val allLines = mutableListOf<String>()

        for (units in parsedParagraphs) {
            if (units.isEmpty()) continue
            val unitWidths = FloatArray(units.size)
            for (k in units.indices) {
                val w = measurer.measureWidth(units[k].text, fontSizePx, boldItalic)
                if (w > maxWidth) return null
                unitWidths[k] = w
            }

            allLines += wrapBalancedParagraph(units, unitWidths, maxWidth, fontSizePx, boldItalic)
        }
        return if (allLines.isEmpty()) listOf("") else allLines
    }

    private fun wrapBalancedParagraph(
        units: List<WrapUnit>,
        unitWidths: FloatArray,
        maxWidth: Float,
        fontSizePx: Float,
        boldItalic: Boolean
    ): List<String> {
        if (units.size == 1) return listOf(units[0].text)

        val n = units.size
        val spaceW = measurer.measureWidth(" ", fontSizePx, boldItalic)
        val prefixSum = FloatArray(n + 1)
        val spacePrefix = IntArray(n + 1)
        for (k in 0 until n) {
            prefixSum[k + 1] = prefixSum[k] + unitWidths[k]
            spacePrefix[k + 1] = spacePrefix[k] + if (units[k].spaceBefore) 1 else 0
        }

        fun lineWidth(i: Int, j: Int): Float {
            val spacesInside = spacePrefix[j + 1] - spacePrefix[i + 1]
            return (prefixSum[j + 1] - prefixSum[i]) + spacesInside * spaceW
        }

        // First find greedy line count so we never add extra vertical lines unnecessarily
        var greedyLines = 1
        var curW = unitWidths[0]
        for (i in 1 until n) {
            val gap = if (units[i].spaceBefore) spaceW else 0f
            val nextW = curW + gap + unitWidths[i]
            if (nextW <= maxWidth) {
                curW = nextW
            } else {
                greedyLines++
                curW = unitWidths[i]
            }
        }
        if (greedyLines == 1) return listOf(joinUnits(units, 0, n))
        if (n > 42) {
            // Simple fast greedy wrap for extraordinarily huge narration blocks
            val lines = mutableListOf<String>()
            val sb = StringBuilder(units[0].text)
            var cw = unitWidths[0]
            for (i in 1 until n) {
                val gap = if (units[i].spaceBefore) spaceW else 0f
                val candidateW = cw + gap + unitWidths[i]
                if (candidateW <= maxWidth) {
                    if (units[i].spaceBefore) sb.append(' ')
                    sb.append(units[i].text)
                    cw = candidateW
                } else {
                    lines += sb.toString()
                    sb.clear().append(units[i].text)
                    cw = unitWidths[i]
                }
            }
            lines += sb.toString()
            return lines
        }

        // DP minimizing variance/slack squared across exactly greedyLines (or up to greedyLines)
        val inf = Double.MAX_VALUE / 4
        val dp = DoubleArray(n + 1) { inf }
        val nextBreak = IntArray(n + 1) { n }
        val linesFrom = IntArray(n + 1) { 0 }
        dp[n] = 0.0

        for (i in n - 1 downTo 0) {
            for (j in i until n) {
                val w = lineWidth(i, j)
                if (w > maxWidth) break
                val linesCount = 1 + linesFrom[j + 1]
                if (linesCount > greedyLines) continue

                val slack = (maxWidth - w).toDouble()
                // Penalize orphaned 1-unit short trailing line slightly more to keep bubble aesthetic balanced
                val trailingPenalty = if (j + 1 == n && i == j && maxWidth > 0f && w < maxWidth * 0.35f) {
                    (maxWidth * 0.25).let { it * it }
                } else 0.0
                val cost = slack * slack + trailingPenalty + dp[j + 1]
                if (cost < dp[i] || (linesFrom[i] == 0)) {
                    dp[i] = cost
                    nextBreak[i] = j + 1
                    linesFrom[i] = linesCount
                }
            }
        }

        // If exact greedyLines DP succeeded, reconstruct balanced lines; otherwise fallback to greedy
        if (dp[0] < inf / 2) {
            val out = mutableListOf<String>()
            var idx = 0
            while (idx < n) {
                val end = nextBreak[idx].coerceAtLeast(idx + 1)
                out += joinUnits(units, idx, end)
                idx = end
            }
            return out
        }

        val fallback = mutableListOf<String>()
        val sb = StringBuilder(units[0].text)
        var cw = unitWidths[0]
        for (i in 1 until n) {
            val gap = if (units[i].spaceBefore) spaceW else 0f
            val candidateW = cw + gap + unitWidths[i]
            if (candidateW <= maxWidth) {
                if (units[i].spaceBefore) sb.append(' ')
                sb.append(units[i].text)
                cw = candidateW
            } else {
                fallback += sb.toString()
                sb.clear().append(units[i].text)
                cw = unitWidths[i]
            }
        }
        fallback += sb.toString()
        return fallback
    }

    private fun wrapWithForcedTokenSplit(
        text: String,
        maxWidth: Float,
        fontSizePx: Float,
        boldItalic: Boolean
    ): List<String> {
        val tokens = text.trim().split(WHITESPACE_REGEX).filter { it.isNotEmpty() }
        val lines = mutableListOf<String>()
        val current = StringBuilder()

        for (token in tokens) {
            if (measurer.measureWidth(token, fontSizePx, boldItalic) <= maxWidth) {
                val joined = if (current.isEmpty()) token else "$current $token"
                if (measurer.measureWidth(joined, fontSizePx, boldItalic) <= maxWidth) {
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(token)
                } else {
                    if (current.isNotEmpty()) lines += current.toString()
                    current.clear().append(token)
                }
            } else {
                if (current.isNotEmpty()) {
                    lines += current.toString()
                    current.clear()
                }
                val chunk = StringBuilder()
                for (ch in token) {
                    val prevLen = chunk.length
                    chunk.append(ch)
                    if (prevLen > 0 && measurer.measureWidth(chunk.toString(), fontSizePx, boldItalic) > maxWidth) {
                        lines += chunk.substring(0, prevLen)
                        chunk.delete(0, prevLen)
                    }
                }
                if (chunk.isNotEmpty()) current.append(chunk)
            }
        }
        if (current.isNotEmpty()) lines += current.toString()
        return if (lines.isEmpty()) listOf("") else lines
    }

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val NON_UPPERCASE_LANGUAGES = setOf("Arabic", "Hindi", "Japanese", "Korean", "Chinese")
        private val KINSOKU_NO_START = setOf(
            '。', '、', '！', '？', '，', '．', '：', '；',
            '」', '』', '）', '】', '〉', '》', '〕', '…',
            'ー', 'っ', 'ゃ', 'ゅ', 'ょ', 'ッ', 'ャ', 'ュ', 'ョ',
            '・', '!', '?', '.', ','
        )
        private val KINSOKU_NO_END = setOf(
            '「', '『', '（', '【', '〈', '《', '〔', '('
        )

        fun containsArabicScript(text: String): Boolean = text.any { ch ->
            ch in '\u0600'..'\u06FF' ||
                ch in '\u0750'..'\u077F' ||
                ch in '\u08A0'..'\u08FF' ||
                ch in '\uFB50'..'\uFDFF' ||
                ch in '\uFE70'..'\uFEFF'
        }

        fun containsCjkScript(text: String): Boolean = text.any { ch ->
            ch in '\u3040'..'\u30FF' ||
                ch in '\u4E00'..'\u9FFF' ||
                ch in '\u3400'..'\u4DBF' ||
                ch in '\uF900'..'\uFAFF' ||
                ch in '\uAC00'..'\uD7AF' ||
                ch in '\u3000'..'\u303F' ||
                ch in '\uFF00'..'\uFFEF'
        }

        fun containsJapaneseOrChineseNoSpaceScript(text: String): Boolean = text.any { ch ->
            ch in '\u3040'..'\u30FF' ||
                ch in '\u4E00'..'\u9FFF' ||
                ch in '\u3400'..'\u4DBF' ||
                ch in '\uF900'..'\uFAFF'
        }

        fun isExpressiveLettering(
            region: DetectedRegion,
            text: String,
            pageWidth: Int,
            pageHeight: Int
        ): Boolean {
            if (region.textType == TextType.SFX) return true
            val trimmed = text.trim()
            val wordCount = trimmed.split(WHITESPACE_REGEX).count { it.isNotEmpty() }
            val hasExclamation = trimmed.contains('!') || trimmed.contains("?!")
            val isAllCapsEmphasis = trimmed.length >= 2 &&
                trimmed.any { it.isLowerCase() || it.isUpperCase() } &&
                trimmed == trimmed.uppercase()

            val box = region.toNormalizedBox()
            val normW = box.xmax - box.xmin
            val normH = box.ymax - box.ymin
            val boxMaxNorm = max(normW, normH)

            if (region.textType == TextType.THOUGHT && hasExclamation && wordCount <= 4) return true
            if (wordCount <= 3 && trimmed.length <= 18 && (hasExclamation || isAllCapsEmphasis) && boxMaxNorm >= 0.055f) {
                return true
            }
            return false
        }

    }
}
