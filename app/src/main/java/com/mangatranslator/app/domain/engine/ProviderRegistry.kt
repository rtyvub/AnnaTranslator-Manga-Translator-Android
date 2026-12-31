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
                note = "Fast translation (EN/HI/AR/ID/JA/KO/ZH). Quotas depend on your account.",
                supportsThinking = true,
                thinkingProtocol = ThinkingProtocol.GEMINI_THINKING_LEVEL,
                supportsVision = true,
                inputUsdPerMillion = 0.30,
                outputUsdPerMillion = 2.50
            ),
            ModelSpec(
                id = AppConstants.FLASH_GEMINI_MODEL,
                displayName = "Gemini 3.8 Flash",
                note = "Balanced speed and accuracy (EN/HI/AR/ID/JA/KO/ZH)",
                supportsThinking = true,
                thinkingProtocol = ThinkingProtocol.GEMINI_THINKING_LEVEL,
                supportsVision = true,
                inputUsdPerMillion = 0.75,
                outputUsdPerMillion = 3.75
            ),
            ModelSpec(
                id = "gemini-4-hydrogen",
                displayName = "Gemini 4 Hydrogen",
                note = "Gemini 4 free-tier friendly (EN/HI/AR/ID/JA/KO/ZH; or type gemini-4-neon if billing is enabled)",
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
                displayName = "DeepSeek Flash",
                note = "Fast dialogue translation with optional thinking (EN/HI/AR/ID/JA/KO/ZH)",
                supportsThinking = true,
                thinkingProtocol = ThinkingProtocol.DEEPSEEK_REASONING_MODEL,
                supportsVision = false,
                inputUsdPerMillion = 0.15,
                outputUsdPerMillion = 0.60
            ),
            ModelSpec(
                id = "deepseek-v4-pro",
                displayName = "DeepSeek V4 Pro",
                note = "Complex dialogue with optional thinking (EN/HI/AR/ID/JA/KO/ZH)",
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
                note = "Quality-optimized DeepL model (prefer_quality_optimized) · EN/HI/AR/ID/JA/KO/ZH",
                supportsThinking = false,
                thinkingProtocol = ThinkingProtocol.NONE,
                supportsVision = false,
                supportsJsonObjectFormat = false
            ),
            ModelSpec(
                id = "deepl-classic",
                displayName = "DeepL Classic",
                note = "Ultra-low-latency neural MT (latency_optimized) · EN/HI/AR/ID/JA/KO/ZH",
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
                note = "Sarvam /translate API · EN/HI only (natural & colloquial Hindi)",
                supportsThinking = false,
                thinkingProtocol = ThinkingProtocol.NONE,
                supportsVision = false,
                supportsJsonObjectFormat = false
            ),
            ModelSpec(
                id = "sarvam-translate:v1",
                displayName = "Sarvam Translate v1",
                note = "Sarvam /translate formal mode · EN/HI only",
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
                val isReasoner = lower in setOf("deepseek-flash", "deepseek-v4-flash", "deepseek-v4-pro")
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
