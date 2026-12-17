package com.mangatranslator.app.imageprocessing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.Base64
import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.TextType
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Adaptive manga/webtoon inpainter supporting:
 * 1. Exact LaMa inpainted PNG patch compositing when returned by Self-Hosted GPU backend.
 * 2. Clean solid-interior erasing for speech bubbles (using parent bubble border variance + color median).
 * 3. Stroke-level foreground character detection & neighbor diffusion for floating SFX / text over artwork,
 *    preserving original illustration backgrounds instead of stamping flat rectangles.
 */
class BubbleInpainter {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    fun inpaintRegions(
        sourceBitmap: Bitmap,
        regions: List<DetectedRegion>
    ): Pair<Bitmap, List<DetectedRegion>> {
        val resultBitmap = sourceBitmap.copy(Bitmap.Config.ARGB_8888, true)
        if (regions.none { !it.isHidden && !it.preserveOriginalArtwork }) {
            return resultBitmap to regions
        }
        val canvas = Canvas(resultBitmap)
        val width = resultBitmap.width.toFloat()
        val height = resultBitmap.height.toFloat()

        val updatedRegions = regions.map { region ->
            if (region.isHidden) return@map region

            // If user explicitly preserved original lettering/artwork, do not erase underlying pixels
            if (region.preserveOriginalArtwork) {
                return@map region
            }

            val box = region.toNormalizedBox()
            val left = (box.xmin * width).roundToInt().coerceIn(0, resultBitmap.width - 1)
            val top = (box.ymin * height).roundToInt().coerceIn(0, resultBitmap.height - 1)
            val right = (box.xmax * width).roundToInt().coerceIn(left + 1, resultBitmap.width)
            val bottom = (box.ymax * height).roundToInt().coerceIn(top + 1, resultBitmap.height)

            if (right - left < 6 || bottom - top < 6) return@map region

            // 1. If Self-Hosted PC GPU already sent an inpainted LaMa background patch, composite it directly
            val patchB64 = region.serverInpaintedPatchBase64
            if (!patchB64.isNullOrBlank() && compositePatch(canvas, patchB64, Rect(left, top, right, bottom))) {
                return@map region
            }

            // 2. Analyze perimeter & interior pixels to distinguish solid bubbles vs dark banners vs complex SFX
            val borderStats = analyzeBorder(sourceBitmap, left, top, right, bottom)
            var resolvedHint = if (borderStats.luminance < 110.0) "black" else "white"

            if (region.textType != TextType.SFX && borderStats.isUniform) {
                // Clean solid speech bubble interior — use gentle inset oval/rounded rect to preserve black ink border & artwork
                fillPaint.color = borderStats.cleanColor
                val insetX = min(7f, (right - left) * 0.045f)
                val insetY = min(7f, (bottom - top) * 0.045f)
                val rect = RectF(left + insetX, top + insetY, right - insetX, bottom - insetY)
                val aspect = rect.width() / max(1f, rect.height())
                if (region.textType == TextType.DIALOGUE && aspect in 0.45f..2.2f) {
                    val cornerRadius = min(rect.width(), rect.height()) * 0.28f
                    canvas.drawRoundRect(rect, cornerRadius, cornerRadius, fillPaint)
                } else {
                    val cornerRadius = min(rect.width(), rect.height()) * 0.16f
                    canvas.drawRoundRect(rect, cornerRadius, cornerRadius, fillPaint)
                }
                region.copy(backgroundColorHint = resolvedHint)
            } else if (region.textType == TextType.SFX && borderStats.isComplexArtwork) {
                // Detailed illustration/screentone behind genuine SFX: leave original brushwork untouched and render nearby translation
                region.copy(
                    backgroundColorHint = resolvedHint,
                    preserveOriginalArtwork = true
                )
            } else {
                // Narration boxes, titles, credits, subtitles, or gradient SFX: erase text strokes via neighbor diffusion
                val dominantLum = inpaintTextStrokesByDiffusion(resultBitmap, canvas, left, top, right, bottom, borderStats)
                resolvedHint = if (dominantLum < 110.0) "black" else "white"
                region.copy(backgroundColorHint = resolvedHint)
            }
        }

        return resultBitmap to updatedRegions
    }

    /**
     * Backward-compatible wrapper preserving earlier signature.
     */
    fun inpaintBubbles(sourceBitmap: Bitmap, regions: List<DetectedRegion>): Bitmap {
        return inpaintRegions(sourceBitmap, regions).first
    }

    private fun compositePatch(canvas: Canvas, rawPatch: String, targetRect: Rect): Boolean {
        return try {
            val pureB64 = rawPatch.substringAfter("base64,", rawPatch)
            val decoded = Base64.decode(pureB64, Base64.DEFAULT)
            val patchBitmap = BitmapFactory.decodeByteArray(decoded, 0, decoded.size) ?: return false
            canvas.drawBitmap(patchBitmap, null, targetRect, null)
            patchBitmap.recycle()
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Isolates foreground glyph pixels inside [left..right, top..bottom] relative to the ring border color,
     * dilates the stroke mask by 2px to cover anti-aliased fringes, and fills masked pixels iteratively
     * from surrounding unmasked background pixels.
     */
    private fun inpaintTextStrokesByDiffusion(
        bitmap: Bitmap,
        canvas: Canvas,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        borderStats: BorderStats
    ): Double {
        val w = right - left
        val h = bottom - top
        if (w <= 4 || h <= 4 || w * h > 900_000) {
            // Fallback fill for extreme regions
            fillPaint.color = borderStats.cleanColor
            canvas.drawRoundRect(
                RectF(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat()),
                8f, 8f, fillPaint
            )
            return borderStats.luminance
        }

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, left, top, w, h)

        val bgLum = computeDominantRegionLuminance(pixels, w, h, borderStats.luminance)
        val rawMask = BooleanArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            val lum = 0.299 * Color.red(p) + 0.587 * Color.green(p) + 0.114 * Color.blue(p)
            // Detect dark ink on light ground, bright text on dark ground, and outlined halos around text
            if (abs(lum - bgLum) > 36.0) {
                rawMask[i] = true
            }
        }

        // Keep 1px outer ring unmasked so boundary neighbors anchor cleanly
        clearOuterRingMask(rawMask, w, h)

        // Dilate mask by 2px (two 1px passes) to catch anti-aliased outlines and white halos around text
        val maskPass1 = dilateMaskOnePx(rawMask, w, h)
        clearOuterRingMask(maskPass1, w, h)
        val mask = dilateMaskOnePx(maskPass1, w, h)
        clearOuterRingMask(mask, w, h)

        // Multi-pass fast neighbor diffusion (telea-lite) from unmasked borders inward
        val total = w * h
        val filled = BooleanArray(total) { !mask[it] }
        val nextPixels = IntArray(total)
        val frontier = IntArray(total)
        val offsets = intArrayOf(-1, 1, -w, w, -w - 1, -w + 1, w - 1, w + 1)

        repeat(12) {
            var remaining = false
            var frontierCount = 0
            for (y in 1 until h - 1) {
                for (x in 1 until w - 1) {
                    val idx = y * w + x
                    if (filled[idx]) continue

                    var sumR = 0
                    var sumG = 0
                    var sumB = 0
                    var count = 0
                    for (off in offsets) {
                        val nIdx = idx + off
                        if (filled[nIdx]) {
                            val np = pixels[nIdx]
                            sumR += (np ushr 16) and 0xFF
                            sumG += (np ushr 8) and 0xFF
                            sumB += np and 0xFF
                            count++
                        }
                    }
                    if (count > 0) {
                        nextPixels[idx] = (0xFF shl 24) or ((sumR / count) shl 16) or ((sumG / count) shl 8) or (sumB / count)
                        frontier[frontierCount++] = idx
                    } else {
                        remaining = true
                    }
                }
            }
            for (k in 0 until frontierCount) {
                val idx = frontier[k]
                pixels[idx] = nextPixels[idx]
                filled[idx] = true
            }
            if (!remaining) return@repeat
        }

        bitmap.setPixels(pixels, 0, w, left, top, w, h)
        return bgLum
    }

    private fun clearOuterRingMask(mask: BooleanArray, w: Int, h: Int) {
        for (x in 0 until w) {
            mask[x] = false
            mask[(h - 1) * w + x] = false
        }
        for (y in 0 until h) {
            mask[y * w] = false
            mask[y * w + (w - 1)] = false
        }
    }

    private fun dilateMaskOnePx(src: BooleanArray, w: Int, h: Int): BooleanArray {
        val out = BooleanArray(src.size)
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                if (src[idx] || src[idx - 1] || src[idx + 1] || src[idx - w] || src[idx + w]) {
                    out[idx] = true
                }
            }
        }
        return out
    }

    internal data class BorderStats(
        val cleanColor: Int,
        val luminance: Double,
        val isUniform: Boolean,
        val isComplexArtwork: Boolean
    )

    private fun analyzeBorder(bitmap: Bitmap, left: Int, top: Int, right: Int, bottom: Int): BorderStats {
        val safeL = max(0, left)
        val safeT = max(0, top)
        val safeR = min(bitmap.width - 1, right - 1)
        val safeB = min(bitmap.height - 1, bottom - 1)
        val edgeW = safeR - safeL + 1
        val edgeH = safeB - safeT + 1
        if (edgeW <= 0 || edgeH <= 0) {
            return BorderStats(Color.WHITE, 255.0, true, false)
        }

        val stepX = max(1, (safeR - safeL) / 16)
        val stepY = max(1, (safeB - safeT) / 16)

        val topRow = IntArray(edgeW)
        bitmap.getPixels(topRow, 0, edgeW, safeL, safeT, edgeW, 1)
        val bottomRow = if (safeB > safeT) {
            IntArray(edgeW).also { bitmap.getPixels(it, 0, edgeW, safeL, safeB, edgeW, 1) }
        } else IntArray(0)
        val leftCol = IntArray(edgeH)
        bitmap.getPixels(leftCol, 0, 1, safeL, safeT, 1, edgeH)
        val rightCol = if (safeR > safeL) {
            IntArray(edgeH).also { bitmap.getPixels(it, 0, 1, safeR, safeT, 1, edgeH) }
        } else IntArray(0)

        fun sampleStrip(strip: IntArray, step: Int): IntArray {
            if (strip.isEmpty()) return strip
            val count = ((strip.size - 1) / step) + 1
            return IntArray(count) { i -> strip[i * step] }
        }

        return computeBorderStatsFromEdges(
            arrayOf(
                sampleStrip(topRow, stepX),
                sampleStrip(bottomRow, stepX),
                sampleStrip(leftCol, stepY),
                sampleStrip(rightCol, stepY)
            )
        )
    }

    companion object {
        internal fun computeBorderStatsFromEdges(edges: Array<IntArray>): BorderStats {
            var totalCount = 0
            for (edge in edges) totalCount += edge.size
            if (totalCount == 0) return BorderStats(0xFFFFFFFF.toInt(), 255.0, true, false)

            val lums = DoubleArray(totalCount)
            var idx = 0
            var sumR = 0L
            var sumG = 0L
            var sumB = 0L
            var sumLum = 0.0
            var minLum = Double.MAX_VALUE
            var maxLum = -Double.MAX_VALUE
            var transitions = 0

            // Walk each edge independently so top/bottom or left/right never pollute adjacent transitions
            for (edge in edges) {
                var prevLum = -1.0
                for (c in edge) {
                    val r = (c ushr 16) and 0xFF
                    val g = (c ushr 8) and 0xFF
                    val b = c and 0xFF
                    sumR += r
                    sumG += g
                    sumB += b
                    val lum = 0.299 * r + 0.587 * g + 0.114 * b
                    if (prevLum >= 0.0 && abs(lum - prevLum) > 52.0) {
                        transitions++
                    }
                    prevLum = lum
                    lums[idx++] = lum
                    sumLum += lum
                    if (lum < minLum) minLum = lum
                    if (lum > maxLum) maxLum = lum
                }
            }

            val meanLum = sumLum / idx
            var varSum = 0.0
            for (i in 0 until idx) {
                val d = lums[i] - meanLum
                varSum += d * d
            }
            val stdDev = kotlin.math.sqrt(varSum / idx)
            val isUniform = stdDev < 24.0
            val lumRange = maxLum - minLum
            val isComplexArtwork = !isUniform && (stdDev > 46.0 || (transitions >= 6 && lumRange > 135.0))

            val avgR = (sumR / idx).toInt()
            val avgG = (sumG / idx).toInt()
            val avgB = (sumB / idx).toInt()
            val snappedColor = when {
                isUniform && meanLum > 215.0 -> 0xFFFFFFFF.toInt()
                isUniform && meanLum < 45.0 -> 0xFF000000.toInt()
                else -> (0xFF shl 24) or (avgR shl 16) or (avgG shl 8) or avgB
            }
            return BorderStats(snappedColor, meanLum, isUniform, isComplexArtwork)
        }

        /**
         * Finds the dominant interior background luminance via a 16-bin histogram so
         * dark title banners with outer white frames never get inverted into masking out the banner.
         */
        internal fun computeDominantRegionLuminance(
            pixels: IntArray,
            w: Int,
            h: Int,
            fallbackLum: Double
        ): Double {
            if (pixels.isEmpty() || w <= 2 || h <= 2) return fallbackLum
            val binCounts = IntArray(16)
            val binLumSums = DoubleArray(16)
            val step = max(1, pixels.size / 1024)
            var i = 0
            while (i < pixels.size) {
                val p = pixels[i]
                val lum = 0.299 * ((p ushr 16) and 0xFF) + 0.587 * ((p ushr 8) and 0xFF) + 0.114 * (p and 0xFF)
                val bin = (lum / 16.0).toInt().coerceIn(0, 15)
                binCounts[bin]++
                binLumSums[bin] += lum
                i += step
            }
            var bestBin = 0
            for (b in 1 until 16) {
                if (binCounts[b] > binCounts[bestBin]) bestBin = b
            }
            return if (binCounts[bestBin] > 0) binLumSums[bestBin] / binCounts[bestBin] else fallbackLum
        }
    }
}
