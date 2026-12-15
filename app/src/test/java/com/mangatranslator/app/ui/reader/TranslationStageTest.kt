package com.mangatranslator.app.ui.reader

import com.mangatranslator.app.domain.model.ProgressEdge
import com.mangatranslator.app.domain.model.TranslationConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TranslationStageTest {

    @Test
    fun `maps actual pipeline stage messages to expected stages and emojis`() {
        assertEquals(
            TranslationStage.DETECTION,
            TranslationStage.fromStageMessage("Detecting speech bubbles & text (ONNX INT8)…")
        )
        assertEquals("\uD83D\uDD0D", TranslationStage.DETECTION.emoji)

        assertEquals(
            TranslationStage.OCR,
            TranslationStage.fromStageMessage("Reading CJK text offline (ML Kit)…")
        )
        assertEquals("\uD83D\uDCDD", TranslationStage.OCR.emoji)

        assertEquals(
            TranslationStage.TRANSLATION,
            TranslationStage.fromStageMessage("Translating 6 regions (gemini-3.8-flash)…")
        )
        assertEquals(
            TranslationStage.TRANSLATION,
            TranslationStage.fromStageMessage("Switching to Vision API fallback (gemini-3.8-flash)…")
        )
        assertEquals(
            TranslationStage.TRANSLATION,
            TranslationStage.fromStageMessage("Uploading page to PC GPU (ctd + LaMa)…")
        )
        assertEquals("\uD83C\uDF10", TranslationStage.TRANSLATION.emoji)

        assertEquals(
            TranslationStage.RESTORATION,
            TranslationStage.fromStageMessage("Cleaning original text…")
        )
        assertEquals(
            TranslationStage.RESTORATION,
            TranslationStage.fromStageMessage("Applying PC LaMa patches & rendering text…")
        )
        assertEquals("\uD83E\uDDF9", TranslationStage.RESTORATION.emoji)

        assertEquals(
            TranslationStage.RENDERING,
            TranslationStage.fromStageMessage("Typesetting translated page…")
        )
        assertEquals("\u2728", TranslationStage.RENDERING.emoji)

        assertNull(TranslationStage.fromStageMessage("Loading comic image…"))

        val defaultConfig = TranslationConfig()
        assertFalse(defaultConfig.emojiProgressEnabled)
        assertEquals(ProgressEdge.RIGHT, defaultConfig.emojiProgressSide)
    }
}
