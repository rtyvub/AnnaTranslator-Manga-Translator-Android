package com.mangatranslator.app.domain.engine

import com.mangatranslator.app.core.AppConstants
import com.mangatranslator.app.domain.model.ApiProvider
import com.mangatranslator.app.domain.model.ThinkingDepth
import com.mangatranslator.app.domain.model.TranslationQualityMode

enum class ThinkingProtocol {
    NONE,
    GEMINI_THINKING_LEVEL,
    GEMINI_THINKING_BUDGET,
    DEEPSEEK_REASONING_MODEL
}

data class ModelSpec(
    val id: String,
    val displayName: String,
    val note: String,
    val supportsThinking: Boolean,
    val thinkingProtocol: ThinkingProtocol,
    val supportsVision: Boolean = false,
    val supportsJsonObjectFormat: Boolean = true,
    val inputUsdPerMillion: Double = 0.0,
    val outputUsdPerMillion: Double = 0.0
)

/**
 * Modular registry of supported AI & translation providers, verified models, pricing estimates,
 * endpoints, and native reasoning parameter protocols.
 */
object ProviderRegistry {

    private val modelsByProvider: Map<ApiProvider, List<ModelSpec>> = mapOf(
        ApiProvider.GEMINI to listOf(
            ModelSpec(
                id = AppConstants.FAST_GEMINI_MODEL,
                displayName = "Gemini 3.5 Flash-Lite",
                note = "Default · Fastest & highest free quota (15 RPM / 500 RPD)",
                supportsThinking = true,
                thinkingProtocol = ThinkingProtocol.GEMINI_THINKING_LEVEL,
                supportsVision = true,
                inputUsdPerMillion = 0.05,
                outputUsdPerMillion = 0.20
            ),
            ModelSpec(
                id = AppConstants.FLASH_GEMINI_MODEL,
                displayName = "Gemini 3.8 Flash",
                note = "Balanced speed & accuracy (Free tier: 5 RPM / 20 RPD)",
                supportsThinking = true,
                thinkingProtocol = ThinkingProtocol.GEMINI_THINKING_LEVEL,
                supportsVision = true,
                inputUsdPerMillion = 0.10,
                outputUsdPerMillion = 0.40
            ),
            ModelSpec(
                id = "gemini-4-hydrogen",
                displayName = "Gemini 4 Hydrogen",
                note = "Gemini 4 free-tier friendly (or type gemini-4-neon if billing is enabled)",
                supportsThinking = true,
                thinkingProtocol = ThinkingProtocol.GEMINI_THINKING_LEVEL,
                supportsVision = true,
                inputUsdPerMillion = 0.15,
                outputUsdPerMillion = 0.60
            )
        ),
        ApiProvider.DEEPSEEK to listOf(
            ModelSpec(
                id = AppConstants.DEFAULT_DEEPSEEK_MODEL,
                displayName = "DeepSeek Chat",
                note = "Fast CJK & Hindi dialogue translation ($0.15/M uncached)",
                supportsThinking = false,
                thinkingProtocol = ThinkingProtocol.NONE,
                supportsVision = false,
                inputUsdPerMillion = 0.15,
                outputUsdPerMillion = 0.60
            ),
            ModelSpec(
                id = "deepseek-reasoner",
                displayName = "DeepSeek Reasoner (CoT)",
                note = "Native Chain-of-Thought for difficult dialogue ($0.66/M uncached)",
                supportsThinking = true,
                thinkingProtocol = ThinkingProtocol.DEEPSEEK_REASONING_MODEL,
                supportsVision = false,
                inputUsdPerMillion = 0.66,
                outputUsdPerMillion = 1.98
            )
        ),
        ApiProvider.DEEPL to listOf(
            ModelSpec(
                id = AppConstants.DEFAULT_DEEPL_MODEL,
                displayName = "DeepL Next-Gen",
                note = "Quality-optimized DeepL model (prefer_quality_optimized) · CJK/EN/HI",
                supportsThinking = false,
                thinkingProtocol = ThinkingProtocol.NONE,
                supportsVision = false,
                supportsJsonObjectFormat = false
            ),
            ModelSpec(
                id = "deepl-classic",
                displayName = "DeepL Classic",
                note = "Ultra-low-latency neural MT (latency_optimized)",
                supportsThinking = false,
                thinkingProtocol = ThinkingProtocol.NONE,
                supportsVision = false,
                supportsJsonObjectFormat = false
            )
        ),
        ApiProvider.SARVAM to listOf(
            ModelSpec(
                id = AppConstants.DEFAULT_SARVAM_MODEL,
                displayName = "Mayura v1",
                note = "Sarvam /translate API · Conversational/Colloquial & Natural Hindi (English ↔ Indic)",
                supportsThinking = false,
                thinkingProtocol = ThinkingProtocol.NONE,
                supportsVision = false,
                supportsJsonObjectFormat = false
            ),
            ModelSpec(
                id = "sarvam-translate:v1",
                displayName = "Sarvam Translate v1",
                note = "Sarvam /translate formal mode across 22 Indian languages (English ↔ Indic)",
                supportsThinking = false,
                thinkingProtocol = ThinkingProtocol.NONE,
                supportsVision = false,
                supportsJsonObjectFormat = false
            )
        )
    )

    fun modelsFor(provider: ApiProvider): List<ModelSpec> = modelsByProvider[provider].orEmpty()

    fun resolveModelSpec(provider: ApiProvider, modelId: String): ModelSpec {
        val known = modelsFor(provider).firstOrNull { it.id.equals(modelId.trim(), ignoreCase = true) }
        if (known != null) return known

        val lower = modelId.trim().lowercase()
        return when (provider) {
            ApiProvider.GEMINI -> {
                val protocol = when {
                    "2.5" in lower -> ThinkingProtocol.GEMINI_THINKING_BUDGET
                    "3." in lower || "4-" in lower || "gemini-4" in lower -> ThinkingProtocol.GEMINI_THINKING_LEVEL
                    else -> ThinkingProtocol.NONE
                }
                ModelSpec(
                    id = modelId,
                    displayName = modelId,
                    note = "Custom Gemini model",
                    supportsThinking = protocol != ThinkingProtocol.NONE,
                    thinkingProtocol = protocol,
                    supportsVision = true,
                    inputUsdPerMillion = 0.10,
                    outputUsdPerMillion = 0.40
                )
            }
            ApiProvider.DEEPSEEK -> {
                val isReasoner = "reasoner" in lower || "v4-pro" in lower || "r1" in lower
                ModelSpec(
                    id = modelId,
                    displayName = modelId,
                    note = "Custom DeepSeek model",
                    supportsThinking = isReasoner,
                    thinkingProtocol = if (isReasoner) ThinkingProtocol.DEEPSEEK_REASONING_MODEL else ThinkingProtocol.NONE,
                    supportsVision = false
                )
            }
            ApiProvider.DEEPL -> ModelSpec(
                id = modelId,
                displayName = modelId,
                note = "Custom DeepL model mode",
                supportsThinking = false,
                thinkingProtocol = ThinkingProtocol.NONE,
                supportsVision = false,
                supportsJsonObjectFormat = false
            )
            ApiProvider.SARVAM -> ModelSpec(
                id = modelId,
                displayName = modelId,
                note = "Custom Sarvam AI model (mayura:v1 / sarvam-translate:v1)",
                supportsThinking = false,
                thinkingProtocol = ThinkingProtocol.NONE,
                supportsVision = false,
                supportsJsonObjectFormat = false
            )
        }
    }

    fun chatCompletionsUrl(provider: ApiProvider): String = when (provider) {
        ApiProvider.DEEPSEEK -> "https://api.deepseek.com/v1/chat/completions"
        else -> ""
    }

    fun modelsListUrl(provider: ApiProvider): String = when (provider) {
        ApiProvider.DEEPSEEK -> "https://api.deepseek.com/v1/models"
        else -> ""
    }

    fun deeplTranslateUrl(apiKey: String): String =
        if (apiKey.trim().endsWith(":fx")) "https://api-free.deepl.com/v2/translate" else "https://api.deepl.com/v2/translate"

    fun deeplUsageUrl(apiKey: String): String =
        if (apiKey.trim().endsWith(":fx")) "https://api-free.deepl.com/v2/usage" else "https://api.deepl.com/v2/usage"

    const val SARVAM_TRANSLATE_URL = "https://api.sarvam.ai/translate"

    /**
     * Resolves genuine Gemini thinking level ("minimal", "low", "medium", "high").
     */
    fun geminiThinkingLevel(
        modelId: String,
        qualityMode: TranslationQualityMode,
        depth: ThinkingDepth
    ): String {
        val lower = modelId.lowercase()
        val isFlashLite = "flash-lite" in lower
        return when (qualityMode) {
            TranslationQualityMode.FAST -> when {
                isFlashLite -> "minimal"
                else -> "low" // gemini-3.8-flash & gemini-4 models support low/medium/high (never minimal)
            }
            TranslationQualityMode.QUALITY -> "medium"
            TranslationQualityMode.THINKING -> when (depth) {
                ThinkingDepth.LOW -> "low"
                ThinkingDepth.MEDIUM -> "medium"
                ThinkingDepth.HIGH -> "high"
            }
        }
    }

    fun geminiThinkingBudget(
        qualityMode: TranslationQualityMode,
        depth: ThinkingDepth
    ): Int = when (qualityMode) {
        TranslationQualityMode.FAST -> 0
        TranslationQualityMode.QUALITY -> 1024
        TranslationQualityMode.THINKING -> when (depth) {
            ThinkingDepth.LOW -> 1024
            ThinkingDepth.MEDIUM -> 4096
            ThinkingDepth.HIGH -> 8192
        }
    }
}
