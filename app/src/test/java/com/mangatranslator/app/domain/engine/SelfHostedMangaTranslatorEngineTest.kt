package com.mangatranslator.app.domain.engine

import com.mangatranslator.app.domain.model.SourceLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
