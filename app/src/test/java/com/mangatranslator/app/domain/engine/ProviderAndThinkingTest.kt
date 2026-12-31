package com.mangatranslator.app.domain.engine

import com.mangatranslator.app.core.AppConstants
import com.mangatranslator.app.core.LanSecurityInterceptor
import com.mangatranslator.app.core.executeCancellableWithRetry
import com.mangatranslator.app.domain.model.ApiProvider
import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.OcrTextBlock
import com.mangatranslator.app.domain.model.ProcessingMode
import com.mangatranslator.app.domain.model.ReadingOrder
import com.mangatranslator.app.domain.model.SourceLanguage
import com.mangatranslator.app.domain.model.TextType
import com.mangatranslator.app.domain.model.ThinkingDepth
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.domain.model.TranslationQualityMode
import com.mangatranslator.app.domain.model.TranslationTone
import com.mangatranslator.app.imageprocessing.SplitMobilePipeline
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class ProviderAndThinkingTest {

    private val translator = TextBatchTranslator()

    private val sampleBlocks = listOf(
        OcrTextBlock(
            id = 1,
            textBox2d = listOf(100, 100, 300, 300),
            parentBubbleBox2d = null,
            originalText = "行くぞ！",
            textType = TextType.DIALOGUE,
            isVertical = true,
            confidence = 0.95f,
            detectedScriptHint = "JP"
        )
    )

    @Test fun arabicUsesRtlInstructionsAndDeepLArabicCode() {
        val cfg = TranslationConfig(targetLanguage = "Arabic")
        assertEquals("العربية", TranslationConfig.targetLabel("Arabic"))
        assertTrue(translator.buildTextOnlyPrompt(sampleBlocks, ReadingOrder.RTL, cfg, emptyList()).contains("Modern Standard Arabic"))
        assertEquals("AR", translator.buildDeepLRequestJson(sampleBlocks, cfg)["target_lang"]?.jsonPrimitive?.content)
        assertTrue(cfg.copy(provider = ApiProvider.SARVAM).targetError() != null)
        assertTrue(
            cfg.copy(processingMode = com.mangatranslator.app.domain.model.ProcessingMode.SELF_HOSTED_GPU).targetError() != null
        )
    }

    @Test fun openAiTestConnectionOmitsThinkingForNonThinkingCustomModelId() {
        val engine = OpenAITranslationEngine(provider = ApiProvider.DEEPSEEK)
        val customPayload = engine.buildTestConnectionRequestJson("custom-non-reasoning")
        assertNull(customPayload["thinking"])

        val flashPayload = engine.buildTestConnectionRequestJson("deepseek-flash")
        assertEquals("disabled", flashPayload["thinking"]?.jsonObject?.get("type")?.jsonPrimitive?.content)
    }

    @Test fun turkishLegacyIsRejectedAndLabeledSafely() {
        val cfg = TranslationConfig(targetLanguage = "Turkish")
        assertFalse(cfg.multimodalFallbackWhenEmpty)
        assertTrue(TranslationConfig.isLegacyTargetLanguage("Turkish"))
        assertTrue(TranslationConfig.isLegacyTargetLanguage("turkish"))
        assertFalse("Turkish" in TranslationConfig.translationTargets)
        assertEquals(
            listOf("English", "Hindi", "Arabic", "Indonesian", "Japanese", "Korean", "Chinese"),
            TranslationConfig.translationTargets
        )
        assertEquals("Turkish (Legacy)", TranslationConfig.targetLabel("Turkish"))
        assertEquals("TR", TranslationConfig.targetShortCode("Turkish"))
        assertEquals("Legacy (Unknown)", TranslationConfig.targetLabel(""))
        assertEquals("?", TranslationConfig.targetShortCode(""))

        assertNotNull(cfg.unsupportedReason())
        assertNotNull(cfg.targetError())
        assertNotNull(translator.validateTranslationConfig(cfg))
        assertNotNull(cfg.copy(provider = ApiProvider.DEEPL).unsupportedReason())
        assertNotNull(cfg.copy(provider = ApiProvider.SARVAM).unsupportedReason())
        assertNotNull(cfg.copy(processingMode = ProcessingMode.SELF_HOSTED_GPU).unsupportedReason())
        try {
            translator.buildDeepLRequestJson(sampleBlocks, cfg)
            fail("Expected DeepL to reject legacy Turkish target")
        } catch (_: IllegalArgumentException) {
            // Expected rejection
        }

        assertFalse(translator.coversRequest(sampleBlocks, emptyMap()))
        assertFalse(translator.coversRequest(sampleBlocks, mapOf(2 to TextBatchTranslator.TranslatedItem(2, "Merhaba"))))
        assertTrue(translator.coversRequest(sampleBlocks, mapOf(1 to TextBatchTranslator.TranslatedItem(1, "Merhaba"))))
    }

    @Test fun indonesianRoutingAndProviderValidation() {
        val cfg = TranslationConfig(sourceLanguage = SourceLanguage.JAPANESE, targetLanguage = "Indonesian")
        assertEquals("Bahasa Indonesia", TranslationConfig.targetLabel("Indonesian"))
        assertEquals("ID", TranslationConfig.targetShortCode("Indonesian"))
        assertNull(cfg.unsupportedReason())
        assertNull(translator.validateTranslationConfig(cfg))

        val prompt = translator.buildTextOnlyPrompt(sampleBlocks, ReadingOrder.RTL, cfg, emptyList())
        assertTrue(prompt.contains("from Japanese into Indonesian"))
        assertTrue(prompt.contains("Kamu dari mana?"))

        val deeplJson = translator.buildDeepLRequestJson(sampleBlocks, cfg.copy(provider = ApiProvider.DEEPL))
        assertEquals("JA", deeplJson["source_lang"]?.jsonPrimitive?.content)
        assertEquals("ID", deeplJson["target_lang"]?.jsonPrimitive?.content)

        assertNotNull(cfg.copy(provider = ApiProvider.SARVAM).unsupportedReason())
        assertNotNull(translator.validateTranslationConfig(cfg.copy(provider = ApiProvider.SARVAM)))
        assertNotNull(cfg.copy(processingMode = ProcessingMode.SELF_HOSTED_GPU).unsupportedReason())
        assertNotNull(translator.validateTranslationConfig(cfg.copy(processingMode = ProcessingMode.SELF_HOSTED_GPU)))
    }

    @Test fun allSixDirectedCjkPairsRouteSourceAndTargetIndependently() {
        data class CjkCase(
            val source: SourceLanguage,
            val sourceName: String,
            val sourceCode: String,
            val target: String,
            val targetCode: String,
            val jsonExample: String,
            val sampleText: String
        )

        val cases = listOf(
            CjkCase(SourceLanguage.JAPANESE, "Japanese", "JA", "Korean", "KO", "어디 있었어?", "どこだ？"),
            CjkCase(SourceLanguage.JAPANESE, "Japanese", "JA", "Chinese", "ZH", "你去哪儿了？", "どこだ？"),
            CjkCase(SourceLanguage.KOREAN, "Korean", "KO", "Japanese", "JA", "どこにいたんだ？", "어디야?"),
            CjkCase(SourceLanguage.KOREAN, "Korean", "KO", "Chinese", "ZH", "你去哪儿了？", "어디야?"),
            CjkCase(SourceLanguage.CHINESE, "Chinese", "ZH", "Japanese", "JA", "どこにいたんだ？", "你在哪儿？"),
            CjkCase(SourceLanguage.CHINESE, "Chinese", "ZH", "Korean", "KO", "어디 있었어?", "你在哪儿？")
        )

        for (case in cases) {
            val blocks = listOf(sampleBlocks.first().copy(originalText = case.sampleText, detectedScriptHint = case.sourceCode))
            val cfg = TranslationConfig(sourceLanguage = case.source, targetLanguage = case.target)
            assertNull("Expected ${case.sourceCode}->${case.targetCode} valid", cfg.unsupportedReason())
            assertNull(translator.validateTranslationConfig(cfg))

            val prompt = translator.buildTextOnlyPrompt(blocks, ReadingOrder.RTL, cfg, emptyList())
            assertTrue(
                "Prompt for ${case.sourceCode}->${case.targetCode} missing direction",
                prompt.contains("from ${case.sourceName} into ${case.target}")
            )
            assertTrue(
                "Prompt for ${case.sourceCode}->${case.targetCode} missing JSON example",
                prompt.contains(case.jsonExample)
            )

            val deeplJson = translator.buildDeepLRequestJson(blocks, cfg.copy(provider = ApiProvider.DEEPL))
            assertEquals(case.sourceCode, deeplJson["source_lang"]?.jsonPrimitive?.content)
            assertEquals(case.targetCode, deeplJson["target_lang"]?.jsonPrimitive?.content)
        }
    }

    @Test fun selfHostedAndSarvamLanguageMatricesAreStrict() {
        val selfHostedAccepted = listOf("English", "Japanese", "Korean", "Chinese")
        val selfHostedRejected = listOf("Hindi", "Arabic", "Indonesian", "Turkish")

        for (target in selfHostedAccepted) {
            val cfg = TranslationConfig(processingMode = ProcessingMode.SELF_HOSTED_GPU, targetLanguage = target)
            assertNull("Expected SELF_HOSTED_GPU to accept $target", cfg.unsupportedReason())
            assertNull(translator.validateTranslationConfig(cfg))
        }
        for (target in selfHostedRejected) {
            val cfg = TranslationConfig(processingMode = ProcessingMode.SELF_HOSTED_GPU, targetLanguage = target)
            assertNotNull("Expected SELF_HOSTED_GPU to reject $target", cfg.unsupportedReason())
            assertNotNull(translator.validateTranslationConfig(cfg))
        }

        val sarvamAcceptedTargets = listOf("English", "Hindi")
        val sarvamRejectedTargets = listOf("Arabic", "Indonesian", "Japanese", "Korean", "Chinese", "Turkish")
        val cjkSources = listOf(SourceLanguage.JAPANESE, SourceLanguage.KOREAN, SourceLanguage.CHINESE)

        for (source in listOf(SourceLanguage.AUTO, SourceLanguage.ENGLISH)) {
            for (target in sarvamAcceptedTargets) {
                val cfg = TranslationConfig(provider = ApiProvider.SARVAM, sourceLanguage = source, targetLanguage = target)
                assertNull("Expected SARVAM to accept $source->$target", cfg.unsupportedReason())
                assertNull(translator.validateTranslationConfig(cfg))
            }
        }
        for (target in sarvamRejectedTargets) {
            val cfg = TranslationConfig(provider = ApiProvider.SARVAM, sourceLanguage = SourceLanguage.ENGLISH, targetLanguage = target)
            assertNotNull("Expected SARVAM to reject target $target", cfg.unsupportedReason())
            assertNotNull(translator.validateTranslationConfig(cfg))
        }
        for (source in cjkSources) {
            for (target in sarvamAcceptedTargets) {
                val cfg = TranslationConfig(provider = ApiProvider.SARVAM, sourceLanguage = source, targetLanguage = target)
                assertNotNull("Expected SARVAM to reject CJK source $source->$target", cfg.unsupportedReason())
                assertNotNull(translator.validateTranslationConfig(cfg))
            }
        }
    }

    @Test fun englishSourceRoutesToAllNonEnglishTargetsWithDeepLEnCode() {
        val englishBlocks = listOf(
            sampleBlocks.first().copy(originalText = "Wait up!", isVertical = false, detectedScriptHint = "ENG")
        )
        val targets = listOf(
            Triple("Japanese", "JA", "どこにいたんだ？"),
            Triple("Chinese", "ZH", "你去哪儿了？"),
            Triple("Korean", "KO", "어디 있었어?"),
            Triple("Indonesian", "ID", "Kamu dari mana?"),
            Triple("Arabic", "AR", "أين كنت؟"),
            Triple("Hindi", "HI", "हिंदी अनुवाद...")
        )

        for ((target, deeplCode, jsonExample) in targets) {
            val cfg = TranslationConfig(sourceLanguage = SourceLanguage.ENGLISH, targetLanguage = target)
            assertNull("Expected EN->$target valid", cfg.unsupportedReason())
            val prompt = translator.buildTextOnlyPrompt(englishBlocks, ReadingOrder.LTR, cfg, emptyList())
            assertTrue("Prompt for EN->$target missing direction", prompt.contains("from English into $target"))
            assertTrue("Prompt for EN->$target missing JSON example", prompt.contains(jsonExample))

            val deeplJson = translator.buildDeepLRequestJson(englishBlocks, cfg.copy(provider = ApiProvider.DEEPL))
            assertEquals("EN", deeplJson["source_lang"]?.jsonPrimitive?.content)
            assertEquals(deeplCode, deeplJson["target_lang"]?.jsonPrimitive?.content)
        }

        val sarvamJson = translator.buildSarvamRequestJson(
            inputText = "Wait up!",
            modelId = "mayura:v1",
            config = TranslationConfig(
                provider = ApiProvider.SARVAM,
                sourceLanguage = SourceLanguage.ENGLISH,
                targetLanguage = "Hindi"
            )
        )
        assertEquals("en-IN", sarvamJson["source_language_code"]?.jsonPrimitive?.content)
        assertEquals("hi-IN", sarvamJson["target_language_code"]?.jsonPrimitive?.content)
    }

    @Test fun flashUsesExplicitThinkingSwitch() {
        val cfg = TranslationConfig().withSelectedProvider(ApiProvider.DEEPSEEK)
        assertEquals("deepseek-flash", cfg.modelName)
        val body = translator.buildOpenAICompatibleRequestJson("hello", cfg)
        assertEquals("disabled", body["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    }


    @Test
    fun `gemini 3_x uses thinkingLevel while 2_5 uses thinkingBudget`() {
        val cfg3xThinking = TranslationConfig(
            provider = ApiProvider.GEMINI,
            modelName = "gemini-3.8-flash",
            qualityMode = TranslationQualityMode.THINKING,
            thinkingDepth = ThinkingDepth.HIGH
        )
        val json3x = translator.buildGeminiRequestJson("test prompt", cfg3xThinking)
        val gen3x = json3x["generationConfig"]!!.jsonObject
        val think3x = gen3x["thinkingConfig"]!!.jsonObject
        assertEquals("high", think3x["thinkingLevel"]?.jsonPrimitive?.content)
        assertNull(think3x["thinkingBudget"])

        val cfg25Fast = TranslationConfig(
            provider = ApiProvider.GEMINI,
            modelName = "gemini-2.5-flash",
            qualityMode = TranslationQualityMode.FAST
        )
        val json25 = translator.buildGeminiRequestJson("test prompt", cfg25Fast)
        val think25 = json25["generationConfig"]!!.jsonObject["thinkingConfig"]!!.jsonObject
        assertEquals("0", think25["thinkingBudget"]?.jsonPrimitive?.content)
        assertNull(think25["thinkingLevel"])
    }

    @Test
    fun `provider registry exposes only gemini deepseek deepl and sarvam`() {
        assertEquals(
            setOf(
                ApiProvider.GEMINI,
                ApiProvider.DEEPSEEK,
                ApiProvider.DEEPL,
                ApiProvider.SARVAM
            ),
            ApiProvider.entries.toSet()
        )
        assertTrue(ProviderRegistry.modelsFor(ApiProvider.DEEPL).isNotEmpty())
        assertTrue(ProviderRegistry.modelsFor(ApiProvider.SARVAM).isNotEmpty())
    }

    @Test
    fun `non-thinking models never emit fake reasoning parameters`() {
        val chatConfig = TranslationConfig(
            provider = ApiProvider.DEEPSEEK,
            modelName = "custom-non-reasoning",
            qualityMode = TranslationQualityMode.THINKING,
            thinkingDepth = ThinkingDepth.HIGH
        )
        val spec = ProviderRegistry.resolveModelSpec(ApiProvider.DEEPSEEK, chatConfig.modelName)
        assertFalse(spec.supportsThinking)

        val chatJson = translator.buildOpenAICompatibleRequestJson("prompt", chatConfig)
        assertNull(chatJson["reasoning_effort"])
        assertNull(chatJson["reasoning_format"])
    }

    @Test
    fun `deepseek reasoner sends native reasoning_effort without temperature`() {
        val dsReasonerCfg = TranslationConfig(
            provider = ApiProvider.DEEPSEEK,
            modelName = "deepseek-v4-pro",
            qualityMode = TranslationQualityMode.THINKING,
            thinkingDepth = ThinkingDepth.HIGH
        )
        val dsJson = translator.buildOpenAICompatibleRequestJson("prompt", dsReasonerCfg)
        assertEquals("high", dsJson["reasoning_effort"]?.jsonPrimitive?.content)
        assertNull(dsJson["temperature"])
    }

    @Test
    fun `deepl routes free fx keys vs pro keys and builds v2 translate payload`() {
        assertEquals(
            "https://api-free.deepl.com/v2/translate",
            ProviderRegistry.deeplTranslateUrl("test-key-123:fx")
        )
        assertEquals(
            "https://api.deepl.com/v2/translate",
            ProviderRegistry.deeplTranslateUrl("test-pro-key-123")
        )
        assertEquals(
            "https://api-free.deepl.com/v2/usage",
            ProviderRegistry.deeplUsageUrl("test-key-123:fx")
        )

        val deeplQualityCfg = TranslationConfig(
            provider = ApiProvider.DEEPL,
            modelName = "deepl-next-gen",
            targetLanguage = "English",
            qualityMode = TranslationQualityMode.QUALITY
        )
        val reqJson = translator.buildDeepLRequestJson(sampleBlocks, deeplQualityCfg)
        assertEquals("行くぞ！", reqJson["text"]!!.jsonArray[0].jsonPrimitive.content)
        assertEquals("EN-US", reqJson["target_lang"]?.jsonPrimitive?.content)
        assertEquals("prefer_quality_optimized", reqJson["model_type"]?.jsonPrimitive?.content)
    }

    @Test
    fun `sarvam mayura builds valid request payload for english to hindi`() {
        val sarvamCfg = TranslationConfig(
            provider = ApiProvider.SARVAM,
            modelName = "mayura:v1",
            targetLanguage = "Hindi",
            qualityMode = TranslationQualityMode.QUALITY
        )
        val reqJson = translator.buildSarvamRequestJson(
            inputText = "Hey, wait for me!",
            modelId = "mayura:v1",
            config = sarvamCfg
        )
        assertEquals("Hey, wait for me!", reqJson["input"]?.jsonPrimitive?.content)
        assertEquals("hi-IN", reqJson["target_language_code"]?.jsonPrimitive?.content)
        assertEquals("mayura:v1", reqJson["model"]?.jsonPrimitive?.content)
    }

    @Test
    fun `glossary terms and extended context appear cleanly in quality prompt and think tags strip cleanly`() {
        val cfg = TranslationConfig(
            qualityMode = TranslationQualityMode.QUALITY,
            glossaryEntries = "ジンウ = Jin-Woo\nギルド = Guild"
        )
        val prompt = translator.buildTextOnlyPrompt(
            blocks = sampleBlocks,
            readingOrder = ReadingOrder.RTL,
            config = cfg,
            previousPageContext = listOf("Line1", "Line2", "Line3", "Line4", "Line5")
        )
        assertTrue(prompt.contains("GLOSSARY"))
        assertTrue(prompt.contains("Jin-Woo"))
        assertTrue(prompt.contains("Line1"))

        val parsed = translator.parseTranslatedItems(
            "<think>Internal thoughts about nuance.</think>\n```json\n{\"t\":[{\"id\":1,\"en\":\"Let's go!\"}]}\n```"
        )
        assertEquals("Let's go!", parsed[1]?.englishText)
    }

    @Test
    fun `gemini presets default to flash-lite include hydrogen and drop retired 2_5 and paid neon`() {
        assertEquals("gemini-3.5-flash-lite", AppConstants.DEFAULT_GEMINI_MODEL)
        assertEquals("gemini-3.5-flash-lite", ApiProvider.GEMINI.defaultModel())

        val presetIds = ProviderRegistry.modelsFor(ApiProvider.GEMINI).map { it.id }
        assertEquals(
            listOf("gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-4-hydrogen"),
            presetIds
        )
        assertFalse("gemini-2.5-flash" in presetIds)
        assertFalse("gemini-4-neon" in presetIds)

        // Manual custom ID entry for gemini-4-neon still resolves GEMINI_THINKING_LEVEL
        val customNeonSpec = ProviderRegistry.resolveModelSpec(ApiProvider.GEMINI, "gemini-4-neon")
        assertEquals(ThinkingProtocol.GEMINI_THINKING_LEVEL, customNeonSpec.thinkingProtocol)
    }

    @Test
    fun `fast mode uses low for gemini-3_8-flash and hydrogen while flash-lite uses minimal`() {
        val fastFlash38 = translator.buildGeminiRequestJson(
            "prompt",
            TranslationConfig(
                provider = ApiProvider.GEMINI,
                modelName = "gemini-3.8-flash",
                qualityMode = TranslationQualityMode.FAST
            )
        )["generationConfig"]!!.jsonObject["thinkingConfig"]!!.jsonObject
        assertEquals("low", fastFlash38["thinkingLevel"]?.jsonPrimitive?.content)
        assertNull(fastFlash38["thinkingBudget"])

        val fastHydrogen = translator.buildGeminiRequestJson(
            "prompt",
            TranslationConfig(
                provider = ApiProvider.GEMINI,
                modelName = "gemini-4-hydrogen",
                qualityMode = TranslationQualityMode.FAST
            )
        )["generationConfig"]!!.jsonObject["thinkingConfig"]!!.jsonObject
        assertEquals("low", fastHydrogen["thinkingLevel"]?.jsonPrimitive?.content)

        val fastFlashLite = translator.buildGeminiRequestJson(
            "prompt",
            TranslationConfig(
                provider = ApiProvider.GEMINI,
                modelName = "gemini-3.5-flash-lite",
                qualityMode = TranslationQualityMode.FAST
            )
        )["generationConfig"]!!.jsonObject["thinkingConfig"]!!.jsonObject
        assertEquals("minimal", fastFlashLite["thinkingLevel"]?.jsonPrimitive?.content)
    }

    @Test
    fun `gemini test connection payload is minimal with 16 tokens and low thinking for 3_8-flash`() {
        val engine = GeminiTranslationEngine()
        val flash38Payload = engine.buildTestConnectionRequestJson("gemini-3.8-flash")
        val promptText = flash38Payload["contents"]!!.jsonArray[0].jsonObject["parts"]!!
            .jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertEquals("Reply OK", promptText)

        val gen38 = flash38Payload["generationConfig"]!!.jsonObject
        assertEquals(16, gen38["maxOutputTokens"]!!.jsonPrimitive.int)
        assertEquals("low", gen38["thinkingConfig"]!!.jsonObject["thinkingLevel"]?.jsonPrimitive?.content)

        val litePayload = engine.buildTestConnectionRequestJson("gemini-3.5-flash-lite")
        val genLite = litePayload["generationConfig"]!!.jsonObject
        assertEquals(16, genLite["maxOutputTokens"]!!.jsonPrimitive.int)
        assertEquals("minimal", genLite["thinkingConfig"]!!.jsonObject["thinkingLevel"]?.jsonPrimitive?.content)
    }

    @Test
    fun `http helper retries transient 503 and 429 with exponential delays before returning 200`() = runBlocking {
        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val worker = thread(start = true) {
            val responses = listOf(
                "HTTP/1.1 503 Service Unavailable\r\nContent-Length: 4\r\nConnection: close\r\n\r\nbusy",
                "HTTP/1.1 429 Too Many Requests\r\nContent-Length: 4\r\nConnection: close\r\n\r\nwait",
                "HTTP/1.1 200 OK\r\nContent-Length: 11\r\nConnection: close\r\n\r\n{\"ok\":true}"
            )
            responses.forEach { rawResponse ->
                server.accept().use { sock ->
                    val input = sock.getInputStream().bufferedReader()
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    sock.getOutputStream().write(rawResponse.toByteArray(Charsets.UTF_8))
                    sock.getOutputStream().flush()
                }
            }
        }

        try {
            val client = OkHttpClient.Builder()
                .addInterceptor(LanSecurityInterceptor())
                .build()
            val delaysRecorded = mutableListOf<Long>()
            val req = Request.Builder()
                .url("http://127.0.0.1:${server.localPort}/v1beta/test")
                .get()
                .build()

            val outcome = client.executeCancellableWithRetry(
                request = req,
                delayFn = { ms -> delaysRecorded.add(ms) }
            ) { code, isSuccessful, body ->
                Triple(code, isSuccessful, body)
            }

            assertEquals(listOf(1500L, 3000L), delaysRecorded)
            assertEquals(200, outcome.first)
            assertTrue(outcome.second)
            assertEquals("{\"ok\":true}", outcome.third)
        } finally {
            worker.join(2000)
            server.close()
        }
    }

    @Test
    fun `rolling window preserves 12 fast or 18 quality dialogue lines excludes sfx and enforces gender rules`() {
        val carryoverLines = (1..22).map { idx -> "台詞$idx -> Dialogue line $idx" }
        val fastPrompt = translator.buildTextOnlyPrompt(
            blocks = sampleBlocks,
            readingOrder = ReadingOrder.RTL,
            config = TranslationConfig(qualityMode = TranslationQualityMode.FAST, targetLanguage = "English"),
            previousPageContext = carryoverLines,
            seriesCastContext = "ジンウ = Jin-Woo (Male); ヘイン = Hae-In (Female)"
        )
        assertTrue(fastPrompt.contains("Previous scene context (do not re-translate):"))
        assertTrue(fastPrompt.contains("Dialogue line 22"))
        assertTrue(fastPrompt.contains("Dialogue line 11"))
        assertFalse(fastPrompt.contains("Dialogue line 10\n"))
        assertTrue(fastPrompt.contains("SERIES_CAST_AND_GENDER"))
        assertTrue(fastPrompt.contains("Jin-Woo (Male)"))
        assertTrue(fastPrompt.contains("NEVER blindly guess or flip gender"))

        val hindiQualityPrompt = translator.buildTextOnlyPrompt(
            blocks = sampleBlocks,
            readingOrder = ReadingOrder.VERTICAL_SCROLL,
            config = TranslationConfig(qualityMode = TranslationQualityMode.QUALITY, targetLanguage = "Hindi"),
            previousPageContext = carryoverLines
        )
        assertTrue(hindiQualityPrompt.contains("Dialogue line 5"))
        assertFalse(hindiQualityPrompt.contains("Dialogue line 4\n"))
        assertTrue(hindiQualityPrompt.contains("GENDER & PRONOUNS (HINDI)"))

        // SFX regions must not enter rolling scene dialogue carryover
        val formattedCarryover = SplitMobilePipeline.formatCarryoverDialogueLines(
            listOf(
                DetectedRegion(1, listOf(0, 0, 100, 100), "ドン！", "BAM!", TextType.SFX),
                DetectedRegion(2, listOf(100, 100, 200, 200), "俺が行く", "I'll go.", TextType.DIALOGUE)
            )
        )
        assertEquals(listOf("俺が行く -> I'll go."), formattedCarryover)
    }

    @Test
    fun `glossary note parser keeps confirmed male or female tags and strips uncertain guesses`() {
        val parsed = translator.parseBatchPayload(
            """
            {
              "t": [{"id": 1, "en": "Wait!"}],
              "g": [
                {"s": "ミンホ", "t": "Minho", "note": "Male"},
                {"s": "スジ", "t": "Suzy", "note": "female"},
                {"s": "影", "t": "Shadow", "note": "Unknown"}
              ]
            }
            """.trimIndent()
        )
        assertEquals(3, parsed.glossaryUpdates.size)
        assertEquals(TextBatchTranslator.SeriesGlossaryEntry("ミンホ", "Minho", "Male"), parsed.glossaryUpdates[0])
        assertEquals(TextBatchTranslator.SeriesGlossaryEntry("スジ", "Suzy", "Female"), parsed.glossaryUpdates[1])
        assertEquals(TextBatchTranslator.SeriesGlossaryEntry("影", "Shadow", ""), parsed.glossaryUpdates[2])
    }

    @Test
    fun `per-provider api keys remain isolated when switching providers`() {
        val base = TranslationConfig()
            .withProviderApiKey(ApiProvider.DEEPL, "deepl-uuid-1234:fx")
            .withProviderApiKey(ApiProvider.DEEPSEEK, "sk-deepseek-999")
            .withProviderApiKey(ApiProvider.GEMINI, "AIzaGeminiTestKey")

        val onDeepSeek = base.withSelectedProvider(ApiProvider.DEEPSEEK)
        assertEquals("sk-deepseek-999", onDeepSeek.apiKey)
        assertEquals("deepl-uuid-1234:fx", onDeepSeek.keyFor(ApiProvider.DEEPL))
        assertEquals("AIzaGeminiTestKey", onDeepSeek.keyFor(ApiProvider.GEMINI))
        assertEquals("", onDeepSeek.keyFor(ApiProvider.SARVAM))

        val onSarvam = onDeepSeek.withSelectedProvider(ApiProvider.SARVAM)
        assertEquals("", onSarvam.apiKey)
        assertEquals("deepl-uuid-1234:fx", onSarvam.keyFor(ApiProvider.DEEPL))
        assertEquals("DeepL API Key", ApiProvider.DEEPL.keyFieldLabel)
        assertEquals("Get DeepL API Key", ApiProvider.DEEPL.getKeyButtonLabel)
    }

    @Test
    fun `all four translation tones wire cleanly into llm gemini deepl and sarvam payloads`() {
        val matureCfg = TranslationConfig(
            provider = ApiProvider.GEMINI,
            modelName = "gemini-3.8-flash",
            genreTone = TranslationTone.MATURE_UNCENSORED.label,
            isMatureUncensored = true
        )
        val prompt = translator.buildTextOnlyPrompt(
            blocks = sampleBlocks,
            readingOrder = ReadingOrder.RTL,
            config = matureCfg,
            previousPageContext = emptyList()
        )
        assertTrue(prompt.contains("TONE OVERLAY (Mature / Uncensored)"))
        assertTrue(prompt.contains("without censoring, euphemizing, or softening"))

        val geminiJson = translator.buildGeminiRequestJson(prompt, matureCfg)
        val safety = geminiJson["safetySettings"]!!.jsonArray
        assertEquals(4, safety.size)
        assertTrue(safety.all { it.jsonObject["threshold"]?.jsonPrimitive?.content == "BLOCK_NONE" })

        val naturalGeminiJson = translator.buildGeminiRequestJson(
            prompt,
            TranslationConfig(provider = ApiProvider.GEMINI, genreTone = TranslationTone.NATURAL_SCANLATION.label)
        )
        assertFalse(naturalGeminiJson.containsKey("safetySettings"))

        val deeplMature = translator.buildDeepLRequestJson(sampleBlocks, matureCfg.copy(provider = ApiProvider.DEEPL))
        assertEquals("prefer_less", deeplMature["formality"]?.jsonPrimitive?.content)
        assertTrue(deeplMature["context"]?.jsonPrimitive?.content?.contains("Page bubbles:") == true)
        assertEquals(4, deeplMature["custom_instructions"]!!.jsonArray.size)

        val deeplLiteral = translator.buildDeepLRequestJson(
            sampleBlocks,
            TranslationConfig(provider = ApiProvider.DEEPL, genreTone = TranslationTone.LITERAL_FAITHFUL.label)
        )
        assertEquals("default", deeplLiteral["formality"]?.jsonPrimitive?.content)

        val sarvamLiteral = translator.buildSarvamRequestJson(
            "Hello",
            "mayura:v1",
            TranslationConfig(provider = ApiProvider.SARVAM, genreTone = TranslationTone.LITERAL_FAITHFUL.label)
        )
        assertEquals("classic-colloquial", sarvamLiteral["mode"]?.jsonPrimitive?.content)

        val sarvamGritty = translator.buildSarvamRequestJson(
            "Hello",
            "mayura:v1",
            TranslationConfig(provider = ApiProvider.SARVAM, genreTone = TranslationTone.GRITTY_PUNCHY.label)
        )
        assertEquals("modern-colloquial", sarvamGritty["mode"]?.jsonPrimitive?.content)
    }
}
