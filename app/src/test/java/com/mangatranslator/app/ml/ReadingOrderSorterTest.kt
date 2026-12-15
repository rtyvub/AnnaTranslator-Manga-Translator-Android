package com.mangatranslator.app.ml

import com.mangatranslator.app.domain.model.ReadingDirectionMode
import com.mangatranslator.app.domain.model.ReadingOrder
import com.mangatranslator.app.domain.model.SourceLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingOrderSorterTest {

    @Test
    fun `rtl manga sorts right-to-left within horizontal bands top-to-bottom`() {
        val rightTop = PairedTextRegion(
            textBox = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_BUBBLE, 0.9f, 50, 550, 250, 750),
            parentBubble = null,
            textType = com.mangatranslator.app.domain.model.TextType.DIALOGUE,
            isVertical = true
        )
        val leftTop = PairedTextRegion(
            textBox = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_BUBBLE, 0.9f, 70, 80, 270, 280),
            parentBubble = null,
            textType = com.mangatranslator.app.domain.model.TextType.DIALOGUE,
            isVertical = true
        )
        val lowerRight = PairedTextRegion(
            textBox = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_BUBBLE, 0.9f, 520, 520, 760, 740),
            parentBubble = null,
            textType = com.mangatranslator.app.domain.model.TextType.DIALOGUE,
            isVertical = true
        )

        val sorted = ReadingOrderSorter.sortRegions(listOf(leftTop, lowerRight, rightTop), ReadingOrder.RTL)
        assertEquals(listOf(rightTop, leftTop, lowerRight), sorted)
    }

    @Test
    fun `vertical scroll sorts strictly top-to-bottom`() {
        val bottom = PairedTextRegion(
            textBox = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_BUBBLE, 0.9f, 800, 100, 950, 400),
            parentBubble = null,
            textType = com.mangatranslator.app.domain.model.TextType.DIALOGUE,
            isVertical = false
        )
        val top = PairedTextRegion(
            textBox = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_BUBBLE, 0.9f, 60, 500, 200, 800),
            parentBubble = null,
            textType = com.mangatranslator.app.domain.model.TextType.DIALOGUE,
            isVertical = false
        )

        val sorted = ReadingOrderSorter.sortRegions(listOf(bottom, top), ReadingOrder.VERTICAL_SCROLL)
        assertEquals(listOf(top, bottom), sorted)
    }

    @Test
    fun `pairs text_bubble with tightest enclosing bubble and deduplicates overlapping slice detections`() {
        val outerBubble = RawDetectorBox(ReadingOrderSorter.CLASS_BUBBLE, 0.95f, 80, 480, 320, 760)
        val textA = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_BUBBLE, 0.92f, 110, 520, 280, 720)
        val textDup = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_BUBBLE, 0.80f, 115, 525, 282, 722)
        val sfx = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_FREE, 0.75f, 450, 250, 540, 480)

        val paired = ReadingOrderSorter.pairAndDeduplicateTextRegions(
            detections = listOf(outerBubble, textA, textDup, sfx),
            includeSfx = true
        )
        assertEquals(2, paired.size)
        val dialogue = paired.first { it.textType == com.mangatranslator.app.domain.model.TextType.DIALOGUE }
        assertNotNull(dialogue.parentBubble)
        assertEquals(outerBubble, dialogue.parentBubble)
    }

    @Test
    fun `vertical strip splitter covers tall webtoon with overlap and preserves global coordinates`() {
        val windows = VerticalStripSplitter.computeWindows(800, 2400)
        assertTrue(windows.size >= 2)
        assertEquals(0, windows.first().yOffsetPx)
        val last = windows.last()
        assertEquals(2400, last.yOffsetPx + last.sliceHeightPx)

        val localBox = RawDetectorBox(ReadingOrderSorter.CLASS_TEXT_BUBBLE, 0.9f, 500, 200, 750, 600)
        val mapped = VerticalStripSplitter.toGlobalBox(localBox, windows.first())
        assertTrue(mapped.ymin in 200..450)
        assertTrue(mapped.ymax > mapped.ymin)
    }

    @Test
    fun `reading order auto detects vertical webtoon vs rtl manga`() {
        assertEquals(
            ReadingOrder.VERTICAL_SCROLL,
            ReadingOrderSorter.determineReadingOrder(800, 2200, SourceLanguage.AUTO)
        )
        assertEquals(
            ReadingOrder.RTL,
            ReadingOrderSorter.determineReadingOrder(800, 1200, SourceLanguage.JAPANESE)
        )
        assertEquals(
            ReadingOrder.RTL,
            ReadingOrderSorter.determineReadingOrder(
                800,
                2200,
                SourceLanguage.KOREAN,
                readingDirectionMode = ReadingDirectionMode.MANGA_RTL
            )
        )
        assertEquals(
            ReadingOrder.LTR,
            ReadingOrderSorter.determineReadingOrder(
                800,
                1200,
                SourceLanguage.JAPANESE,
                readingDirectionMode = ReadingDirectionMode.COMIC_LTR
            )
        )
    }
}
