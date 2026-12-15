package com.mangatranslator.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ReadingOrder {
    @SerialName("rtl") RTL,
    @SerialName("ltr") LTR,
    @SerialName("vertical_scroll") VERTICAL_SCROLL
}

@Serializable
enum class TextType {
    @SerialName("dialogue") DIALOGUE,
    @SerialName("narration") NARRATION,
    @SerialName("sfx") SFX,
    @SerialName("thought") THOUGHT,
    @SerialName("bubble") BUBBLE
}

@Serializable
data class NormalizedBox(
    val ymin: Float,
    val xmin: Float,
    val ymax: Float,
    val xmax: Float
)

@Serializable
data class DetectedRegion(
    val id: Int,
    @SerialName("box_2d") val box2d: List<Int>, // [ymin, xmin, ymax, xmax] normalized 0..1000
    @SerialName("original_text") val originalText: String,
    @SerialName("english_translation") val englishTranslation: String,
    @SerialName("text_type") val textType: TextType = TextType.DIALOGUE,
    @SerialName("background_color_hint") val backgroundColorHint: String = "white",
    @SerialName("bubble_box_2d") val bubbleBox2d: List<Int>? = null,
    @SerialName("is_vertical") val isVertical: Boolean = false,
    @SerialName("confidence") val confidence: Float = 1.0f,
    @SerialName("font_scale") val fontScale: Float = 1.0f,
    @SerialName("is_hidden") val isHidden: Boolean = false,
    @SerialName("server_patch_b64") val serverInpaintedPatchBase64: String? = null,
    @SerialName("preserve_orig_art") val preserveOriginalArtwork: Boolean = false,
    @SerialName("offset_x_norm") val offsetXNorm: Float = 0f,
    @SerialName("offset_y_norm") val offsetYNorm: Float = 0f,
    @SerialName("ocr_confidence") val ocrConfidence: Float = 1.0f
) {
    fun toNormalizedBox(): NormalizedBox = toNormalizedBox(box2d)

    fun toParentBubbleBox(): NormalizedBox? =
        bubbleBox2d?.takeIf { it.size >= 4 }?.let { toNormalizedBox(it) }

    companion object {
        fun toNormalizedBox(coords: List<Int>): NormalizedBox {
            return if (coords.size >= 4) {
                NormalizedBox(
                    ymin = (coords[0] / 1000f).coerceIn(0f, 1f),
                    xmin = (coords[1] / 1000f).coerceIn(0f, 1f),
                    ymax = (coords[2] / 1000f).coerceIn(0f, 1f),
                    xmax = (coords[3] / 1000f).coerceIn(0f, 1f)
                )
            } else {
                NormalizedBox(0f, 0f, 0f, 0f)
            }
        }
    }
}

@Serializable
data class PageTranslationResponse(
    @SerialName("reading_order") val readingOrder: ReadingOrder = ReadingOrder.RTL,
    val blocks: List<DetectedRegion> = emptyList()
)

@Serializable
data class PipelineMetrics(
    val detectMs: Long = 0L,
    val ocrMs: Long = 0L,
    val translateMs: Long = 0L,
    val inpaintMs: Long = 0L,
    val renderMs: Long = 0L,
    val totalMs: Long = 0L,
    val backendLabel: String = "",
    val acceleratorLabel: String = "",
    val modelUsed: String = "",
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    val regionCount: Int = 0,
    val estimatedCostUsd: Double = 0.0
) {
    val localVisionMs: Long get() = detectMs + ocrMs
    val localTotalMs: Long get() = detectMs + ocrMs + inpaintMs + renderMs
}

data class OcrTextBlock(
    val id: Int,
    val textBox2d: List<Int>,
    val parentBubbleBox2d: List<Int>?,
    val originalText: String,
    val textType: TextType,
    val isVertical: Boolean,
    val confidence: Float,
    val detectedScriptHint: String,
    val ocrConfidence: Float = 1.0f
)
