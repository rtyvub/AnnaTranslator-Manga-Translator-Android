package com.mangatranslator.app.domain.model

import com.mangatranslator.app.core.AppConstants

enum class ApiProvider(
    val displayName: String,
    val hasFreeTier: Boolean,
    val portalUrl: String,
    val tierSummary: String
) {
    GEMINI(
        "Google Gemini",
        true,
        AppConstants.GEMINI_API_PORTAL,
        "Free tier per project (Flash-Lite: 15 RPM / 500 RPD; Flash: 5 RPM / 20 RPD)"
    ),
    DEEPSEEK(
        "DeepSeek",
        false,
        AppConstants.DEEPSEEK_API_PORTAL,
        "Low pay-as-you-go pricing ($0.15/M uncached) · Strong CJK + Hindi"
    ),
    DEEPL(
        "DeepL API",
        true,
        AppConstants.DEEPL_API_PORTAL,
        "Free tier: 500,000 chars/month (keys ending with :fx use api-free.deepl.com)"
    ),
    SARVAM(
        "Sarvam AI (Mayura)",
        true,
        AppConstants.SARVAM_API_PORTAL,
        "Indic specialist (mayura:v1) · Natural & Colloquial/Hinglish Hindi from English"
    );

    fun defaultModel(): String = when (this) {
        GEMINI -> AppConstants.DEFAULT_GEMINI_MODEL
        DEEPSEEK -> AppConstants.DEFAULT_DEEPSEEK_MODEL
        DEEPL -> AppConstants.DEFAULT_DEEPL_MODEL
        SARVAM -> AppConstants.DEFAULT_SARVAM_MODEL
    }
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
    AUTO("Auto (JP / KR / ZH)", "AUTO"),
    JAPANESE("Japanese (Manga)", "JPN"),
    KOREAN("Korean (Manhwa / Webtoon)", "KOR"),
    CHINESE("Chinese (Manhua)", "CHS")
}

data class TranslationConfig(
    val provider: ApiProvider = ApiProvider.GEMINI,
    val apiKey: String = "",
    val modelName: String = AppConstants.DEFAULT_GEMINI_MODEL,
    val targetLanguage: String = "English",
    val translateSfx: Boolean = true,
    val sfxTranslationMode: SfxTranslationMode = SfxTranslationMode.IMPORTANT_ONLY,
    val monthlyBudgetLimitUsd: Double = 5.0,
    val isMatureUncensored: Boolean = false,
    val preserveHonorifics: Boolean = true,
    val genreTone: String = "Scanlation Natural",
    val storyContextHint: String = "",
    // Split Mobile Pipeline & Self-Hosted Backend configuration
    val processingMode: ProcessingMode = ProcessingMode.MOBILE_HYBRID,
    val sourceLanguage: SourceLanguage = SourceLanguage.AUTO,
    val enableOnnxHardwareAccel: Boolean = true,
    val detectionConfidenceThreshold: Float = 0.35f,
    val multimodalFallbackWhenEmpty: Boolean = true,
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
    val appThemeMode: AppThemeMode = AppThemeMode.SYSTEM
)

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
 * State 2: Selected translation input — exact image bytes/dimensions sent to detection, OCR, and AI translation.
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
 * State 3: Translated output — final rendered image tied to its exact input hash, source version, and config.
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
    val errorMessage: String? = null
)

data class ComicImageTarget(
    val id: String,
    val sourceState: SourceImageState,
    val inputState: TranslationInputState? = null,
    val outputState: TranslatedOutputState? = null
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
            outputState.renderedDataUri.isNotBlank()
}
