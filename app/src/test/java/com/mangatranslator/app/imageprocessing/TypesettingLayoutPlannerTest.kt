package com.mangatranslator.app.imageprocessing

import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.TextType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TypesettingLayoutPlannerTest {

    /**
     * Realistic proportional sans-serif glyph measurer for JVM unit testing (~0.56em average advance).
     */
    private val fakeMeasurer = object : WordTextMeasurer {
        override fun measureWidth(text: String, textSizePx: Float, boldItalic: Boolean): Float {
            if (text.isEmpty()) return 0f
            var units = 0f
            for (ch in text) {
                units += when {
                    ch == ' ' -> 0.28f
                    ch in "ilI.,!:;'|" -> 0.30f
                    ch in "mwMW" -> 0.85f
                    ch.isUpperCase() -> 0.68f
                    else -> 0.56f
                }
            }
            val weightBoost = if (boldItalic) 1.04f else 1.0f
            return units * textSizePx * weightBoost
        }

        override fun measureLineHeight(textSizePx: Float, lineSpacingMult: Float, boldItalic: Boolean): Float {
            return textSizePx * 1.18f * lineSpacingMult
        }
    }

    private val planner = TypesettingLayoutPlanner(fakeMeasurer)

    @Test fun turkishLettersStayInReadingOrder() {
        val text = "seni ışık çığ öpüş"
        val box = DetectedRegion(1, listOf(50, 50, 600, 950), "", text)
        val plan = planner.planPage(800, 1200, listOf(box), true, "Turkish").single()
        assertEquals("SENİ IŞIK ÇIĞ ÖPÜŞ", plan.lines.joinToString(" "))
    }


    @Test
    fun `never splits long English word Finishing mid-word inside narrow bubble`() {
        val narrowBubble = DetectedRegion(
            id = 1,
            box2d = listOf(100, 100, 340, 210), // 110 wide norm (88px on 800w) x 240 high norm (288px)
            originalText = "終わりにしよう",
            englishTranslation = "Finishing this right now!",
            textType = TextType.DIALOGUE,
            isVertical = true
        )

        val plans = planner.planPage(pageWidth = 800, pageHeight = 1200, regions = listOf(narrowBubble))
        assertEquals(1, plans.size)
        val plan = plans.first()

        // Every word in the original sentence must remain whole inside one line (never "Finish" + "ing")
        val allWords = listOf("Finishing", "this", "right", "now!")
        for (word in allWords) {
            assertTrue(
                "Expected intact word '$word' in lines=${plan.lines}",
                plan.lines.any { line -> word in line.split(' ') }
            )
        }
        assertFalse(plan.lines.any { it.equals("Finish", ignoreCase = true) || it.equals("ing", ignoreCase = true) })

        // Verify every line physically fits inside targetWidth and total height fits targetHeight
        for (line in plan.lines) {
            val w = fakeMeasurer.measureWidth(line, plan.fontSizePx, plan.boldItalic)
            assertTrue("Line '$line' width=$w exceeds targetWidth=${plan.targetWidth}", w <= plan.targetWidth + 0.5f)
        }
        assertTrue(plan.totalHeightPx <= plan.targetHeight + 2f)
    }

    @Test
    fun `maintains consistent dialogue sizing across short and medium bubbles while preserving large expressive SFX`() {
        val shortDialogue = DetectedRegion(
            id = 1,
            box2d = listOf(80, 500, 260, 740),
            originalText = "そうだ",
            englishTranslation = "Yeah.",
            textType = TextType.DIALOGUE
        )
        val mediumDialogue = DetectedRegion(
            id = 2,
            box2d = listOf(80, 120, 300, 420),
            originalText = "今すぐここを出るぞ",
            englishTranslation = "Let's get out of here right away before they notice us.",
            textType = TextType.DIALOGUE
        )
        val expressiveSfx = DetectedRegion(
            id = 3,
            box2d = listOf(420, 150, 580, 680), // Big wide impactful sound effect
            originalText = "ドゴォォン",
            englishTranslation = "KABOOM!",
            textType = TextType.SFX
        )
        val dramaticShout = DetectedRegion(
            id = 4,
            box2d = listOf(640, 200, 800, 600),
            originalText = "何だと！？",
            englishTranslation = "WHAT?!",
            textType = TextType.DIALOGUE
        )

        val plans = planner.planPage(
            pageWidth = 1000,
            pageHeight = 1400,
            regions = listOf(shortDialogue, mediumDialogue, expressiveSfx, dramaticShout)
        )
        assertEquals(4, plans.size)

        val pShort = plans.first { it.regionId == 1 }
        val pMed = plans.first { it.regionId == 2 }
        val pSfx = plans.first { it.regionId == 3 }
        val pShout = plans.first { it.regionId == 4 }

        // Ordinary dialogue bubbles shouldn't have a giant >2x swing between short & normal dialogue
        assertFalse(pShort.isExpressive)
        assertFalse(pMed.isExpressive)
        assertTrue(
            "Short dialogue (${pShort.fontSizePx}) should stay cohesive near normal dialogue (${pMed.fontSizePx})",
            pShort.fontSizePx <= pMed.fontSizePx * 1.35f + 4f
        )

        // Expressive SFX & dramatic shout must retain noticeably larger visual impact
        assertTrue(pSfx.isExpressive)
        assertTrue(pShout.isExpressive)
        assertTrue(
            "Expressive SFX (${pSfx.fontSizePx}) should be substantially larger than normal dialogue (${pMed.fontSizePx})",
            pSfx.fontSizePx > pMed.fontSizePx * 1.4f
        )
        assertTrue(
            "Dramatic shout (${pShout.fontSizePx}) should stand out over normal dialogue (${pMed.fontSizePx})",
            pShout.fontSizePx > pMed.fontSizePx * 1.25f
        )
    }
}
