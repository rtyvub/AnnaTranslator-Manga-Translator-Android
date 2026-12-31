package com.mangatranslator.app.data.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.mangatranslator.app.core.AppConstants
import com.mangatranslator.app.domain.model.ApiProvider
import com.mangatranslator.app.domain.model.AppThemeMode
import com.mangatranslator.app.domain.model.ComicFontStyle
import com.mangatranslator.app.domain.model.OmnibarSearchEngine
import com.mangatranslator.app.domain.model.ProcessingMode
import com.mangatranslator.app.domain.model.ProgressEdge
import com.mangatranslator.app.domain.model.ReadingDirectionMode
import com.mangatranslator.app.domain.model.SfxTranslationMode
import com.mangatranslator.app.domain.model.SmartScrollMode
import com.mangatranslator.app.domain.model.SourceLanguage
import com.mangatranslator.app.domain.model.ThinkingDepth
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.domain.model.TranslationQualityMode
import com.mangatranslator.app.domain.model.TranslationTone
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SavedBookmark(
    val title: String,
    val url: String,
    val addedAtMs: Long = System.currentTimeMillis()
)

class SecureStorageManager(context: Context) {

    private val sharedPreferences: SharedPreferences = run {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        EncryptedSharedPreferences.create(
            context,
            AppConstants.PREFS_FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun saveConfig(config: TranslationConfig) {
        val mergedKeys = ApiProvider.entries.associateWith { p ->
            when {
                config.apiKeys.containsKey(p) -> config.apiKeys[p].orEmpty().trim()
                p == config.provider -> config.apiKey.trim()
                else -> sharedPreferences.getString(providerKeyPref(p), "").orEmpty()
            }
        }
        val activeKey = mergedKeys[config.provider].orEmpty()
        val effectiveTone = config.effectiveTone()

        val editor = sharedPreferences.edit()
            .putString(KEY_PROVIDER, config.provider.name)
            .putString(KEY_API_KEY, activeKey)
            .putBoolean(KEY_KEYS_MIGRATED_V2, true)
        ApiProvider.entries.forEach { p ->
            editor.putString(providerKeyPref(p), mergedKeys[p].orEmpty())
        }
        editor
            .putString(KEY_MODEL_NAME, config.modelName)
            .putString(KEY_TARGET_LANG, config.targetLanguage)
            .putBoolean(KEY_TRANSLATE_SFX, config.sfxTranslationMode != SfxTranslationMode.OFF)
            .putString(KEY_SFX_MODE, config.sfxTranslationMode.name)
            .putBoolean(KEY_MATURE, effectiveTone.isUncensored || config.isMatureUncensored)
            .putBoolean(KEY_HONORIFICS, config.preserveHonorifics)
            .putString(KEY_GENRE_TONE, effectiveTone.label)
            .putString(KEY_STORY_CONTEXT, config.storyContextHint)
            .putString(KEY_PROCESSING_MODE, config.processingMode.name)
            .putString(KEY_SOURCE_LANG, config.sourceLanguage.name)
            .putBoolean(KEY_ONNX_ACCEL, config.enableOnnxHardwareAccel)
            .putFloat(KEY_CONF_THRESHOLD, config.detectionConfidenceThreshold)
            .putBoolean(KEY_MULTIMODAL_FALLBACK, config.multimodalFallbackWhenEmpty)
            .putString(KEY_SELF_HOSTED_URL, config.selfHostedServerUrl)
            .putString(KEY_SELF_HOSTED_DETECTOR, config.selfHostedDetector)
            .putString(KEY_SELF_HOSTED_TRANSLATOR, config.selfHostedTranslator)
            .putString(KEY_SELF_HOSTED_RENDER_MODE, config.selfHostedRenderMode)
            .putBoolean(KEY_ENABLE_CACHE, config.enableTranslationCache)
            .putBoolean(KEY_EMOJI_PROGRESS, config.emojiProgressEnabled)
            .putString(KEY_EMOJI_EDGE, config.emojiProgressSide.name)
            .putString(KEY_READING_DIRECTION, config.readingDirectionMode.name)
            .putString(KEY_QUALITY_MODE, config.qualityMode.name)
            .putString(KEY_THINKING_DEPTH, config.thinkingDepth.name)
            .putString(KEY_GLOSSARY, config.glossaryEntries)
            .putBoolean(KEY_ADVANCED_DIAGNOSTICS, config.advancedDiagnosticsEnabled)
            .putString(KEY_HINDI_STYLE, config.hindiStyle)
            .putBoolean(KEY_AD_BLOCK_ENABLED, config.adBlockEnabled)
            .putBoolean(KEY_POPUP_BLOCK_STRICT, config.popupBlockStrict)
            .putString(KEY_AD_BLOCK_ALLOWLIST, config.adBlockAllowlist)
            .putString(KEY_COMIC_FONT_STYLE, config.comicFontStyle.name)
            .putBoolean(KEY_ALL_CAPS_ENGLISH, config.allCapsEnglish)
            .putBoolean(KEY_INCOGNITO_MODE, config.incognitoMode)
            .putBoolean(KEY_SMART_SCROLL_ENABLED, config.smartScrollEnabled)
            .putString(KEY_SMART_SCROLL_MODE, config.smartScrollMode.name)
            .putString(KEY_APP_THEME_MODE, config.appThemeMode.name)
            .putBoolean(KEY_AUTO_SAVE_GALLERY, config.autoSaveToGallery)
            .putString(KEY_SEARCH_ENGINE, config.omnibarSearchEngine.name)
            .putBoolean(KEY_TRANSLATE_AHEAD_OPT_IN_CONFIRMED, config.translateAheadOptInConfirmed)
            .apply()
    }

    fun loadConfig(): TranslationConfig {
        val rawProvider = sharedPreferences.getString(KEY_PROVIDER, null)
        val provider = enumOrDefault(rawProvider, ApiProvider.GEMINI)
        val providerWasRemoved = !rawProvider.isNullOrBlank() && ApiProvider.entries.none { it.name == rawProvider }
        val defaultModel = provider.defaultModel()
        val storedModel = sharedPreferences.getString(KEY_MODEL_NAME, defaultModel).orEmpty().ifBlank { defaultModel }
        val isRetiredGemini = provider == ApiProvider.GEMINI && storedModel.equals("gemini-2.5-flash", ignoreCase = true)
        val safeModel = when {
            providerWasRemoved || isRetiredGemini -> defaultModel
            provider == ApiProvider.DEEPSEEK && storedModel in setOf("deepseek-chat", "deepseek-reasoner") -> defaultModel
            else -> storedModel
        }
        val legacySfxBool = sharedPreferences.getBoolean(KEY_TRANSLATE_SFX, true)
        val sfxMode = enumOrDefault(
            sharedPreferences.getString(KEY_SFX_MODE, null),
            if (legacySfxBool) SfxTranslationMode.IMPORTANT_ONLY else SfxTranslationMode.OFF
        )

        val migrated = sharedPreferences.getBoolean(KEY_KEYS_MIGRATED_V2, false)
        val perProviderKeys = ApiProvider.entries.associateWith { p ->
            sharedPreferences.getString(providerKeyPref(p), "").orEmpty().trim()
        }.toMutableMap()

        if (!migrated && perProviderKeys.values.all { it.isBlank() }) {
            val legacyKey = sharedPreferences.getString(KEY_API_KEY, "").orEmpty().trim()
            if (legacyKey.isNotBlank()) {
                val guessedProvider = inferLegacyKeyProvider(legacyKey, provider)
                perProviderKeys[guessedProvider] = legacyKey
                sharedPreferences.edit()
                    .putString(providerKeyPref(guessedProvider), legacyKey)
                    .putBoolean(KEY_KEYS_MIGRATED_V2, true)
                    .apply()
            } else {
                sharedPreferences.edit().putBoolean(KEY_KEYS_MIGRATED_V2, true).apply()
            }
        }
        val activeApiKey = perProviderKeys[provider].orEmpty()
        val storedToneRaw = sharedPreferences.getString(KEY_GENRE_TONE, TranslationTone.NATURAL_SCANLATION.label).orEmpty()
        val storedMature = sharedPreferences.getBoolean(KEY_MATURE, false)
        val normalizedTone = TranslationTone.fromConfig(storedToneRaw, storedMature)

        return TranslationConfig(
            provider = provider,
            apiKey = activeApiKey,
            apiKeys = perProviderKeys.toMap(),
            modelName = safeModel,
            // Preserve legacy saved values (such as "Turkish") verbatim; never silently rewrite them.
            targetLanguage = sharedPreferences.getString(KEY_TARGET_LANG, "English").orEmpty(),
            translateSfx = sfxMode != SfxTranslationMode.OFF,
            sfxTranslationMode = sfxMode,
            isMatureUncensored = normalizedTone.isUncensored,
            preserveHonorifics = sharedPreferences.getBoolean(KEY_HONORIFICS, true),
            genreTone = normalizedTone.label,
            storyContextHint = sharedPreferences.getString(KEY_STORY_CONTEXT, "").orEmpty(),
            processingMode = enumOrDefault(sharedPreferences.getString(KEY_PROCESSING_MODE, null), ProcessingMode.MOBILE_HYBRID),
            sourceLanguage = enumOrDefault(sharedPreferences.getString(KEY_SOURCE_LANG, null), SourceLanguage.AUTO),
            enableOnnxHardwareAccel = sharedPreferences.getBoolean(KEY_ONNX_ACCEL, true),
            detectionConfidenceThreshold = sharedPreferences.getFloat(KEY_CONF_THRESHOLD, 0.35f),
            multimodalFallbackWhenEmpty = sharedPreferences.getBoolean(KEY_MULTIMODAL_FALLBACK, false),
            selfHostedServerUrl = sharedPreferences.getString(KEY_SELF_HOSTED_URL, AppConstants.DEFAULT_SELF_HOSTED_URL)
                .orEmpty().ifBlank { AppConstants.DEFAULT_SELF_HOSTED_URL },
            selfHostedDetector = sharedPreferences.getString(KEY_SELF_HOSTED_DETECTOR, "ctd").orEmpty(),
            selfHostedTranslator = sharedPreferences.getString(KEY_SELF_HOSTED_TRANSLATOR, "sugoi").orEmpty(),
            selfHostedRenderMode = sharedPreferences.getString(KEY_SELF_HOSTED_RENDER_MODE, "json").orEmpty(),
            enableTranslationCache = sharedPreferences.getBoolean(KEY_ENABLE_CACHE, true),
            emojiProgressEnabled = sharedPreferences.getBoolean(KEY_EMOJI_PROGRESS, false),
            emojiProgressSide = enumOrDefault(sharedPreferences.getString(KEY_EMOJI_EDGE, null), ProgressEdge.RIGHT),
            readingDirectionMode = enumOrDefault(sharedPreferences.getString(KEY_READING_DIRECTION, null), ReadingDirectionMode.AUTO),
            qualityMode = enumOrDefault(sharedPreferences.getString(KEY_QUALITY_MODE, null), TranslationQualityMode.FAST),
            thinkingDepth = enumOrDefault(sharedPreferences.getString(KEY_THINKING_DEPTH, null), ThinkingDepth.MEDIUM),
            glossaryEntries = sharedPreferences.getString(KEY_GLOSSARY, "").orEmpty(),
            advancedDiagnosticsEnabled = sharedPreferences.getBoolean(KEY_ADVANCED_DIAGNOSTICS, false),
            hindiStyle = sharedPreferences.getString(KEY_HINDI_STYLE, "natural").orEmpty().ifBlank { "natural" },
            adBlockEnabled = sharedPreferences.getBoolean(KEY_AD_BLOCK_ENABLED, true),
            popupBlockStrict = sharedPreferences.getBoolean(KEY_POPUP_BLOCK_STRICT, true),
            adBlockAllowlist = sharedPreferences.getString(KEY_AD_BLOCK_ALLOWLIST, "").orEmpty(),
            comicFontStyle = enumOrDefault(sharedPreferences.getString(KEY_COMIC_FONT_STYLE, null), ComicFontStyle.COMIC_BOLD),
            allCapsEnglish = sharedPreferences.getBoolean(KEY_ALL_CAPS_ENGLISH, true),
            incognitoMode = sharedPreferences.getBoolean(KEY_INCOGNITO_MODE, false),
            smartScrollEnabled = sharedPreferences.getBoolean(KEY_SMART_SCROLL_ENABLED, false),
            smartScrollMode = enumOrDefault(sharedPreferences.getString(KEY_SMART_SCROLL_MODE, null), SmartScrollMode.AUTO),
            appThemeMode = enumOrDefault(sharedPreferences.getString(KEY_APP_THEME_MODE, null), AppThemeMode.SYSTEM),
            autoSaveToGallery = sharedPreferences.getBoolean(KEY_AUTO_SAVE_GALLERY, true),
            omnibarSearchEngine = enumOrDefault(sharedPreferences.getString(KEY_SEARCH_ENGINE, null), OmnibarSearchEngine.GOOGLE),
            translateAheadOptInConfirmed = sharedPreferences.getBoolean(KEY_TRANSLATE_AHEAD_OPT_IN_CONFIRMED, false)
        )
    }

    fun loadBookmarks(): List<SavedBookmark> {
        val raw = sharedPreferences.getString(KEY_BOOKMARKS_JSON, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            bookmarkJson.decodeFromString<List<SavedBookmark>>(raw)
        }.getOrDefault(emptyList())
    }

    fun saveBookmarks(bookmarks: List<SavedBookmark>) {
        val raw = runCatching { bookmarkJson.encodeToString(bookmarks.take(24)) }.getOrDefault("[]")
        sharedPreferences.edit().putString(KEY_BOOKMARKS_JSON, raw).apply()
    }

    private fun inferLegacyKeyProvider(key: String, fallback: ApiProvider): ApiProvider {
        val uuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        return when {
            key.startsWith("AIza") -> ApiProvider.GEMINI
            key.endsWith(":fx") || uuidRegex.matches(key.removeSuffix(":fx")) -> ApiProvider.DEEPL
            key.startsWith("sk-") -> ApiProvider.DEEPSEEK
            else -> fallback
        }
    }

    private fun providerKeyPref(provider: ApiProvider): String =
        "${KEY_API_KEY_PREFIX}${provider.name.lowercase()}"

    private val bookmarkJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun loadSeriesGlossary(seriesKey: String): String {
        if (seriesKey.isBlank()) return ""
        return sharedPreferences.getString("${KEY_SERIES_GLOSSARY_PREFIX}${seriesKey.hashCode()}", "").orEmpty()
    }

    fun saveSeriesGlossary(seriesKey: String, glossaryText: String) {
        if (seriesKey.isBlank()) return
        sharedPreferences.edit()
            .putString("${KEY_SERIES_GLOSSARY_PREFIX}${seriesKey.hashCode()}", glossaryText)
            .apply()
    }

    fun clearSeriesGlossary(seriesKey: String) {
        if (seriesKey.isBlank()) return
        sharedPreferences.edit()
            .remove("${KEY_SERIES_GLOSSARY_PREFIX}${seriesKey.hashCode()}")
            .apply()
    }

    fun clearAllSeriesGlossaries() {
        val keys = sharedPreferences.all.keys.filter { it.startsWith(KEY_SERIES_GLOSSARY_PREFIX) }
        if (keys.isEmpty()) return
        val editor = sharedPreferences.edit()
        keys.forEach { editor.remove(it) }
        editor.apply()
    }


    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, defaultVal: T): T {
        if (raw.isNullOrBlank()) return defaultVal
        return try {
            enumValueOf<T>(raw)
        } catch (_: Exception) {
            defaultVal
        }
    }

    companion object {
        private const val KEY_PROVIDER = "pref_api_provider"
        private const val KEY_API_KEY = "pref_api_key_encrypted"
        private const val KEY_API_KEY_PREFIX = "pref_api_key_"
        private const val KEY_KEYS_MIGRATED_V2 = "pref_keys_migrated_v2"
        private const val KEY_MODEL_NAME = "pref_model_name"
        private const val KEY_TARGET_LANG = "pref_target_lang"
        private const val KEY_TRANSLATE_SFX = "pref_translate_sfx"
        private const val KEY_MATURE = "pref_mature_uncensored"
        private const val KEY_HONORIFICS = "pref_preserve_honorifics"
        private const val KEY_GENRE_TONE = "pref_genre_tone"
        private const val KEY_STORY_CONTEXT = "pref_story_context"
        private const val KEY_PROCESSING_MODE = "pref_processing_mode"
        private const val KEY_SOURCE_LANG = "pref_source_lang"
        private const val KEY_ONNX_ACCEL = "pref_onnx_accel"
        private const val KEY_CONF_THRESHOLD = "pref_conf_threshold"
        private const val KEY_MULTIMODAL_FALLBACK = "explicit_vision_consent_v220"
        private const val KEY_SELF_HOSTED_URL = "pref_self_hosted_url"
        private const val KEY_SELF_HOSTED_DETECTOR = "pref_self_hosted_detector"
        private const val KEY_SELF_HOSTED_TRANSLATOR = "pref_self_hosted_translator"
        private const val KEY_SELF_HOSTED_RENDER_MODE = "pref_self_hosted_render_mode"
        private const val KEY_ENABLE_CACHE = "pref_enable_cache"
        private const val KEY_EMOJI_PROGRESS = "pref_emoji_progress"
        private const val KEY_EMOJI_EDGE = "pref_emoji_edge"
        private const val KEY_READING_DIRECTION = "pref_reading_direction"
        private const val KEY_QUALITY_MODE = "pref_quality_mode"
        private const val KEY_THINKING_DEPTH = "pref_thinking_depth"
        private const val KEY_GLOSSARY = "pref_glossary_entries"
        private const val KEY_SFX_MODE = "pref_sfx_mode"
        private const val KEY_ADVANCED_DIAGNOSTICS = "pref_advanced_diagnostics"
        private const val KEY_HINDI_STYLE = "pref_hindi_style"
        private const val KEY_AD_BLOCK_ENABLED = "pref_ad_block_enabled"
        private const val KEY_POPUP_BLOCK_STRICT = "pref_popup_block_strict"
        private const val KEY_AD_BLOCK_ALLOWLIST = "pref_ad_block_allowlist"
        private const val KEY_COMIC_FONT_STYLE = "pref_comic_font_style"
        private const val KEY_ALL_CAPS_ENGLISH = "pref_all_caps_english"
        private const val KEY_INCOGNITO_MODE = "pref_incognito_mode"
        private const val KEY_SMART_SCROLL_ENABLED = "pref_smart_scroll_enabled"
        private const val KEY_SMART_SCROLL_MODE = "pref_smart_scroll_mode"
        private const val KEY_APP_THEME_MODE = "pref_app_theme_mode"
        private const val KEY_AUTO_SAVE_GALLERY = "pref_auto_save_gallery"
        private const val KEY_SEARCH_ENGINE = "pref_search_engine"
        private const val KEY_TRANSLATE_AHEAD_OPT_IN_CONFIRMED = "pref_translate_ahead_opt_in_confirmed"
        private const val KEY_BOOKMARKS_JSON = "pref_bookmarks_json"
        private const val KEY_SERIES_GLOSSARY_PREFIX = "pref_series_glossary_"
    }
}
