package com.mangatranslator.app.domain.engine

import com.mangatranslator.app.data.document.ComicDocumentManager
import com.mangatranslator.app.data.local.SavedBatchCheckpoint
import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.OcrTextBlock
import com.mangatranslator.app.domain.model.PipelineMetrics
import com.mangatranslator.app.domain.model.ReadingOrder
import com.mangatranslator.app.domain.model.SfxTranslationMode
import com.mangatranslator.app.domain.model.TextType
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.imageprocessing.TypesettingLayoutPlanner
import com.mangatranslator.app.imageprocessing.WordTextMeasurer
import com.mangatranslator.app.ml.RawDetectorBox
import com.mangatranslator.app.ml.ReadingOrderSorter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SfxAndDiagnosticsTest {

    private val measurer = object : WordTextMeasurer {
        override fun measureWidth(text: String, textSizePx: Float, boldItalic: Boolean): Float =
            text.length * textSizePx * 0.56f

        override fun measureLineHeight(textSizePx: Float, lineSpacingMult: Float, boldItalic: Boolean): Float =
            textSizePx * 1.15f * lineSpacingMult
    }

    @Test
    fun `advanced diagnostics default disabled and pipeline metrics consistency holds`() {
        val defaultCfg = TranslationConfig()
        assertFalse(defaultCfg.advancedDiagnosticsEnabled)
        assertEquals(SfxTranslationMode.IMPORTANT_ONLY, defaultCfg.sfxTranslationMode)

        val m = PipelineMetrics(
            detectMs = 566L,
            ocrMs = 291L,
            translateMs = 1197L,
            inpaintMs = 15L,
            renderMs = 10L,
            totalMs = 2079L,
            modelUsed = "gemini-3.5-flash-lite",
            imageWidth = 474,
            imageHeight = 592,
            regionCount = 2
        )
        assertEquals(857L, m.localVisionMs)
        assertEquals(882L, m.localTotalMs)
        assertEquals(2079L, m.localTotalMs + m.translateMs)
    }

    @Test
    fun `sfx translation modes filter prominent vs tiny texture noise accurately`() {
        val prominentSfx = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_FREE, 0.30f, 100, 100, 240, 260) // 140x160 = 22400 area
        val tinyNoise = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_FREE, 0.25f, 50, 50, 75, 75) // 25x25 = 625 area

        assertFalse(ReadingOrderSorter.isSfxIncluded(prominentSfx, SfxTranslationMode.OFF))
        assertTrue(ReadingOrderSorter.isSfxIncluded(prominentSfx, SfxTranslationMode.IMPORTANT_ONLY))
        assertFalse(ReadingOrderSorter.isSfxIncluded(tinyNoise, SfxTranslationMode.IMPORTANT_ONLY))
        assertTrue(ReadingOrderSorter.isSfxIncluded(tinyNoise, SfxTranslationMode.TRANSLATE_ALL))
    }

    @Test
    fun `sfx lexicon provides contextual hints and rejects garbled punctuation noise`() {
        assertTrue(SfxOnomatopoeiaLexicon.isPlausibleSfxText("ドゴォォォン"))
        assertTrue(SfxOnomatopoeiaLexicon.isPlausibleSfxText("ドキッ"))
        assertFalse(SfxOnomatopoeiaLexicon.isPlausibleSfxText("||//___~"))
        assertFalse(SfxOnomatopoeiaLexicon.isPlausibleSfxText(""))

        val blocks = listOf(
            OcrTextBlock(
                id = 1,
                textBox2d = listOf(100, 100, 260, 240),
                parentBubbleBox2d = null,
                originalText = "ドゴォォォン",
                textType = TextType.SFX,
                isVertical = false,
                confidence = 0.8f,
                detectedScriptHint = "JP"
            )
        )
        val hintPrompt = SfxOnomatopoeiaLexicon.buildPromptHints(blocks)
        assertTrue(hintPrompt.contains("BOOM"))

        val translator = TextBatchTranslator()
        val prompt = translator.buildTextOnlyPrompt(blocks, ReadingOrder.RTL, TranslationConfig(), emptyList())
        assertTrue(prompt.contains("SFX_RULES"))
        assertTrue(prompt.contains("_UNCERTAIN_"))
    }

    @Test
    fun `preserved original sfx artwork places nearby caption with offset repositioning support`() {
        val preservedSfx = DetectedRegion(
            id = 10,
            box2d = listOf(200, 200, 340, 420),
            originalText = "ゴゴゴ",
            englishTranslation = "MENACING",
            textType = TextType.SFX,
            preserveOriginalArtwork = true,
            offsetXNorm = 0.05f,
            offsetYNorm = 0.02f
        )

        val plans = TypesettingLayoutPlanner(measurer).planPage(1000, 1400, listOf(preservedSfx))
        assertEquals(1, plans.size)
        val p = plans.first()
        assertTrue(p.isAdjacentCaption)
        // Must sit below the preserved original box (ymax=0.34*1400=476 + offset 0.02*1400=28 -> >= 504)
        assertTrue("Caption top ${p.targetTop} should sit cleanly near/below preserved art", p.targetTop > 495f)
    }

    @Test
    fun `natural filename sorting orders cbz archive pages numerically`() {
        val sorted = listOf("page_10.png", "page_2.png", "page_1.png", "page_11.jpg")
            .sortedWith { a, b -> ComicDocumentManager.compareNaturalNames(a, b) }
        assertEquals(listOf("page_1.png", "page_2.png", "page_10.png", "page_11.jpg"), sorted)
    }

    @Test
    fun `batch checkpoint detects recoverable unfinished work`() {
        val cp = SavedBatchCheckpoint(
            kind = "WEB",
            sourceIdentifier = "https://example.com/ch1",
            displayTitle = "example.com",
            queuedKeys = listOf("img_1", "img_2", "img_3"),
            completedKeys = listOf("img_1"),
            failedKeys = listOf("img_2")
        )
        assertEquals(1, cp.remainingCount)
        assertTrue(cp.hasRecoverableWork)
    }
}
