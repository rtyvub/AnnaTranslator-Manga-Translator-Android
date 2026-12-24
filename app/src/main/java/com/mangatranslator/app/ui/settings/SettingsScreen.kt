package com.mangatranslator.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    var confThreshold by remember { mutableStateOf(config.detectionConfidenceThreshold) }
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
        if (config != lastSyncedConfig) {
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

    // Everyday cards + collapsed Advanced / Developer Options at the bottom
    var expandProviderSection by remember { mutableStateOf(true) }
    var expandStyleSection by remember { mutableStateOf(false) }
    var expandReaderSection by remember { mutableStateOf(false) }
    var expandPrivacyAdSection by remember { mutableStateOf(false) }
    var expandAdvancedSection by remember { mutableStateOf(false) }

    var apiTestResult by remember { mutableStateOf<NetworkResult<String>?>(null) }
    var isTestingApi by remember { mutableStateOf(false) }
    var serverTestResult by remember { mutableStateOf<NetworkResult<String>?>(null) }
    var isTestingServer by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var justAutoSaved by remember { mutableStateOf(false) }

    val selectedModelSpec = remember(selectedProvider, modelName) {
        ProviderRegistry.resolveModelSpec(selectedProvider, modelName)
    }

    val effectiveQualityMode = if (qualityMode == TranslationQualityMode.THINKING && !selectedModelSpec.supportsThinking) {
        TranslationQualityMode.QUALITY
    } else {
        qualityMode
    }

    fun buildCurrentConfig(): TranslationConfig {
        val cleanKey = apiKey.trim()
        val updatedKeys = apiKeysMap + (selectedProvider to cleanKey)
        return config.copy(
            processingMode = processingMode,
            sourceLanguage = sourceLanguage,
            readingDirectionMode = readingDirection,
            targetLanguage = targetLanguage,
            hindiStyle = hindiStyle,
            provider = selectedProvider,
            apiKey = cleanKey,
            apiKeys = updatedKeys,
            modelName = modelName.trim().ifBlank { selectedProvider.defaultModel() },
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

    fun triggerAutoSave() {
        val candidate = buildCurrentConfig()
        if (candidate != config) {
            lastSyncedConfig = candidate
            onAutoSaveConfig(candidate)
            justAutoSaved = true
        }
    }

    LaunchedEffect(justAutoSaved) {
        if (justAutoSaved) {
            delay(1800)
            justAutoSaved = false
        }
    }

    LaunchedEffect(apiKey, modelName, serverUrl, adBlockAllowlist, storyContextHint, glossaryEntries) {
        delay(450)
        val candidate = buildCurrentConfig()
        if (candidate != config) {
            lastSyncedConfig = candidate
            onAutoSaveConfig(candidate)
            justAutoSaved = true
        }
    }

    val latestConfigBuilder by rememberUpdatedState { buildCurrentConfig() }
    DisposableEffect(Unit) {
        onDispose {
            val pending = latestConfigBuilder()
            if (pending != lastSyncedConfig) {
                lastSyncedConfig = pending
                onAutoSaveConfig(pending)
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Settings", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (justAutoSaved) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = if (justAutoSaved) "Saved" else "Auto-saves",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (justAutoSaved) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        // 1. Everyday AI Translation Provider, Independent Keys & Language
        item(key = "provider_mode") {
            val modeSummary = if (processingMode == ProcessingMode.MOBILE_HYBRID) {
                val configuredCount = apiKeysMap.values.count { it.isNotBlank() }
                "${selectedProvider.displayName} · $targetLanguage ($configuredCount keys saved)"
            } else {
                "Self-Hosted PC GPU · $targetLanguage"
            }
            CollapsibleSettingsCard(
                title = "AI Translation & API Keys",
                summary = modeSummary,
                expanded = expandProviderSection,
                onToggle = { expandProviderSection = !expandProviderSection }
            ) {
                Text("Target Language", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TranslationConfig.translationTargets.forEach { lang ->
                        FilterChip(
                            selected = targetLanguage == lang,
                            onClick = {
                                targetLanguage = lang
                                triggerAutoSave()
                            },
                            label = { Text(if (lang == "Turkish") "Türkçe" else lang, fontSize = 12.sp) }
                        )
                    }
                }
                    if (targetLanguage == "Turkish") {
                        Text("For manga, choose Manga (Right → Left). Turkish reads left to right inside each bubble.", fontSize = 12.sp)
                    }
                if (targetLanguage == "Hindi") {
                    Text("Hindi Translation Style", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = hindiStyle == "natural",
                            onClick = {
                                hindiStyle = "natural"
                                triggerAutoSave()
                            },
                            label = { Text("Natural / Standard", fontSize = 11.sp) }
                        )
                        FilterChip(
                            selected = hindiStyle == "colloquial",
                            onClick = {
                                hindiStyle = "colloquial"
                                triggerAutoSave()
                            },
                            label = { Text("Colloquial / Slang", fontSize = 11.sp) }
                        )
                    }
                }
                buildCurrentConfig().targetError()?.let { Text(it, color = MaterialTheme.colorScheme.error) }

                if (processingMode == ProcessingMode.MOBILE_HYBRID) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text("AI Provider (Separate Key Per Provider)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ApiProvider.entries.forEach { provider ->
                            val hasSavedKey = apiKeysMap[provider].orEmpty().isNotBlank()
                            FilterChip(
                                selected = selectedProvider == provider,
                                onClick = {
                                    val updatedKeys = apiKeysMap + (selectedProvider to apiKey.trim())
                                    apiKeysMap = updatedKeys
                                    selectedProvider = provider
                                    apiKey = updatedKeys[provider].orEmpty()
                                    modelName = provider.defaultModel()
                                    apiTestResult = null
                                    triggerAutoSave()
                                },
                                label = {
                                    val star = if (provider.hasFreeTier) " ★" else ""
                                    val savedTag = if (hasSavedKey) " · Saved" else ""
                                    Text(
                                        text = "${provider.displayName}$star$savedTag",
                                        fontSize = 11.sp
                                    )
                                }
                            )
                        }
                    }

                    Text(
                        text = selectedProvider.tierSummary,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (selectedProvider == ApiProvider.DEEPL) {
                        Text(
                            text = "Note: DeepL works well for standard dialogue, while DeepSeek handles explicit slang more naturally.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    val providerModels = remember(selectedProvider) {
                        ProviderRegistry.modelsFor(selectedProvider)
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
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
                                    Text("${spec.displayName}$suffix", fontSize = 11.sp)
                                }
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(selectedProvider.portalUrl)))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(selectedProvider.getKeyButtonLabel)
                    }

                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { raw ->
                            val clean = raw.trim()
                            apiKey = clean
                            apiKeysMap = apiKeysMap + (selectedProvider to clean)
                            apiTestResult = null
                        },
                        label = { Text(selectedProvider.keyFieldLabel) },
                        placeholder = { Text("Paste key (stored encrypted in Android Keystore)") },
                        singleLine = true,
                        visualTransformation = if (isKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { isKeyVisible = !isKeyVisible }) {
                                Icon(if (isKeyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = null)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedButton(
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
                            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("Testing…")
                        } else {
                            Text("Test Connection")
                        }
                    }
                    StatusBanner(apiTestResult)
                } else {
                    Text(
                        text = "Self-Hosted PC GPU backend is active. Adjust server URL & detector inside Advanced / Developer Options below.",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = { expandAdvancedSection = true }) {
                        Text("Open PC GPU Settings", fontSize = 12.sp)
                    }
                }
            }
        }

        // 2. Translation Tone (with Live 1-Line Preview), Comic Font, SFX, Honorifics
        item(key = "style_glossary") {
            CollapsibleSettingsCard(
                title = "Translation Tone, Font & SFX",
                summary = "${selectedTone.label} · ${comicFontStyle.label} · SFX: ${sfxMode.label}",
                expanded = expandStyleSection,
                onToggle = { expandStyleSection = !expandStyleSection }
            ) {
                Text("Translation Tone", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TranslationTone.entries.forEach { tone ->
                        FilterChip(
                            selected = selectedTone == tone,
                            onClick = {
                                selectedTone = tone
                                triggerAutoSave()
                            },
                            label = { Text(tone.label, fontSize = 11.sp) }
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Preview: ${selectedTone.examplePreview}",
                        fontSize = 11.5.sp,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Text("Comic Font & Lettering", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ComicFontStyle.entries.forEach { fontOpt ->
                        FilterChip(
                            selected = comicFontStyle == fontOpt,
                            onClick = {
                                comicFontStyle = fontOpt
                                triggerAutoSave()
                            },
                            label = { Text(fontOpt.label, fontSize = 11.sp) }
                        )
                    }
                }
                SwitchRow(
                    title = "All Caps (English / Turkish) Lettering",
                    subtitle = "Classic uppercase comic dialogue for English and Turkish (Hindi & CJK always keep natural casing)",
                    checked = allCapsEnglish,
                    onCheckedChange = {
                        allCapsEnglish = it
                        triggerAutoSave()
                    }
                )
                SwitchRow(
                    title = "Preserve Honorifics",
                    subtitle = "Keep -san, -kun, senpai, oppa, hyung",
                    checked = preserveHonorifics,
                    onCheckedChange = {
                        preserveHonorifics = it
                        triggerAutoSave()
                    }
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Text("Sound Effect (SFX) Translation", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SfxTranslationMode.entries.forEach { mode ->
                        FilterChip(
                            selected = sfxMode == mode,
                            onClick = {
                                sfxMode = mode
                                triggerAutoSave()
                            },
                            label = { Text(mode.label, fontSize = 11.sp) }
                        )
                    }
                }
                Text(sfxMode.subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                OutlinedTextField(
                    value = storyContextHint,
                    onValueChange = { storyContextHint = it },
                    label = { Text("Story Context (Optional)") },
                    placeholder = { Text("e.g. Dark fantasy; MC is a stoic hunter") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Manual & Locked Glossary", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = glossarySrcDraft,
                        onValueChange = { glossarySrcDraft = it },
                        label = { Text("Source", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = glossaryEnDraft,
                        onValueChange = { glossaryEnDraft = it },
                        label = { Text("Preferred", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalIconButton(
                        onClick = {
                            val src = glossarySrcDraft.trim()
                            val en = glossaryEnDraft.trim()
                            if (src.isNotBlank() && en.isNotBlank()) {
                                val line = "$src = $en"
                                glossaryEntries = if (glossaryEntries.isBlank()) line else "$glossaryEntries\n$line"
                                glossarySrcDraft = ""
                                glossaryEnDraft = ""
                                triggerAutoSave()
                            }
                        },
                        enabled = glossarySrcDraft.isNotBlank() && glossaryEnDraft.isNotBlank()
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Glossary Entry")
                    }
                }
                OutlinedTextField(
                    value = glossaryEntries,
                    onValueChange = { glossaryEntries = it },
                    label = { Text("Glossary Terms (one per line: Source = Translation)") },
                    placeholder = { Text("e.g. ジンウ = Jin-Woo") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 3. Reader, Gallery Auto-Save, Theme & Browser Search
        item(key = "reader_gallery") {
            val readerSummary = buildString {
                append("${appThemeMode.label} Theme")
                append(" · ")
                append(if (autoSaveToGallery) "Library Auto-Save ON" else "Manual Save Only")
                append(" · ")
                append(omnibarSearchEngine.label)
            }
            CollapsibleSettingsCard(
                title = "Reader, Gallery & Browser",
                summary = readerSummary,
                expanded = expandReaderSection,
                onToggle = { expandReaderSection = !expandReaderSection }
            ) {
                Text("App Theme", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = appThemeMode == mode,
                            onClick = {
                                appThemeMode = mode
                                triggerAutoSave()
                            },
                            label = { Text(mode.label, fontSize = 12.sp) }
                        )
                    }
                }
                Text(
                    text = "System follows Android Dark Mode; Dark uses pure OLED black (#000000) behind comic pages.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                SwitchRow(
                    title = "Auto-Save to Library",
                    subtitle = if (autoSaveToGallery) {
                        "Keep translated pages in your Library unless private mode is on"
                    } else {
                        "Pages stay in session memory only; use Save to Library when you want to keep one"
                    },
                    checked = autoSaveToGallery,
                    onCheckedChange = {
                        autoSaveToGallery = it
                        triggerAutoSave()
                    }
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                SwitchRow(
                    title = "Smart Comic Scrolling (WebView)",
                    subtitle = "Vertical webtoon stream or horizontal manga swipe; OFF preserves original site layout",
                    checked = smartScrollEnabled,
                    onCheckedChange = {
                        smartScrollEnabled = it
                        triggerAutoSave()
                    }
                )
                if (smartScrollEnabled) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        SmartScrollMode.entries.forEach { sMode ->
                            FilterChip(
                                selected = smartScrollMode == sMode,
                                onClick = {
                                    smartScrollMode = sMode
                                    triggerAutoSave()
                                },
                                label = { Text(sMode.label, fontSize = 11.sp) }
                            )
                        }
                    }
                    Text(smartScrollMode.subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Text("Address Bar Search Engine", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OmnibarSearchEngine.entries.forEach { engineOpt ->
                        FilterChip(
                            selected = omnibarSearchEngine == engineOpt,
                            onClick = {
                                omnibarSearchEngine = engineOpt
                                triggerAutoSave()
                            },
                            label = { Text(engineOpt.label, fontSize = 12.sp) }
                        )
                    }
                }
            }
        }

        // 4. AdBlocker & Incognito Privacy
        item(key = "adblock_privacy") {
            val shieldSummary = buildString {
                append(if (adBlockEnabled) "AdBlock ON" else "AdBlock OFF")
                if (adBlockEnabled && popupBlockStrict) append(" · Strict Popups")
                if (incognitoMode) append(" · Incognito Active")
            }
            CollapsibleSettingsCard(
                title = "AdBlocker & Privacy",
                summary = shieldSummary,
                expanded = expandPrivacyAdSection,
                onToggle = { expandPrivacyAdSection = !expandPrivacyAdSection }
            ) {
                SwitchRow(
                    title = "Ad & Popup Blocking",
                    subtitle = "Block common ads, trackers, and overlays inside the built-in browser while preserving comic images",
                    checked = adBlockEnabled,
                    onCheckedChange = {
                        adBlockEnabled = it
                        triggerAutoSave()
                    }
                )
                if (adBlockEnabled) {
                    SwitchRow(
                        title = "Strict Popup Protection",
                        subtitle = "Block unsolicited popups, new tabs, notification prompts, and external redirects",
                        checked = popupBlockStrict,
                        onCheckedChange = {
                            popupBlockStrict = it
                            triggerAutoSave()
                        }
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                SwitchRow(
                    title = "Incognito Mode",
                    subtitle = "Closes the reader. No new Library entries, bookmarks or recovery. Isolated browser data and temporary documents may remain on disk until restart. Exports persist.",
                    checked = incognitoMode,
                    onCheckedChange = {
                        incognitoMode = it
                        triggerAutoSave()
                    }
                )
            }
        }

        // 5. Collapsed Advanced / Developer Options
        item(key = "advanced_dev") {
            val advSummary = buildString {
                append(if (processingMode == ProcessingMode.MOBILE_HYBRID) modelName else "Self-Hosted")
                append(" · ${effectiveQualityMode.label}")
                append(" · Thr ${"%.2f".format(confThreshold)}")
            }
            CollapsibleSettingsCard(
                title = "Advanced / Developer Options",
                summary = advSummary,
                expanded = expandAdvancedSection,
                onToggle = { expandAdvancedSection = !expandAdvancedSection }
            ) {
                Text("Processing Architecture", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                ProcessingMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                processingMode = mode
                                triggerAutoSave()
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = processingMode == mode,
                            onClick = {
                                processingMode = mode
                                triggerAutoSave()
                            }
                        )
                        Column(modifier = Modifier.padding(start = 6.dp)) {
                            Text(mode.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(mode.subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                if (processingMode == ProcessingMode.MOBILE_HYBRID) {
                    OutlinedTextField(
                        value = modelName,
                        onValueChange = { modelName = it },
                        label = { Text("Active Model ID") },
                        supportingText = { Text(selectedModelSpec.note, fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Translation Depth & Thinking Mode", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    TranslationQualityMode.entries.forEach { mode ->
                        val isThinkingOption = mode == TranslationQualityMode.THINKING
                        val enabled = !isThinkingOption || selectedModelSpec.supportsThinking
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = enabled) {
                                    qualityMode = mode
                                    triggerAutoSave()
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = effectiveQualityMode == mode,
                                onClick = {
                                    if (enabled) {
                                        qualityMode = mode
                                        triggerAutoSave()
                                    }
                                },
                                enabled = enabled
                            )
                            Column(modifier = Modifier.padding(start = 6.dp)) {
                                Text(
                                    text = mode.label,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                )
                                Text(
                                    text = if (!enabled) "Unavailable for $modelName" else mode.subtitle,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (selectedModelSpec.supportsThinking && effectiveQualityMode == TranslationQualityMode.THINKING) {
                        Text("Reasoning Depth", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThinkingDepth.entries.forEach { depth ->
                                FilterChip(
                                    selected = thinkingDepth == depth,
                                    onClick = {
                                        thinkingDepth = depth
                                        triggerAutoSave()
                                    },
                                    label = { Text(depth.label, fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                } else {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text("PC GPU Backend (manga-image-translator)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it; serverTestResult = null },
                        label = { Text("Server URL (HTTPS, .local or USB loopback)") },
                        placeholder = { Text("https://translator.example.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Detector", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("ctd", "default", "dbconvnext").forEach { det ->
                            FilterChip(
                                selected = selfDetector == det,
                                onClick = {
                                    selfDetector = det
                                    triggerAutoSave()
                                },
                                label = { Text(det, fontSize = 11.sp) }
                            )
                        }
                    }
                    Text("Server Translator", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("sugoi", "gemini", "chatgpt", "deepl").forEach { tr ->
                            FilterChip(
                                selected = selfTranslator == tr,
                                onClick = {
                                    selfTranslator = tr
                                    triggerAutoSave()
                                },
                                label = { Text(tr, fontSize = 11.sp) }
                            )
                        }
                    }
                    Text("Output Mode", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = selfRenderMode == "json",
                            onClick = {
                                selfRenderMode = "json"
                                triggerAutoSave()
                            },
                            label = { Text("LaMa Patches + Editable UI", fontSize = 11.sp) }
                        )
                        FilterChip(
                            selected = selfRenderMode == "image",
                            onClick = {
                                selfRenderMode = "image"
                                triggerAutoSave()
                            },
                            label = { Text("Direct Server PNG", fontSize = 11.sp) }
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            isTestingServer = true
                            serverTestResult = null
                            scope.launch {
                                serverTestResult = onTestSelfHostedServer(serverUrl)
                                isTestingServer = false
                            }
                        },
                        enabled = serverUrl.isNotBlank() && !isTestingServer
                    ) {
                        if (isTestingServer) {
                            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("Pinging FastAPI…")
                        } else {
                            Text("Test PC Backend Connection")
                        }
                    }
                    StatusBanner(serverTestResult)
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text("Source Script", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SourceLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = sourceLanguage == lang,
                            onClick = {
                                sourceLanguage = lang
                                triggerAutoSave()
                            },
                            label = { Text(lang.label, fontSize = 11.sp) }
                        )
                    }
                }

                Text("Reading Direction", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ReadingDirectionMode.entries.forEach { dir ->
                        FilterChip(
                            selected = readingDirection == dir,
                            onClick = {
                                readingDirection = dir
                                triggerAutoSave()
                            },
                            label = { Text(dir.label, fontSize = 11.sp) }
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                SwitchRow(
                    title = "Hardware Acceleration (XNNPACK)",
                    subtitle = "Optimized ARM NEON/XNNPACK inference for on-device ONNX INT8 comic detector",
                    checked = enableOnnxAccel,
                    onCheckedChange = {
                        enableOnnxAccel = it
                        triggerAutoSave()
                    }
                )
                SwitchRow(
                    title = "Allow Gemini image uploads when detection or OCR is empty",
                    subtitle = if (selectedModelSpec.supportsVision) {
                        "If local reading finds no text, send a JPEG of the whole page to Gemini. Disabled in private mode."
                    } else {
                        "Note: $modelName is text-only; image uploads require Google Gemini"
                    },
                    checked = multimodalFallback,
                    onCheckedChange = {
                        multimodalFallback = it
                        triggerAutoSave()
                    }
                )
                SwitchRow(
                    title = "Local Page Cache (Room SQLite)",
                    subtitle = "Skip repeated API calls for identical previously translated pages",
                    checked = enableCache,
                    onCheckedChange = {
                        enableCache = it
                        triggerAutoSave()
                    }
                )
                Text("Detector Confidence Threshold: ${"%.2f".format(confThreshold)}", fontSize = 12.sp)
                Slider(
                    value = confThreshold,
                    onValueChange = { confThreshold = it },
                    onValueChangeFinished = { triggerAutoSave() },
                    valueRange = 0.20f..0.75f
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                OutlinedTextField(
                    value = adBlockAllowlist,
                    onValueChange = { adBlockAllowlist = it },
                    label = { Text("AdBlock Custom Website Allowlist") },
                    placeholder = { Text("e.g. example.com, mangadex.org") },
                    supportingText = { Text("Comma-separated domains where ad blocking is disabled", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                var filterRefreshTrigger by remember { mutableIntStateOf(0) }
                val statsSnapshot by produceState(
                    initialValue = com.mangatranslator.app.webview.AdBlocker.getStats(),
                    key1 = expandAdvancedSection,
                    key2 = filterRefreshTrigger
                ) {
                    value = com.mangatranslator.app.webview.AdBlocker.reloadStatsOrCached(context)
                }
                var isUpdatingFilters by remember { mutableStateOf(false) }
                var filterUpdateNotice by remember { mutableStateOf<String?>(null) }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Content Shield Filter Engine", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = "${statsSnapshot.totalRules} active rules (${statsSnapshot.blockedDomainCount + statsSnapshot.thirdPartyDomainCount} domains, ${statsSnapshot.cosmeticRuleCount} cosmetic)",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        filterUpdateNotice?.let { msg ->
                            Text(msg, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    OutlinedButton(
                        enabled = !isUpdatingFilters,
                        onClick = {
                            isUpdatingFilters = true
                            filterUpdateNotice = "Updating lists…"
                            scope.launch {
                                val res = com.mangatranslator.app.webview.AdBlocker.engine.updateFilterListsFromWeb(context)
                                isUpdatingFilters = false
                                filterUpdateNotice = res.fold(
                                    onSuccess = { st ->
                                        filterRefreshTrigger++
                                        "Updated: ${st.totalRules} active rules"
                                    },
                                    onFailure = { e -> "Update failed: ${e.message ?: "network error"}" }
                                )
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text(if (isUpdatingFilters) "Updating…" else "Update Lists", fontSize = 11.sp)
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                SwitchRow(
                    title = "Emoji Progress Indicator",
                    subtitle = "Display a small stage emoji ring near the reader edge instead of the top progress bar",
                    checked = emojiProgressEnabled,
                    onCheckedChange = {
                        emojiProgressEnabled = it
                        triggerAutoSave()
                    }
                )
                if (emojiProgressEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = emojiProgressSide == ProgressEdge.LEFT,
                            onClick = {
                                emojiProgressSide = ProgressEdge.LEFT
                                triggerAutoSave()
                            },
                            label = { Text("Left Edge", fontSize = 12.sp) }
                        )
                        FilterChip(
                            selected = emojiProgressSide == ProgressEdge.RIGHT,
                            onClick = {
                                emojiProgressSide = ProgressEdge.RIGHT
                                triggerAutoSave()
                            },
                            label = { Text("Right Edge", fontSize = 12.sp) }
                        )
                    }
                }
                SwitchRow(
                    title = "Show Processing Diagnostics Panel",
                    subtitle = "Adds an optional expandable card after translation with timing, region count, and model telemetry",
                    checked = advancedDiagnosticsEnabled,
                    onCheckedChange = {
                        advancedDiagnosticsEnabled = it
                        triggerAutoSave()
                    }
                )
            }
        }

        item(key = "footer_actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showLicenses = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Licenses", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { showClearConfirm = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Clear Library", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    if (showLicenses) {
        OpenSourceLicensesDialog(onDismiss = { showLicenses = false })
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear Entire Library?") },
            text = { Text("This permanently deletes all saved translated pages, chapters, and cached results from device storage.") },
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

@Composable
private fun CollapsibleSettingsCard(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (!expanded && summary.isNotBlank()) {
                        Text(
                            text = summary,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = content
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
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
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(result.data, style = MaterialTheme.typography.bodySmall)
            }
        }
        is NetworkResult.Error -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp))
                Text(result.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
        is NetworkResult.Loading -> {}
    }
}
