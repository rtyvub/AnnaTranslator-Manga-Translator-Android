package com.mangatranslator.app.domain.engine

import android.graphics.Bitmap
import com.mangatranslator.app.data.export.ClipboardImageHelper
import com.mangatranslator.app.core.LanSecurityInterceptor
import com.mangatranslator.app.core.NetworkResult
import com.mangatranslator.app.core.executeCancellable
import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.PageTranslationResponse
import com.mangatranslator.app.domain.model.ReadingOrder
import com.mangatranslator.app.domain.model.SourceLanguage
import com.mangatranslator.app.domain.model.TextType
import com.mangatranslator.app.domain.model.TranslationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Genuine HTTP multipart client for external self-hosted `zyddnys/manga-image-translator --mode api`
 * (`server/main.py` FastAPI endpoints: `/translate/with-form/json` & `/translate/with-form/image`).
 *
 * Keeps GPL-3.0 code completely out of the Android APK via network boundary.
 */
class SelfHostedMangaTranslatorEngine(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(LanSecurityInterceptor())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
) {
    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    data class ServerTranslationResult(
        val response: PageTranslationResponse,
        val preRenderedBitmap: Bitmap?,
        val serverMs: Long,
        val isDirectRenderedImage: Boolean
    )

    suspend fun testServerConnection(serverUrl: String): NetworkResult<String> = withContext(Dispatchers.IO) {
        val baseUrl = normalizeBaseUrl(serverUrl)
            ?: return@withContext NetworkResult.Error("Invalid server URL. Example: http://127.0.0.1:5003")

        val startNs = System.nanoTime()
        try {
            val req = Request.Builder().url("$baseUrl/openapi.json").get().build()
            client.executeCancellable(req) { resp ->
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@executeCancellable NetworkResult.Error("Server responded HTTP ${resp.code} at $baseUrl")
                }
                val hasFormEndpoints = body.contains("/translate/with-form/json") ||
                    body.contains("/translate/with-form/image")
                if (hasFormEndpoints) {
                    NetworkResult.Success("Connected to manga-image-translator FastAPI server in ${elapsedMs}ms!")
                } else {
                    NetworkResult.Error("Connected to $baseUrl (${elapsedMs}ms), but /translate/with-form endpoints were not found in OpenAPI schema.")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val rawMsg = e.localizedMessage.orEmpty()
            val friendly = if (rawMsg.contains("CLEARTEXT", ignoreCase = true)) {
                "Cleartext HTTP is blocked on raw LAN IPs in release builds ($rawMsg). Use HTTPS, mDNS (.local), or USB adb reverse (http://127.0.0.1:5003)."
            } else {
                "Cannot reach server at $baseUrl: $rawMsg"
            }
            NetworkResult.Error(friendly, e)
        }
    }

    suspend fun translatePage(
        bitmap: Bitmap,
        config: TranslationConfig
    ): NetworkResult<ServerTranslationResult> = withContext(Dispatchers.IO) {
        val targetCode = try {
            mapTargetLangCode(config.targetLanguage)
        } catch (e: IllegalArgumentException) {
            return@withContext NetworkResult.Error(e.message ?: "Unsupported PC target language: ${config.targetLanguage}")
        }

        val baseUrl = normalizeBaseUrl(config.selfHostedServerUrl)
            ?: return@withContext NetworkResult.Error("Invalid Self-Hosted Server URL: ${config.selfHostedServerUrl}")

        val useDirectImageMode = config.selfHostedRenderMode == "image"
        val endpoint = if (useDirectImageMode) {
            "$baseUrl/translate/with-form/image"
        } else {
            "$baseUrl/translate/with-form/json"
        }

        val startNs = System.nanoTime()
        try {
            val imageBytes = ByteArrayOutputStream().use { bos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, bos)
                bos.toByteArray()
            }
            val mitConfigJson = buildMitConfigJson(bitmap, config)

            val multipartBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "image",
                    "page.png",
                    imageBytes.toRequestBody("image/png".toMediaType())
                )
                .addFormDataPart("config", mitConfigJson)
                .build()

            val request = Request.Builder()
                .url(endpoint)
                .post(multipartBody)
                .build()

            client.executeCancellable(request) { resp ->
                val serverMs = (System.nanoTime() - startNs) / 1_000_000L
                if (!resp.isSuccessful) {
                    val errText = resp.body?.string().orEmpty().take(250)
                    return@executeCancellable NetworkResult.Error("PC GPU Backend HTTP ${resp.code}: $errText")
                }

                if (useDirectImageMode) {
                    val bytes = resp.body?.byteStream()?.use { ClipboardImageHelper.readImageBytes(it) }
                        ?: return@executeCancellable NetworkResult.Error("PC GPU Backend returned an empty or oversized image.")
                    val rendered = ClipboardImageHelper.decodeBytesCompat(bytes)
                        ?: return@executeCancellable NetworkResult.Error("Could not decode server-rendered PNG.")
                    return@executeCancellable NetworkResult.Success(
                        ServerTranslationResult(
                            response = PageTranslationResponse(com.mangatranslator.app.ml.ReadingOrderSorter.determineReadingOrder(
                                bitmap.width, bitmap.height, config.sourceLanguage, readingDirectionMode = config.readingDirectionMode
                            ), emptyList()),
                            preRenderedBitmap = rendered,
                            serverMs = serverMs,
                            isDirectRenderedImage = true
                        )
                    )
                } else {
                    val jsonStr = resp.body?.string().orEmpty()
                    val parsed = parseTranslationResponse(
                        jsonStr = jsonStr,
                        imgWidth = bitmap.width,
                        imgHeight = bitmap.height,
                        preferredTargetKey = targetCode,
                        sourceLanguage = config.sourceLanguage
                    )
                    if (parsed.blocks.isEmpty() || parsed.blocks.any { it.englishTranslation.isBlank() }) {
                        return@executeCancellable NetworkResult.Error("The PC did not return a complete translation in the selected language.")
                    }
                    return@executeCancellable NetworkResult.Success(
                        ServerTranslationResult(
                            response = parsed,
                            preRenderedBitmap = null,
                            serverMs = serverMs,
                            isDirectRenderedImage = false
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error("Self-hosted GPU backend error: ${e.localizedMessage}", e)
        }
    }

    /**
     * Builds JSON matching `manga_translator/config.py` (`Config` Pydantic model).
     */
    fun buildMitConfigJson(bitmap: Bitmap, config: TranslationConfig): String {
        val rtl = com.mangatranslator.app.ml.ReadingOrderSorter.determineReadingOrder(
            bitmap.width, bitmap.height, config.sourceLanguage, readingDirectionMode = config.readingDirectionMode
        ) == ReadingOrder.RTL
        val obj = buildJsonObject {
            putJsonObject("detector") {
                put("detector", config.selfHostedDetector.ifBlank { "ctd" })
                put("detection_size", 1536)
                put("box_threshold", 0.7)
            }
            putJsonObject("ocr") {
                put("ocr", "48px")
            }
            putJsonObject("translator") {
                put("translator", config.selfHostedTranslator.ifBlank { "sugoi" })
                put("target_lang", mapTargetLangCode(config.targetLanguage))
            }
            putJsonObject("inpainter") {
                put("inpainter", "lama_large")
                put("inpainting_size", 2048)
            }
            putJsonObject("render") {
                put("renderer", "default")
                put("rtl", rtl)
                put("uppercase", config.allCapsEnglish && config.targetLanguage in setOf("English", "Indonesian"))
            }
        }
        return obj.toString()
    }

    /**
     * Parses `server/to_json.py` -> `TranslationResponse` schema:
     * `{ "translations": [ { "minX", "minY", "maxX", "maxY", "prob", "angle", "text_color": {"fg":[], "bg":[]}, "text": {"ENG":"..."}, "background":"data:image/png;base64,..." } ] }`
     */
    fun parseTranslationResponse(
        jsonStr: String,
        imgWidth: Int,
        imgHeight: Int,
        preferredTargetKey: String,
        sourceLanguage: SourceLanguage
    ): PageTranslationResponse {
        val root = jsonParser.parseToJsonElement(jsonStr).jsonObject
        val translationsArray = root["translations"]?.jsonArray ?: return PageTranslationResponse()

        val regions = mutableListOf<DetectedRegion>()
        translationsArray.forEachIndexed { index, element ->
            val item = element.jsonObject
            val minX = item["minX"]?.jsonPrimitive?.intOrNull ?: 0
            val minY = item["minY"]?.jsonPrimitive?.intOrNull ?: 0
            val maxX = item["maxX"]?.jsonPrimitive?.intOrNull ?: 0
            val maxY = item["maxY"]?.jsonPrimitive?.intOrNull ?: 0
            val prob = item["prob"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: 1.0f

            val normYMin = ((minY.toFloat() / imgHeight.coerceAtLeast(1)) * 1000f).roundToInt().coerceIn(0, 1000)
            val normXMin = ((minX.toFloat() / imgWidth.coerceAtLeast(1)) * 1000f).roundToInt().coerceIn(0, 1000)
            val normYMax = ((maxY.toFloat() / imgHeight.coerceAtLeast(1)) * 1000f).roundToInt().coerceIn(normYMin + 1, 1000)
            val normXMax = ((maxX.toFloat() / imgWidth.coerceAtLeast(1)) * 1000f).roundToInt().coerceIn(normXMin + 1, 1000)

            val textMap = item["text"]?.jsonObject
            val translated = textMap?.get(preferredTargetKey)?.jsonPrimitive?.content
                ?: ""
            val original = textMap?.entries?.firstOrNull {
                it.key.equals("JPN", true) || it.key.equals("KOR", true) || it.key.equals("CHS", true) || it.key.equals("CHT", true) ||
                    (it.key.equals("ENG", true) && !preferredTargetKey.equals("ENG", true))
            }?.value?.jsonPrimitive?.content.orEmpty()

            val bgArr = item["text_color"]?.jsonObject?.get("bg")?.jsonArray
            val bgHint = if (bgArr != null && bgArr.size >= 3) {
                val r = bgArr[0].jsonPrimitive.intOrNull ?: 255
                val g = bgArr[1].jsonPrimitive.intOrNull ?: 255
                val b = bgArr[2].jsonPrimitive.intOrNull ?: 255
                val lum = 0.299 * r + 0.587 * g + 0.114 * b
                if (lum < 110) "black" else "white"
            } else "white"

            val patchUri = item["background"]?.jsonPrimitive?.content
            regions.add(
                DetectedRegion(
                    id = index + 1,
                    box2d = listOf(normYMin, normXMin, normYMax, normXMax),
                    originalText = original,
                    englishTranslation = translated,
                    textType = TextType.DIALOGUE,
                    backgroundColorHint = bgHint,
                    isVertical = (maxY - minY) > (maxX - minX) * 1.15f,
                    confidence = prob,
                    serverInpaintedPatchBase64 = patchUri
                )
            )
        }

        val order = when {
            imgHeight.toFloat() / imgWidth.coerceAtLeast(1) > 1.85f -> ReadingOrder.VERTICAL_SCROLL
            sourceLanguage == SourceLanguage.KOREAN -> ReadingOrder.VERTICAL_SCROLL
            sourceLanguage == SourceLanguage.CHINESE || sourceLanguage == SourceLanguage.ENGLISH -> ReadingOrder.LTR
            else -> ReadingOrder.RTL
        }
        return PageTranslationResponse(readingOrder = order, blocks = regions)
    }

    private fun mapTargetLangCode(lang: String): String {
        val trimmed = lang.trim()
        return when (trimmed.lowercase()) {
            "english", "en", "eng" -> "ENG"
            "japanese", "ja", "jpn" -> "JPN"
            "korean", "ko", "kor" -> "KOR"
            "chinese", "zh", "chs" -> "CHS"
            "turkish", "tr", "tur" ->
                throw IllegalArgumentException("Turkish is no longer selectable. Choose a supported target language before translating.")
            else ->
                throw IllegalArgumentException(
                    "This PC backend supports English, Japanese, Korean, and Chinese output. Select Split Mobile for ${trimmed.ifBlank { "this language" }}."
                )
        }
    }

    private fun normalizeBaseUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return null
        return trimmed
    }
}
