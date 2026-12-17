package com.mangatranslator.app.domain.engine

import android.graphics.Bitmap
import android.util.Base64
import com.mangatranslator.app.core.NetworkResult
import com.mangatranslator.app.domain.model.PageTranslationResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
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
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

import com.mangatranslator.app.core.LanSecurityInterceptor
import com.mangatranslator.app.core.executeCancellableWithRetry
import com.mangatranslator.app.domain.model.ApiProvider
import com.mangatranslator.app.domain.model.ThinkingDepth
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.domain.model.TranslationQualityMode
import kotlinx.coroutines.CancellationException
import kotlin.math.max

class GeminiTranslationEngine(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(LanSecurityInterceptor())
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
) : TranslationEngine {

    private val testClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun buildPrompt(config: TranslationConfig): String {
        val baseAndTone = TranslationTonePrompts.buildLlmBasePrompt(
            config = config,
            sfxRule = "Translate comic sound effects & mimetics vividly into matching target SFX where present."
        )
        val contextRule = if (config.storyContextHint.isNotBlank()) {
            "STORY CONTEXT: ${config.storyContextHint}."
        } else ""
        val glossaryRule = if (config.glossaryEntries.isNotBlank()) {
            "GLOSSARY: ${config.glossaryEntries.lines().filter { it.isNotBlank() }.take(20).joinToString("; ")}."
        } else ""

        return """
            $baseAndTone
            GENDER & PRONOUNS: Check visual + CJK cues (俺/僕 vs あたし, oppa/hyung/noona/unnie, titles) before choosing he/she or gendered phrasing; when genuinely ambiguous, use neutral phrasing (name, 'they', or 'that person') instead of guessing.
            $contextRule
            $glossaryRule
            Detect all speech bubbles, narration boxes, and text in this comic image. Return ONLY valid JSON:
            {
              "reading_order": "rtl" or "vertical_scroll",
              "blocks": [
                {
                  "id": 1,
                  "box_2d": [ymin, xmin, ymax, xmax], // 0-1000 scale
                  "original_text": "source text",
                  "english_translation": "NATURAL TRANSLATED DIALOGUE",
                  "text_type": "dialogue",
                  "background_color_hint": "white" or "black"
                }
              ]
            }
        """.trimIndent()
    }

    override suspend fun translateImage(
        bitmap: Bitmap,
        config: TranslationConfig
    ): NetworkResult<PageTranslationResponse> = withContext(Dispatchers.IO) {
        try {
            val base64Image = bitmapToBase64(bitmap)
            val modelName = config.modelName
            val apiKey = config.apiKey
            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent?key=$apiKey"

            val requestJson = buildJsonObject {
                putJsonArray("contents") {
                    add(buildJsonObject {
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", buildPrompt(config)) })
                            add(buildJsonObject {
                                putJsonObject("inline_data") {
                                    put("mime_type", "image/jpeg")
                                    put("data", base64Image)
                                }
                            })
                        }
                    })
                }
                if (config.effectiveTone().isUncensored || config.isMatureUncensored) {
                    put("safetySettings", TranslationTonePrompts.buildGeminiSafetySettings())
                }
                putJsonObject("generationConfig") {
                    put("response_mime_type", "application/json")
                    put("temperature", 0.1)
                    put("maxOutputTokens", 2048)
                    val spec = ProviderRegistry.resolveModelSpec(ApiProvider.GEMINI, modelName)
                    when (spec.thinkingProtocol) {
                        ThinkingProtocol.GEMINI_THINKING_LEVEL -> putJsonObject("thinkingConfig") {
                            put("thinkingLevel", ProviderRegistry.geminiThinkingLevel(modelName, config.qualityMode, config.thinkingDepth))
                        }
                        ThinkingProtocol.GEMINI_THINKING_BUDGET -> putJsonObject("thinkingConfig") {
                            put("thinkingBudget", ProviderRegistry.geminiThinkingBudget(config.qualityMode, config.thinkingDepth))
                        }
                        else -> Unit
                    }
                }
            }

            val requestBody = requestJson.toString().toRequestBody("application/json".toMediaType())
            val request = Request.Builder()
                .url(endpoint)
                .post(requestBody)
                .build()

            client.executeCancellableWithRetry(request) { code, isSuccessful, bodyString ->
                if (!isSuccessful) {
                    val errorMsg = parseErrorMessage(code, bodyString)
                    return@executeCancellableWithRetry NetworkResult.Error(errorMsg)
                }

                val rootJson = jsonParser.parseToJsonElement(bodyString).jsonObject
                val promptBlock = rootJson["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.content
                val firstCand = rootJson["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                val finishReason = firstCand?.get("finishReason")?.jsonPrimitive?.content
                val textResponse = firstCand?.get("content")?.jsonObject
                    ?.get("parts")?.jsonArray?.lastOrNull { p ->
                        p.jsonObject["thought"]?.jsonPrimitive?.content != "true" && p.jsonObject["text"] != null
                    }?.jsonObject?.get("text")?.jsonPrimitive?.content

                if (textResponse.isNullOrBlank()) {
                    val blockReason = promptBlock ?: finishReason?.takeIf {
                        it == "SAFETY" || it == "PROHIBITED_CONTENT" || it == "BLOCKLIST"
                    }
                    if (!blockReason.isNullOrBlank()) {
                        return@executeCancellableWithRetry NetworkResult.Error(
                            "[GEMINI_SAFETY_BLOCK] Gemini safety filter blocked this page ($blockReason). Try DeepSeek for explicit content."
                        )
                    }
                    return@executeCancellableWithRetry NetworkResult.Error("Gemini returned an empty response.")
                }

                val cleanJson = cleanMarkdownFormatting(textResponse)
                val parsed = jsonParser.decodeFromString<PageTranslationResponse>(cleanJson)
                NetworkResult.Success(parsed)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error("Gemini request failed: ${e.localizedMessage}", e)
        }
    }

    internal fun buildTestConnectionRequestJson(modelName: String): kotlinx.serialization.json.JsonObject {
        val spec = ProviderRegistry.resolveModelSpec(ApiProvider.GEMINI, modelName)
        return buildJsonObject {
            putJsonArray("contents") {
                add(buildJsonObject {
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", "Reply OK") })
                    }
                })
            }
            putJsonObject("generationConfig") {
                put("maxOutputTokens", 16)
                when (spec.thinkingProtocol) {
                    ThinkingProtocol.GEMINI_THINKING_LEVEL -> putJsonObject("thinkingConfig") {
                        put(
                            "thinkingLevel",
                            ProviderRegistry.geminiThinkingLevel(
                                modelName,
                                TranslationQualityMode.FAST,
                                ThinkingDepth.LOW
                            )
                        )
                    }
                    ThinkingProtocol.GEMINI_THINKING_BUDGET -> putJsonObject("thinkingConfig") {
                        put("thinkingBudget", 0)
                    }
                    else -> Unit
                }
            }
        }
    }

    override suspend fun testConnection(
        apiKey: String,
        modelName: String
    ): NetworkResult<String> = withContext(Dispatchers.IO) {
        try {
            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent?key=$apiKey"
            val testBody = buildTestConnectionRequestJson(modelName)
                .toString()
                .toRequestBody("application/json".toMediaType())

            val request = Request.Builder().url(endpoint).post(testBody).build()
            testClient.executeCancellableWithRetry(request) { code, isSuccessful, body ->
                if (isSuccessful) {
                    NetworkResult.Success("Connected successfully to Google Gemini ($modelName)!")
                } else {
                    NetworkResult.Error(parseErrorMessage(code, body))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error("Connection test failed: ${e.localizedMessage}", e)
        }
    }

    private fun bitmapToBase64(bitmap: Bitmap): String {
        val maxDim = 1024
        val scaled = if (bitmap.width > maxDim || bitmap.height > maxDim) {
            val scale = maxDim.toFloat() / max(bitmap.width, bitmap.height)
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
        } else {
            bitmap
        }
        val outputStream = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 75, outputStream)
        return Base64.encodeToString(outputStream.toByteArray(), Base64.NO_WRAP)
    }

    private fun cleanMarkdownFormatting(text: String): String {
        var clean = text.trim()
        if (clean.startsWith("```json")) {
            clean = clean.removePrefix("```json")
        } else if (clean.startsWith("```")) {
            clean = clean.removePrefix("```")
        }
        if (clean.endsWith("```")) {
            clean = clean.removeSuffix("```")
        }
        return clean.trim()
    }

    private fun parseErrorMessage(code: Int, body: String): String {
        return when (code) {
            400 -> "Bad Request (400): Please check that your API key and model name are valid."
            403 -> "Forbidden (403): Invalid API key or API not enabled for your Google account."
            429 -> "Rate Limit Exceeded (429): Quota exhausted. If on the free tier, please wait a minute."
            500, 503 -> "Gemini service temporarily unavailable (HTTP $code). Please try again shortly."
            else -> "HTTP $code: $body"
        }
    }
}
