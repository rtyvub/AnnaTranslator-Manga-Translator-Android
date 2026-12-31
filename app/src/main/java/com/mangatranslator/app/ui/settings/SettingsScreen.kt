package com.mangatranslator.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangatranslator.app.core.NetworkResult
import com.mangatranslator.app.domain.engine.ProviderRegistry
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
import com.mangatranslator.app.ui.theme.AnnaTheme
import com.mangatranslator.app.webview.AdBlocker
import com.mangatranslator.app.webview.FilterRuleStats
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun normalizeApiKeys(cfg: TranslationConfig): Map<ApiProvider, String> =
    ApiProvider.entries.associateWith { p -> cfg.keyFor(p).trim() }

private fun hasConfigChange(a: TranslationConfig, b: TranslationConfig): Boolean =
    a.copy(apiKey = a.apiKey.trim(), apiKeys = normalizeApiKeys(a)) !=
        b.copy(apiKey = b.apiKey.trim(), apiKeys = normalizeApiKeys(b))

private enum class SettingsPage {
    OVERVIEW,
    API,
    TARGET,
    SOURCE,
    DIRECTION,
    STYLE,
    APPEARANCE,
    PRIVACY,
    ADVANCED
}

private data class FilterStatusSnapshot(
    val stats: FilterRuleStats,
    val lastUpdatedMs: Long?
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    config: TranslationConfig,
    onSaveConfig: (TranslationConfig) -> Unit,
    onAutoSaveConfig: (TranslationConfig) -> Unit = onSaveConfig,
    onTestApiConnection: suspend (TranslationConfig) -> NetworkResult<String>,
    onTestSelfHostedServer: suspend (String) -> NetworkResult<String>,
    onClearTranslationCache: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentPage by remember { mutableStateOf(SettingsPage.OVERVIEW) }

    var processingMode by remember { mutableStateOf(config.processingMode) }
    var sourceLanguage by remember { mutableStateOf(config.sourceLanguage) }
    var readingDirection by remember { mutableStateOf(config.readingDirectionMode) }
    var selectedProvider by remember { mutableStateOf(config.provider) }
    var apiKeysMap by remember {
        mutableStateOf(ApiProvider.entries.associateWith { p -> config.keyFor(p) })
    }
    var apiKey by remember { mutableStateOf(apiKeysMap[selectedProvider].orEmpty()) }
    var modelName by remember { mutableStateOf(config.modelName) }
    var isKeyVisible by remember { mutableStateOf(false) }

    var qualityMode by remember { mutableStateOf(config.qualityMode) }
    var thinkingDepth by remember { mutableStateOf(config.thinkingDepth) }

    var enableOnnxAccel by remember { mutableStateOf(config.enableOnnxHardwareAccel) }
    var confThreshold by remember { mutableFloatStateOf(config.detectionConfidenceThreshold) }
    var multimodalFallback by remember { mutableStateOf(config.multimodalFallbackWhenEmpty) }
    var enableCache by remember { mutableStateOf(config.enableTranslationCache) }

    var selectedTone by remember { mutableStateOf(config.effectiveTone()) }
    var preserveHonorifics by remember { mutableStateOf(config.preserveHonorifics) }
    var sfxMode by remember { mutableStateOf(config.sfxTranslationMode) }
    var storyContextHint by remember { mutableStateOf(config.storyContextHint) }
    var glossaryEntries by remember { mutableStateOf(config.glossaryEntries) }
    var targetLanguage by remember { mutableStateOf(config.targetLanguage) }
    var hindiStyle by remember { mutableStateOf(config.hindiStyle) }
    var glossarySrcDraft by remember { mutableStateOf("") }
    var glossaryEnDraft by remember { mutableStateOf("") }

    var serverUrl by remember { mutableStateOf(config.selfHostedServerUrl) }
    var selfDetector by remember { mutableStateOf(config.selfHostedDetector) }
    var selfTranslator by remember { mutableStateOf(config.selfHostedTranslator) }
    var selfRenderMode by remember { mutableStateOf(config.selfHostedRenderMode) }

    var emojiProgressEnabled by remember { mutableStateOf(config.emojiProgressEnabled) }
    var emojiProgressSide by remember { mutableStateOf(config.emojiProgressSide) }
    var advancedDiagnosticsEnabled by remember { mutableStateOf(config.advancedDiagnosticsEnabled) }

    var adBlockEnabled by remember { mutableStateOf(config.adBlockEnabled) }
    var popupBlockStrict by remember { mutableStateOf(config.popupBlockStrict) }
    var adBlockAllowlist by remember { mutableStateOf(config.adBlockAllowlist) }
    var comicFontStyle by remember { mutableStateOf(config.comicFontStyle) }
    var allCapsEnglish by remember { mutableStateOf(config.allCapsEnglish) }
    var incognitoMode by remember { mutableStateOf(config.incognitoMode) }
    var smartScrollEnabled by remember { mutableStateOf(config.smartScrollEnabled) }
    var smartScrollMode by remember { mutableStateOf(config.smartScrollMode) }
    var appThemeMode by remember { mutableStateOf(config.appThemeMode) }
    var autoSaveToGallery by remember { mutableStateOf(config.autoSaveToGallery) }
    var omnibarSearchEngine by remember { mutableStateOf(config.omnibarSearchEngine) }
    var lastSyncedConfig by remember { mutableStateOf(config) }

    LaunchedEffect(config) {
        if (hasConfigChange(config, lastSyncedConfig)) {
            processingMode = config.processingMode
            sourceLanguage = config.sourceLanguage
            readingDirection = config.readingDirectionMode
            selectedProvider = config.provider
            val syncedMap = ApiProvider.entries.associateWith { p -> config.keyFor(p) }
            apiKeysMap = syncedMap
            apiKey = syncedMap[config.provider].orEmpty()
            modelName = config.modelName
            qualityMode = config.qualityMode
            thinkingDepth = config.thinkingDepth
            enableOnnxAccel = config.enableOnnxHardwareAccel
            confThreshold = config.detectionConfidenceThreshold
            multimodalFallback = config.multimodalFallbackWhenEmpty
            enableCache = config.enableTranslationCache
            selectedTone = config.effectiveTone()
            preserveHonorifics = config.preserveHonorifics
            sfxMode = config.sfxTranslationMode
            storyContextHint = config.storyContextHint
            glossaryEntries = config.glossaryEntries
            targetLanguage = config.targetLanguage
            hindiStyle = config.hindiStyle
            serverUrl = config.selfHostedServerUrl
            selfDetector = config.selfHostedDetector
            selfTranslator = config.selfHostedTranslator
            selfRenderMode = config.selfHostedRenderMode
            emojiProgressEnabled = config.emojiProgressEnabled
            emojiProgressSide = config.emojiProgressSide
            advancedDiagnosticsEnabled = config.advancedDiagnosticsEnabled
            adBlockEnabled = config.adBlockEnabled
            popupBlockStrict = config.popupBlockStrict
            adBlockAllowlist = config.adBlockAllowlist
            comicFontStyle = config.comicFontStyle
            allCapsEnglish = config.allCapsEnglish
            incognitoMode = config.incognitoMode
            smartScrollEnabled = config.smartScrollEnabled
            smartScrollMode = config.smartScrollMode
            appThemeMode = config.appThemeMode
            autoSaveToGallery = config.autoSaveToGallery
            omnibarSearchEngine = config.omnibarSearchEngine
            lastSyncedConfig = config
        }
    }

    var apiTestResult by remember { mutableStateOf<NetworkResult<String>?>(null) }
    var isTestingApi by remember { mutableStateOf(false) }
    var serverTestResult by remember { mutableStateOf<NetworkResult<String>?>(null) }
    var isTestingServer by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var justAutoSaved by remember { mutableStateOf(false) }

    var filterRefreshTrigger by remember { mutableIntStateOf(0) }
    var isUpdatingFilters by remember { mutableStateOf(false) }
    var filterUpdateNotice by remember { mutableStateOf<String?>(null) }

    val filterSnapshot by produceState(
        initialValue = FilterStatusSnapshot(
            stats = AdBlocker.getStats(),
            lastUpdatedMs = null
        ),
        key1 = currentPage == SettingsPage.PRIVACY,
        key2 = filterRefreshTrigger
    ) {
        val loadedStats = AdBlocker.reloadStatsOrCached(context)
        val updatedMs = withContext(Dispatchers.IO) {
            val adDir = File(context.filesDir, "adblock")
            listOf("easylist_remote.txt", "easyprivacy_remote.txt")
                .map { File(adDir, it) }
                .filter { it.exists() && it.length() > 0L }
                .maxOfOrNull { it.lastModified() }
                ?.takeIf { it > 0L }
        }
        value = FilterStatusSnapshot(stats = loadedStats, lastUpdatedMs = updatedMs)
    }

    val selectedModelSpec = remember(selectedProvider, modelName) {
        ProviderRegistry.resolveModelSpec(selectedProvider, modelName)
    }

    val effectiveQualityMode = if (qualityMode == TranslationQualityMode.THINKING && !selectedModelSpec.supportsThinking) {
        TranslationQualityMode.QUALITY
    } else {
        qualityMode
    }

    fun buildCurrentConfig(): TranslationConfig {
        val cleanModel = modelName.trim().ifBlank { selectedProvider.defaultModel() }
        val baseSelected = config.withSelectedProvider(selectedProvider)
        val withIndependentKeys = ApiProvider.entries.fold(baseSelected) { acc, provider ->
            val rawKey = if (provider == selectedProvider) apiKey else apiKeysMap[provider].orEmpty()
            acc.withProviderApiKey(provider, rawKey)
        }
        return withIndependentKeys.copy(
            processingMode = processingMode,
            sourceLanguage = sourceLanguage,
            readingDirectionMode = readingDirection,
            targetLanguage = targetLanguage,
            hindiStyle = hindiStyle,
            modelName = cleanModel,
            qualityMode = effectiveQualityMode,
            thinkingDepth = thinkingDepth,
            enableOnnxHardwareAccel = enableOnnxAccel,
            detectionConfidenceThreshold = confThreshold,
            multimodalFallbackWhenEmpty = multimodalFallback,
            enableTranslationCache = enableCache,
            isMatureUncensored = selectedTone.isUncensored,
            preserveHonorifics = preserveHonorifics,
            translateSfx = sfxMode != SfxTranslationMode.OFF,
            sfxTranslationMode = sfxMode,
            genreTone = selectedTone.label,
            storyContextHint = storyContextHint,
            glossaryEntries = glossaryEntries.trim(),
            selfHostedServerUrl = serverUrl.trim(),
            selfHostedDetector = selfDetector,
            selfHostedTranslator = selfTranslator,
            selfHostedRenderMode = selfRenderMode,
            emojiProgressEnabled = emojiProgressEnabled,
            emojiProgressSide = emojiProgressSide,
            advancedDiagnosticsEnabled = advancedDiagnosticsEnabled,
            adBlockEnabled = adBlockEnabled,
            popupBlockStrict = popupBlockStrict,
            adBlockAllowlist = adBlockAllowlist.trim(),
            comicFontStyle = comicFontStyle,
            allCapsEnglish = allCapsEnglish,
            incognitoMode = incognitoMode,
            smartScrollEnabled = smartScrollEnabled,
            smartScrollMode = smartScrollMode,
            appThemeMode = appThemeMode,
            autoSaveToGallery = autoSaveToGallery,
            omnibarSearchEngine = omnibarSearchEngine
        )
    }

    fun commitConfig(candidate: TranslationConfig) {
        if (hasConfigChange(candidate, config)) {
            lastSyncedConfig = candidate
            onAutoSaveConfig(candidate)
            justAutoSaved = true
        }
    }

    fun triggerAutoSave() {
        commitConfig(buildCurrentConfig())
    }

    LaunchedEffect(justAutoSaved) {
        if (justAutoSaved) {
            delay(1600)
            justAutoSaved = false
        }
    }

    LaunchedEffect(apiKey, modelName, serverUrl, adBlockAllowlist, storyContextHint, glossaryEntries) {
        delay(450)
        commitConfig(buildCurrentConfig())
    }

    val latestConfigBuilder by rememberUpdatedState { buildCurrentConfig() }
    DisposableEffect(Unit) {
        onDispose {
            val pending = latestConfigBuilder()
            if (hasConfigChange(pending, lastSyncedConfig)) {
                lastSyncedConfig = pending
                onAutoSaveConfig(pending)
            }
        }
    }

    BackHandler(enabled = currentPage != SettingsPage.OVERVIEW) {
        currentPage = SettingsPage.OVERVIEW
    }

    val draftConfig = buildCurrentConfig()
    val isLegacyTurkish = TranslationConfig.isLegacyTargetLanguage(targetLanguage)
    val unsupportedReason = draftConfig.unsupportedReason()

    val isDark = AnnaTheme.colors.isDark
    val statusBadgeColors = remember(isDark) {
        if (isDark) {
            StatusBadgePalette(
                okBg = Color(0xFF133A29),
                okFg = Color(0xFF7BE3AF),
                warnBg = Color(0xFF422A0E),
                warnFg = Color(0xFFFCD34D)
            )
        } else {
            StatusBadgePalette(
                okBg = Color(0xFFD4EDE0),
                okFg = Color(0xFF1B4D36),
                warnBg = Color(0xFFFEF3C7),
                warnFg = Color(0xFF92400E)
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding()
    ) {
        AnimatedContent(
            targetState = currentPage,
            transitionSpec = {
                val forward = targetState != SettingsPage.OVERVIEW
                val enterOffset: (Int) -> Int = { fullWidth -> if (forward) fullWidth / 5 else -fullWidth / 5 }
                val exitOffset: (Int) -> Int = { fullWidth -> if (forward) -fullWidth / 6 else fullWidth / 6 }
                (slideInHorizontally(animationSpec = tween(200), initialOffsetX = enterOffset) +
                    fadeIn(animationSpec = tween(180))) togetherWith
                    (slideOutHorizontally(animationSpec = tween(180), targetOffsetX = exitOffset) +
                        fadeOut(animationSpec = tween(140)))
            },
            label = "settings_page_transition"
        ) { page ->
            when (page) {
                SettingsPage.OVERVIEW -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp)
                    ) {
                        item(key = "overview_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Settings",
                                    fontSize = 30.sp,
                                    lineHeight = 34.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.8).sp,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                AnimatedVisibility(
                                    visible = justAutoSaved,
                                    enter = fadeIn(tween(150)),
                                    exit = fadeOut(tween(250))
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = statusBadgeColors.okBg
                                    ) {
                                        Text(
                                            text = "Saved",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = statusBadgeColors.okFg,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                        }

                        item(key = "overview_provider_card") {
                            val isSelfHosted = processingMode == ProcessingMode.SELF_HOSTED_GPU
                            val activeProviderShort = if (isSelfHosted) {
                                "PC GPU"
                            } else {
                                providerShortName(selectedProvider)
                            }
                            val hasSetup = if (isSelfHosted) serverUrl.isNotBlank() else apiKey.isNotBlank()
                            val pillText = when {
                                isSelfHosted && hasSetup -> "URL saved"
                                isSelfHosted -> "Setup needed"
                                hasSetup -> "Key saved"
                                else -> "No key"
                            }
                            ProviderSummaryCard(
                                providerName = activeProviderShort,
                                badgeText = pillText,
                                isReady = hasSetup,
                                palette = statusBadgeColors,
                                isDark = isDark,
                                onManageClick = { currentPage = SettingsPage.API }
                            )
                        }

                        if (isLegacyTurkish || unsupportedReason != null) {
                            item(key = "overview_warning") {
                                val warningText = if (isLegacyTurkish) {
                                    "Turkish is no longer selectable. Choose a target language."
                                } else {
                                    unsupportedReason.orEmpty()
                                }
                                val targetDestination = if (isLegacyTurkish || targetLanguage !in TranslationConfig.translationTargets) {
                                    SettingsPage.TARGET
                                } else {
                                    SettingsPage.API
                                }
                                Spacer(Modifier.height(10.dp))
                                CompactWarningBanner(
                                    message = warningText,
                                    onClick = { currentPage = targetDestination }
                                )
                            }
                        }

                        item(key = "section_translation") {
                            SettingsSectionHeader("Translation", topPadding = 18.dp)
                            SettingsGroupCard {
                                SettingsNavRow(
                                    icon = Icons.Rounded.Translate,
                                    title = "Translate to",
                                    value = TranslationConfig.targetLabel(targetLanguage),
                                    onClick = { currentPage = SettingsPage.TARGET }
                                )
                                GroupRowDivider()
                                SettingsNavRow(
                                    icon = Icons.Rounded.Language,
                                    title = "Source language",
                                    value = sourceShortLabel(sourceLanguage),
                                    onClick = { currentPage = SettingsPage.SOURCE }
                                )
                            }
                        }

                        item(key = "section_reader") {
                            SettingsSectionHeader("Reader")
                            SettingsGroupCard {
                                SettingsNavRow(
                                    icon = Icons.Rounded.SwapHoriz,
                                    title = "Reading direction",
                                    value = readingDirectionShortLabel(readingDirection),
                                    onClick = { currentPage = SettingsPage.DIRECTION }
                                )
                                GroupRowDivider()
                                SettingsSwitchRow(
                                    icon = Icons.Rounded.BookmarkAdded,
                                    title = "Auto-save to Library",
                                    subtitle = if (incognitoMode) "Paused while Private mode is on" else null,
                                    checked = autoSaveToGallery,
                                    onCheckedChange = {
                                        autoSaveToGallery = it
                                        triggerAutoSave()
                                    }
                                )
                                GroupRowDivider()
                                SettingsSwitchRow(
                                    icon = Icons.Rounded.VisibilityOff,
                                    title = "Private mode",
                                    subtitle = "Closes reader. No new saves or bookmarks; temp data may remain until restart. Exports persist.",
                                    checked = incognitoMode,
                                    onCheckedChange = {
                                        incognitoMode = it
                                        triggerAutoSave()
                                    }
                                )
                            }
                        }

                        item(key = "section_more") {
                            SettingsSectionHeader("More settings")
                            SettingsGroupCard {
                                SettingsNavRow(
                                    title = "Translation style",
                                    onClick = { currentPage = SettingsPage.STYLE }
                                )
                                GroupRowDivider()
                                SettingsNavRow(
                                    title = "Appearance & scrolling",
                                    onClick = { currentPage = SettingsPage.APPEARANCE }
                                )
                                GroupRowDivider()
                                SettingsNavRow(
                                    title = "Browser privacy",
                                    onClick = { currentPage = SettingsPage.PRIVACY }
                                )
                                GroupRowDivider()
                                SettingsNavRow(
                                    title = "Advanced",
                                    onClick = { currentPage = SettingsPage.ADVANCED }
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }

                SettingsPage.API -> {
                    SettingsSubpageScaffold(
                        title = "Provider & API key",
                        hint = "Manage your translation connection. Keys stay separate per provider and are stored encrypted on this device.",
                        onBack = { currentPage = SettingsPage.OVERVIEW }
                    ) {
                        if (processingMode == ProcessingMode.SELF_HOSTED_GPU) {
                            item(key = "api_self_hosted_banner") {
                                InfoCalloutCard(
                                    text = "Self-hosted PC GPU is currently active. Configure its URL in Advanced, or switch back to on-device detection below."
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { currentPage = SettingsPage.ADVANCED }) {
                                        Text("Server settings", fontSize = 12.5.sp)
                                    }
                                    OutlinedButton(onClick = {
                                        processingMode = ProcessingMode.MOBILE_HYBRID
                                        triggerAutoSave()
                                    }) {
                                        Text("Use on-device", fontSize = 12.5.sp)
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                            }
                        }

                        if (isLegacyTurkish || unsupportedReason != null) {
                            item(key = "api_unsupported_banner") {
                                val message = if (isLegacyTurkish) {
                                    "Turkish is no longer selectable. Choose a supported target language before translating."
                                } else {
                                    unsupportedReason.orEmpty()
                                }
                                InlineErrorBanner(
                                    message = message,
                                    onClick = if (isLegacyTurkish || targetLanguage !in TranslationConfig.translationTargets) {
                                        { currentPage = SettingsPage.TARGET }
                                    } else null
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                        }

                        item(key = "api_providers") {
                            SettingsSectionHeader("Provider", topPadding = 2.dp)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ApiProvider.entries.forEach { provider ->
                                    val saved = if (provider == selectedProvider) {
                                        apiKey.isNotBlank()
                                    } else {
                                        apiKeysMap[provider].orEmpty().isNotBlank()
                                    }
                                    FilterChip(
                                        selected = selectedProvider == provider,
                                        onClick = {
                                            val switched = buildCurrentConfig().withSelectedProvider(provider)
                                            selectedProvider = switched.provider
                                            apiKeysMap = switched.apiKeys
                                            apiKey = switched.apiKey
                                            modelName = switched.modelName
                                            apiTestResult = null
                                            commitConfig(switched)
                                        },
                                        leadingIcon = if (saved) {
                                            {
                                                Box(
                                                    modifier = Modifier
                                                        .size(7.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (isDark) Color(0xFF4ADE80) else Color(0xFF16A34A)
                                                        )
                                                )
                                            }
                                        } else null,
                                        label = {
                                            Text(
                                                text = providerChipLabel(provider),
                                                fontSize = 12.sp
                                            )
                                        }
                                    )
                                }
                            }
                            Text(
                                text = selectedProvider.tierSummary,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp)
                            )
                            if (selectedProvider == ApiProvider.DEEPL) {
                                Text(
                                    text = "Note: DeepL works well for standard dialogue, while DeepSeek handles explicit slang more naturally.",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp)
                                )
                            }
                        }

                        item(key = "api_key_card") {
                            SettingsSectionHeader("API key")
                            SettingsCardSurface {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedTextField(
                                        value = apiKey,
                                        onValueChange = { raw ->
                                            val clean = raw.trim()
                                            apiKey = clean
                                            apiKeysMap = apiKeysMap + (selectedProvider to clean)
                                            apiTestResult = null
                                        },
                                        label = { Text(selectedProvider.keyFieldLabel) },
                                        placeholder = { Text("Paste key (encrypted in Android Keystore)") },
                                        singleLine = true,
                                        visualTransformation = if (isKeyVisible) {
                                            VisualTransformation.None
                                        } else {
                                            PasswordVisualTransformation()
                                        },
                                        trailingIcon = {
                                            IconButton(onClick = { isKeyVisible = !isKeyVisible }) {
                                                Icon(
                                                    imageVector = if (isKeyVisible) {
                                                        Icons.Rounded.VisibilityOff
                                                    } else {
                                                        Icons.Rounded.Visibility
                                                    },
                                                    contentDescription = if (isKeyVisible) "Hide API key" else "Show API key"
                                                )
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, Uri.parse(selectedProvider.portalUrl))
                                                )
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(
                                            Icons.Rounded.OpenInBrowser,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = selectedProvider.getKeyButtonLabel,
                                            fontSize = 12.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Button(
                                        onClick = {
                                            isTestingApi = true
                                            apiTestResult = null
                                            val snap = buildCurrentConfig()
                                            lastSyncedConfig = snap
                                            onAutoSaveConfig(snap)
                                            scope.launch {
                                                apiTestResult = onTestApiConnection(snap)
                                                isTestingApi = false
                                            }
                                        },
                                        enabled = apiKey.isNotBlank() && !isTestingApi
                                    ) {
                                        if (isTestingApi) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(14.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("Testing...", fontSize = 12.5.sp)
                                        } else {
                                            Text("Test connection", fontSize = 12.5.sp)
                                        }
                                    }

                                    StatusBanner(apiTestResult)
                                }
                            }
                        }

                        item(key = "api_model") {
                            SettingsSectionHeader("Model")
                            val providerModels = remember(selectedProvider) {
                                ProviderRegistry.modelsFor(selectedProvider)
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                providerModels.forEach { spec ->
                                    FilterChip(
                                        selected = modelName.equals(spec.id, ignoreCase = true),
                                        onClick = {
                                            modelName = spec.id
                                            triggerAutoSave()
                                        },
                                        label = {
                                            val suffix = if (spec.supportsThinking) " · Think" else ""
                                            Text("${spec.displayName}$suffix", fontSize = 12.sp)
                                        }
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            SettingsCardSurface {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    OutlinedTextField(
                                        value = modelName,
                                        onValueChange = { modelName = it },
                                        label = { Text("Custom model ID") },
                                        supportingText = { Text(selectedModelSpec.note, fontSize = 11.5.sp) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }

                SettingsPage.TARGET -> {
                    SettingsSubpageScaffold(
                        title = "Translate to",
                        hint = "Choose the language shown in translated bubbles. Changing it won't start a translation.",
                        onBack = { currentPage = SettingsPage.OVERVIEW }
                    ) {
                        if (isLegacyTurkish) {
                            item(key = "target_legacy_turkish") {
                                InlineErrorBanner(
                                    message = "Turkish is no longer selectable. Choose a supported target language below before your next translation."
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                        }

                        item(key = "target_list") {
                            SettingsGroupCard {
                                TranslationConfig.translationTargets.forEachIndexed { index, lang ->
                                    val nativeLabel = TranslationConfig.targetLabel(lang)
                                    val subtitle = if (!nativeLabel.equals(lang, ignoreCase = true)) lang else null
                                    SettingsCheckRow(
                                        title = nativeLabel,
                                        subtitle = subtitle,
                                        selected = targetLanguage == lang,
                                        onClick = {
                                            targetLanguage = lang
                                            triggerAutoSave()
                                        }
                                    )
                                    if (index < TranslationConfig.translationTargets.lastIndex) {
                                        GroupRowDivider()
                                    }
                                }
                            }
                        }

                        if (targetLanguage == "Hindi") {
                            item(key = "target_hindi_style") {
                                SettingsSectionHeader("Hindi style")
                                SettingsGroupCard {
                                    SettingsCheckRow(
                                        title = "Natural / Standard",
                                        subtitle = "Clear, everyday comic dialogue",
                                        selected = hindiStyle == "natural",
                                        onClick = {
                                            hindiStyle = "natural"
                                            triggerAutoSave()
                                        }
                                    )
                                    GroupRowDivider()
                                    SettingsCheckRow(
                                        title = "Colloquial / Slang",
                                        subtitle = "Casual spoken tone and Hinglish-friendly phrasing",
                                        selected = hindiStyle == "colloquial",
                                        onClick = {
                                            hindiStyle = "colloquial"
                                            triggerAutoSave()
                                        }
                                    )
                                }
                            }
                        }

                        if (targetLanguage == "Arabic") {
                            item(key = "target_arabic_note") {
                                Spacer(Modifier.height(12.dp))
                                InfoCalloutCard(
                                    text = "Arabic reads right to left inside each bubble using Baloo Bhaijaan 2. Comic panel and bubble reading order still follows the source comic."
                                )
                            }
                        }

                        if (!isLegacyTurkish && unsupportedReason != null) {
                            item(key = "target_provider_note") {
                                Spacer(Modifier.height(12.dp))
                                InlineErrorBanner(
                                    message = unsupportedReason,
                                    onClick = { currentPage = SettingsPage.API }
                                )
                            }
                        }

                        item(key = "target_info_card") {
                            Spacer(Modifier.height(14.dp))
                            InfoCalloutCard(
                                text = "Translation versions stay in the Library when you change languages."
                            )
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }

                SettingsPage.SOURCE -> {
                    SettingsSubpageScaffold(
                        title = "Source language",
                        hint = "Choose the language printed in the comic.",
                        onBack = { currentPage = SettingsPage.OVERVIEW }
                    ) {
                        item(key = "source_list") {
                            SettingsGroupCard {
                                SourceLanguage.entries.forEachIndexed { index, lang ->
                                    SettingsCheckRow(
                                        title = lang.label,
                                        selected = sourceLanguage == lang,
                                        onClick = {
                                            sourceLanguage = lang
                                            triggerAutoSave()
                                        }
                                    )
                                    if (index < SourceLanguage.entries.lastIndex) {
                                        GroupRowDivider()
                                    }
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }

                SettingsPage.DIRECTION -> {
                    SettingsSubpageScaffold(
                        title = "Reading direction",
                        hint = "Choose the order of panels and bubbles in the original comic. Independent of target language text direction.",
                        onBack = { currentPage = SettingsPage.OVERVIEW }
                    ) {
                        item(key = "direction_list") {
                            SettingsGroupCard {
                                ReadingDirectionMode.entries.forEachIndexed { index, mode ->
                                    SettingsCheckRow(
                                        title = readingDirectionListLabel(mode),
                                        selected = readingDirection == mode,
                                        onClick = {
                                            readingDirection = mode
                                            triggerAutoSave()
                                        }
                                    )
                                    if (index < ReadingDirectionMode.entries.lastIndex) {
                                        GroupRowDivider()
                                    }
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }

                SettingsPage.STYLE -> {
                    SettingsSubpageScaffold(
                        title = "Translation style",
                        hint = "Adjust how translated dialogue reads and fits inside bubbles.",
                        onBack = { currentPage = SettingsPage.OVERVIEW }
                    ) {
                        item(key = "style_tone") {
                            SettingsSectionHeader("Tone", topPadding = 2.dp)
                            SettingsGroupCard {
                                TranslationTone.entries.forEachIndexed { index, tone ->
                                    val selected = selectedTone == tone
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                selectedTone = tone
                                                triggerAutoSave()
                                            }
                                            .padding(horizontal = 14.dp, vertical = 12.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = tone.label,
                                                fontSize = 14.5.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = "Selected",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(19.dp)
                                                )
                                            }
                                        }
                                        if (selected) {
                                            Text(
                                                text = tone.examplePreview,
                                                fontSize = 12.sp,
                                                fontStyle = FontStyle.Italic,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(top = 4.dp)
                                            )
                                        }
                                    }
                                    if (index < TranslationTone.entries.lastIndex) {
                                        GroupRowDivider()
                                    }
                                }
                            }
                        }

                        item(key = "style_lettering") {
                            SettingsSectionHeader("Lettering")
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ComicFontStyle.entries.forEach { fontOpt ->
                                    val label = if (targetLanguage == "Arabic" && fontOpt == ComicFontStyle.COMIC_BOLD) {
                                        "Baloo Bhaijaan 2"
                                    } else {
                                        fontOpt.label
                                    }
                                    FilterChip(
                                        selected = comicFontStyle == fontOpt,
                                        onClick = {
                                            comicFontStyle = fontOpt
                                            triggerAutoSave()
                                        },
                                        label = { Text(label, fontSize = 12.sp) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            SettingsGroupCard {
                                SettingsSwitchRow(
                                    title = "All Caps (English / Indonesian)",
                                    subtitle = "Arabic, Hindi, Japanese, Korean & Chinese keep natural casing.",
                                    checked = allCapsEnglish,
                                    onCheckedChange = {
                                        allCapsEnglish = it
                                        triggerAutoSave()
                                    }
                                )
                                GroupRowDivider()
                                SettingsSwitchRow(
                                    title = "Preserve honorifics",
                                    subtitle = "Keep -san, -kun, senpai, oppa, hyung",
                                    checked = preserveHonorifics,
                                    onCheckedChange = {
                                        preserveHonorifics = it
                                        triggerAutoSave()
                                    }
                                )
                            }
                        }

                        item(key = "style_sfx") {
                            SettingsSectionHeader("Sound effects")
                            val sfxOrder = listOf(
                                SfxTranslationMode.IMPORTANT_ONLY to "Important only",
                                SfxTranslationMode.OFF to "Off",
                                SfxTranslationMode.TRANSLATE_ALL to "All"
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                sfxOrder.forEach { (mode, label) ->
                                    FilterChip(
                                        selected = sfxMode == mode,
                                        onClick = {
                                            sfxMode = mode
                                            triggerAutoSave()
                                        },
                                        label = { Text(label, fontSize = 12.sp) }
                                    )
                                }
                            }
                            Text(
                                text = sfxMode.subtitle,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp, start = 2.dp)
                            )
                        }

                        item(key = "style_context_glossary") {
                            SettingsSectionHeader("Story context & glossary")
                            SettingsCardSurface {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedTextField(
                                        value = storyContextHint,
                                        onValueChange = { storyContextHint = it },
                                        label = { Text("Story context (optional)") },
                                        placeholder = { Text("e.g. Dark fantasy; MC is a stoic hunter") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = glossarySrcDraft,
                                            onValueChange = { glossarySrcDraft = it },
                                            label = { Text("Source", fontSize = 11.5.sp) },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = glossaryEnDraft,
                                            onValueChange = { glossaryEnDraft = it },
                                            label = { Text("Preferred", fontSize = 11.5.sp) },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        FilledTonalIconButton(
                                            onClick = {
                                                val src = glossarySrcDraft.trim()
                                                val dst = glossaryEnDraft.trim()
                                                if (src.isNotBlank() && dst.isNotBlank()) {
                                                    val line = "$src = $dst"
                                                    glossaryEntries = if (glossaryEntries.isBlank()) {
                                                        line
                                                    } else {
                                                        "$glossaryEntries\n$line"
                                                    }
                                                    glossarySrcDraft = ""
                                                    glossaryEnDraft = ""
                                                    triggerAutoSave()
                                                }
                                            },
                                            enabled = glossarySrcDraft.isNotBlank() && glossaryEnDraft.isNotBlank()
                                        ) {
                                            Icon(Icons.Rounded.Add, contentDescription = "Add glossary entry")
                                        }
                                    }

                                    OutlinedTextField(
                                        value = glossaryEntries,
                                        onValueChange = { glossaryEntries = it },
                                        label = { Text("Glossary terms (Source = Translation)") },
                                        placeholder = { Text("e.g. ジンウ = Jin-Woo") },
                                        minLines = 2,
                                        maxLines = 5,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }

                SettingsPage.APPEARANCE -> {
                    SettingsSubpageScaffold(
                        title = "Appearance & scrolling",
                        hint = "Adjust how the app looks and how comic pages scroll.",
                        onBack = { currentPage = SettingsPage.OVERVIEW }
                    ) {
                        item(key = "appearance_theme") {
                            SettingsSectionHeader("Theme", topPadding = 2.dp)
                            val themeOrder = listOf(AppThemeMode.LIGHT, AppThemeMode.SYSTEM, AppThemeMode.DARK)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                themeOrder.forEach { mode ->
                                    FilterChip(
                                        selected = appThemeMode == mode,
                                        onClick = {
                                            appThemeMode = mode
                                            triggerAutoSave()
                                        },
                                        label = { Text(mode.label, fontSize = 12.5.sp) }
                                    )
                                }
                            }
                            Text(
                                text = "System follows Android Dark Mode; Dark uses pure OLED black (#000000) behind comic pages.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp, start = 2.dp)
                            )
                        }

                        item(key = "appearance_smart_scroll") {
                            SettingsSectionHeader("Smart comic scrolling")
                            SettingsGroupCard {
                                SettingsCheckRow(
                                    title = "Off",
                                    subtitle = "Preserve original website layout",
                                    selected = !smartScrollEnabled,
                                    onClick = {
                                        smartScrollEnabled = false
                                        triggerAutoSave()
                                    }
                                )
                                GroupRowDivider()
                                SettingsCheckRow(
                                    title = "Auto",
                                    subtitle = SmartScrollMode.AUTO.subtitle,
                                    selected = smartScrollEnabled && smartScrollMode == SmartScrollMode.AUTO,
                                    onClick = {
                                        smartScrollEnabled = true
                                        smartScrollMode = SmartScrollMode.AUTO
                                        triggerAutoSave()
                                    }
                                )
                                GroupRowDivider()
                                SettingsCheckRow(
                                    title = "Vertical",
                                    subtitle = SmartScrollMode.VERTICAL.subtitle,
                                    selected = smartScrollEnabled && smartScrollMode == SmartScrollMode.VERTICAL,
                                    onClick = {
                                        smartScrollEnabled = true
                                        smartScrollMode = SmartScrollMode.VERTICAL
                                        triggerAutoSave()
                                    }
                                )
                                GroupRowDivider()
                                SettingsCheckRow(
                                    title = "Horizontal",
                                    subtitle = SmartScrollMode.HORIZONTAL.subtitle,
                                    selected = smartScrollEnabled && smartScrollMode == SmartScrollMode.HORIZONTAL,
                                    onClick = {
                                        smartScrollEnabled = true
                                        smartScrollMode = SmartScrollMode.HORIZONTAL
                                        triggerAutoSave()
                                    }
                                )
                            }
                        }

                        item(key = "appearance_translate_ahead_note") {
                            Spacer(Modifier.height(16.dp))
                            InfoCalloutCard(
                                title = "Translate Ahead",
                                text = "Off by default. Toggle Ahead in the reader toolbar (translates up to 2 pages ahead using your API key)."
                            )
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }

                SettingsPage.PRIVACY -> {
                    SettingsSubpageScaffold(
                        title = "Browser privacy",
                        hint = "Control what runs in the built-in browser.",
                        onBack = { currentPage = SettingsPage.OVERVIEW }
                    ) {
                        item(key = "privacy_switches") {
                            SettingsGroupCard {
                                SettingsSwitchRow(
                                    title = "Ad blocking",
                                    subtitle = "Block ads, trackers, and overlays while preserving comic images",
                                    checked = adBlockEnabled,
                                    onCheckedChange = {
                                        adBlockEnabled = it
                                        triggerAutoSave()
                                    }
                                )
                                GroupRowDivider()
                                SettingsSwitchRow(
                                    title = "Strict popup protection",
                                    subtitle = if (adBlockEnabled) {
                                        "Block unsolicited popups, new tabs, prompts, and redirects"
                                    } else {
                                        "Enable ad blocking to use strict popup protection"
                                    },
                                    checked = popupBlockStrict,
                                    enabled = adBlockEnabled,
                                    onCheckedChange = {
                                        popupBlockStrict = it
                                        triggerAutoSave()
                                    }
                                )
                            }
                        }

                        item(key = "privacy_search_engine") {
                            SettingsSectionHeader("Search engine")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OmnibarSearchEngine.entries.forEach { engineOpt ->
                                    FilterChip(
                                        selected = omnibarSearchEngine == engineOpt,
                                        onClick = {
                                            omnibarSearchEngine = engineOpt
                                            triggerAutoSave()
                                        },
                                        label = { Text(engineOpt.label, fontSize = 12.5.sp) }
                                    )
                                }
                            }
                        }

                        item(key = "privacy_allowlist") {
                            SettingsSectionHeader("Site exceptions")
                            SettingsCardSurface {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    OutlinedTextField(
                                        value = adBlockAllowlist,
                                        onValueChange = { adBlockAllowlist = it },
                                        label = { Text("Allowlisted domains") },
                                        placeholder = { Text("e.g. example.com, mangadex.org") },
                                        supportingText = {
                                            Text("Comma-separated sites where ad blocking is disabled", fontSize = 11.5.sp)
                                        },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        item(key = "privacy_filters") {
                            SettingsSectionHeader("Filter lists")
                            val stats = filterSnapshot.stats
                            val lastUpdatedLabel = remember(filterSnapshot.lastUpdatedMs) {
                                filterSnapshot.lastUpdatedMs?.let { ts ->
                                    "Updated ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ts))}"
                                } ?: "Using bundled EasyList / EasyPrivacy core rules"
                            }
                            SettingsCardSurface {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = "EasyList & EasyPrivacy",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "${stats.totalRules} active rules (${stats.blockedDomainCount + stats.thirdPartyDomainCount} domains, ${stats.cosmeticRuleCount} cosmetic)",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = lastUpdatedLabel,
                                            fontSize = 11.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        filterUpdateNotice?.let { notice ->
                                            Text(
                                                text = notice,
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(top = 2.dp)
                                            )
                                        }
                                    }
                                    OutlinedButton(
                                        enabled = !isUpdatingFilters,
                                        onClick = {
                                            isUpdatingFilters = true
                                            filterUpdateNotice = "Updating lists..."
                                            scope.launch {
                                                val res = AdBlocker.engine.updateFilterListsFromWeb(context)
                                                isUpdatingFilters = false
                                                filterUpdateNotice = res.fold(
                                                    onSuccess = { st ->
                                                        filterRefreshTrigger++
                                                        "Updated: ${st.totalRules} active rules"
                                                    },
                                                    onFailure = { e ->
                                                        "Update failed: ${e.message ?: "network error"}"
                                                    }
                                                )
                                            }
                                        }
                                    ) {
                                        if (isUpdatingFilters) {
                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                            Spacer(Modifier.width(6.dp))
                                            Text("Updating...", fontSize = 12.sp)
                                        } else {
                                            Text("Update filter lists", fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }

                SettingsPage.ADVANCED -> {
                    SettingsSubpageScaffold(
                        title = "Advanced",
                        hint = "Processing, performance, diagnostics, and data controls.",
                        onBack = { currentPage = SettingsPage.OVERVIEW }
                    ) {
                        item(key = "adv_processing") {
                            SettingsSectionHeader("Processing mode", topPadding = 2.dp)
                            SettingsGroupCard {
                                SettingsRadioRow(
                                    title = "On-device detection",
                                    subtitle = ProcessingMode.MOBILE_HYBRID.subtitle,
                                    selected = processingMode == ProcessingMode.MOBILE_HYBRID,
                                    onClick = {
                                        processingMode = ProcessingMode.MOBILE_HYBRID
                                        triggerAutoSave()
                                    }
                                )
                                GroupRowDivider()
                                SettingsRadioRow(
                                    title = "Self-hosted PC",
                                    subtitle = ProcessingMode.SELF_HOSTED_GPU.subtitle,
                                    selected = processingMode == ProcessingMode.SELF_HOSTED_GPU,
                                    onClick = {
                                        processingMode = ProcessingMode.SELF_HOSTED_GPU
                                        triggerAutoSave()
                                    }
                                )
                            }
                        }

                        if (processingMode == ProcessingMode.SELF_HOSTED_GPU) {
                            item(key = "adv_self_hosted") {
                                Spacer(Modifier.height(10.dp))
                                SettingsCardSurface {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = serverUrl,
                                            onValueChange = {
                                                serverUrl = it
                                                serverTestResult = null
                                            },
                                            label = { Text("Server URL (HTTPS, .local or USB loopback)") },
                                            placeholder = { Text("https://translator.example.com") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )

                                        Text("Detector", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            listOf("ctd", "default", "dbconvnext").forEach { det ->
                                                FilterChip(
                                                    selected = selfDetector == det,
                                                    onClick = {
                                                        selfDetector = det
                                                        triggerAutoSave()
                                                    },
                                                    label = { Text(det, fontSize = 12.sp) }
                                                )
                                            }
                                        }

                                        Text("Server translator", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            listOf("sugoi", "gemini", "chatgpt", "deepl").forEach { tr ->
                                                FilterChip(
                                                    selected = selfTranslator == tr,
                                                    onClick = {
                                                        selfTranslator = tr
                                                        triggerAutoSave()
                                                    },
                                                    label = { Text(tr, fontSize = 12.sp) }
                                                )
                                            }
                                        }

                                        Text("Output mode", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            FilterChip(
                                                selected = selfRenderMode == "json",
                                                onClick = {
                                                    selfRenderMode = "json"
                                                    triggerAutoSave()
                                                },
                                                label = { Text("LaMa Patches + Editable UI", fontSize = 12.sp) }
                                            )
                                            FilterChip(
                                                selected = selfRenderMode == "image",
                                                onClick = {
                                                    selfRenderMode = "image"
                                                    triggerAutoSave()
                                                },
                                                label = { Text("Direct Server PNG", fontSize = 12.sp) }
                                            )
                                        }

                                        OutlinedButton(
                                            onClick = {
                                                isTestingServer = true
                                                serverTestResult = null
                                                scope.launch {
                                                    serverTestResult = onTestSelfHostedServer(serverUrl.trim())
                                                    isTestingServer = false
                                                }
                                            },
                                            enabled = serverUrl.isNotBlank() && !isTestingServer
                                        ) {
                                            if (isTestingServer) {
                                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                                Spacer(Modifier.width(6.dp))
                                                Text("Testing...", fontSize = 12.sp)
                                            } else {
                                                Text("Test server", fontSize = 12.sp)
                                            }
                                        }

                                        StatusBanner(serverTestResult)
                                    }
                                }
                            }
                        } else {
                            item(key = "adv_quality") {
                                SettingsSectionHeader("Translation quality")
                                SettingsGroupCard {
                                    TranslationQualityMode.entries.forEachIndexed { index, mode ->
                                        val isThinking = mode == TranslationQualityMode.THINKING
                                        val enabled = !isThinking || selectedModelSpec.supportsThinking
                                        SettingsRadioRow(
                                            title = when (mode) {
                                                TranslationQualityMode.FAST -> "Fast"
                                                TranslationQualityMode.QUALITY -> "Quality"
                                                TranslationQualityMode.THINKING -> "Advanced thinking"
                                            },
                                            subtitle = if (!enabled) "Unavailable for $modelName" else mode.subtitle,
                                            selected = effectiveQualityMode == mode,
                                            enabled = enabled,
                                            onClick = {
                                                qualityMode = mode
                                                triggerAutoSave()
                                            }
                                        )
                                        if (index < TranslationQualityMode.entries.lastIndex) {
                                            GroupRowDivider()
                                        }
                                    }
                                }
                                if (selectedModelSpec.supportsThinking && effectiveQualityMode == TranslationQualityMode.THINKING) {
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = "Thinking depth",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ThinkingDepth.entries.forEach { depth ->
                                            FilterChip(
                                                selected = thinkingDepth == depth,
                                                onClick = {
                                                    thinkingDepth = depth
                                                    triggerAutoSave()
                                                },
                                                label = { Text(depth.label, fontSize = 12.sp) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "adv_engine_switches") {
                            SettingsSectionHeader("Engine & privacy")
                            SettingsGroupCard {
                                SettingsSwitchRow(
                                    title = "Hardware acceleration",
                                    subtitle = "ONNX XNNPACK acceleration for the on-device comic detector",
                                    checked = enableOnnxAccel,
                                    onCheckedChange = {
                                        enableOnnxAccel = it
                                        triggerAutoSave()
                                    }
                                )
                                GroupRowDivider()
                                SettingsSwitchRow(
                                    title = "Local page cache",
                                    subtitle = "Skip repeated API calls for identical previously translated pages",
                                    checked = enableCache,
                                    onCheckedChange = {
                                        enableCache = it
                                        triggerAutoSave()
                                    }
                                )
                                GroupRowDivider()
                                SettingsSwitchRow(
                                    title = "Gemini image fallback",
                                    subtitle = if (selectedModelSpec.supportsVision) {
                                        "Off by default. Sends the page image to Gemini only when local detection finds 0 text. Disabled in private mode."
                                    } else {
                                        "Off by default. Sends the page image only when local detection finds 0 text (requires Google Gemini; disabled in private mode)."
                                    },
                                    checked = multimodalFallback,
                                    onCheckedChange = {
                                        multimodalFallback = it
                                        triggerAutoSave()
                                    }
                                )
                                GroupRowDivider()
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Detector confidence",
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "%.2f".format(confThreshold),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Slider(
                                        value = confThreshold,
                                        onValueChange = { confThreshold = it },
                                        onValueChangeFinished = { triggerAutoSave() },
                                        valueRange = 0.20f..0.75f
                                    )
                                }
                            }
                        }

                        item(key = "adv_tools") {
                            SettingsSectionHeader("Tools")
                            SettingsGroupCard {
                                SettingsSwitchRow(
                                    title = "Emoji progress indicator",
                                    subtitle = "Show a small stage emoji ring near the reader edge",
                                    checked = emojiProgressEnabled,
                                    onCheckedChange = {
                                        emojiProgressEnabled = it
                                        triggerAutoSave()
                                    }
                                )
                                if (emojiProgressEnabled) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FilterChip(
                                            selected = emojiProgressSide == ProgressEdge.LEFT,
                                            onClick = {
                                                emojiProgressSide = ProgressEdge.LEFT
                                                triggerAutoSave()
                                            },
                                            label = { Text("Left", fontSize = 12.sp) }
                                        )
                                        FilterChip(
                                            selected = emojiProgressSide == ProgressEdge.RIGHT,
                                            onClick = {
                                                emojiProgressSide = ProgressEdge.RIGHT
                                                triggerAutoSave()
                                            },
                                            label = { Text("Right", fontSize = 12.sp) }
                                        )
                                    }
                                }
                                GroupRowDivider()
                                SettingsSwitchRow(
                                    title = "Diagnostics",
                                    subtitle = "Show an expandable card after translation with timing, region count, and model telemetry",
                                    checked = advancedDiagnosticsEnabled,
                                    onCheckedChange = {
                                        advancedDiagnosticsEnabled = it
                                        triggerAutoSave()
                                    }
                                )
                            }
                        }

                        item(key = "adv_data_licenses") {
                            SettingsSectionHeader("Data & licenses")
                            SettingsGroupCard {
                                SettingsNavRow(
                                    title = "Open-source licenses",
                                    subtitle = "Includes Baloo Bhaijaan 2 (SIL OFL 1.1)",
                                    onClick = { showLicenses = true }
                                )
                                GroupRowDivider()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp)
                                        .clickable { showClearConfirm = true }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(19.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = "Clear Library",
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }
            }
        }
    }

    if (showLicenses) {
        OpenSourceLicensesDialog(onDismiss = { showLicenses = false })
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear Entire Library?") },
            text = {
                Text("This permanently deletes all saved translated pages, chapters, and cached results from device storage.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearTranslationCache()
                    }
                ) {
                    Text("Delete All", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private data class StatusBadgePalette(
    val okBg: Color,
    val okFg: Color,
    val warnBg: Color,
    val warnFg: Color
)

@Composable
private fun SettingsSubpageScaffold(
    title: String,
    hint: String,
    onBack: () -> Unit,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        item(key = "subpage_header") {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onBack)
                    .padding(end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChevronLeft,
                    contentDescription = "Back to Settings",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "Settings",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                fontSize = 26.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 2.dp)
            )
            Text(
                text = hint,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 6.dp, bottom = 16.dp)
            )
        }
        content()
    }
}

@Composable
private fun ProviderSummaryCard(
    providerName: String,
    badgeText: String,
    isReady: Boolean,
    palette: StatusBadgePalette,
    isDark: Boolean,
    onManageClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.78f else 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.30f else 0.18f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onManageClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SettingsIconBadge(
                icon = Icons.Rounded.AutoAwesome,
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.25f else 0.85f),
                iconTint = MaterialTheme.colorScheme.primary
            )
            Text(
                text = providerName,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = CircleShape,
                color = if (isReady) palette.okBg else palette.warnBg
            ) {
                Text(
                    text = badgeText,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isReady) palette.okFg else palette.warnFg,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            TextButton(
                onClick = onManageClick,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                modifier = Modifier.heightIn(min = 32.dp)
            ) {
                Text(
                    text = "Manage",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionHeader(
    title: String,
    topPadding: androidx.compose.ui.unit.Dp = 18.dp
) {
    Text(
        text = title.uppercase(),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.1.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 6.dp, top = topPadding, bottom = 7.dp)
    )
}

@Composable
private fun SettingsGroupCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(content = content)
    }
}

@Composable
private fun SettingsCardSurface(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
        content = content
    )
}

@Composable
private fun GroupRowDivider() {
    HorizontalDivider(
        thickness = 0.8.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    )
}

@Composable
private fun SettingsIconBadge(
    icon: ImageVector,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    iconTint: Color = MaterialTheme.colorScheme.primary
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(17.dp)
        )
    }
}

@Composable
private fun SettingsNavRow(
    title: String,
    value: String? = null,
    subtitle: String? = null,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (icon != null) {
            SettingsIconBadge(icon = icon)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    lineHeight = 15.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        if (!value.isNullOrBlank()) {
            Text(
                text = value,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector? = null,
    subtitle: String? = null,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clickable(
                enabled = enabled,
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) }
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (icon != null) {
            SettingsIconBadge(icon = icon)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                }
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    lineHeight = 15.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled
        )
    }
}

@Composable
private fun SettingsCheckRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    lineHeight = 15.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun SettingsRadioRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            enabled = enabled
        )
        Column(modifier = Modifier.padding(start = 10.dp).weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                }
            )
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                lineHeight = 15.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 1.dp)
            )
        }
    }
}

@Composable
private fun CompactWarningBanner(
    message: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(17.dp)
            )
            Text(
                text = message,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun InlineErrorBanner(
    message: String,
    onClick: (() -> Unit)? = null
) {
    val clickModifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.38f)),
        modifier = Modifier
            .fillMaxWidth()
            .then(clickModifier)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            if (onClick != null) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun InfoCalloutCard(
    text: String,
    title: String? = null
) {
    Surface(
        shape = RoundedCornerShape(13.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (!title.isNullOrBlank()) {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Text(
                text = text,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f)
            )
        }
    }
}

@Composable
private fun StatusBanner(result: NetworkResult<String>?) {
    result ?: return
    when (result) {
        is NetworkResult.Success -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = result.data,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
        is NetworkResult.Error -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = result.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
        is NetworkResult.Loading -> {}
    }
}

private fun providerShortName(provider: ApiProvider): String = when (provider) {
    ApiProvider.GEMINI -> "Gemini"
    ApiProvider.DEEPSEEK -> "DeepSeek"
    ApiProvider.DEEPL -> "DeepL"
    ApiProvider.SARVAM -> "Sarvam AI"
}

private fun providerChipLabel(provider: ApiProvider): String = when (provider) {
    ApiProvider.GEMINI -> "Google Gemini"
    ApiProvider.DEEPSEEK -> "DeepSeek"
    ApiProvider.DEEPL -> "DeepL API"
    ApiProvider.SARVAM -> "Sarvam AI"
}

private fun sourceShortLabel(lang: SourceLanguage): String = when (lang) {
    SourceLanguage.AUTO -> "Auto"
    SourceLanguage.JAPANESE -> "Japanese"
    SourceLanguage.KOREAN -> "Korean"
    SourceLanguage.CHINESE -> "Chinese"
    SourceLanguage.ENGLISH -> "English"
}

private fun readingDirectionShortLabel(mode: ReadingDirectionMode): String = when (mode) {
    ReadingDirectionMode.AUTO -> "Auto"
    ReadingDirectionMode.MANGA_RTL -> "Manga · RTL"
    ReadingDirectionMode.WEBTOON_VERTICAL -> "Webtoon · Vertical"
    ReadingDirectionMode.COMIC_LTR -> "Comic · LTR"
}

private fun readingDirectionListLabel(mode: ReadingDirectionMode): String = when (mode) {
    ReadingDirectionMode.AUTO -> "Auto"
    ReadingDirectionMode.MANGA_RTL -> "Manga · Right to left"
    ReadingDirectionMode.WEBTOON_VERTICAL -> "Webtoon · Top to bottom"
    ReadingDirectionMode.COMIC_LTR -> "Comic · Left to right"
}
