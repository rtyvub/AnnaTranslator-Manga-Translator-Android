package com.mangatranslator.app.ml

import android.graphics.Bitmap
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Slices tall vertical webtoon strips into overlapping windows so fixed-size
 * vision detectors (640x640) preserve crisp text resolution across the full chapter image.
 */
object VerticalStripSplitter {

    data class SliceWindow(
        val yOffsetPx: Int,
        val sliceHeightPx: Int,
        val imageWidthPx: Int,
        val imageHeightPx: Int
    )

    fun computeWindows(width: Int, height: Int): List<SliceWindow> {
        if (width <= 0 || height <= 0) return emptyList()
        val aspectRatio = height.toFloat() / width
        // Standard manga pages (~1.4 ratio) don't need slicing
        if (aspectRatio <= 1.9f) {
            return listOf(SliceWindow(0, height, width, height))
        }

        val targetSliceHeight = (width * 1.45f).roundToInt().coerceIn(720, height)
        val overlapPx = (targetSliceHeight * 0.18f).roundToInt()
        val stepPx = (targetSliceHeight - overlapPx).coerceAtLeast(320)

        val windows = mutableListOf<SliceWindow>()
        var y = 0
        while (y < height) {
            val endY = min(y + targetSliceHeight, height)
            val actualStart = if (endY == height && height > targetSliceHeight) {
                (height - targetSliceHeight).coerceAtLeast(0)
            } else {
                y
            }
            val actualHeight = endY - actualStart
            windows.add(SliceWindow(actualStart, actualHeight, width, height))
            if (endY >= height) break
            y += stepPx
        }
        return windows
    }

    fun cropWindow(source: Bitmap, window: SliceWindow): Bitmap {
        if (window.yOffsetPx == 0 && window.sliceHeightPx == source.height) {
            return source
        }
        return Bitmap.createBitmap(source, 0, window.yOffsetPx, source.width, window.sliceHeightPx)
    }

    /**
     * Maps local slice coordinates (normalized 0..1000 within the slice) back to
     * global 0..1000 image coordinates.
     */
    fun toGlobalBox(localBox: RawDetectorBox, window: SliceWindow): RawDetectorBox {
        val localTopPx = (localBox.ymin / 1000f) * window.sliceHeightPx
        val localBottomPx = (localBox.ymax / 1000f) * window.sliceHeightPx
        val globalTopNorm = (((window.yOffsetPx + localTopPx) / window.imageHeightPx) * 1000f)
            .roundToInt().coerceIn(0, 1000)
        val globalBottomNorm = (((window.yOffsetPx + localBottomPx) / window.imageHeightPx) * 1000f)
            .roundToInt().coerceIn(globalTopNorm + 1, 1000)

        return localBox.copy(
            ymin = globalTopNorm,
            ymax = globalBottomNorm
        )
    }
}
