package com.mangatranslator.app.ml

import android.graphics.Bitmap

data class DetectorBatchOutput(
    val detections: List<RawDetectorBox>,
    val elapsedMs: Long,
    val acceleratorUsed: String,
    val sliceCount: Int
)

interface ComicDetector {
    fun detectRegions(
        bitmap: Bitmap,
        confidenceThreshold: Float,
        useHardwareAccel: Boolean
    ): DetectorBatchOutput

    fun close()
}
