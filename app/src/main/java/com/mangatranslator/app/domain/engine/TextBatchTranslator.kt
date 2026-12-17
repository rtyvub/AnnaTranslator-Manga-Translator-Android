package com.mangatranslator.app.domain.engine

import com.mangatranslator.app.core.LanSecurityInterceptor
import com.mangatranslator.app.core.NetworkResult
import com.mangatranslator.app.core.executeCancellableWithRetry
import com.mangatranslator.app.domain.model.ApiProvider
import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.OcrTextBlock
import com.mangatranslator.app.domain.model.ReadingOrder
import com.mangatranslator.app.domain.model.SfxTranslationMode
import com.mangatranslator.app.domain.model.SourceLanguage
import com.mangatranslator.app.domain.model.TextType
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.domain.model.TranslationQualityMode
import com.mangatranslator.app.domain.model.TranslationTone
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Modular pure-text contextual translator used by the Split Mobile Pipeline and single-bubble re-translation.
 * Supports Gemini, Groq, OpenRouter, DeepSeek, and OpenAI with genuine native thinking/reasoning parameters
 * when supported by the chosen model, glossary enforcement, and safe coroutine HTTP cancellation.
 */
class TextBatchTranslator(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(LanSecurityInterceptor())
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
) {
    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val deeplCustomInstructionsSupport = ConcurrentHashMap<String, Boolean>()
    private val deeplFormalitySupport = ConcurrentHashMap<String, Boolean>()

    // Bounded cache avoiding duplicate AI API calls for unchanged batch prompts or identical recurring SFX
    private val batchResponseCache: MutableMap<String, Map<Int, TranslatedItem>> =
        object : LinkedHashMap<String, Map<Int, TranslatedItem>>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<Int, TranslatedItem>>): Boolean =
                size > 64
        }

    private val sfxLineCache: MutableMap<String, String> =
        object : LinkedHashMap<String, String>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean =
                size > 256
        }

    data class TranslatedItem(
        val id: Int,
        val englishText: String,
        val speakerContinuityNote: String = ""
    )

    data class SeriesGlossaryEntry(
        val source: String,
        val translation: String,
        val genderNote: String = "" // Strictly "Male", "Female", or "" when uncertain
    )

    data class BatchTranslationResult(
        val itemsById: Map<Int, TranslatedItem>,
        val elapsedMs: Long,
        val estimatedCostUsd: Double,
        val cacheHits: Int = 0,
        val glossaryUpdates: List<SeriesGlossaryEntry> = emptyList()
    )

    internal data class ParsedBatchPayload(
        val items: Map<Int, TranslatedItem>,
        val glossaryUpdates: List<SeriesGlossaryEntry>
    )

    suspend fun translateBlocks(
        blocks: List<OcrTextBlock>,
        readingOrder: ReadingOrder,
        config: TranslationConfig,
        previousPageContext: List<String> = emptyList(),
        seriesCastContext: String = ""
    ): NetworkResult<BatchTranslationResult> = withContext(Dispatchers.IO) {
        if (blocks.isEmpty()) {
            return@withContext NetworkResult.Success(BatchTranslationResult(emptyMap(), 0L, 0.0))
        }
        if (config.apiKey.isBlank()) {
            return@withContext NetworkResult.Error("API key is required for AI text translation.")
        }

        val startNs = System.nanoTime()
        val prompt = buildTextOnlyPrompt(blocks, readingOrder, config, previousPageContext, seriesCastContext)
        val tone = config.effectiveTone()
        val batchCacheKey = "${config.provider.name}:${config.modelName}:${tone.name}:${prompt.hashCode()}:${prompt.length}"

        if (config.enableTranslationCache && !config.incognitoMode) {
            synchronized(batchResponseCache) {
                batchResponseCache[batchCacheKey]
            }?.let { cachedMap ->
                return@withContext NetworkResult.Success(
                    BatchTranslationResult(
                        itemsById = cachedMap,
                        elapsedMs = 1L,
                        estimatedCostUsd = 0.0,
                        cacheHits = cachedMap.size
                    )
                )
            }
        }

        // Reuse unchanged recurring SFX translations cleanly without duplicate API requests
        val cachedResults = mutableMapOf<Int, TranslatedItem>()
        val uncachedBlocks = if (config.enableTranslationCache && blocks.none { it.textType != TextType.SFX } && blocks.size == 1) {
            // Single standalone SFX can hit standalone SFX cache directly if already known
            blocks.filter { block ->
                val sfxKey = buildSfxCacheKey(block, config)
                val cachedText = synchronized(sfxLineCache) { sfxLineCache[sfxKey] }
                if (cachedText != null) {
                    cachedResults[block.id] = TranslatedItem(block.id, cachedText)
                    false
                } else {
                    true
                }
            }
        } else {
            blocks
        }

        if (uncachedBlocks.isEmpty()) {
            return@withContext NetworkResult.Success(
                BatchTranslationResult(
                    itemsById = cachedResults,
                    elapsedMs = 1L,
                    estimatedCostUsd = 0.0,
                    cacheHits = cachedResults.size
                )
            )
        }

        val remotePrompt = if (uncachedBlocks.size == blocks.size) {
            prompt
        } else {
            buildTextOnlyPrompt(uncachedBlocks, readingOrder, config, previousPageContext, seriesCastContext)
        }

        val result = when (config.provider) {
            ApiProvider.GEMINI -> callGeminiTextOnly(remotePrompt, config)
            ApiProvider.DEEPSEEK -> callOpenAICompatibleTextOnly(remotePrompt, config)
            ApiProvider.DEEPL -> callDeepLTextBatch(uncachedBlocks, config, previousPageContext)
            ApiProvider.SARVAM -> callSarvamMayuraTextBatch(uncachedBlocks, config)
        }

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        when (result) {
            is NetworkResult.Error -> result
            is NetworkResult.Loading -> NetworkResult.Loading
            is NetworkResult.Success -> {
                val merged = cachedResults + result.data.items
                if (config.enableTranslationCache && !config.incognitoMode) {
                    synchronized(batchResponseCache) {
                        batchResponseCache[batchCacheKey] = merged
                    }
                    uncachedBlocks.filter { it.textType == TextType.SFX }.forEach { sfxBlock ->
                        val translated = result.data.items[sfxBlock.id]?.englishText
                        if (!translated.isNullOrBlank() && translated != "_UNCERTAIN_") {
                            synchronized(sfxLineCache) {
                                sfxLineCache[buildSfxCacheKey(sfxBlock, config)] = translated
                            }
                        }
                    }
                }
                val estCost = estimateTextOnlyCostUsd(
                    remotePrompt.length,
                    result.data.items.values.sumOf { it.englishText.length },
                    config.provider,
                    config.modelName
                )
                NetworkResult.Success(
                    BatchTranslationResult(
                        itemsById = merged,
                        elapsedMs = elapsedMs,
                        estimatedCostUsd = estCost,
                        cacheHits = cachedResults.size,
                        glossaryUpdates = result.data.glossaryUpdates
                    )
                )
            }
        }
    }

    private fun buildSfxCacheKey(block: OcrTextBlock, config: TranslationConfig): String {
        return "${block.originalText.trim()}|${config.targetLanguage}|${config.effectiveTone().name}|${config.glossaryEntries.hashCode()}"
    }

    /**
     * Re-translates ONLY a single speech bubble or SFX region using surrounding regions as read-only context.
     */
    suspend fun reTranslateSingleRegion(
        targetRegion: DetectedRegion,
        surroundingRegions: List<DetectedRegion>,
        readingOrder: ReadingOrder,
        config: TranslationConfig
    ): NetworkResult<String> {
        val targetBlock = OcrTextBlock(
            id = targetRegion.id,
            textBox2d = targetRegion.box2d,
            parentBubbleBox2d = targetRegion.bubbleBox2d,
            originalText = targetRegion.originalText,
            textType = targetRegion.textType,
            isVertical = targetRegion.isVertical,
            confidence = targetRegion.confidence,
            detectedScriptHint = config.sourceLanguage.isoHint
        )
        val neighborContext = surroundingRegions
            .filter { it.id != targetRegion.id && !it.isHidden }
            .mapNotNull { r ->
                val src = r.originalText.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val tr = r.englishTranslation.takeIf { it.isNotBlank() }
                if (tr != null) "$src -> $tr" else src
            }

        val res = translateBlocks(
            blocks = listOf(targetBlock),
            readingOrder = readingOrder,
            config = config,
            previousPageContext = neighborContext
        )
        return when (res) {
            is NetworkResult.Error -> res
            is NetworkResult.Loading -> NetworkResult.Loading
            is NetworkResult.Success -> {
                val updated = res.data.itemsById[targetRegion.id]?.englishText?.trim()
                if (updated.isNullOrBlank()) {
                    NetworkResult.Error("Model returned empty text for region #${targetRegion.id}.")
                } else {
                    NetworkResult.Success(updated)
                }
            }
        }
    }

    internal fun buildTextOnlyPrompt(
        blocks: List<OcrTextBlock>,
        readingOrder: ReadingOrder,
        config: TranslationConfig,
        previousPageContext: List<String>,
        seriesCastContext: String = ""
    ): String {
        val tone = config.effectiveTone()
        val historyLimit = if (config.qualityMode == TranslationQualityMode.FAST) 12 else 18
        val trimmedContext = previousPageContext
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .takeLast(historyLimit)
        val prevPart = if (trimmedContext.isNotEmpty()) {
            "Previous scene context (do not re-translate):\n" + trimmedContext.joinToString("\n")
        } else ""
        val storyPart = if (config.storyContextHint.isNotBlank()) "STORY: ${config.storyContextHint}." else ""
        val glossaryPart = formatGlossaryPrompt(config.glossaryEntries)
        val castPart = if (seriesCastContext.isNotBlank()) {
            "SERIES_CAST_AND_GENDER (auto-learned; manual GLOSSARY/STORY overrides any conflict): $seriesCastContext."
        } else ""

        val genderRule = if (config.targetLanguage == "Hindi") {
            "GENDER & PRONOUNS (HINDI): Inspect CJK gender cues (JP first-person 俺/僕/わし vs あたし/わたし, feminine particles わ/かしら; KR oppa/unnie vs hyung/noona speaker-listener pairs; ZH 他/她 & titles), SERIES_CAST_AND_GENDER, and Previous scene context before choosing Hindi masculine/feminine verbs, adjectives, or possessives (जैसे 'रहा/रही', 'उसका/उसकी'). NEVER blindly guess or flip gender: if truly ambiguous in text and context, use the character's name or natural gender-neutral Hindi phrasing instead of assuming masculine or feminine."
        } else {
            "GENDER & PRONOUNS: Inspect CJK gender cues (JP first-person 俺/僕 vs あたし, feminine particles わ/かしら; KR oppa/unnie vs hyung/noona speaker-listener pairs; ZH 他/她 & titles), SERIES_CAST_AND_GENDER, and Previous scene context before choosing 'he' vs 'she'. NEVER blindly guess or flip gender: when a third-person subject's gender is genuinely ambiguous in text and context, prefer the character's name, 'they', 'that person', or natural neutral phrasing rather than assuming 'he' or 'she'."
        }

        val sfxBlocks = blocks.filter { it.textType == TextType.SFX }
        val sfxLexiconPart = SfxOnomatopoeiaLexicon.buildPromptHints(sfxBlocks)
        val sfxRule = when {
            config.sfxTranslationMode == SfxTranslationMode.OFF ->
                "SFX_RULES: Keep type='sfx' sound effects untouched unless unreadable, or output original SFX concisely."
            sfxBlocks.isNotEmpty() ->
                "SFX_RULES: Translate Japanese/Korean/Chinese onomatopoeia & mimetics (type='sfx') into vivid comic sound effects matching surrounding dialogue and action mood (e.g. 'THUMP!', 'RUMBLE…', 'CLATTER!', 'SILENCE…', NEVER explanatory text like 'sound of X'). Only output '_UNCERTAIN_' if a type='sfx' token is unreadable garbled symbols. For type='narration' or type='dialogue' items (titles, narrator boxes, credits, notes, whispered breaths/moans), NEVER output '_UNCERTAIN_'."
            else ->
                "SFX_RULES: Translate titles, credits, narrator lines, notes, and expressions accurately and concisely."
        }

        val baseAndTonePrompt = TranslationTonePrompts.buildLlmBasePrompt(config, sfxRule)
        val qualityInstructions = if (config.qualityMode == TranslationQualityMode.FAST) {
            "Fix minor OCR spacing/typo noise from context. $genderRule $sfxLexiconPart"
        } else {
            "Analyze speaker relationships and flow between consecutive bubbles before phrasing. Keep character voices, terms, Japanese idioms, cultural references, emotional nuance, and humor natural rather than stiff literal output. Fix OCR noise using context. $genderRule $sfxLexiconPart"
        }

        val itemsJson = buildJsonArray {
            blocks.forEach { b ->
                val boxW = if (b.textBox2d.size >= 4) b.textBox2d[3] - b.textBox2d[1] else 0
                val boxH = if (b.textBox2d.size >= 4) b.textBox2d[2] - b.textBox2d[0] else 0
                add(buildJsonObject {
                    put("id", b.id)
                    put("type", b.textType.name.lowercase())
                    put("lang", b.detectedScriptHint)
                    if (b.textType == TextType.SFX && (boxW * boxH) >= 8000) {
                        put("prominence", "large_impact")
                    }
                    put("text", b.originalText)
                })
            }
        }.toString()

        val targetLangHint = if (config.targetLanguage == "Hindi") {
            when {
                config.hindiStyle == "colloquial" || tone.isUncensored ->
                    "Hindi style (${readingOrder.name}): Conversational Hindi/Hinglish in Devanagari preserving colloquial slang, insults, and intensity."
                tone == TranslationTone.NATURAL_SCANLATION ->
                    "Hindi style (${readingOrder.name}): Natural everyday Hindi/Hinglish in Devanagari script without overly stiff Sanskritized terms."
                else ->
                    "Hindi style (${readingOrder.name}): Natural everyday Hindi in Devanagari matching the selected tone."
            }
        } else {
            "Reading order: ${readingOrder.name}."
        }

        val glossaryTrackHint = "If new character names, nicknames, locations, or recurring terms appear, list them in \"g\":[{\"s\":\"source\",\"t\":\"translation\",\"note\":\"Male|Female\"}]. Set \"note\" to \"Male\" or \"Female\" ONLY when explicitly confirmed by clear CJK cues or dialogue; OMIT \"note\" if uncertain."
        val outputJsonHint = if (config.targetLanguage == "Hindi") {
            """Return ONLY valid JSON: {"t":[{"id":1,"en":"हिंदी अनुवाद..."}],"g":[{"s":"...","t":"..."}]} matching every input id. The "en" field must contain the Hindi (Devanagari) translation. $glossaryTrackHint"""
        } else {
            """Return ONLY valid JSON: {"t":[{"id":1,"en":"..."}],"g":[{"s":"...","t":"..."}]} matching every input id. $glossaryTrackHint"""
        }

        return listOf(
            baseAndTonePrompt,
            targetLangHint,
            storyPart,
            glossaryPart,
            castPart,
            prevPart,
            qualityInstructions,
            "INPUT: $itemsJson",
            outputJsonHint
        ).filter { it.isNotBlank() }.joinToString("\n")
    }

    internal fun buildGeminiRequestJson(prompt: String, config: TranslationConfig): JsonObject {
        val modelSpec = ProviderRegistry.resolveModelSpec(ApiProvider.GEMINI, config.modelName)
        val tone = config.effectiveTone()
        return buildJsonObject {
            putJsonArray("contents") {
                add(buildJsonObject {
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", prompt) })
                    }
                })
            }
            if (tone.isUncensored || config.isMatureUncensored) {
                put("safetySettings", TranslationTonePrompts.buildGeminiSafetySettings())
            }
            putJsonObject("generationConfig") {
                put("response_mime_type", "application/json")
                put("temperature", 0.15)
                put("maxOutputTokens", if (config.qualityMode == TranslationQualityMode.FAST) 1536 else 3072)
                putJsonObject("response_schema") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("t") {
                            put("type", "ARRAY")
                            putJsonObject("items") {
                                put("type", "OBJECT")
                                putJsonObject("properties") {
                                    putJsonObject("id") { put("type", "INTEGER") }
                                    putJsonObject("en") { put("type", "STRING") }
                                }
                                putJsonArray("required") {
                                    add(kotlinx.serialization.json.JsonPrimitive("id"))
                                    add(kotlinx.serialization.json.JsonPrimitive("en"))
                                }
                            }
                        }
                        putJsonObject("g") {
                            put("type", "ARRAY")
                            putJsonObject("items") {
                                put("type", "OBJECT")
                                putJsonObject("properties") {
                                    putJsonObject("s") { put("type", "STRING") }
                                    putJsonObject("t") { put("type", "STRING") }
                                    putJsonObject("note") { put("type", "STRING") }
                                }
                                putJsonArray("required") {
                                    add(kotlinx.serialization.json.JsonPrimitive("s"))
                                    add(kotlinx.serialization.json.JsonPrimitive("t"))
                                }
                            }
                        }
                    }
                    putJsonArray("required") {
                        add(kotlinx.serialization.json.JsonPrimitive("t"))
                    }
                }
                when (modelSpec.thinkingProtocol) {
                    ThinkingProtocol.GEMINI_THINKING_LEVEL -> {
                        putJsonObject("thinkingConfig") {
                            put(
                                "thinkingLevel",
                                ProviderRegistry.geminiThinkingLevel(config.modelName, config.qualityMode, config.thinkingDepth)
                            )
                        }
                    }
                    ThinkingProtocol.GEMINI_THINKING_BUDGET -> {
                        putJsonObject("thinkingConfig") {
                            put(
                                "thinkingBudget",
                                ProviderRegistry.geminiThinkingBudget(config.qualityMode, config.thinkingDepth)
                            )
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    internal fun buildOpenAICompatibleRequestJson(prompt: String, config: TranslationConfig): JsonObject {
        val modelSpec = ProviderRegistry.resolveModelSpec(config.provider, config.modelName)
        val useReasoning = config.qualityMode == TranslationQualityMode.THINKING && modelSpec.supportsThinking
        val isDeepSeekReasoner = modelSpec.thinkingProtocol == ThinkingProtocol.DEEPSEEK_REASONING_MODEL

        return buildJsonObject {
            put("model", config.modelName)
            if (modelSpec.supportsJsonObjectFormat) {
                putJsonObject("response_format") { put("type", "json_object") }
            }
            // DeepSeek-reasoner disallows arbitrary temperature during CoT
            if (!isDeepSeekReasoner) {
                put("temperature", 0.15)
            }
            put("max_tokens", if (useReasoning || isDeepSeekReasoner) 4096 else 2048)

            // Apply genuine native reasoning controls ONLY for models that natively support them
            if (modelSpec.thinkingProtocol == ThinkingProtocol.DEEPSEEK_REASONING_MODEL) {
                val effort = if (config.qualityMode == TranslationQualityMode.FAST) "low" else config.thinkingDepth.name.lowercase()
                put("reasoning_effort", effort)
            }

            putJsonArray("messages") {
                add(buildJsonObject {
                    put(
                        "role",
                        "system"
                    )
                    put(
                        "content",
                        "You are an expert manga/manhwa/manhua scanlator. Return strict JSON containing key \"t\"."
                    )
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", prompt)
                })
            }
        }
    }

    private suspend fun callGeminiTextOnly(
        prompt: String,
        config: TranslationConfig
    ): NetworkResult<ParsedBatchPayload> {
        return try {
            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/${config.modelName}:generateContent?key=${config.apiKey}"
            val bodyJson = buildGeminiRequestJson(prompt, config)
            val req = Request.Builder()
                .url(endpoint)
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()

            client.executeCancellableWithRetry(req) { code, isSuccessful, rawBody ->
                if (!isSuccessful) {
                    return@executeCancellableWithRetry NetworkResult.Error(parseHttpError("Gemini", code, rawBody))
                }
                val root = jsonParser.parseToJsonElement(rawBody).jsonObject
                val promptBlock = root["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.content
                val firstCandidate = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                val finishReason = firstCandidate?.get("finishReason")?.jsonPrimitive?.content
                val parts = firstCandidate?.get("content")?.jsonObject?.get("parts")?.jsonArray
                // With thinking enabled, Gemini returns thought parts flagged with "thought": true before text parts
                val text = parts?.lastOrNull { part ->
                    part.jsonObject["thought"]?.jsonPrimitive?.content != "true" &&
                        part.jsonObject["text"] != null
                }?.jsonObject?.get("text")?.jsonPrimitive?.content

                if (text.isNullOrBlank()) {
                    val blockReason = promptBlock ?: finishReason?.takeIf {
                        it == "SAFETY" || it == "PROHIBITED_CONTENT" || it == "BLOCKLIST" || it == "RECITATION"
                    }
                    if (!blockReason.isNullOrBlank()) {
                        return@executeCancellableWithRetry NetworkResult.Error(
                            "[GEMINI_SAFETY_BLOCK] Gemini safety filter blocked this page ($blockReason). Try DeepSeek for explicit content."
                        )
                    }
                    return@executeCancellableWithRetry NetworkResult.Error("Gemini returned empty translation output.")
                }

                NetworkResult.Success(parseBatchPayload(text))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error("Gemini text translation failed: ${e.localizedMessage}", e)
        }
    }

    private suspend fun callOpenAICompatibleTextOnly(
        prompt: String,
        config: TranslationConfig
    ): NetworkResult<ParsedBatchPayload> {
        val providerLabel = config.provider.displayName
        return try {
            val endpoint = ProviderRegistry.chatCompletionsUrl(config.provider)
            val bodyJson = buildOpenAICompatibleRequestJson(prompt, config)

            val reqBuilder = Request.Builder()
                .url(endpoint)
                .addHeader("Authorization", "Bearer ${config.apiKey}")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))

            client.executeCancellableWithRetry(reqBuilder.build()) { code, isSuccessful, rawBody ->
                if (!isSuccessful) {
                    return@executeCancellableWithRetry NetworkResult.Error(parseHttpError(providerLabel, code, rawBody))
                }
                val root = jsonParser.parseToJsonElement(rawBody).jsonObject
                val text = root["choices"]?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("message")?.jsonObject
                    ?.get("content")?.jsonPrimitive?.content
                    ?.takeIf { it.isNotBlank() }
                    ?: return@executeCancellableWithRetry NetworkResult.Error("$providerLabel returned empty response.")

                NetworkResult.Success(parseBatchPayload(text))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error("$providerLabel translation failed: ${e.localizedMessage}", e)
        }
    }

    internal fun buildDeepLRequestJson(
        blocks: List<OcrTextBlock>,
        config: TranslationConfig,
        previousPageContext: List<String> = emptyList(),
        includeCustomInstructions: Boolean = true,
        includeFormality: Boolean = true
    ): JsonObject {
        val targetCode = if (config.targetLanguage == "Hindi") "HI" else "EN-US"
        val sourceCode = when (config.sourceLanguage) {
            SourceLanguage.JAPANESE -> "JA"
            SourceLanguage.KOREAN -> "KO"
            SourceLanguage.CHINESE -> "ZH"
            SourceLanguage.AUTO -> null
        }
        val modelType = if (config.modelName.equals("deepl-classic", ignoreCase = true)) {
            "latency_optimized"
        } else {
            "prefer_quality_optimized"
        }
        val tone = config.effectiveTone()
        val bubblePackContext = blocks
            .map { it.originalText.trim() }
            .filter { it.isNotBlank() }
            .joinToString(" | ")
            .take(380)
        val contextJoined = buildString {
            append(TranslationTonePrompts.deeplContextHint(tone))
            if (config.storyContextHint.isNotBlank()) {
                append(" Story: ").append(config.storyContextHint.trim()).append(".")
            }
            if (previousPageContext.isNotEmpty()) {
                append(" Prior: ").append(previousPageContext.takeLast(5).joinToString(" ").take(240))
            }
            if (bubblePackContext.isNotBlank()) {
                append(" Page bubbles: ").append(bubblePackContext)
            }
        }.trim()

        return buildJsonObject {
            putJsonArray("text") {
                blocks.forEach { add(kotlinx.serialization.json.JsonPrimitive(it.originalText)) }
            }
            put("target_lang", targetCode)
            if (sourceCode != null) put("source_lang", sourceCode)
            put("model_type", modelType)
            if (includeFormality) {
                put("formality", TranslationTonePrompts.deeplFormality(tone))
            }
            if (includeCustomInstructions && modelType == "prefer_quality_optimized") {
                put("custom_instructions", TranslationTonePrompts.deeplInstructionJsonArray(tone))
            }
            if (contextJoined.isNotBlank()) put("context", contextJoined.take(950))
        }
    }

    private suspend fun callDeepLTextBatch(
        blocks: List<OcrTextBlock>,
        config: TranslationConfig,
        previousPageContext: List<String>
    ): NetworkResult<ParsedBatchPayload> {
        return try {
            val endpoint = ProviderRegistry.deeplTranslateUrl(config.apiKey)
            val targetCode = if (config.targetLanguage == "Hindi") "HI" else "EN-US"
            val capabilityCacheKey = "${config.apiKey.trim().hashCode()}:$targetCode"
            var useCustomInstructions = deeplCustomInstructionsSupport[capabilityCacheKey] != false
            var useFormality = deeplFormalitySupport[capabilityCacheKey] != false

            suspend fun executeDeepLAttempt(): Pair<NetworkResult<ParsedBatchPayload>, String?> {
                val bodyJson = buildDeepLRequestJson(
                    blocks = blocks,
                    config = config,
                    previousPageContext = previousPageContext,
                    includeCustomInstructions = useCustomInstructions,
                    includeFormality = useFormality
                )
                val req = Request.Builder()
                    .url(endpoint)
                    .addHeader("Authorization", "DeepL-Auth-Key ${config.apiKey.trim()}")
                    .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                var capturedRejectBody: String? = null
                val res = client.executeCancellableWithRetry(req) { code, isSuccessful, rawBody ->
                    if (!isSuccessful) {
                        if (code == 400 || code == 403) {
                            capturedRejectBody = rawBody
                        }
                        return@executeCancellableWithRetry NetworkResult.Error(parseHttpError("DeepL", code, rawBody))
                    }
                    val root = jsonParser.parseToJsonElement(rawBody).jsonObject
                    val translations = root["translations"]?.jsonArray
                        ?: return@executeCancellableWithRetry NetworkResult.Error("DeepL returned no translations array.")
                    val out = mutableMapOf<Int, TranslatedItem>()
                    blocks.forEachIndexed { idx, block ->
                        val translated = translations.getOrNull(idx)
                            ?.jsonObject?.get("text")?.jsonPrimitive?.content.orEmpty().trim()
                        if (translated.isNotBlank()) {
                            out[block.id] = TranslatedItem(id = block.id, englishText = translated)
                        }
                    }
                    NetworkResult.Success(ParsedBatchPayload(out, emptyList()))
                }
                return res to capturedRejectBody
            }

            val (firstRes, rejectBody) = executeDeepLAttempt()
            if (firstRes is NetworkResult.Error && rejectBody != null) {
                val lowerErr = rejectBody.lowercase()
                var changed = false
                if (useCustomInstructions && ("custom_instructions" in lowerErr || "model_type" in lowerErr)) {
                    deeplCustomInstructionsSupport[capabilityCacheKey] = false
                    useCustomInstructions = false
                    changed = true
                }
                if (useFormality && "formality" in lowerErr) {
                    deeplFormalitySupport[capabilityCacheKey] = false
                    useFormality = false
                    changed = true
                }
                if (changed) {
                    return executeDeepLAttempt().first
                }
            }
            firstRes
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error("DeepL translation failed: ${e.localizedMessage}", e)
        }
    }

    internal fun buildSarvamRequestJson(
        inputText: String,
        modelId: String,
        config: TranslationConfig
    ): JsonObject {
        val cleanModel = modelId.trim().ifBlank { "mayura:v1" }
        val targetCode = if (config.targetLanguage == "Hindi") "hi-IN" else "en-IN"
        val sarvamMode = TranslationTonePrompts.sarvamMode(cleanModel, config)
        return buildJsonObject {
            put("input", inputText.take(980))
            put("source_language_code", "auto")
            put("target_language_code", targetCode)
            put("model", cleanModel)
            put("mode", sarvamMode)
        }
    }

    private suspend fun callSarvamMayuraTextBatch(
        blocks: List<OcrTextBlock>,
        config: TranslationConfig
    ): NetworkResult<ParsedBatchPayload> {
        val hasCjk = blocks.any { block ->
            block.originalText.any { ch ->
                ch in '\u3040'..'\u30FF' || ch in '\u4E00'..'\u9FFF' || ch in '\uAC00'..'\uD7AF'
            }
        }
        if (hasCjk) {
            return NetworkResult.Error(
                "Sarvam AI Mayura API supports English ↔ Indian languages only (not Japanese/Korean/Chinese). Switch to Google Gemini, DeepL API, or DeepSeek for CJK comics."
            )
        }

        return try {
            val translatedMap = coroutineScope {
                blocks.map { block ->
                    async {
                        val bodyJson = buildSarvamRequestJson(block.originalText, config.modelName, config)
                        val req = Request.Builder()
                            .url(ProviderRegistry.SARVAM_TRANSLATE_URL)
                            .addHeader("api-subscription-key", config.apiKey.trim())
                            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                            .build()

                        val resText = client.executeCancellableWithRetry(req) { code, isSuccessful, rawBody ->
                            if (!isSuccessful) {
                                throw IllegalStateException(parseHttpError("Sarvam AI", code, rawBody))
                            }
                            val root = jsonParser.parseToJsonElement(rawBody).jsonObject
                            root["translated_text"]?.jsonPrimitive?.content.orEmpty().trim()
                        }
                        block.id to resText
                    }
                }.awaitAll()
            }
            val out = mutableMapOf<Int, TranslatedItem>()
            translatedMap.forEach { (id, text) ->
                if (text.isNotBlank()) {
                    out[id] = TranslatedItem(id = id, englishText = text)
                }
            }
            NetworkResult.Success(ParsedBatchPayload(out, emptyList()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.message ?: "Sarvam AI translation failed.", e)
        }
    }

    suspend fun testDeepLConnection(apiKey: String): NetworkResult<String> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(ProviderRegistry.deeplUsageUrl(apiKey))
                .addHeader("Authorization", "DeepL-Auth-Key ${apiKey.trim()}")
                .get()
                .build()
            client.executeCancellableWithRetry(req) { code, isSuccessful, raw ->
                if (!isSuccessful) {
                    return@executeCancellableWithRetry NetworkResult.Error(parseHttpError("DeepL API", code, raw))
                }
                val root = runCatching { jsonParser.parseToJsonElement(raw).jsonObject }.getOrNull()
                val used = root?.get("character_count")?.jsonPrimitive?.content ?: "?"
                val limit = root?.get("character_limit")?.jsonPrimitive?.content ?: "?"
                NetworkResult.Success("Connected to DeepL API! Usage: $used / $limit chars")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error("DeepL connection test failed: ${e.localizedMessage}", e)
        }
    }

    suspend fun testSarvamConnection(apiKey: String, modelName: String): NetworkResult<String> = withContext(Dispatchers.IO) {
        try {
            val testModel = modelName.trim().ifBlank { "mayura:v1" }
            val bodyJson = buildJsonObject {
                put("input", "Hello, how are you?")
                put("source_language_code", "en-IN")
                put("target_language_code", "hi-IN")
                put("model", testModel)
            }
            val req = Request.Builder()
                .url(ProviderRegistry.SARVAM_TRANSLATE_URL)
                .addHeader("api-subscription-key", apiKey.trim())
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.executeCancellableWithRetry(req) { code, isSuccessful, raw ->
                if (!isSuccessful) {
                    return@executeCancellableWithRetry NetworkResult.Error(parseHttpError("Sarvam AI", code, raw))
                }
                NetworkResult.Success("Connected successfully to Sarvam AI ($testModel)!")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error("Sarvam AI connection test failed: ${e.localizedMessage}", e)
        }
    }

    internal fun parseTranslatedItems(rawText: String): Map<Int, TranslatedItem> =
        parseBatchPayload(rawText).items

    internal fun parseBatchPayload(rawText: String): ParsedBatchPayload {
        var clean = rawText
            .replace(Regex("<think>[\\s\\S]*?</think>"), "")
            .trim()
            .removePrefix("```json").removePrefix("```")
            .removeSuffix("```").trim()
        val jsonStart = clean.indexOf('{')
        val jsonEnd = clean.lastIndexOf('}')
        if (jsonStart >= 0 && jsonEnd > jsonStart) {
            clean = clean.substring(jsonStart, jsonEnd + 1)
        }
        val obj = jsonParser.parseToJsonElement(clean).jsonObject
        val arr = obj["t"]?.jsonArray ?: obj["translations"]?.jsonArray ?: return ParsedBatchPayload(emptyMap(), emptyList())
        val out = mutableMapOf<Int, TranslatedItem>()
        for (el in arr) {
            val itemObj = el.jsonObject
            val id = itemObj["id"]?.jsonPrimitive?.intOrNull ?: continue
            val en = itemObj["en"]?.jsonPrimitive?.content.orEmpty().trim()
            if (en.isNotEmpty()) {
                out[id] = TranslatedItem(id = id, englishText = en)
            }
        }
        val glossaryArr = obj["g"]?.jsonArray
        val glossaryUpdates = mutableListOf<SeriesGlossaryEntry>()
        if (glossaryArr != null) {
            for (gEl in glossaryArr) {
                val gObj = runCatching { gEl.jsonObject }.getOrNull() ?: continue
                val src = gObj["s"]?.jsonPrimitive?.content.orEmpty().trim()
                val tr = gObj["t"]?.jsonPrimitive?.content.orEmpty().trim()
                val rawNote = gObj["note"]?.jsonPrimitive?.content.orEmpty().trim()
                val normalizedGender = when {
                    rawNote.equals("Male", ignoreCase = true) || rawNote.equals("M", ignoreCase = true) -> "Male"
                    rawNote.equals("Female", ignoreCase = true) || rawNote.equals("F", ignoreCase = true) -> "Female"
                    else -> ""
                }
                if (src.isNotBlank() && tr.isNotBlank() && src != tr) {
                    glossaryUpdates.add(
                        SeriesGlossaryEntry(
                            source = src,
                            translation = tr,
                            genderNote = normalizedGender
                        )
                    )
                }
            }
        }
        return ParsedBatchPayload(out, glossaryUpdates)
    }

    private fun formatGlossaryPrompt(rawGlossary: String): String {
        val entries = rawGlossary.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && ('=' in it || ':' in it || "->" in it) }
            .take(25)
        if (entries.isEmpty()) return ""
        return "GLOSSARY(use exact preferred terms): ${entries.joinToString("; ")}."
    }

    private fun estimateTextOnlyCostUsd(
        inputChars: Int,
        outputChars: Int,
        provider: ApiProvider,
        modelName: String
    ): Double {
        val spec = ProviderRegistry.resolveModelSpec(provider, modelName)
        if (spec.inputUsdPerMillion == 0.0 && spec.outputUsdPerMillion == 0.0) return 0.0
        val inTokens = (inputChars / 3.0).coerceAtLeast(100.0)
        val outTokens = (outputChars / 4.0).coerceAtLeast(30.0)
        return (inTokens * spec.inputUsdPerMillion + outTokens * spec.outputUsdPerMillion) / 1_000_000.0
    }

    internal fun parseHttpError(provider: String, code: Int, body: String): String {
        return when (code) {
            400 -> "$provider bad request (HTTP 400): Check model ID ($body)."
            401, 403 -> "$provider authentication failed (HTTP $code). Verify your API key."
            402 -> "$provider insufficient account balance/credits (HTTP 402)."
            429 -> "$provider rate limit or free-tier quota reached (HTTP 429). Wait briefly or switch models."
            500, 502, 503 -> "$provider temporary server error (HTTP $code)."
            else -> "$provider HTTP $code: ${body.take(200)}"
        }
    }
}
