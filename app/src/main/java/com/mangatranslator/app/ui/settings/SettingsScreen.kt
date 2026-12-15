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
import com.mangatranslator.app.domain.model.ProcessingMode
import com.mangatranslator.app.domain.model.ProgressEdge
import com.mangatranslator.app.domain.model.ReadingDirectionMode
import com.mangatranslator.app.domain.model.SfxTranslationMode
import com.mangatranslator.app.domain.model.SmartScrollMode
import com.mangatranslator.app.domain.model.SourceLanguage
import com.mangatranslator.app.domain.model.ThinkingDepth
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.domain.model.TranslationQualityMode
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
    var apiKey by remember { mutableStateOf(config.apiKey) }
    var modelName by remember { mutableStateOf(config.modelName) }
    var isKeyVisible by remember { mutableStateOf(false) }

    var qualityMode by remember { mutableStateOf(config.qualityMode) }
    var thinkingDepth by remember { mutableStateOf(config.thinkingDepth) }

    var enableOnnxAccel by remember { mutableStateOf(config.enableOnnxHardwareAccel) }
    var confThreshold by remember { mutableStateOf(config.detectionConfidenceThreshold) }
    var multimodalFallback by remember { mutableStateOf(config.multimodalFallbackWhenEmpty) }
    var enableCache by remember { mutableStateOf(config.enableTranslationCache) }

    var isMatureUncensored by remember { mutableStateOf(config.isMatureUncensored) }
    var preserveHonorifics by remember { mutableStateOf(config.preserveHonorifics) }
    var sfxMode by remember { mutableStateOf(config.sfxTranslationMode) }
    var genreTone by remember { mutableStateOf(config.genreTone) }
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
    var lastSyncedConfig by remember { mutableStateOf(config) }

    LaunchedEffect(config) {
        if (config != lastSyncedConfig) {
            processingMode = config.processingMode
            sourceLanguage = config.sourceLanguage
            readingDirection = config.readingDirectionMode
            selectedProvider = config.provider
            apiKey = config.apiKey
            modelName = config.modelName
            qualityMode = config.qualityMode
            thinkingDepth = config.thinkingDepth
            enableOnnxAccel = config.enableOnnxHardwareAccel
            confThreshold = config.detectionConfidenceThreshold
            multimodalFallback = config.multimodalFallbackWhenEmpty
            enableCache = config.enableTranslationCache
            isMatureUncensored = config.isMatureUncensored
            preserveHonorifics = config.preserveHonorifics
            sfxMode = config.sfxTranslationMode
            genreTone = config.genreTone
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
            lastSyncedConfig = config
        }
    }

    // Collapsible accordion state (keeps first load lightweight & uncluttered)
    var expandProviderSection by remember { mutableStateOf(true) }
    var expandAdBlockSection by remember { mutableStateOf(false) }
    var expandStyleSection by remember { mutableStateOf(false) }
    var expandSourceSection by remember { mutableStateOf(false) }
    var expandInterfaceSection by remember { mutableStateOf(false) }
    var expandPrivacySection by remember { mutableStateOf(false) }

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

    fun buildCurrentConfig() = config.copy(
        processingMode = processingMode,
        sourceLanguage = sourceLanguage,
        readingDirectionMode = readingDirection,
        targetLanguage = targetLanguage,
        hindiStyle = hindiStyle,
        provider = selectedProvider,
        apiKey = apiKey,
        modelName = modelName.trim().ifBlank { selectedProvider.defaultModel() },
        qualityMode = effectiveQualityMode,
        thinkingDepth = thinkingDepth,
        enableOnnxHardwareAccel = enableOnnxAccel,
        detectionConfidenceThreshold = confThreshold,
        multimodalFallbackWhenEmpty = multimodalFallback,
        enableTranslationCache = enableCache,
        isMatureUncensored = isMatureUncensored,
        preserveHonorifics = preserveHonorifics,
        translateSfx = sfxMode != SfxTranslationMode.OFF,
        sfxTranslationMode = sfxMode,
        genreTone = genreTone,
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
        appThemeMode = appThemeMode
    )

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

    // Debounced auto-save for text inputs so typing never lags and changes never get lost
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

        // 1. Primary AI Provider, Mode & Target Language (Expanded by default)
        item(key = "provider_mode") {
            val modeSummary = if (processingMode == ProcessingMode.MOBILE_HYBRID) {
                "${selectedProvider.displayName} · $modelName · $targetLanguage"
            } else {
                "PC GPU ($selfDetector) · $targetLanguage"
            }
            CollapsibleSettingsCard(
                title = "AI Engine, Language & Backend",
                summary = modeSummary,
                expanded = expandProviderSection,
                onToggle = { expandProviderSection = !expandProviderSection }
            ) {
                Text("Target Language", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("English", "Hindi").forEach { lang ->
                        FilterChip(
                            selected = targetLanguage == lang,
                            onClick = {
                                targetLanguage = lang
                                triggerAutoSave()
                            },
                            label = { Text(lang, fontSize = 12.sp) }
                        )
                    }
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
                    Text(
                        text = if (hindiStyle == "colloquial") {
                            "Conversational Hindi preserving slang, insults, profanity, and natural Hinglish where fitting."
                        } else {
                            "Grammatically natural everyday Hindi in Devanagari without overly difficult Sanskritized terms."
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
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
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text("AI Translation Provider & Model", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ApiProvider.entries.forEach { provider ->
                            FilterChip(
                                selected = selectedProvider == provider,
                                onClick = {
                                    selectedProvider = provider
                                    modelName = provider.defaultModel()
                                    apiTestResult = null
                                    triggerAutoSave()
                                },
                                label = {
                                    Text(
                                        text = if (provider.hasFreeTier) "${provider.displayName} ★" else provider.displayName,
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

                    OutlinedTextField(
                        value = modelName,
                        onValueChange = { modelName = it },
                        label = { Text("Active Model ID") },
                        supportingText = { Text(selectedModelSpec.note, fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedButton(
                        onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(selectedProvider.portalUrl)))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Get ${selectedProvider.displayName} API Key")
                    }

                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it.trim(); apiTestResult = null },
                        label = { Text("${selectedProvider.displayName} API Key") },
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

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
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
                                    text = if (!enabled) {
                                        "Unavailable for $modelName (requires Gemini 2.5/3.x/4 or DeepSeek Reasoner)"
                                    } else {
                                        mode.subtitle
                                    },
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
                    Text(
                        "Connects to PC running: python -m manga_translator local -v --mode api --host 0.0.0.0 --port 5003 --use-gpu",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it; serverTestResult = null },
                        label = { Text("Server URL (LAN IP or HTTPS)") },
                        placeholder = { Text("http://192.168.1.100:5003") },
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
            }
        }

        // 2. Ad & Popup Blocking (Browser Shield)
        item(key = "adblock") {
            val adSummary = if (!adBlockEnabled) {
                "Disabled for in-app browser"
            } else if (popupBlockStrict) {
                "ON · Strict Popup & Redirect Protection"
            } else {
                "ON · Standard Ad Blocking"
            }
            CollapsibleSettingsCard(
                title = "Ad & Popup Blocking",
                summary = adSummary,
                expanded = expandAdBlockSection,
                onToggle = { expandAdBlockSection = !expandAdBlockSection }
            ) {
                SwitchRow(
                    title = "Ad & Popup Blocking",
                    subtitle = "Block common ads, trackers, and overlays inside the app's built-in browser while preserving manga images",
                    checked = adBlockEnabled,
                    onCheckedChange = {
                        adBlockEnabled = it
                        triggerAutoSave()
                    }
                )
                if (adBlockEnabled) {
                    SwitchRow(
                        title = "Strict Popup Protection",
                        subtitle = "Block unsolicited popups, new tabs, notification prompts, deceptive downloads, and external redirects",
                        checked = popupBlockStrict,
                        onCheckedChange = {
                            popupBlockStrict = it
                            triggerAutoSave()
                        }
                    )
                    OutlinedTextField(
                        value = adBlockAllowlist,
                        onValueChange = { adBlockAllowlist = it },
                        label = { Text("Custom Website Allowlist (Optional)") },
                        placeholder = { Text("e.g. example.com, mangadex.org") },
                        supportingText = { Text("Comma-separated domains where ad blocking is disabled", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    var filterRefreshTrigger by remember { mutableIntStateOf(0) }
                    val statsSnapshot by produceState(
                        initialValue = com.mangatranslator.app.webview.AdBlocker.getStats(),
                        key1 = expandAdBlockSection,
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
                            Text(
                                text = "Content Shield Filter Engine",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "${statsSnapshot.totalRules} active rules (${statsSnapshot.blockedDomainCount + statsSnapshot.thirdPartyDomainCount} domains, ${statsSnapshot.cosmeticRuleCount} cosmetic)",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Optional update downloads community lists (CC BY-SA / GPLv3, easylist.to)",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            filterUpdateNotice?.let { msg ->
                                Text(
                                    text = msg,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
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
                }
            }
        }

        // 3. Typography, Tone, SFX & Glossary
        item(key = "style_glossary") {
            CollapsibleSettingsCard(
                title = "Comic Font, Style, SFX & Glossary",
                summary = "${comicFontStyle.label} · $genreTone · SFX: ${sfxMode.label}",
                expanded = expandStyleSection,
                onToggle = { expandStyleSection = !expandStyleSection }
            ) {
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
                    title = "All-Caps English Lettering",
                    subtitle = "Classic uppercase comic dialogue for English (Hindi & CJK always keep natural casing)",
                    checked = allCapsEnglish,
                    onCheckedChange = {
                        allCapsEnglish = it
                        triggerAutoSave()
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                SwitchRow(
                    title = "Faithful Direct Dialogue",
                    subtitle = "Translate strong idioms and rough dialogue without softening tone",
                    checked = isMatureUncensored,
                    onCheckedChange = {
                        isMatureUncensored = it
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

                Text("Genre Tone", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("Scanlation Natural", "Action Shonen", "Seinen Dark", "Romance").forEach { tone ->
                        FilterChip(
                            selected = genreTone == tone,
                            onClick = {
                                genreTone = tone
                                triggerAutoSave()
                            },
                            label = { Text(tone, fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = storyContextHint,
                    onValueChange = { storyContextHint = it },
                    label = { Text("Story Context (Optional)") },
                    placeholder = { Text("e.g. Dark fantasy; MC is a stoic hunter") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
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
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 4. Source Language, Reading Direction, ONNX Detector & Cache
        item(key = "source_detector") {
            CollapsibleSettingsCard(
                title = "Source Script, Reading Order & Detector",
                summary = "${sourceLanguage.label} · ${readingDirection.label}",
                expanded = expandSourceSection,
                onToggle = { expandSourceSection = !expandSourceSection }
            ) {
                Text("Source Language", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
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
                    title = "Hardware Acceleration (NNAPI / XNNPACK)",
                    subtitle = "Speeds up INT8 comic text detector on supported NPUs",
                    checked = enableOnnxAccel,
                    onCheckedChange = {
                        enableOnnxAccel = it
                        triggerAutoSave()
                    }
                )
                SwitchRow(
                    title = "Vision Fallback When Local Finds 0 Regions",
                    subtitle = if (selectedModelSpec.supportsVision) {
                        "Falls back to multimodal API on extreme hand-lettered art"
                    } else {
                        "Note: $modelName is text-only; Vision fallback requires Google Gemini"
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
            }
        }

        // 5. Reader Interface, Smart Scrolling & Advanced Diagnostics
        item(key = "interface_diag") {
            val uiSummary = buildString {
                append("${appThemeMode.label} Theme")
                append(" · ")
                append(if (smartScrollEnabled) "Smart Scroll (${smartScrollMode.label})" else "Original Site Scroll")
                append(" · ")
                append(if (emojiProgressEnabled) "Emoji Ring" else "Top Progress")
                if (advancedDiagnosticsEnabled) append(" · Diagnostics")
            }
            CollapsibleSettingsCard(
                title = "Reader Interface, Theme & Diagnostics",
                summary = uiSummary,
                expanded = expandInterfaceSection,
                onToggle = { expandInterfaceSection = !expandInterfaceSection }
            ) {
                Text(
                    text = "App Theme",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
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
                    text = "System tracks Android Dark Mode automatically; Dark uses pure OLED black (#000000) behind comic pages.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                SwitchRow(
                    title = "Smart Comic Scrolling (WebView)",
                    subtitle = "Optional enhanced Webtoon vertical continuous scrolling or Horizontal manga swipe on comic pages. OFF preserves original website layout.",
                    checked = smartScrollEnabled,
                    onCheckedChange = {
                        smartScrollEnabled = it
                        triggerAutoSave()
                    }
                )
                if (smartScrollEnabled) {
                    Text(
                        text = "Scrolling Layout Mode",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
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
                    Text(
                        text = smartScrollMode.subtitle,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                SwitchRow(
                    title = "Emoji Progress Indicator",
                    subtitle = "Display a small circular stage emoji ring near the reader edge instead of the top progress bar",
                    checked = emojiProgressEnabled,
                    onCheckedChange = {
                        emojiProgressEnabled = it
                        triggerAutoSave()
                    }
                )
                if (emojiProgressEnabled) {
                    Text(
                        text = "Indicator Edge Position",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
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
                    Text(
                        text = "\uD83D\uDD0D Detection · \uD83D\uDCDD OCR · \uD83C\uDF10 Translation · \uD83E\uDDF9 Restoration · \u2728\uFE0F Rendering",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                SwitchRow(
                    title = "Show Processing Diagnostics Panel",
                    subtitle = "Adds an optional expandable card after translation with detection, OCR, AI timing, region count, model, and resolution telemetry",
                    checked = advancedDiagnosticsEnabled,
                    onCheckedChange = {
                        advancedDiagnosticsEnabled = it
                        triggerAutoSave()
                    }
                )
            }
        }

        // 6. Privacy — RAM-Only Incognito Mode
        item(key = "privacy") {
            CollapsibleSettingsCard(
                title = "Privacy (Incognito Mode)",
                summary = if (incognitoMode) "ACTIVE — Memory only, zero new history" else "OFF — History & cache saved locally",
                expanded = expandPrivacySection,
                onToggle = { expandPrivacySection = !expandPrivacySection }
            ) {
                SwitchRow(
                    title = "RAM-Only Incognito Mode",
                    subtitle = "Process imported images and translations in memory without saving new history, thumbnails, or cache to disk. Existing saved history is kept untouched. Note: External AI providers still receive data over HTTPS, and system WebView/clipboard manage their own buffers.",
                    checked = incognitoMode,
                    onCheckedChange = {
                        incognitoMode = it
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
        }

        item(key = "save_explicit") {
            Button(
                onClick = {
                    val snap = buildCurrentConfig()
                    lastSyncedConfig = snap
                    onSaveConfig(snap)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save Settings Now", fontWeight = FontWeight.Bold)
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
