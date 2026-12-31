package com.mangatranslator.app.domain.engine

import android.graphics.Bitmap
import android.util.Base64
import com.mangatranslator.app.core.NetworkResult
import com.mangatranslator.app.domain.model.PageTranslationResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
import com.mangatranslator.app.domain.model.TranslationConfig
import kotlinx.coroutines.CancellationException
import kotlin.math.max

class OpenAITranslationEngine(
    private val provider: ApiProvider = ApiProvider.DEEPSEEK,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(LanSecurityInterceptor())
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
) : TranslationEngine {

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
        val activeProvider = config.provider
        val spec = ProviderRegistry.resolveModelSpec(activeProvider, config.modelName)
        if (!spec.supportsVision) {
            return@withContext NetworkResult.Error(
                "${activeProvider.displayName} (${config.modelName}) is text-only and cannot process raw page images when 0 regions are detected locally."
            )
        }
        try {
            val base64Image = bitmapToBase64(bitmap)
            val endpoint = ProviderRegistry.chatCompletionsUrl(activeProvider)

            val requestJson = buildJsonObject {
                put("model", config.modelName)
                if (spec.supportsJsonObjectFormat) {
                    putJsonObject("response_format") { put("type", "json_object") }
                }
                putJsonArray("messages") {
                    add(buildJsonObject {
                        put("role", "system")
                        put("content", buildPrompt(config))
                    })
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("content") {
                            add(buildJsonObject {
                                put("type", "text")
                                put("text", "Translate all text in this comic page image.")
                            })
                            add(buildJsonObject {
                                put("type", "image_url")
                                putJsonObject("image_url") {
                                    put("url", "data:image/jpeg;base64,$base64Image")
                                    put("detail", "low")
                                }
                            })
                        }
                    })
                }
            }

            val requestBody = requestJson.toString().toRequestBody("application/json".toMediaType())
            val reqBuilder = Request.Builder()
                .url(endpoint)
                .addHeader("Authorization", "Bearer ${config.apiKey}")
                .post(requestBody)

            client.executeCancellableWithRetry(reqBuilder.build()) { code, isSuccessful, bodyString ->
                if (!isSuccessful) {
                    return@executeCancellableWithRetry NetworkResult.Error(parseErrorMessage(activeProvider.displayName, code, bodyString))
                }

                val rootJson = jsonParser.parseToJsonElement(bodyString).jsonObject
                val content = rootJson["choices"]?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("message")?.jsonObject
                    ?.get("content")?.jsonPrimitive?.content

                if (content.isNullOrBlank()) {
                    return@executeCancellableWithRetry NetworkResult.Error("${activeProvider.displayName} returned an empty response.")
                }

                val parsed = jsonParser.decodeFromString<PageTranslationResponse>(content.trim())
                NetworkResult.Success(parsed)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error("${activeProvider.displayName} request failed: ${e.localizedMessage}", e)
        }
    }

    internal fun buildTestConnectionRequestJson(modelName: String): JsonObject {
        val spec = ProviderRegistry.resolveModelSpec(provider, modelName)
        return buildJsonObject {
            put("model", modelName)
            put("max_tokens", 8)
            if (spec.thinkingProtocol == ThinkingProtocol.DEEPSEEK_REASONING_MODEL) {
                putJsonObject("thinking") { put("type", "disabled") }
            }
            putJsonArray("messages") {
                add(buildJsonObject { put("role", "user"); put("content", "Reply OK") })
            }
        }
    }

    override suspend fun testConnection(
        apiKey: String,
        modelName: String
    ): NetworkResult<String> = withContext(Dispatchers.IO) {
        try {
            val payload = buildTestConnectionRequestJson(modelName)
            val reqBuilder = Request.Builder()
                .url(ProviderRegistry.chatCompletionsUrl(provider))
                .addHeader("Authorization", "Bearer $apiKey")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))

            client.executeCancellableWithRetry(reqBuilder.build()) { code, isSuccessful, body ->
                if (isSuccessful) {
                    NetworkResult.Success("Connected successfully to ${provider.displayName}!")
                } else {
                    NetworkResult.Error(parseErrorMessage(provider.displayName, code, body))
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

    private fun parseErrorMessage(providerName: String, code: Int, body: String): String {
        return when (code) {
            401, 403 -> "Invalid $providerName API Key (HTTP $code). Verify key & permissions."
            402 -> "$providerName insufficient balance/credits (HTTP 402)."
            429 -> "$providerName rate limit or free-tier quota exceeded (HTTP 429)."
            500, 502, 503 -> "$providerName server error (HTTP $code). Please retry."
            else -> "$providerName HTTP $code: ${body.take(200)}"
        }
    }
}
