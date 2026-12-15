package com.mangatranslator.app

import com.mangatranslator.app.domain.engine.TextBatchTranslator
import com.mangatranslator.app.domain.model.AppThemeMode
import com.mangatranslator.app.domain.model.ComicFontStyle
import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.OcrTextBlock
import com.mangatranslator.app.domain.model.ReadingOrder
import com.mangatranslator.app.domain.model.TextType
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.imageprocessing.TypesettingLayoutPlanner
import com.mangatranslator.app.imageprocessing.WordTextMeasurer
import com.mangatranslator.app.webview.AdBlocker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase5FeaturesTest {

    private val simpleMeasurer = object : WordTextMeasurer {
        override fun measureWidth(text: String, textSizePx: Float, boldItalic: Boolean): Float {
            return text.length * textSizePx * 0.52f
        }

        override fun measureLineHeight(textSizePx: Float, lineSpacingMult: Float, boldItalic: Boolean): Float {
            return textSizePx * 1.2f * lineSpacingMult
        }
    }

    @Test
    fun adBlockerBlocksAdDomainsAndRespectsAllowlist() {
        assertTrue(AdBlocker.isBlockedDomain("doubleclick.net"))
        assertTrue(AdBlocker.isBlockedDomain("ads.pubmatic.com"))
        assertTrue(AdBlocker.isBlockedDomain("c1.popads.net"))
        assertFalse(AdBlocker.isBlockedDomain("mangadex.org"))

        val allow = AdBlocker.parseAllowlist("mangadex.org, example.com")
        assertTrue(AdBlocker.isHostAllowlisted("uploads.mangadex.org", allow))
        assertFalse(AdBlocker.isHostAllowlisted("doubleclick.net", allow))

        val toggled = AdBlocker.toggleHostInAllowlist("example.com", "mangadex.org")
        assertTrue("mangadex.org" in AdBlocker.parseAllowlist(toggled))
        val toggledBack = AdBlocker.toggleHostInAllowlist(toggled, "mangadex.org")
        assertFalse("mangadex.org" in AdBlocker.parseAllowlist(toggledBack))
    }

    @Test
    fun hindiPromptStylesAndDevanagariCasingPreserved() {
        val translator = TextBatchTranslator()
        val blocks = listOf(
            OcrTextBlock(
                id = 1,
                textBox2d = listOf(100, 100, 300, 300),
                parentBubbleBox2d = null,
                originalText = "なんだと！？",
                textType = TextType.DIALOGUE,
                isVertical = true,
                confidence = 0.95f,
                detectedScriptHint = "JP"
            )
        )

        val naturalPrompt = translator.buildTextOnlyPrompt(
            blocks,
            ReadingOrder.RTL,
            TranslationConfig(targetLanguage = "Hindi", hindiStyle = "natural"),
            emptyList()
        )
        assertTrue(naturalPrompt.contains("Devanagari"))
        assertTrue(naturalPrompt.contains("everyday Hindi"))

        val colloquialPrompt = translator.buildTextOnlyPrompt(
            blocks,
            ReadingOrder.RTL,
            TranslationConfig(targetLanguage = "Hindi", hindiStyle = "colloquial"),
            emptyList()
        )
        assertTrue(colloquialPrompt.contains("Hinglish"))
        assertTrue(colloquialPrompt.contains("slang"))

        val planner = TypesettingLayoutPlanner(simpleMeasurer)
        val hindiText = "क्या तुम सच में ऐसा सोचते हो?"
        val plans = planner.planPage(
            pageWidth = 800,
            pageHeight = 1200,
            regions = listOf(
                DetectedRegion(
                    id = 1,
                    box2d = listOf(100, 100, 320, 420),
                    originalText = "本当か？",
                    englishTranslation = hindiText,
                    textType = TextType.DIALOGUE
                )
            ),
            allCapsEnglish = true
        )
        assertEquals(1, plans.size)
        assertEquals(hindiText, plans[0].displayText)
        assertTrue(plans[0].fontSizePx >= 9.0f)
    }

    @Test
    fun englishAllCapsAndMinimumFontFloor() {
        val planner = TypesettingLayoutPlanner(simpleMeasurer)
        val regions = listOf(
            DetectedRegion(
                id = 1,
                box2d = listOf(50, 50, 140, 120),
                originalText = "ちょっと待ってよ！",
                englishTranslation = "Wait a second right now!",
                textType = TextType.DIALOGUE
            )
        )
        val plansCaps = planner.planPage(800, 1200, regions, allCapsEnglish = true)
        assertEquals("WAIT A SECOND RIGHT NOW!", plansCaps[0].lines.joinToString(" "))
        assertTrue(plansCaps[0].fontSizePx >= 9.0f)

        val plansNormal = planner.planPage(800, 1200, regions, allCapsEnglish = false)
        assertEquals("Wait a second right now!", plansNormal[0].lines.joinToString(" "))
    }

    @Test
    fun defaultsAndConfigFieldsMatchRequirements() {
        val cfg = TranslationConfig()
        assertTrue(cfg.adBlockEnabled)
        assertTrue(cfg.popupBlockStrict)
        assertFalse(cfg.incognitoMode)
        assertEquals("natural", cfg.hindiStyle)
        assertEquals(ComicFontStyle.COMIC_BOLD, cfg.comicFontStyle)
        assertTrue(cfg.allCapsEnglish)
        assertEquals(AppThemeMode.SYSTEM, cfg.appThemeMode)
    }
}
