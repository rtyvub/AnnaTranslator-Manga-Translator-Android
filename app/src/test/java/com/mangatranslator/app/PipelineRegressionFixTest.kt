package com.mangatranslator.app

import com.mangatranslator.app.domain.engine.SfxOnomatopoeiaLexicon
import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.SfxTranslationMode
import com.mangatranslator.app.domain.model.TextType
import com.mangatranslator.app.imageprocessing.BubbleInpainter
import com.mangatranslator.app.imageprocessing.TypesettingLayoutPlanner
import com.mangatranslator.app.imageprocessing.WordTextMeasurer
import com.mangatranslator.app.ml.MlKitCjkOcrEngine
import com.mangatranslator.app.ml.RawDetectorBox
import com.mangatranslator.app.ml.ReadingOrderSorter
import com.mangatranslator.app.ml.VerticalStripSplitter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PipelineRegressionFixTest {

    private val measurer = object : WordTextMeasurer {
        override fun measureWidth(text: String, textSizePx: Float, boldItalic: Boolean): Float =
            text.length * textSizePx * 0.56f

        override fun measureLineHeight(textSizePx: Float, lineSpacingMult: Float, boldItalic: Boolean): Float =
            textSizePx * 1.15f * lineSpacingMult
    }

    @Test
    fun `free text classification separates titles, narration, notes, whispers, and true sfx`() {
        assertEquals(TextType.NARRATION, SfxOnomatopoeiaLexicon.classifyFreeTextType("産んでんじゃねぇよ"))
        assertEquals(TextType.NARRATION, SfxOnomatopoeiaLexicon.classifyFreeTextType("※那就不要生下我啊"))
        assertEquals(TextType.NARRATION, SfxOnomatopoeiaLexicon.classifyFreeTextType("子は親を選べない。"))
        assertEquals(TextType.NARRATION, SfxOnomatopoeiaLexicon.classifyFreeTextType("◆初登場◆"))
        assertEquals(TextType.NARRATION, SfxOnomatopoeiaLexicon.classifyFreeTextType("Presented by 沼田しずむ"))
        assertEquals(TextType.NARRATION, SfxOnomatopoeiaLexicon.classifyFreeTextType("選べるのは、どの地獄を生きるか、だけ。"))

        assertEquals(TextType.DIALOGUE, SfxOnomatopoeiaLexicon.classifyFreeTextType("はっ♥"))
        assertEquals(TextType.DIALOGUE, SfxOnomatopoeiaLexicon.classifyFreeTextType("あんっ♥"))

        assertEquals(TextType.SFX, SfxOnomatopoeiaLexicon.classifyFreeTextType("ガッ"))
        assertEquals(TextType.SFX, SfxOnomatopoeiaLexicon.classifyFreeTextType("キヤ"))
        assertEquals(TextType.SFX, SfxOnomatopoeiaLexicon.classifyFreeTextType("トッ"))
        assertEquals(TextType.SFX, SfxOnomatopoeiaLexicon.classifyFreeTextType("ドゴォォォン"))
    }

    @Test
    fun `reading order sorter merges split horizontal narration lines without merging distinct credits`() {
        val creditBadge = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_FREE, 0.65f, 213, 784, 246, 910)
        val authorCredit = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_FREE, 0.80f, 260, 571, 284, 895)
        val authorSubFrag = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_FREE, 0.57f, 259, 576, 287, 727)

        val splitLine1 = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_FREE, 0.64f, 912, 520, 951, 896)
        val splitLine2 = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_FREE, 0.51f, 949, 515, 1000, 964)

        val paired = ReadingOrderSorter.pairAndDeduplicateTextRegions(
            detections = listOf(creditBadge, authorCredit, authorSubFrag, splitLine1, splitLine2),
            includeSfx = true,
            sfxMode = SfxTranslationMode.IMPORTANT_ONLY
        )

        // authorSubFrag deduplicates into authorCredit; splitLine1+splitLine2 merge into 1 box -> 3 total regions
        assertEquals(3, paired.size)
        assertTrue(paired.all { it.textType == TextType.NARRATION })
        val mergedBottom = paired.first { it.textBox.ymin >= 900 }
        assertEquals(515, mergedBottom.textBox.xmin)
        assertEquals(964, mergedBottom.textBox.xmax)
        assertEquals(1000, mergedBottom.textBox.ymax)
    }

    @Test
    fun `turning sfx off preserves high-confidence floating titles and narration boxes`() {
        val titleBanner = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_FREE, 0.70f, 36, 418, 109, 901)
        val tinySfx = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_FREE, 0.22f, 500, 500, 530, 530)

        val paired = ReadingOrderSorter.pairAndDeduplicateTextRegions(
            detections = listOf(titleBanner, tinySfx),
            includeSfx = false,
            sfxMode = SfxTranslationMode.OFF
        )
        assertEquals(1, paired.size)
        assertEquals(TextType.NARRATION, paired.first().textType)
    }

    @Test
    fun `supplemental ml kit discovery filters keep missed cjk and reject overlaps and english props`() {
        val onnxBoxes = listOf(
            RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_FREE, 0.70f, 36, 418, 109, 901),
            RawDetectorBox(ReadingOrderSorter.CLASS_BUBBLE, 0.96f, 135, 375, 343, 533)
        )
        val candidates = listOf(
            MlKitCjkOcrEngine.SupplementalBlockCandidate(
                text = "産んでんじゃねぇよ", // overlaps ONNX title -> reject duplicate
                box = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_FREE, 0.40f, 40, 425, 105, 890)
            ),
            MlKitCjkOcrEngine.SupplementalBlockCandidate(
                text = "amazuun", // English prop box -> reject non-CJK noise
                box = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_FREE, 0.40f, 820, 620, 880, 740)
            ),
            MlKitCjkOcrEngine.SupplementalBlockCandidate(
                text = "ガッ", // missed stylized SFX -> keep!
                box = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_FREE, 0.34f, 530, 730, 640, 895)
            ),
            MlKitCjkOcrEngine.SupplementalBlockCandidate(
                text = "はっ♥", // missed tiny whisper puff -> keep!
                box = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_FREE, 0.40f, 810, 430, 880, 485)
            )
        )

        val filtered = MlKitCjkOcrEngine.filterSupplementalCandidates(candidates, onnxBoxes)
        assertEquals(2, filtered.size)
        assertTrue(filtered.any { it.text == "ガッ" })
        assertTrue(filtered.any { it.text == "はっ♥" })
    }

    @Test
    fun `dark banner interior histogram detects dark background and narration renders in-place without pill`() {
        val darkPixel = 0xFF141414.toInt()
        val whiteStroke = 0xFFFFFFFF.toInt()
        val pixels = IntArray(40 * 20) { idx -> if (idx % 5 == 0) whiteStroke else darkPixel }
        val domLum = BubbleInpainter.computeDominantRegionLuminance(pixels, 40, 20, 200.0)
        assertTrue("Expected dark banner interior luminance < 60, was $domLum", domLum < 60.0)

        val narration = DetectedRegion(
            id = 1,
            box2d = listOf(213, 784, 246, 910),
            originalText = "◆初登場◆",
            englishTranslation = "FIRST APPEARANCE",
            textType = TextType.NARRATION,
            preserveOriginalArtwork = false
        )
        val plans = TypesettingLayoutPlanner(measurer).planPage(725, 1024, listOf(narration))
        assertEquals(1, plans.size)
        assertFalse(plans.first().isAdjacentCaption)
    }

    @Test
    fun smallTallImageUsesOneWindow() {
        assertEquals(600, VerticalStripSplitter.computeWindows(300, 600).single().sliceHeightPx)
    }

    @Test
    fun `portrait manga pages slice into two overlapping vertical windows while tiny pages stay single slice`() {
        val portraitWindows = VerticalStripSplitter.computeWindows(725, 1024)
        assertEquals(2, portraitWindows.size)
        assertEquals(0, portraitWindows.first().yOffsetPx)
        assertEquals(1024, portraitWindows.last().yOffsetPx + portraitWindows.last().sliceHeightPx)

        val smallWindows = VerticalStripSplitter.computeWindows(400, 560)
        assertEquals(1, smallWindows.size)
    }
}
