package com.mangatranslator.app.imageprocessing

import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.ReadingOrder
import com.mangatranslator.app.domain.model.SourceLanguage
import com.mangatranslator.app.domain.model.TextType
import com.mangatranslator.app.ml.ReadingOrderSorter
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

    @Test fun arabicDialogueIsNotExpressiveShoutOrUppercased() {
        val greeting = DetectedRegion(1, listOf(50, 50, 260, 420), "", "مرحبا", TextType.DIALOGUE)
        val question = DetectedRegion(2, listOf(300, 50, 520, 460), "", "أين كنت؟", TextType.DIALOGUE)
        val mixed = DetectedRegion(3, listOf(560, 50, 780, 520), "", "مرحبا hello", TextType.DIALOGUE)

        val plans = planner.planPage(800, 1200, listOf(greeting, question, mixed), allCapsEnglish = true, targetLanguage = "Arabic")
        val pGreeting = plans.first { it.regionId == 1 }
        val pQuestion = plans.first { it.regionId == 2 }
        val pMixed = plans.first { it.regionId == 3 }

        assertFalse(pGreeting.isExpressive)
        assertFalse(pQuestion.isExpressive)
        assertEquals("مرحبا", pGreeting.displayText)
        assertEquals("أين كنت؟", pQuestion.displayText)
        assertEquals("مرحبا hello", pMixed.displayText)
        assertTrue(TypesettingLayoutPlanner.containsArabicScript("مرحبا"))
        assertTrue(TypesettingLayoutPlanner.containsArabicScript("أين كنت؟"))
        assertFalse(TypesettingLayoutPlanner.containsArabicScript("THUMP!"))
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

    private val cjkMeasurer = object : WordTextMeasurer {
        override fun measureWidth(text: String, textSizePx: Float, boldItalic: Boolean): Float {
            if (text.isEmpty()) return 0f
            var units = 0f
            for (ch in text) {
                units += when {
                    ch == ' ' -> 0.28f
                    ch in '\u3000'..'\u30FF' ||
                        ch in '\u4E00'..'\u9FFF' ||
                        ch in '\uAC00'..'\uD7AF' ||
                        ch in '\uFF00'..'\uFFEF' -> 1.0f
                    else -> 0.56f
                }
            }
            return units * textSizePx * if (boldItalic) 1.04f else 1.0f
        }

        override fun measureLineHeight(textSizePx: Float, lineSpacingMult: Float, boldItalic: Boolean): Float {
            return textSizePx * 1.22f * lineSpacingMult
        }
    }

    @Test
    fun `japanese and chinese spaceless text wraps balanced without leading kinsoku punctuation`() {
        val cjkPlanner = TypesettingLayoutPlanner(cjkMeasurer)
        val noStartPunctuation = setOf('。', '、', '！', '？', '」', '）', '』', '】', '，', '．')
        val noEndBrackets = setOf('「', '『', '（', '【')

        val jpText = "これは日本語のとても長いセリフです。改行されないと困ります！"
        val jpRegion = DetectedRegion(1, listOf(100, 100, 340, 290), "", jpText, TextType.DIALOGUE)
        val jpPlan = cjkPlanner.planPage(800, 1200, listOf(jpRegion), allCapsEnglish = true, targetLanguage = "Japanese").single()

        assertTrue("Expected multi-line JP wrap, got ${jpPlan.lines}", jpPlan.lines.size >= 2)
        assertTrue("Expected readable JP font size, got ${jpPlan.fontSizePx}", jpPlan.fontSizePx >= 9.5f)
        assertEquals(jpText, jpPlan.lines.joinToString(""))
        for (line in jpPlan.lines) {
            assertFalse("JP line must not start with kinsoku punctuation: '${line}'", line.first() in noStartPunctuation)
            assertFalse("JP line must not end with opening bracket: '${line}'", line.last() in noEndBrackets)
        }

        val zhText = "「今天天气真好啊！」他笑着对大家说。我们现在就出发吧！"
        val zhRegion = DetectedRegion(2, listOf(100, 100, 360, 290), "", zhText, TextType.DIALOGUE)
        val zhPlan = cjkPlanner.planPage(800, 1200, listOf(zhRegion), allCapsEnglish = true, targetLanguage = "Chinese").single()

        assertTrue("Expected multi-line ZH wrap, got ${zhPlan.lines}", zhPlan.lines.size >= 2)
        assertTrue("Expected readable ZH font size, got ${zhPlan.fontSizePx}", zhPlan.fontSizePx >= 9.5f)
        assertEquals(zhText, zhPlan.lines.joinToString(""))
        for (line in zhPlan.lines) {
            assertFalse("ZH line must not start with kinsoku punctuation: '${line}'", line.first() in noStartPunctuation)
            assertFalse("ZH line must not end with opening bracket: '${line}'", line.last() in noEndBrackets)
        }
    }

    @Test
    fun `korean wraps on spaces and splits oversized spaceless token safely`() {
        val cjkPlanner = TypesettingLayoutPlanner(cjkMeasurer)
        val spacedText = "오늘 정말 고마웠어 다음에 또 만나자"
        val spacedBox = DetectedRegion(1, listOf(100, 100, 340, 260), "", spacedText, TextType.DIALOGUE)
        val spacedPlan = cjkPlanner.planPage(800, 1200, listOf(spacedBox), allCapsEnglish = true, targetLanguage = "Korean").single()

        assertTrue("Expected multi-line Korean wrap, got ${spacedPlan.lines}", spacedPlan.lines.size >= 2)
        assertEquals(spacedText, spacedPlan.lines.joinToString(" "))
        for (word in spacedText.split(' ')) {
            assertTrue("Expected intact Korean word '$word' in ${spacedPlan.lines}", spacedPlan.lines.any { word in it.split(' ') })
        }

        val longToken = "아아아아아아아아아아아아아아아아아아아아"
        val narrowBox = DetectedRegion(2, listOf(100, 100, 300, 180), "", longToken, TextType.DIALOGUE)
        val fallbackPlan = cjkPlanner.planPage(800, 1200, listOf(narrowBox), allCapsEnglish = true, targetLanguage = "Korean").single()

        assertTrue("Expected fallback split for oversized Korean token, got ${fallbackPlan.lines}", fallbackPlan.lines.size >= 2)
        assertEquals(longToken, fallbackPlan.lines.joinToString(""))
        assertTrue("Expected readable floor font size, got ${fallbackPlan.fontSizePx}", fallbackPlan.fontSizePx >= 9.5f)
    }

    @Test
    fun `uppercase applies only to english and indonesian while non-latin languages keep original casing`() {
        val sampleMixed = "Wait ok"
        for (lang in listOf("Japanese", "Chinese", "Korean", "Arabic", "Hindi")) {
            val region = DetectedRegion(1, listOf(100, 100, 300, 500), "", sampleMixed, TextType.DIALOGUE)
            val plan = planner.planPage(800, 1200, listOf(region), allCapsEnglish = true, targetLanguage = lang).single()
            assertEquals("Expected $lang to skip uppercase", sampleMixed, plan.displayText)
        }

        val idRegion = DetectedRegion(2, listOf(100, 100, 300, 500), "", "Kamu dari mana?", TextType.DIALOGUE)
        val idCaps = planner.planPage(800, 1200, listOf(idRegion), allCapsEnglish = true, targetLanguage = "Indonesian").single()
        val idNoCaps = planner.planPage(800, 1200, listOf(idRegion), allCapsEnglish = false, targetLanguage = "Indonesian").single()
        assertEquals("KAMU DARI MANA?", idCaps.displayText)
        assertEquals("Kamu dari mana?", idNoCaps.displayText)

        val enRegion = DetectedRegion(3, listOf(100, 100, 300, 500), "", "Where were you?", TextType.DIALOGUE)
        val enCaps = planner.planPage(800, 1200, listOf(enRegion), allCapsEnglish = true, targetLanguage = "English").single()
        val enNoCaps = planner.planPage(800, 1200, listOf(enRegion), allCapsEnglish = false, targetLanguage = "English").single()
        assertEquals("WHERE WERE YOU?", enCaps.displayText)
        assertEquals("Where were you?", enNoCaps.displayText)
    }

    @Test
    fun `bubble reading order depends on source comic language and geometry only`() {
        assertEquals(ReadingOrder.RTL, ReadingOrderSorter.determineReadingOrder(800, 1200, SourceLanguage.JAPANESE))
        assertEquals(ReadingOrder.LTR, ReadingOrderSorter.determineReadingOrder(800, 1200, SourceLanguage.ENGLISH))
        assertEquals(ReadingOrder.LTR, ReadingOrderSorter.determineReadingOrder(800, 1200, SourceLanguage.CHINESE))
        assertEquals(ReadingOrder.VERTICAL_SCROLL, ReadingOrderSorter.determineReadingOrder(800, 1200, SourceLanguage.KOREAN))
        assertEquals(ReadingOrder.LTR, ReadingOrderSorter.determineReadingOrder(800, 1200, SourceLanguage.AUTO, scriptHint = "EN"))
    }
}
