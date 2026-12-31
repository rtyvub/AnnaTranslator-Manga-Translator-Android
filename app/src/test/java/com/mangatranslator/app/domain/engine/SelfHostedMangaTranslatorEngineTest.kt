package com.mangatranslator.app.domain.engine

import com.mangatranslator.app.domain.model.ReadingOrder
import com.mangatranslator.app.domain.model.SourceLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.lang.reflect.InvocationTargetException

class SelfHostedMangaTranslatorEngineTest {

    @Test
    fun `parses genuine manga-image-translator TranslationResponse JSON with normalized boxes`() {
        val sampleResponse = """
            {
              "translations": [
                {
                  "minX": 400,
                  "minY": 120,
                  "maxX": 700,
                  "maxY": 360,
                  "is_bulleted_list": false,
                  "angle": 0,
                  "prob": 0.94,
                  "text_color": {
                    "fg": [10, 10, 10],
                    "bg": [250, 250, 250]
                  },
                  "text": {
                    "JPN": "お前は何者だ",
                    "ENG": "WHO ARE YOU?"
                  },
                  "background": "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
                }
              ],
              "debug_folder": null
            }
        """.trimIndent()

        val engine = SelfHostedMangaTranslatorEngine()
        val parsed = engine.parseTranslationResponse(
            jsonStr = sampleResponse,
            imgWidth = 800,
            imgHeight = 1200,
            preferredTargetKey = "ENG",
            sourceLanguage = SourceLanguage.JAPANESE
        )

        assertEquals(1, parsed.blocks.size)
        val region = parsed.blocks.first()
        assertEquals("お前は何者だ", region.originalText)
        assertEquals("WHO ARE YOU?", region.englishTranslation)
        assertEquals(listOf(100, 500, 300, 875), region.box2d)
        assertEquals("white", region.backgroundColorHint)
        assertNotNull(region.serverInpaintedPatchBase64)
        assertTrue(region.confidence > 0.9f)
    }

    @Test
    fun `maps supported target codes and explicitly rejects unsupported targets without ENG fallback`() {
        val engine = SelfHostedMangaTranslatorEngine()
        val method = SelfHostedMangaTranslatorEngine::class.java.getDeclaredMethod("mapTargetLangCode", String::class.java)
        method.isAccessible = true

        fun mapCode(lang: String): String = method.invoke(engine, lang) as String

        assertEquals("ENG", mapCode("English"))
        assertEquals("JPN", mapCode("Japanese"))
        assertEquals("KOR", mapCode("Korean"))
        assertEquals("CHS", mapCode("Chinese"))

        for (unsupported in listOf("Hindi", "Arabic", "Indonesian", "Turkish", "", "French")) {
            try {
                mapCode(unsupported)
                fail("Expected mapTargetLangCode to reject '$unsupported'")
            } catch (e: InvocationTargetException) {
                val cause = e.cause
                assertTrue("Expected IllegalArgumentException for '$unsupported', got $cause", cause is IllegalArgumentException)
                if (unsupported == "Turkish") {
                    assertTrue(cause!!.message.orEmpty().contains("Turkish is no longer selectable"))
                }
            }
        }
    }

    @Test
    fun `preserves english original text when translating english source to japanese and uses ltr order`() {
        val sampleResponse = """
            {
              "translations": [
                {
                  "minX": 100,
                  "minY": 100,
                  "maxX": 300,
                  "maxY": 260,
                  "prob": 0.98,
                  "text": {
                    "ENG": "WAIT UP!",
                    "JPN": "待ってくれ！"
                  }
                }
              ]
            }
        """.trimIndent()

        val engine = SelfHostedMangaTranslatorEngine()
        val parsed = engine.parseTranslationResponse(
            jsonStr = sampleResponse,
            imgWidth = 800,
            imgHeight = 1200,
            preferredTargetKey = "JPN",
            sourceLanguage = SourceLanguage.ENGLISH
        )

        assertEquals(ReadingOrder.LTR, parsed.readingOrder)
        assertEquals(1, parsed.blocks.size)
        assertEquals("WAIT UP!", parsed.blocks.first().originalText)
        assertEquals("待ってくれ！", parsed.blocks.first().englishTranslation)
    }
}
