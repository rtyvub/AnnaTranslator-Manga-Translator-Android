package com.mangatranslator.app.domain.model

import com.mangatranslator.app.core.AppConstants

enum class ApiProvider(
    val displayName: String,
    val keyShortName: String,
    val hasFreeTier: Boolean,
    val portalUrl: String,
    val tierSummary: String
) {
    GEMINI(
        "Google Gemini",
        "Google Gemini",
        true,
        AppConstants.GEMINI_API_PORTAL,
        "Quotas and pricing depend on your account and model"
    ),
    DEEPSEEK(
        "DeepSeek",
        "DeepSeek",
        false,
        AppConstants.DEEPSEEK_API_PORTAL,
        "Pay as you go · Flash or Pro"
    ),
    DEEPL(
        "DeepL API",
        "DeepL",
        true,
        AppConstants.DEEPL_API_PORTAL,
        "Free tier: 500,000 chars/month (keys ending with :fx use api-free.deepl.com)"
    ),
    SARVAM(
        "Sarvam AI (Mayura)",
        "Sarvam AI",
        true,
        AppConstants.SARVAM_API_PORTAL,
        "Indic specialist (mayura:v1) · Natural & Colloquial/Hinglish Hindi from English"
    );

    val keyFieldLabel: String get() = "$keyShortName API Key"
    val getKeyButtonLabel: String get() = "Get $keyShortName API Key"

    fun defaultModel(): String = when (this) {
        GEMINI -> AppConstants.DEFAULT_GEMINI_MODEL
        DEEPSEEK -> AppConstants.DEFAULT_DEEPSEEK_MODEL
        DEEPL -> AppConstants.DEFAULT_DEEPL_MODEL
        SARVAM -> AppConstants.DEFAULT_SARVAM_MODEL
    }
}

enum class TranslationTone(
    val label: String,
    val examplePreview: String,
    val isUncensored: Boolean = false
) {
    NATURAL_SCANLATION(
        label = "Natural Scanlation",
        examplePreview = "\"Cut it out, man...! I swear I'll kill you!\""
    ),
    LITERAL_FAITHFUL(
        label = "Literal / Faithful",
        examplePreview = "\"Stop it, you bastard...! I'll seriously beat you to death!\""
    ),
    GRITTY_PUNCHY(
        label = "Gritty / Punchy",
        examplePreview = "\"Back the hell off...! I'll fucking end you!\""
    ),
    MATURE_UNCENSORED(
        label = "Mature / Uncensored",
        examplePreview = "\"Don't stop - fuck, I'm cumming... right inside!\"",
        isUncensored = true
    );

    companion object {
        fun fromConfig(genreTone: String, isMatureUncensored: Boolean): TranslationTone {
            if (isMatureUncensored) return MATURE_UNCENSORED
            val norm = genreTone.trim().lowercase()
            return when {
                norm == "mature / uncensored" || "uncensored" in norm || "mature" in norm -> MATURE_UNCENSORED
                norm == "gritty / punchy" || "gritty" in norm || "punchy" in norm || "seinen" in norm || "action" in norm -> GRITTY_PUNCHY
                norm == "literal / faithful" || "literal" in norm || "faithful" in norm -> LITERAL_FAITHFUL
                else -> NATURAL_SCANLATION
            }
        }
    }
}

enum class OmnibarSearchEngine(val label: String, val searchUrlPrefix: String) {
    GOOGLE("Google", "https://www.google.com/search?q="),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=")
}

enum class TranslationQualityMode(val label: String, val subtitle: String) {
    FAST("Fast Mode", "Minimum latency, concise prompt, minimal or disabled reasoning"),
    QUALITY("Quality Mode", "Extended surrounding dialogue, glossary & nuanced phrasing"),
    THINKING("Advanced Thinking", "Uses native API reasoning tokens where supported by the active model")
}

enum class ThinkingDepth(val label: String) {
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High")
}

enum class ProcessingMode(val title: String, val subtitle: String) {
    MOBILE_HYBRID(
        "Split Mobile Pipeline",
        "On-device ONNX detector + offline CJK OCR + fast text-only AI"
    ),
    SELF_HOSTED_GPU(
        "Self-Hosted PC GPU",
        "External manga-image-translator (--mode api) server"
    )
}

enum class SourceLanguage(val label: String, val isoHint: String) {
    AUTO("Auto (JP / KR / ZH / EN)", "AUTO"),
    JAPANESE("Japanese (Manga)", "JPN"),
    KOREAN("Korean (Manhwa / Webtoon)", "KOR"),
    CHINESE("Chinese (Manhua)", "CHS"),
    ENGLISH("English (Latin)", "ENG")
}

data class TranslationConfig(
    val provider: ApiProvider = ApiProvider.GEMINI,
    val apiKey: String = "",
    val apiKeys: Map<ApiProvider, String> = emptyMap(),
    val modelName: String = AppConstants.DEFAULT_GEMINI_MODEL,
    val targetLanguage: String = "English",
    val translateSfx: Boolean = true,
    val sfxTranslationMode: SfxTranslationMode = SfxTranslationMode.IMPORTANT_ONLY,
    val isMatureUncensored: Boolean = false,
    val preserveHonorifics: Boolean = true,
    val genreTone: String = TranslationTone.NATURAL_SCANLATION.label,
    val storyContextHint: String = "",
    // Split Mobile Pipeline & Self-Hosted Backend configuration
    val processingMode: ProcessingMode = ProcessingMode.MOBILE_HYBRID,
    val sourceLanguage: SourceLanguage = SourceLanguage.AUTO,
    val enableOnnxHardwareAccel: Boolean = true,
    val detectionConfidenceThreshold: Float = 0.35f,
    val multimodalFallbackWhenEmpty: Boolean = false,
    val selfHostedServerUrl: String = AppConstants.DEFAULT_SELF_HOSTED_URL,
    val selfHostedDetector: String = "ctd",
    val selfHostedTranslator: String = "sugoi",
    val selfHostedRenderMode: String = "json", // "json" (editable patches) or "image" (server-rendered PNG)
    val enableTranslationCache: Boolean = true,
    val emojiProgressEnabled: Boolean = false,
    val emojiProgressSide: ProgressEdge = ProgressEdge.RIGHT,
    val readingDirectionMode: ReadingDirectionMode = ReadingDirectionMode.AUTO,
    val qualityMode: TranslationQualityMode = TranslationQualityMode.FAST,
    val thinkingDepth: ThinkingDepth = ThinkingDepth.MEDIUM,
    val glossaryEntries: String = "",
    val advancedDiagnosticsEnabled: Boolean = false,
    val hindiStyle: String = "natural",
    val adBlockEnabled: Boolean = true,
    val popupBlockStrict: Boolean = true,
    val adBlockAllowlist: String = "",
    val comicFontStyle: ComicFontStyle = ComicFontStyle.COMIC_BOLD,
    val allCapsEnglish: Boolean = true,
    val incognitoMode: Boolean = false,
    val smartScrollEnabled: Boolean = false,
    val smartScrollMode: SmartScrollMode = SmartScrollMode.AUTO,
    val appThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val autoSaveToGallery: Boolean = true,
    val omnibarSearchEngine: OmnibarSearchEngine = OmnibarSearchEngine.GOOGLE,
    val translateAheadOptInConfirmed: Boolean = false
) {
    fun effectiveTone(): TranslationTone = TranslationTone.fromConfig(genreTone, isMatureUncensored)

    fun unsupportedReason(): String? = when {
        isLegacyTargetLanguage(targetLanguage) ->
            "Turkish is no longer selectable. Choose a supported target language before translating."
        targetLanguage !in translationTargets ->
            "Choose a supported target language."
        processingMode == ProcessingMode.SELF_HOSTED_GPU && targetLanguage !in SELF_HOSTED_TARGETS ->
            "This PC backend supports English, Japanese, Korean, and Chinese output. Select Split Mobile for $targetLanguage."
        provider == ApiProvider.SARVAM && targetLanguage !in SARVAM_TARGETS ->
            "Sarvam AI supports English and Hindi only. Select Gemini, DeepSeek, or DeepL for $targetLanguage."
        provider == ApiProvider.SARVAM && sourceLanguage in setOf(SourceLanguage.JAPANESE, SourceLanguage.KOREAN, SourceLanguage.CHINESE) ->
            "Sarvam AI supports English and Indic source text only (not Japanese, Korean, or Chinese). Select Gemini, DeepSeek, or DeepL."
        provider == ApiProvider.DEEPL && targetLanguage !in DEEPL_TARGETS ->
            "DeepL does not support $targetLanguage. Select Gemini or DeepSeek instead."
        else -> null
    }

    fun targetError(): String? = unsupportedReason()

    companion object {
        const val LEGACY_TARGET_TURKISH = "Turkish"

        val translationTargets = listOf("English", "Hindi", "Arabic", "Indonesian", "Japanese", "Korean", "Chinese")
        val SELF_HOSTED_TARGETS = setOf("English", "Japanese", "Korean", "Chinese")
        val SARVAM_TARGETS = setOf("English", "Hindi")
        val DEEPL_TARGETS = setOf("English", "Hindi", "Arabic", "Indonesian", "Japanese", "Korean", "Chinese")

        fun isLegacyTargetLanguage(lang: String): Boolean =
            lang.equals(LEGACY_TARGET_TURKISH, ignoreCase = true)

        fun targetLabel(language: String): String = when {
            language.isBlank() -> "Legacy (Unknown)"
            language == "English" -> "English"
            language == "Hindi" -> "Hindi"
            language == "Arabic" -> "العربية"
            language == "Indonesian" -> "Bahasa Indonesia"
            language == "Japanese" -> "日本語"
            language == "Korean" -> "한국어"
            language == "Chinese" -> "中文"
            isLegacyTargetLanguage(language) -> "Turkish (Legacy)"
            else -> language
        }

        fun targetShortCode(language: String): String = when {
            language.isBlank() -> "?"
            language == "English" -> "EN"
            language == "Hindi" -> "HI"
            language == "Arabic" -> "AR"
            language == "Indonesian" -> "ID"
            language == "Japanese" -> "JA"
            language == "Korean" -> "KO"
            language == "Chinese" -> "ZH"
            isLegacyTargetLanguage(language) -> "TR"
            else -> "?"
        }
    }

    fun keyFor(targetProvider: ApiProvider): String =
        apiKeys[targetProvider]?.takeIf { it.isNotBlank() }
            ?: if (targetProvider == provider) apiKey else ""

    fun withSelectedProvider(targetProvider: ApiProvider): TranslationConfig {
        val normalizedMap = ApiProvider.entries.associateWith { p -> keyFor(p) }
        return copy(
            provider = targetProvider,
            apiKey = normalizedMap[targetProvider].orEmpty(),
            apiKeys = normalizedMap,
            modelName = targetProvider.defaultModel()
        )
    }

    fun withProviderApiKey(targetProvider: ApiProvider, rawKey: String): TranslationConfig {
        val trimmed = rawKey.trim()
        val updatedMap = ApiProvider.entries.associateWith { p ->
            if (p == targetProvider) trimmed else keyFor(p)
        }
        return copy(
            apiKey = if (targetProvider == provider) trimmed else apiKey,
            apiKeys = updatedMap
        )
    }
}

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class SmartScrollMode(val label: String, val subtitle: String) {
    AUTO("Auto Detect", "Detects tall vertical webtoons vs page-based manga"),
    VERTICAL("Vertical Continuous", "Full-width continuous strip scrolling (Webtoon / Manhwa)"),
    HORIZONTAL("Horizontal Paging", "Left/right swipe layout (LTR / RTL Manga)")
}

enum class ComicFontStyle(val label: String) {
    COMIC_BOLD("Comic Bold"),
    CLEAN_SANS("Clean Sans"),
    DRAMATIC_SERIF("Dramatic Serif"),
    MONO_TECH("Tech Mono")
}

enum class ProgressEdge {
    LEFT, RIGHT
}

enum class ReadingDirectionMode(val label: String) {
    AUTO("Auto Detect"),
    MANGA_RTL("Manga (Right → Left)"),
    WEBTOON_VERTICAL("Webtoon (Top → Bottom)"),
    COMIC_LTR("Comic (Left → Right)")
}

enum class SfxTranslationMode(val label: String, val subtitle: String) {
    OFF("Off", "Keep all original sound effects untouched"),
    IMPORTANT_ONLY("Important Only", "Translate prominent & atmospheric sound effects cleanly"),
    TRANSLATE_ALL("Translate All", "Attempt to translate every detected sound effect")
}

enum class DomSyncStatus {
    IDLE,
    PENDING,
    APPLIED,
    FAILED
}

/**
 * State 1: Original source image discovered on & fetched from the webpage.
 */
data class SourceImageState(
    val url: String,
    val candidateUrls: List<String> = emptyList(),
    val pageUrl: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val orderIndex: Int = 0,
    val pageEpoch: Int = 1,
    val isLikelyThumbnail: Boolean = false,
    val version: Int = 1,
    val fetchedSha256: String = ""
)

/**
 * State 2: Selected translation input - exact image bytes/dimensions sent to detection, OCR, and AI translation.
 */
data class TranslationInputState(
    val selectedUrl: String,
    val sourceVersion: Int,
    val pixelWidth: Int,
    val pixelHeight: Int,
    val inputSha256: String,
    val selectedAtMs: Long = System.currentTimeMillis()
)

/**
 * State 3: Translated output - final rendered image tied to its exact input hash, source version, and config.
 */
data class TranslatedOutputState(
    val renderedDataUri: String,
    val renderedFilePath: String = "",
    val historyId: Long? = null,
    val sourceUrlUsed: String = "",
    val inputSha256: String = "",
    val sourceVersion: Int = 1,
    val configSignature: String = "",
    val domSyncStatus: DomSyncStatus = DomSyncStatus.PENDING,
    val errorMessage: String? = null,
    val targetLanguage: String = ""
)

data class ComicImageTarget(
    val id: String,
    val sourceState: SourceImageState,
    val inputState: TranslationInputState? = null,
    val outputState: TranslatedOutputState? = null,
    val translationsByLanguage: Map<String, TranslatedOutputState> = emptyMap()
) {
    constructor(
        id: String,
        originalSrc: String,
        clientWidth: Int,
        clientHeight: Int,
        isTranslated: Boolean = false,
        translatedDataUri: String? = null,
        lastHistoryId: Long? = null
    ) : this(
        id = id,
        sourceState = SourceImageState(
            url = originalSrc,
            width = clientWidth,
            height = clientHeight
        ),
        inputState = null,
        outputState = if (isTranslated && !translatedDataUri.isNullOrBlank()) {
            TranslatedOutputState(
                renderedDataUri = translatedDataUri,
                historyId = lastHistoryId,
                sourceUrlUsed = originalSrc,
                domSyncStatus = DomSyncStatus.APPLIED
            )
        } else null
    )

    val originalSrc: String get() = sourceState.url
    val clientWidth: Int get() = sourceState.width
    val clientHeight: Int get() = sourceState.height
    val translatedDataUri: String? get() = outputState?.renderedDataUri
    val lastHistoryId: Long? get() = outputState?.historyId
    val isTranslated: Boolean
        get() = outputState != null &&
            outputState.sourceVersion == sourceState.version &&
                (outputState.renderedDataUri.isNotBlank() || outputState.renderedFilePath.isNotBlank())

    fun outputForLanguage(lang: String): TranslatedOutputState? {
        if (lang.isBlank()) return null
        val mapped = translationsByLanguage[lang]
        if (mapped != null &&
            mapped.targetLanguage == lang &&
            mapped.sourceVersion == sourceState.version &&
            (mapped.renderedDataUri.isNotBlank() || mapped.renderedFilePath.isNotBlank())
        ) {
            return mapped
        }
        val primary = outputState
        return if (
            primary != null &&
            primary.targetLanguage.isNotBlank() &&
            primary.targetLanguage == lang &&
            primary.sourceVersion == sourceState.version &&
            (primary.renderedDataUri.isNotBlank() || primary.renderedFilePath.isNotBlank())
        ) {
            primary
        } else {
            null
        }
    }

    fun legacyOutput(): TranslatedOutputState? {
        val mappedLegacy = translationsByLanguage[""]
        if (mappedLegacy != null &&
            mappedLegacy.targetLanguage.isBlank() &&
            mappedLegacy.sourceVersion == sourceState.version &&
            (mappedLegacy.renderedDataUri.isNotBlank() || mappedLegacy.renderedFilePath.isNotBlank())
        ) {
            return mappedLegacy
        }
        val primary = outputState
        return if (
            primary != null &&
            primary.targetLanguage.isBlank() &&
            primary.sourceVersion == sourceState.version &&
            (primary.renderedDataUri.isNotBlank() || primary.renderedFilePath.isNotBlank())
        ) {
            primary
        } else {
            null
        }
    }
}
