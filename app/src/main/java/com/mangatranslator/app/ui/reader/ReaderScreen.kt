package com.mangatranslator.app.ui.reader

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.mangatranslator.app.R
import com.mangatranslator.app.core.AppConstants
import com.mangatranslator.app.data.local.LibraryGrouper
import com.mangatranslator.app.data.local.LibrarySeriesGroup
import com.mangatranslator.app.data.local.SavedBatchCheckpoint
import com.mangatranslator.app.data.local.TranslationHistoryEntity
import com.mangatranslator.app.data.security.SavedBookmark
import com.mangatranslator.app.domain.engine.ProviderRegistry
import com.mangatranslator.app.domain.model.AppThemeMode
import com.mangatranslator.app.domain.model.DomSyncStatus
import com.mangatranslator.app.domain.model.OmnibarSearchEngine
import com.mangatranslator.app.domain.model.PipelineMetrics
import com.mangatranslator.app.domain.model.ProcessingMode
import com.mangatranslator.app.domain.model.ProgressEdge
import com.mangatranslator.app.domain.model.ReadingDirectionMode
import com.mangatranslator.app.domain.model.SmartScrollMode
import com.mangatranslator.app.domain.model.SourceLanguage
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.domain.model.TranslationTone
import com.mangatranslator.app.ui.editor.RegionEditorScreen
import com.mangatranslator.app.ui.history.HistoryScreen
import com.mangatranslator.app.ui.settings.ApiKeySetupDialog
import com.mangatranslator.app.ui.settings.SettingsScreen
import com.mangatranslator.app.ui.theme.AnnaTheme
import com.mangatranslator.app.webview.AdBlocker
import com.mangatranslator.app.webview.MangaJsBridge
import com.mangatranslator.app.webview.MangaWebViewClient

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    if (!uiState.settingsReady) return
    val activeDocPageIndex = uiState.activeDocPageIndex
    val historyItems by viewModel.historyItems.collectAsState()
    val libraryGroups by viewModel.libraryGroups.collectAsState()

    // Extract stable sub-values to prevent unnecessary recompositions in child composables.
    // When batch progress updates change `isTranslating` or `progressStage`, only the reader
    // tab's progress indicator recomposes - the bottom bar, settings tab, and library tab
    // read these stable values and skip recomposition when they haven't changed.
    val activeTab = uiState.activeTab
    val config = uiState.config

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var webViewClientRef by remember { mutableStateOf<MangaWebViewClient?>(null) }
    var viewportCheckRunnable by remember { mutableStateOf<Runnable?>(null) }
    val supportsProfiles = remember {
        androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.MULTI_PROFILE)
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.MULTI_PROFILE)) {
            val profiles = androidx.webkit.ProfileStore.getInstance()
            profiles.allProfileNames.filter { it.startsWith("anna_private_") }.forEach { name ->
                // A loaded profile can only be removed after process restart.
                runCatching { profiles.deleteProfile(name) }
            }
        }
        onDispose {
            webViewRef?.let { browser ->
                viewportCheckRunnable?.let { browser.removeCallbacks(it) }
                (browser.parent as? ViewGroup)?.removeView(browser)
                browser.stopLoading()
                browser.destroy()
            }
            viewportCheckRunnable = null
        }
    }
    var mobileDefaultUa by remember { mutableStateOf<String?>(null) }
    var factoryInitialLoadedUrl by remember { mutableStateOf<String?>(null) }
    var showQuickControls by remember { mutableStateOf(false) }
    var pendingPrivateModeChange by remember { mutableStateOf<Boolean?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            viewModel.loadLocalOrSharedImage(uri, "Imported Comic Page")
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.openDocumentUri(uri)
        }
    }

    val createDocPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { destUri ->
        if (destUri != null) {
            viewModel.exportActiveDocumentToPdf(destUri)
        }
    }

    var pendingExport by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pendingExport?.invoke()
        else android.widget.Toast.makeText(context, "Storage permission is needed to save to Pictures.", android.widget.Toast.LENGTH_SHORT).show()
        pendingExport = null
    }
    fun exportPng(action: () -> Unit) {
        val write = android.Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (android.os.Build.VERSION.SDK_INT < 29 && context.checkSelfPermission(write) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingExport = action
            permission.launch(write)
        } else action()
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    LaunchedEffect(uiState.pendingShareIntent) {
        uiState.pendingShareIntent?.let { shareIntent ->
            viewModel.consumePendingShareIntent()
            runCatching {
                context.startActivity(Intent.createChooser(shareIntent, "Share Translated Comic"))
            }
        }
    }

    // Execute explicit browser navigation commands (URL Go, Refresh, Back, Forward)
    LaunchedEffect(uiState.pendingWebCommand, webViewRef) {
        val cmd = uiState.pendingWebCommand ?: return@LaunchedEffect
        val wv = webViewRef ?: return@LaunchedEffect
        viewModel.consumeWebNavigationCommand(cmd.nonce)
        when (cmd.action) {
            WebNavAction.LOAD_URL -> cmd.url?.let {
                webViewClientRef?.markExplicitUserNavigation(it)
                if (factoryInitialLoadedUrl == it) {
                    factoryInitialLoadedUrl = null
                } else if (wv.url != it) {
                    wv.loadUrl(it)
                } else {
                    wv.reload()
                }
            }
            WebNavAction.RELOAD -> wv.reload()
            WebNavAction.BACK -> if (wv.canGoBack()) wv.goBack()
            WebNavAction.FORWARD -> if (wv.canGoForward()) wv.goForward()
        }
    }

    LaunchedEffect(uiState.isDesktopMode, webViewRef, mobileDefaultUa) {
        val wv = webViewRef ?: return@LaunchedEffect
        val baseMobile = mobileDefaultUa ?: return@LaunchedEffect
        val targetUa = if (uiState.isDesktopMode) MangaWebViewClient.DESKTOP_USER_AGENT else baseMobile
        if (wv.settings.userAgentString != targetUa) {
            wv.settings.userAgentString = targetUa
            viewModel.setUserAgent(targetUa)
            if (uiState.currentUrl != null) {
                wv.reload()
            }
        }
    }

    // Reactive DOM sync: automatically applies completed translations to the live WebView DOM
    // even if translation finished while viewing Library or Settings.
    LaunchedEffect(activeTab, uiState.standaloneOriginalBitmap, uiState.detectedImages, webViewRef, webViewClientRef) {
        if (activeTab != AppTab.READER || uiState.standaloneOriginalBitmap != null) return@LaunchedEffect
        val wv = webViewRef ?: return@LaunchedEffect
        val client = webViewClientRef ?: return@LaunchedEffect
        uiState.detectedImages.forEach { target ->
            val output = target.outputState
            if (target.isTranslated && output != null && output.domSyncStatus == DomSyncStatus.PENDING) {
                val uri = output.renderedDataUri.ifBlank {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            "data:image/png;base64," + android.util.Base64.encodeToString(
                                java.io.File(output.renderedFilePath).readBytes(), android.util.Base64.NO_WRAP
                            )
                        }.getOrDefault("")
                    }
                }
                if (uri.isBlank()) {
                    viewModel.markDomSyncResult(target.id, target.sourceState.version, false, "Missing page")
                    return@forEach
                }
                client.replaceImageInDom(
                    webView = wv,
                    imageId = target.id,
                    dataUri = uri,
                    fallbackOriginalSrc = target.originalSrc
                ) { success, reason ->
                    viewModel.markDomSyncResult(target.id, target.sourceState.version, success, reason)
                }
            }
        }
    }

    // Restore original untranslated images in the live WebView DOM on target language switch
    // (explicit non-toggling restore using dataset.originalSrc).
    LaunchedEffect(activeTab, uiState.currentUrl, uiState.pendingWebOriginalRestoreIds, webViewRef) {
        val ids = uiState.pendingWebOriginalRestoreIds
        if (ids.isEmpty()) return@LaunchedEffect
        if (uiState.currentUrl == null) {
            viewModel.consumeWebOriginalRestoreIds(ids)
            return@LaunchedEffect
        }
        if (activeTab != AppTab.READER) return@LaunchedEffect
        val wv = webViewRef ?: return@LaunchedEffect
        val fallbackMap = uiState.detectedImages.associate { it.id to it.originalSrc }
        val payload = org.json.JSONArray().apply {
            ids.forEach { id ->
                put(
                    org.json.JSONObject().apply {
                        put("id", id)
                        put("orig", fallbackMap[id].orEmpty())
                    }
                )
            }
        }.toString()
        val js = """
            (function(items){
                if(!Array.isArray(items)) return 'NOOP';
                var count = 0;
                for(var i=0;i<items.length;i++){
                    var item = items[i];
                    var id = item.id || '';
                    var fallback = item.orig || '';
                    var el = document.querySelector('[data-manga-id="' + id.replace(/"/g, '\\"') + '"]');
                    if(!el && fallback){
                        var imgs = document.querySelectorAll('img');
                        for(var j=0;j<imgs.length;j++){
                            var c = imgs[j];
                            if(c.dataset && (c.dataset.originalSrc===fallback || c.dataset.mangaTransferableSrc===fallback || c.dataset.mangaLastBestSrc===fallback)){
                                el = c; break;
                            }
                        }
                    }
                    if(!el) continue;
                    if(el.tagName==='CANVAS' || (el.dataset && el.dataset.mangaIsCanvas==='1')){
                        var origCanvas = (el.dataset && el.dataset.originalSrc) || '';
                        if(origCanvas){
                            (function(canvasEl, srcUrl){
                                var tmp = new Image();
                                tmp.onload = function(){
                                    var ctx = canvasEl.getContext('2d');
                                    if(ctx){ ctx.clearRect(0,0,canvasEl.width,canvasEl.height); ctx.drawImage(tmp,0,0,canvasEl.width,canvasEl.height); }
                                };
                                tmp.src = srcUrl;
                            })(el, origCanvas);
                            if(el.dataset){ el.dataset.mangaTranslated = '0'; }
                            count++;
                        }
                        continue;
                    }
                    var orig = (el.dataset && el.dataset.originalSrc) || fallback || '';
                    if(orig){
                        el.onload = null;
                        el.onerror = null;
                        if(el.src !== orig){ el.src = orig; }
                        if(el.dataset){ el.dataset.mangaTranslated = '0'; }
                        if(el.parentElement && el.parentElement.tagName==='PICTURE'){
                            el.parentElement.querySelectorAll('source').forEach(function(s){
                                var saved = s.getAttribute('data-manga-orig-srcset');
                                if(saved){ s.setAttribute('srcset', saved); }
                            });
                        }
                        count++;
                    }
                }
                return String(count);
            })($payload);
        """.trimIndent()
        wv.evaluateJavascript(js) {
            viewModel.consumeWebOriginalRestoreIds(ids)
        }
    }

    // Seed current viewport image ID when Translate Ahead is turned on or chapter images arrive
    LaunchedEffect(activeTab, uiState.standaloneOriginalBitmap, uiState.translateAheadEnabled, uiState.detectedImages.size, webViewRef, webViewClientRef) {
        if (activeTab != AppTab.READER || uiState.standaloneOriginalBitmap != null || uiState.detectedImages.isEmpty()) {
            return@LaunchedEffect
        }
        val wv = webViewRef ?: return@LaunchedEffect
        val client = webViewClientRef ?: return@LaunchedEffect
        client.getCurrentViewportImageId(wv) { visibleId ->
            if (!visibleId.isNullOrBlank()) {
                viewModel.onViewportWebImageChanged(visibleId)
            }
        }
    }

    // Dispose WebView cleanly ONLY when browser session is explicitly closed
    LaunchedEffect(uiState.currentUrl == null) {
        if (uiState.currentUrl == null) {
            webViewRef?.let { wv ->
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.stopLoading()
                wv.destroy()
            }
            webViewRef = null
            webViewClientRef = null
            factoryInitialLoadedUrl = null
        }
    }

    // Standard Android Back / gesture navigation inside in-app browser and modals
    val handleCustomBack = uiState.editorSession == null && (
        uiState.libraryReaderSession != null ||
            uiState.isWebGalleryOpen ||
            uiState.isDocumentGalleryOpen ||
            uiState.isQuickSetupOpen ||
            activeTab != AppTab.READER ||
            uiState.standaloneOriginalBitmap != null ||
            uiState.currentUrl != null
        )
    BackHandler(enabled = handleCustomBack) {
        when {
            uiState.libraryReaderSession != null -> viewModel.closeLibraryReader()
            uiState.isWebGalleryOpen -> viewModel.closeWebGallery()
            uiState.isDocumentGalleryOpen -> viewModel.closeDocumentGallery()
            uiState.isQuickSetupOpen -> viewModel.closeQuickSetup()
            activeTab != AppTab.READER -> viewModel.selectTab(AppTab.READER)
            uiState.standaloneOriginalBitmap != null -> viewModel.exitStandaloneImageMode()
            uiState.currentUrl != null -> {
                val wv = webViewRef
                if (wv != null && wv.canGoBack()) {
                    wv.goBack()
                } else {
                    viewModel.exitReaderToEmptyState()
                }
            }
        }
    }

    // Full-screen interactive Region Editor modal when active
    uiState.editorSession?.let { session ->
        RegionEditorScreen(
            title = session.title,
            originalBitmap = session.originalBitmap,
            previewBitmap = session.previewBitmap,
            regions = session.regions,
            reTranslatingRegionId = session.reTranslatingRegionId,
            onBack = { viewModel.closeEditor() },
            onReTranslateRegion = { regionId, currentRegions ->
                    viewModel.reTranslateEditorRegion(regionId, currentRegions)
            },
            onRunOcrForBox = { box2d -> viewModel.runOcrOnEditorRegion(box2d) },
            onRegionsUpdated = { updatedRegions ->
                    viewModel.applyRegionEdits(updatedRegions)
            },
            onExportPng = { exportPng { viewModel.exportCurrentOrHistory() } },
            onSharePng = { viewModel.shareCurrentOrHistory() }
        )
        return
    }

    val hasActiveContent = uiState.standaloneOriginalBitmap != null || uiState.currentUrl != null
    val hasTranslated = (uiState.standaloneTranslatedBitmap != null) ||
        uiState.detectedImages.any { it.isTranslated }
    val batchState = uiState.batchState
    val isBatchBusy = batchState.isRunningOrPaused
    val density = LocalDensity.current
    val readerCanvasColor = AnnaTheme.colors.readerCanvas

    var readerBarsVisible by remember { mutableStateOf(true) }
    var isUrlFocused by remember { mutableStateOf(false) }
    var bottomNavOnlyHeightPx by remember { mutableIntStateOf(0) }
    var bottomNavTotalHeightPx by remember { mutableIntStateOf(0) }
    var bottomToolsHeightPx by remember { mutableIntStateOf(0) }

    LaunchedEffect(activeTab, uiState.currentUrl, uiState.standaloneOriginalBitmap) {
        readerBarsVisible = true
        isUrlFocused = false
    }

    val failedSyncTarget = uiState.detectedImages.firstOrNull {
        it.isTranslated && it.outputState?.domSyncStatus == DomSyncStatus.FAILED
    }
    val showBatchControls = (batchState.totalCount > 1 && batchState.status != BatchStatus.IDLE) ||
        batchState.status == BatchStatus.PAUSED ||
        batchState.failedCount > 0 ||
        (batchState.status == BatchStatus.CANCELLED && batchState.remainingCount > 0)

    val barsShown = when {
        activeTab != AppTab.READER || !hasActiveContent -> true
        isUrlFocused || uiState.isWebLoading || showBatchControls || failedSyncTarget != null || isBatchBusy -> true
        else -> readerBarsVisible
    }
    val barsAnimState = animateFloatAsState(
        targetValue = if (barsShown) 1f else 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "reader_chrome_anim"
    )
    val barHideScrollPx = remember(density) { with(density) { 48.dp.toPx().roundToInt() } }
    val barShowScrollPx = remember(density) { with(density) { 40.dp.toPx().roundToInt() } }
    val barTopRevealPx = remember(density) { with(density) { 16.dp.toPx().roundToInt() } }

    val bottomDockClearanceCssPx = remember(density, bottomNavTotalHeightPx, bottomToolsHeightPx, hasActiveContent) {
        if (!hasActiveContent) {
            0
        } else {
            val navDp = with(density) {
                val measured = bottomNavTotalHeightPx + bottomToolsHeightPx
                if (measured > 0) measured.toDp().value.roundToInt() else 68
            }
            (navDp + 76).coerceIn(136, 260)
        }
    }

    LaunchedEffect(
        webViewRef,
        webViewClientRef,
        config.adBlockEnabled,
        config.popupBlockStrict,
        config.adBlockAllowlist
    ) {
        webViewClientRef?.updateAdBlockConfig(
            enabled = config.adBlockEnabled,
            strictPopups = config.popupBlockStrict,
            allowlistRaw = config.adBlockAllowlist,
            webView = webViewRef
        )
    }

    LaunchedEffect(
        webViewRef,
        webViewClientRef,
        bottomDockClearanceCssPx,
        uiState.standaloneOriginalBitmap
    ) {
        if (uiState.standaloneOriginalBitmap != null) return@LaunchedEffect
        webViewClientRef?.updateBottomClearance(webViewRef, bottomDockClearanceCssPx)
    }

    LaunchedEffect(
        webViewRef,
        webViewClientRef,
        config.smartScrollEnabled,
        config.smartScrollMode,
        config.readingDirectionMode
    ) {
        val wv = webViewRef ?: return@LaunchedEffect
        webViewClientRef?.updateSmartScrollConfig(
            webView = wv,
            enabled = config.smartScrollEnabled,
            mode = config.smartScrollMode,
            readingDir = config.readingDirectionMode
        )
    }

    LaunchedEffect(webViewRef, readerCanvasColor) {
        webViewRef?.setBackgroundColor(readerCanvasColor.toArgb())
    }

    val launchDocumentPicker = {
        documentPickerLauncher.launch(
            arrayOf(
                "application/pdf",
                "application/zip",
                "application/x-cbz",
                "application/vnd.comicbook+zip",
                "application/octet-stream"
            )
        )
    }

    val activeModelSummary = remember(config.incognitoMode, config.processingMode, config.provider, config.modelName, config.selfHostedDetector) {
        buildString {
            if (config.incognitoMode) append("Incognito · ")
            if (config.processingMode == ProcessingMode.MOBILE_HYBRID) {
                append(config.modelName)
            } else {
                append("GPU · ${config.selfHostedDetector}")
            }
        }
    }

    val activeModelDisplayLabel = remember(config.incognitoMode, config.processingMode, config.provider, config.modelName, config.selfHostedDetector) {
        val base = if (config.processingMode == ProcessingMode.MOBILE_HYBRID) {
            ProviderRegistry.resolveModelSpec(config.provider, config.modelName).displayName
        } else {
            "PC GPU · ${config.selfHostedDetector}"
        }
        if (config.incognitoMode) "Private · $base" else base
    }

    val isDarkActive = AnnaTheme.colors.isDark
    val onQuickToggleTheme: () -> Unit = {
        val nextTheme = if (isDarkActive) AppThemeMode.LIGHT else AppThemeMode.DARK
        viewModel.updateConfig(config.copy(appThemeMode = nextTheme), showMessage = false)
    }

    val bottomNavReservedDp = with(density) {
        if (bottomNavTotalHeightPx > 0) bottomNavTotalHeightPx.toDp() else 64.dp
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        when (activeTab) {
            AppTab.READER -> {
                if (!hasActiveContent) {
                    // Minimalist Home Screen (quiet top bar + centered wordmark, pill URL, 3 tiles)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .padding(bottom = bottomNavReservedDp)
                    ) {
                        HomeTopBar(
                            modelSummary = activeModelSummary,
                            isIncognito = config.incognitoMode,
                            isDarkTheme = isDarkActive,
                            onToggleTheme = onQuickToggleTheme,
                            onOpenQuickControls = { showQuickControls = true }
                        )

                        uiState.recoverableCheckpoint?.let { cp ->
                            if (!isBatchBusy) {
                                RecoverableBatchBanner(
                                    checkpoint = cp,
                                    onResume = { viewModel.resumeRecoverableBatch() },
                                    onDismiss = { viewModel.dismissRecoverableBatch() }
                                )
                            }
                        }

                        uiState.pendingDeepSeekFallback?.let { dsFallback ->
                            if (!uiState.isTranslating) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Gemini safety filter blocked this page. Retry with DeepSeek?",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            TextButton(
                                                onClick = { viewModel.retryWithDeepSeekFallback() },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                                modifier = Modifier.height(28.dp)
                                            ) {
                                                Text("Retry w/ DeepSeek", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                            IconButton(
                                                onClick = { viewModel.dismissDeepSeekFallback() },
                                                modifier = Modifier.size(26.dp)
                                            ) {
                                                Icon(Icons.Default.Close, contentDescription = "Dismiss", modifier = Modifier.size(14.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val homeContinueGroups = remember(libraryGroups) {
                            LibraryGrouper.selectContinueReadingGroups(libraryGroups, limit = 2)
                        }
                        MinimalHomeScreen(
                            addressInput = uiState.addressBarInput,
                            activeDocTitle = uiState.activeDocumentSession?.let { "${it.title} (${it.translatedCount}/${it.totalPages})" },
                            recentGroups = homeContinueGroups,
                            bookmarks = if (config.incognitoMode) emptyList() else uiState.bookmarks,
                            searchEngine = config.omnibarSearchEngine,
                            onAddressChange = { viewModel.updateAddressInput(it) },
                            onOpenBookmark = { url -> viewModel.loadUrl(url) },
                            onRemoveBookmark = { url -> viewModel.removeBookmark(url) },
                            onPickImage = { imagePickerLauncher.launch("image/*") },
                            onPasteImage = { viewModel.pasteImageFromClipboard() },
                            onPickDocument = { launchDocumentPicker() },
                            onResumeOpenDocument = { viewModel.openActiveDocumentGallery() },
                            onLoadSampleManga = { viewModel.loadBundledSampleAsset("samples/sample_manga.png", "Sample Manga Page") },
                            onLoadSampleWebtoon = { viewModel.loadBundledSampleAsset("samples/sample_webtoon.png", "Sample Webtoon Strip") },
                            onOpenRecentGroup = { grp -> viewModel.openLibraryReader(grp, grp.pages.lastIndex) },
                            onOpenUrl = { viewModel.navigateToInputUrl() },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        )
                    }
                } else {
                    // Stacked top chrome + fixed-size WebView viewport so fixed site headers
                    // always sit below the omnibar and scrolling never resizes the WebView.
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(readerCanvasColor)
                            .navigationBarsPadding()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface)
                                .statusBarsPadding()
                        ) {
                            if (uiState.standaloneOriginalBitmap != null) {
                                StandaloneImageTopBar(
                                    title = uiState.standaloneSourceLabel ?: "Comic Page",
                                    onOpenQuickControls = { showQuickControls = true },
                                    onClose = { viewModel.exitStandaloneImageMode() }
                                )
                            } else if (uiState.currentUrl != null) {
                                val activeHost = remember(uiState.currentUrl) {
                                    runCatching { android.net.Uri.parse(uiState.currentUrl).host?.lowercase()?.removePrefix("www.") }.getOrNull().orEmpty()
                                }
                                val allowlistSet = remember(config.adBlockAllowlist) {
                                    AdBlocker.parseAllowlist(config.adBlockAllowlist)
                                }
                                val isSiteShieldActive = config.adBlockEnabled && !AdBlocker.isHostAllowlisted(activeHost, allowlistSet)
                                val isCurrentBookmarked = remember(uiState.currentUrl, uiState.bookmarks) {
                                    val normCur = uiState.currentUrl?.let { LibraryGrouper.normalizeWebChapterUrl(it) }.orEmpty()
                                    normCur.isNotBlank() && uiState.bookmarks.any {
                                        LibraryGrouper.normalizeWebChapterUrl(it.url) == normCur
                                    }
                                }
                                ReaderSlimOmnibar(
                                    value = uiState.addressBarInput,
                                    activeHost = activeHost,
                                    onValueChange = { viewModel.updateAddressInput(it) },
                                    onFocusChanged = { isUrlFocused = it },
                                    onGo = { viewModel.navigateToInputUrl() },
                                    canGoBack = uiState.webCanGoBack,
                                    canGoForward = uiState.webCanGoForward,
                                    isLoading = uiState.isWebLoading,
                                    onBack = { viewModel.navigateWebBack() },
                                    onForward = { viewModel.navigateWebForward() },
                                    onRefresh = { viewModel.refreshActiveWebPage() },
                                    showShield = config.adBlockEnabled && activeHost.isNotBlank(),
                                    isShieldActive = isSiteShieldActive,
                                    blockedCountOnPage = uiState.blockedAdsCountOnPage,
                                    onToggleShield = {
                                        if (activeHost.isNotBlank()) {
                                            viewModel.toggleAdBlockForCurrentSite(activeHost)
                                        }
                                    },
                                    showBookmarkAction = !config.incognitoMode && uiState.currentUrl?.startsWith("http") == true,
                                    isBookmarked = isCurrentBookmarked,
                                    onToggleBookmark = { viewModel.toggleBookmarkCurrentPage() },
                                    isDesktopMode = uiState.isDesktopMode,
                                    onToggleDesktopMode = { viewModel.toggleDesktopMode() },
                                    isDarkTheme = isDarkActive,
                                    onToggleTheme = onQuickToggleTheme,
                                    smartScrollEnabled = config.smartScrollEnabled,
                                    smartScrollMode = config.smartScrollMode,
                                    onUpdateSmartScroll = { enabled, mode ->
                                        viewModel.updateConfig(
                                            config.copy(smartScrollEnabled = enabled, smartScrollMode = mode),
                                            showMessage = false
                                        )
                                    },
                                    isIncognito = config.incognitoMode,
                                    onRequestTogglePrivateMode = { enablePrivate ->
                                        pendingPrivateModeChange = enablePrivate
                                    },
                                    bookmarks = if (config.incognitoMode) emptyList() else uiState.bookmarks,
                                    onOpenBookmark = { url -> viewModel.loadUrl(url) },
                                    onOpenQuickControls = { showQuickControls = true },
                                    onCloseReader = { viewModel.exitReaderToEmptyState() }
                                )
                            }

                            uiState.recoverableCheckpoint?.let { cp ->
                                if (!isBatchBusy) {
                                    RecoverableBatchBanner(
                                        checkpoint = cp,
                                        onResume = { viewModel.resumeRecoverableBatch() },
                                        onDismiss = { viewModel.dismissRecoverableBatch() }
                                    )
                                }
                            }

                            uiState.pendingDeepSeekFallback?.let { dsFallback ->
                                if (!uiState.isTranslating) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "Gemini safety filter blocked this page. Retry with DeepSeek?",
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                TextButton(
                                                    onClick = { viewModel.retryWithDeepSeekFallback() },
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                                    modifier = Modifier.height(28.dp)
                                                ) {
                                                    Text("Retry w/ DeepSeek", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                                }
                                                IconButton(
                                                    onClick = { viewModel.dismissDeepSeekFallback() },
                                                    modifier = Modifier.size(26.dp)
                                                ) {
                                                    Icon(Icons.Default.Close, contentDescription = "Dismiss", modifier = Modifier.size(14.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (failedSyncTarget != null && uiState.standaloneOriginalBitmap == null && !uiState.isTranslating) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f))
                                        .padding(horizontal = 12.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Translation saved, but webpage image could not sync.",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(
                                            onClick = { viewModel.requestRetryDomSync() },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.height(26.dp)
                                        ) {
                                            Text("Retry", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                        TextButton(
                                            onClick = { viewModel.openTranslatedWebImageStandalone(failedSyncTarget.id) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.height(26.dp)
                                        ) {
                                            Text("Open", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }

                            if (showBatchControls && uiState.currentUrl != null && uiState.standaloneOriginalBitmap == null) {
                                BatchControlStrip(
                                    batchState = batchState,
                                    onPause = { viewModel.pauseBatchTranslation() },
                                    onResume = {
                                        viewModel.resumeBatchTranslation { _, _ -> }
                                    },
                                    onStop = { viewModel.stopBatchTranslation() },
                                    onRetryFailed = {
                                        viewModel.retryFailedWebImages { _, _ -> }
                                    }
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .background(readerCanvasColor)
                                .clipToBounds()
                        ) {
                        val standaloneOrig = uiState.standaloneOriginalBitmap
                        val activeUrl = uiState.currentUrl

                        when {
                            standaloneOrig != null -> {
                                val displayBmp = if (uiState.standaloneShowOriginal || uiState.standaloneTranslatedBitmap == null) {
                                    standaloneOrig
                                } else {
                                    uiState.standaloneTranslatedBitmap!!
                                }
                                val cachedImageBitmap = remember(displayBmp) { displayBmp.asImageBitmap() }
                                val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .clickable(
                                            interactionSource = interactionSource,
                                            indication = null
                                        ) { readerBarsVisible = !readerBarsVisible },
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Image(
                                        bitmap = cachedImageBitmap,
                                        contentDescription = uiState.standaloneSourceLabel ?: "Comic Page",
                                        contentScale = ContentScale.FillWidth,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(bottomNavReservedDp + 96.dp))
                                }
                            }

                        activeUrl != null && config.incognitoMode && !supportsProfiles -> {
                            Text("Private browsing requires an updated Android System WebView. You can still open local files.", modifier = Modifier.padding(24.dp))
                        }
                        activeUrl != null -> {
                                AndroidView(
                                    factory = { ctx ->
                                        val existing = webViewRef
                                        if (existing != null) {
                                            (existing.parent as? ViewGroup)?.removeView(existing)
                                            existing.setBackgroundColor(readerCanvasColor.toArgb())
                                            existing
                                        } else {
                                            WebView(ctx).apply {
                                            if (config.incognitoMode && androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.MULTI_PROFILE)) {
                                                androidx.webkit.WebViewCompat.setProfile(this, "anna_private_" + java.util.UUID.randomUUID())
                                            }
                                                layoutParams = ViewGroup.LayoutParams(
                                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                                    ViewGroup.LayoutParams.MATCH_PARENT
                                                )
                                                setBackgroundColor(readerCanvasColor.toArgb())
                                                settings.apply {
                                                    javaScriptEnabled = true
                                                    domStorageEnabled = !config.incognitoMode
                                                    allowFileAccess = false
                                                    allowContentAccess = false
                                                    @Suppress("DEPRECATION")
                                                    allowFileAccessFromFileURLs = false
                                                    @Suppress("DEPRECATION")
                                                    allowUniversalAccessFromFileURLs = false
                                                    loadWithOverviewMode = true
                                                    useWideViewPort = true
                                                    builtInZoomControls = true
                                                    displayZoomControls = false
                                                    setSupportMultipleWindows(true)
                                                    javaScriptCanOpenWindowsAutomatically = false
                                                    cacheMode = if (config.incognitoMode) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
                                                }
                                                val baseUa = settings.userAgentString
                                                if (mobileDefaultUa == null) {
                                                    mobileDefaultUa = baseUa
                                                }
                                                val effectiveUa = if (uiState.isDesktopMode) {
                                                    MangaWebViewClient.DESKTOP_USER_AGENT
                                                } else baseUa
                                                if (settings.userAgentString != effectiveUa) {
                                                    settings.userAgentString = effectiveUa
                                                }
                                                viewModel.setUserAgent(effectiveUa)
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                                                    requestedFrameRate = View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
                                                }

                                                var scrollAccum = 0
                                                var lastBarToggleMs = 0L
                                                val settledViewportRunnable = Runnable {
                                                    val clientNow = webViewClientRef
                                                    if (isAttachedToWindow && clientNow != null) {
                                                        clientNow.getCurrentViewportImageId(this) { visibleId ->
                                                            if (!visibleId.isNullOrBlank()) {
                                                                viewModel.onViewportWebImageChanged(visibleId)
                                                            }
                                                        }
                                                    }
                                                }
                                                viewportCheckRunnable = settledViewportRunnable
                                                setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
                                                    removeCallbacks(settledViewportRunnable)
                                                    postDelayed(settledViewportRunnable, 350L)
                                                    val dy = scrollY - oldScrollY
                                                    if (scrollY <= barTopRevealPx) {
                                                        scrollAccum = 0
                                                        if (!readerBarsVisible) {
                                                            readerBarsVisible = true
                                                            lastBarToggleMs = SystemClock.uptimeMillis()
                                                        }
                                                        return@setOnScrollChangeListener
                                                    }
                                                    if ((dy > 0 && scrollAccum < 0) || (dy < 0 && scrollAccum > 0)) {
                                                        scrollAccum = 0
                                                    }
                                                    scrollAccum += dy
                                                    val now = SystemClock.uptimeMillis()
                                                    if (now - lastBarToggleMs < 300L) return@setOnScrollChangeListener
                                                    if (scrollAccum > barHideScrollPx && readerBarsVisible) {
                                                        readerBarsVisible = false
                                                        scrollAccum = 0
                                                        lastBarToggleMs = now
                                                    } else if (scrollAccum < -barShowScrollPx && !readerBarsVisible) {
                                                        readerBarsVisible = true
                                                        scrollAccum = 0
                                                        lastBarToggleMs = now
                                                    }
                                                }

                                                val touchSlopSq = ViewConfiguration.get(ctx).scaledTouchSlop.let { it * it }
                                                var tapDownX = 0f
                                                var tapDownY = 0f
                                                var tapDownTime = 0L
                                                var lastTapUpTime = 0L
                                                var isMultiTouch = false
                                                var isDoubleTapCandidate = false
                                                var pendingTapRunnable: Runnable? = null

                                                setOnTouchListener { _, event ->
                                                    when (event.actionMasked) {
                                                        MotionEvent.ACTION_MOVE -> return@setOnTouchListener false
                                                        MotionEvent.ACTION_DOWN -> {
                                                            pendingTapRunnable?.let { removeCallbacks(it) }
                                                            pendingTapRunnable = null
                                                            isDoubleTapCandidate = (event.eventTime - lastTapUpTime) in 1L..280L
                                                            tapDownX = event.x
                                                            tapDownY = event.y
                                                            tapDownTime = event.eventTime
                                                            isMultiTouch = false
                                                        }
                                                        MotionEvent.ACTION_POINTER_DOWN -> isMultiTouch = true
                                                        MotionEvent.ACTION_CANCEL -> {
                                                            pendingTapRunnable?.let { removeCallbacks(it) }
                                                            pendingTapRunnable = null
                                                        }
                                                        MotionEvent.ACTION_UP -> {
                                                            lastTapUpTime = event.eventTime
                                                            if (!isMultiTouch && !isDoubleTapCandidate && (event.eventTime - tapDownTime) in 1L..220L) {
                                                                val dx = event.x - tapDownX
                                                                val dy = event.y - tapDownY
                                                                if ((dx * dx + dy * dy) <= touchSlopSq) {
                                                                    val hitType = hitTestResult.type
                                                                    val isInteractiveHit = hitType == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                                                                        hitType == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE ||
                                                                        hitType == WebView.HitTestResult.EDIT_TEXT_TYPE ||
                                                                        hitType == WebView.HitTestResult.EMAIL_TYPE ||
                                                                        hitType == WebView.HitTestResult.PHONE_TYPE ||
                                                                        hitType == WebView.HitTestResult.GEO_TYPE
                                                                    if (!isInteractiveHit) {
                                                                        val r = Runnable {
                                                                            if (isAttachedToWindow) {
                                                                                readerBarsVisible = !readerBarsVisible
                                                                            }
                                                                        }
                                                                        pendingTapRunnable = r
                                                                        postDelayed(r, 220L)
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                    false
                                                }

                                                val targetWebView = this
                                                val client = MangaWebViewClient(
                                                    context = ctx,
                                                    onPageStartedCallback = { startedUrl, back, fwd ->
                                                        viewModel.onWebPageStarted(startedUrl, back, fwd)
                                                    },
                                                    onPageFinishedCallback = { finishedUrl, back, fwd ->
                                                        viewModel.onWebPageFinished(finishedUrl, back, fwd)
                                                    },
                                                    onPopupBlockedCallback = { blockedUrl ->
                                                        viewModel.reportBlockedPopup(blockedUrl)
                                                    },
                                                    onPageTitleCallback = { pageTitle ->
                                                        viewModel.onWebPageTitleChanged(pageTitle)
                                                    },
                                                    onBlockedCountChangedCallback = { count ->
                                                        viewModel.onBlockedCountChanged(count)
                                                    },
                                                    onMainFrameErrorCallback = { failingUrl, desc ->
                                                        viewModel.onMainFrameWebError(failingUrl, desc)
                                                    }
                                                ).apply {
                                                    updateAdBlockConfig(
                                                        enabled = config.adBlockEnabled,
                                                        strictPopups = config.popupBlockStrict,
                                                        allowlistRaw = config.adBlockAllowlist
                                                    )
                                                    attachDocumentStartGuard(targetWebView)
                                                    updateBottomClearance(null, bottomDockClearanceCssPx)
                                                    updateSmartScrollConfig(
                                                        webView = null,
                                                        enabled = config.smartScrollEnabled,
                                                        mode = config.smartScrollMode,
                                                        readingDir = config.readingDirectionMode
                                                    )
                                                }
                                                webViewClient = client
                                                webViewClientRef = client

                                                webChromeClient = object : WebChromeClient() {
                                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                                        super.onProgressChanged(view, newProgress)
                                                        if (newProgress >= 100) {
                                                            viewModel.updateWebNavState(
                                                                view?.canGoBack() == true,
                                                                view?.canGoForward() == true
                                                            )
                                                        }
                                                    }

                                                    override fun onReceivedTitle(view: WebView?, title: String?) {
                                                        super.onReceivedTitle(view, title)
                                                        if (!title.isNullOrBlank()) {
                                                            viewModel.onWebPageTitleChanged(title)
                                                        }
                                                    }

                                                    override fun onCreateWindow(
                                                        view: WebView?,
                                                        isDialog: Boolean,
                                                        isUserGesture: Boolean,
                                                        resultMsg: android.os.Message?
                                                    ): Boolean {
                                                        val hit = view?.hitTestResult
                                                        val hitExtra = hit?.extra
                                                        if (!isUserGesture && (client.isSiteShieldActive() || client.popupBlockStrict)) {
                                                            client.recordBlockedHit()
                                                            viewModel.reportBlockedPopup(hitExtra ?: "popup")
                                                            return false
                                                        }
                                                        if (client.isSiteShieldActive()) {
                                                            val isAnchor = hit?.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                                                                hit?.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                                                            if (isAnchor && hitExtra != null && AdBlocker.isSafeHttpWebUrl(hitExtra) &&
                                                                !client.isAdBlockOrPopupUrl(hitExtra) &&
                                                                (!client.popupBlockStrict || client.isSameSiteLink(hitExtra))
                                                            ) {
                                                                view?.loadUrl(hitExtra)
                                                            } else {
                                                                client.recordBlockedHit()
                                                                viewModel.reportBlockedPopup(hitExtra ?: "popup")
                                                            }
                                                            return false
                                                        }
                                                        if (hitExtra != null && AdBlocker.isSafeHttpWebUrl(hitExtra)) {
                                                            view?.loadUrl(hitExtra)
                                                            return false
                                                        }
                                                        if (!hitExtra.isNullOrBlank()) {
                                                            viewModel.reportBlockedPopup(hitExtra)
                                                            return false
                                                        }
                                                        return super.onCreateWindow(view, isDialog, isUserGesture, resultMsg)
                                                    }

                                                    override fun onPermissionRequest(request: PermissionRequest?) {
                                                        if (client.adBlockEnabled || client.popupBlockStrict) {
                                                            request?.deny()
                                                        } else {
                                                            super.onPermissionRequest(request)
                                                        }
                                                    }
                                                }

                                                setDownloadListener { dlUrl, _, _, _, _ ->
                                                    if (client.isSiteShieldActive() && client.popupBlockStrict) {
                                                        client.recordBlockedHit()
                                                        viewModel.reportBlockedPopup(dlUrl)
                                                    }
                                                }

                                                val bridge = MangaJsBridge(
                                            onOversize = { viewModel.reportOversizeChapter() },
                                                    onImagesFound = { detectedList ->
                                                        viewModel.onImagesDetected(detectedList)
                                                    },
                                                    onChapterSnapshotReceived = { snapshot ->
                                                        viewModel.onWebChapterSnapshot(snapshot)
                                                    }
                                                )
                                                addJavascriptInterface(bridge, AppConstants.JS_BRIDGE_NAME)
                                                client.markExplicitUserNavigation(activeUrl)
                                                factoryInitialLoadedUrl = activeUrl
                                                loadUrl(activeUrl)
                                                webViewRef = this
                                            }
                                        }
                                    },
                                    update = {},
                                    modifier = Modifier.fillMaxSize()
                                )

                                uiState.webLoadError?.let { loadErr ->
                                    WebPageLoadErrorOverlay(
                                        errorState = loadErr,
                                        onRetry = { viewModel.retryLastWebPage() },
                                        onGoHome = { viewModel.closeFailedWebPageToHome() },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }

                        // Collapsible, vertically draggable & edge-snapping floating Reader Action Dock
                        val showFloatingTranslate = hasActiveContent &&
                            !uiState.isTranslating &&
                            !isBatchBusy

                        if (showFloatingTranslate) {
                            val isWebMode = uiState.standaloneOriginalBitmap == null
                            val activeDoc = uiState.activeDocumentSession
                            val chapterImages = uiState.detectedImages
                            val untranslatedIds = remember(chapterImages, config.targetLanguage) {
                                chapterImages.filter { it.outputForLanguage(config.targetLanguage) == null }
                                    .map { it.id }
                                    .toSet()
                            }
                            val validSelectedCount = remember(chapterImages, uiState.selectedWebImageIds, untranslatedIds) {
                                uiState.selectedWebImageIds.count { id -> id in untranslatedIds }
                            }
                            val canOpenGallery = isWebMode || activeDoc != null
                            val hasShownTranslation = if (isWebMode) {
                                hasTranslated && uiState.currentPageShownLanguage != null
                            } else {
                                uiState.standaloneTranslatedBitmap != null && !uiState.standaloneShowOriginal
                            }
                            val canManualSaveCurrent = !config.incognitoMode &&
                                !config.autoSaveToGallery &&
                                hasShownTranslation &&
                                uiState.lastTranslatedHistoryId == null
                            val translateActionDescription = if (TranslationConfig.isLegacyTargetLanguage(config.targetLanguage)) {
                                "Choose a supported target language to translate"
                            } else {
                                "Translate to ${TranslationConfig.targetLabel(config.targetLanguage)}"
                            }

                            DraggableReaderActionDockOverlay(
                                barsShown = barsShown,
                                barsAnimFraction = barsAnimState.value,
                                bottomOverlayHeightPx = bottomNavOnlyHeightPx + bottomToolsHeightPx,
                                translateAheadEnabled = uiState.translateAheadEnabled,
                                isPreparingNextPage = uiState.isPreparingNextPage,
                                selectedCount = if (isWebMode) validSelectedCount else 0,
                                translateContentDescription = translateActionDescription,
                                canOpenGallery = canOpenGallery,
                                showSaveToLibrary = canManualSaveCurrent,
                                showDocPageActions = !isWebMode && activeDoc != null && activeDocPageIndex != null,
                                canPrevDocPage = activeDocPageIndex != null && activeDocPageIndex > 0,
                                canNextDocPage = activeDoc != null && activeDocPageIndex != null && activeDocPageIndex + 1 < activeDoc.totalPages,
                                onToggleAhead = { viewModel.requestToggleTranslateAhead() },
                                onOpenGallery = {
                                    if (isWebMode) viewModel.openWebGallery()
                                    else viewModel.openActiveDocumentGallery()
                                },
                                onSaveToLibrary = { viewModel.saveCurrentPageToLibrary() },
                                onPrevDocPage = {
                                    activeDocPageIndex?.takeIf { it > 0 }?.let { idx ->
                                        viewModel.openDocumentPageInReader(idx - 1)
                                    }
                                },
                                onNextDocPage = {
                                    val total = activeDoc?.totalPages ?: 0
                                    activeDocPageIndex?.takeIf { it + 1 < total }?.let { idx ->
                                        viewModel.openDocumentPageInReader(idx + 1)
                                    }
                                },
                                onTranslate = {
                                    val client = webViewClientRef
                                    val webView = webViewRef
                                    if (!isWebMode) {
                                        viewModel.translateActiveContent(null) { _, _ -> }
                                    } else if (client != null && webView != null) {
                                        if (validSelectedCount > 0) {
                                            viewModel.translateSelectedWebImages { _, _ -> }
                                        } else {
                                            client.getCurrentViewportImageId(webView) { visibleId ->
                                                viewModel.translateActiveContent(visibleId) { _, _ -> }
                                            }
                                        }
                                    }
                                },
                                onRevealBars = { readerBarsVisible = true }
                            )
                        }

                        // Single Unobtrusive Real-Stage Progress Indicator
                        if (uiState.isTranslating && batchState.status != BatchStatus.PAUSED) {
                            if (uiState.config.emojiProgressEnabled) {
                                val alignment = if (uiState.config.emojiProgressSide == ProgressEdge.LEFT) {
                                    Alignment.CenterStart
                                } else {
                                    Alignment.CenterEnd
                                }
                                EdgeEmojiProgressIndicator(
                                    activeStage = uiState.activeStage,
                                    modifier = Modifier
                                        .align(alignment)
                                        .padding(horizontal = 10.dp)
                                )
                            } else {
                                TopMinimalProgressIndicator(
                                    activeStage = uiState.activeStage,
                                    rawProgressText = uiState.progressStage,
                                    onStopSingle = if (batchState.totalCount <= 1) {
                                        { viewModel.stopBatchTranslation() }
                                    } else null,
                                    modifier = Modifier.align(Alignment.TopCenter)
                                )
                            }
                        }
                        }
                    }
                }
            }

            AppTab.LIBRARY -> {
                HistoryScreen(
                    items = historyItems,
                    groups = libraryGroups,
                    activeReaderSession = uiState.libraryReaderSession,
                    renderVersion = uiState.libraryRenderVersion,
                    onOpenGroupReader = { group, startIdx -> viewModel.openLibraryReader(group, startIdx) },
                    onCloseReaderSession = { viewModel.closeLibraryReader() },
                    onToggleReaderScrollMode = { viewModel.toggleLibraryReaderScrollMode() },
                    onToggleReaderOriginal = { viewModel.toggleLibraryReaderOriginal() },
                    onContinueWebChapter = { url -> viewModel.continueChapterInWebReader(url) },
                    onExportGroupPdf = { group, destUri -> viewModel.exportLibraryGroupToPdf(group, destUri) },
                    onOpenEditor = { entity -> viewModel.openEditor(entity) },
                    onExport = { entity -> exportPng { viewModel.exportCurrentOrHistory(entity) } },
                    onShare = { entity -> viewModel.shareCurrentOrHistory(entity) },
                    onDelete = { entity -> viewModel.deleteHistoryItem(entity) },
                    onClearAll = { viewModel.clearAllHistory() },
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(bottom = bottomNavReservedDp)
                )
            }

            AppTab.SETTINGS -> {
                SettingsScreen(
                    config = uiState.config,
                    onSaveConfig = { updated -> viewModel.updateConfig(updated, showMessage = true) },
                    onAutoSaveConfig = { updated -> viewModel.updateConfig(updated, showMessage = false) },
                    onTestApiConnection = { cfg -> viewModel.testConnection(cfg) },
                    onTestSelfHostedServer = { url -> viewModel.testSelfHostedServer(url) },
                    onClearTranslationCache = { viewModel.clearAllHistory() },
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(bottom = bottomNavReservedDp)
                )
            }
        }

        // Bottom Overlay Chrome (Diagnostics + Translated Actions + Compact NavigationBar)
        val hideBottomSlidePx = (bottomNavTotalHeightPx + bottomToolsHeightPx).toFloat()
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .graphicsLayer {
                    val fraction = if (activeTab == AppTab.READER && hasActiveContent) barsAnimState.value else 1f
                    translationY = (1f - fraction) * hideBottomSlidePx
                    alpha = fraction
                }
        ) {
            if (activeTab == AppTab.READER && hasActiveContent) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { bottomToolsHeightPx = it.size.height }
                ) {
                    val activeDoc = uiState.activeDocumentSession
                    if (activeDoc != null && activeDocPageIndex != null && uiState.standaloneOriginalBitmap != null) {
                        DocumentReaderNavBar(
                            currentPageIndex = activeDocPageIndex,
                            totalPages = activeDoc.totalPages,
                            enabled = !uiState.isTranslating,
                            onPrev = {
                                if (activeDocPageIndex > 0) {
                                    viewModel.openDocumentPageInReader(activeDocPageIndex - 1)
                                }
                            },
                            onNext = {
                                if (activeDocPageIndex + 1 < activeDoc.totalPages) {
                                    viewModel.openDocumentPageInReader(activeDocPageIndex + 1)
                                }
                            },
                            onOpenGallery = { viewModel.openActiveDocumentGallery() }
                        )
                    }

                    val isLegacyTurkishTarget = TranslationConfig.isLegacyTargetLanguage(config.targetLanguage)
                    val shouldShowLanguageBanner = !uiState.isTranslating && !isBatchBusy && (
                        isLegacyTurkishTarget ||
                            uiState.activePageVersions.isNotEmpty() ||
                            (uiState.currentPageShownLanguage == null && (
                                uiState.standaloneOriginalBitmap != null || uiState.detectedImages.isNotEmpty()
                                ))
                        )
                    if (shouldShowLanguageBanner) {
                        LanguageVersionsBanner(
                            targetLanguage = config.targetLanguage,
                            currentPageShownLanguage = uiState.currentPageShownLanguage,
                            showingOriginal = uiState.standaloneShowOriginal || uiState.currentPageShownLanguage == null,
                            activeHistoryId = uiState.lastTranslatedHistoryId,
                            versions = uiState.activePageVersions,
                            onTranslateToTarget = {
                                val client = webViewClientRef
                                val webView = webViewRef
                                if (uiState.standaloneOriginalBitmap != null) {
                                    viewModel.translateActiveContent(null) { _, _ -> }
                                } else if (client != null && webView != null) {
                                    client.getCurrentViewportImageId(webView) { visibleId ->
                                        viewModel.translateActiveContent(visibleId) { _, _ -> }
                                    }
                                }
                            },
                            onOpenLanguagePicker = { showQuickControls = true },
                            onShowOriginal = { viewModel.showOriginalForActivePage() },
                            onShowVersion = { entity -> viewModel.showSavedVersionInReader(entity) }
                        )
                    }

                    val diagnosticsMetrics = uiState.lastMetrics
                    if (uiState.config.advancedDiagnosticsEnabled && diagnosticsMetrics != null && hasTranslated && !uiState.isTranslating) {
                        ExpandableDiagnosticsPanel(
                            metrics = diagnosticsMetrics,
                            fallbackModelName = uiState.config.modelName,
                            expanded = uiState.isDiagnosticsExpanded,
                            onToggleExpand = { viewModel.toggleDiagnosticsExpanded() }
                        )
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { bottomNavTotalHeightPx = it.size.height }
            ) {
                Column {
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .onGloballyPositioned { bottomNavOnlyHeightPx = it.size.height }
                            .height(62.dp)
                    ) {
                        val navColors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        NavigationBarItem(
                            selected = activeTab == AppTab.READER,
                            onClick = { viewModel.selectTab(AppTab.READER) },
                            icon = { Icon(Icons.Default.Book, contentDescription = "Reader", modifier = Modifier.size(21.dp)) },
                            label = { Text("Reader", fontSize = 11.sp) },
                            colors = navColors
                        )
                        NavigationBarItem(
                            selected = activeTab == AppTab.LIBRARY,
                            onClick = { viewModel.selectTab(AppTab.LIBRARY) },
                            icon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = "Library", modifier = Modifier.size(21.dp)) },
                            label = {
                                val labelText = if (historyItems.isNotEmpty()) "Library (${historyItems.size})" else "Library"
                                Text(labelText, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            colors = navColors
                        )
                        NavigationBarItem(
                            selected = activeTab == AppTab.SETTINGS,
                            onClick = { viewModel.selectTab(AppTab.SETTINGS) },
                            icon = { Icon(Icons.Default.Settings, contentDescription = "Settings", modifier = Modifier.size(21.dp)) },
                            label = { Text("Settings", fontSize = 11.sp) },
                            colors = navColors
                        )
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomNavReservedDp + 12.dp)
        )
    }

    if (uiState.isWebGalleryOpen) {
        WebpageImageGalleryModal(
            images = uiState.detectedImages,
            selectedIds = uiState.selectedWebImageIds,
            failedIds = uiState.batchState.failedIds,
            currentRefererUrl = uiState.currentUrl,
            webViewUserAgent = uiState.webViewUserAgent,
            privateMode = config.incognitoMode,
            activeTargetLanguage = config.targetLanguage,
            onToggleSelect = { viewModel.toggleWebImageSelection(it) },
            onSelectAllRemaining = { viewModel.selectAllUntranslatedWebImages() },
            onClearSelection = { viewModel.clearWebImageSelection() },
            onTranslateSelected = {
                viewModel.translateSelectedWebImages { _, _ -> }
            },
            onTranslateSingle = { imageId ->
                val client = webViewClientRef
                val webView = webViewRef
                if (client != null && webView != null) {
                    viewModel.translateSingleWebImage(imageId) { _, _ -> }
                }
            },
            onOpenTranslated = { imageId -> viewModel.openTranslatedWebImageStandalone(imageId) },
            onRetryDomSync = { viewModel.requestRetryDomSync() },
            canManualSaveToLibrary = !config.incognitoMode && !config.autoSaveToGallery,
            onSaveImageToLibrary = { imageId -> viewModel.saveWebImageToLibrary(imageId) },
            onDismiss = { viewModel.closeWebGallery() }
        )
    }

    if (uiState.isDocumentGalleryOpen && uiState.activeDocumentSession != null) {
        val activeDoc = uiState.activeDocumentSession!!
        DocumentGalleryModal(
            session = activeDoc,
            activeTargetLanguage = config.targetLanguage,
            selectedIndices = uiState.selectedDocPageIndices,
            batchState = uiState.batchState,
            isDocumentBatchRunning = uiState.isDocumentBatchActive || (uiState.isTranslating && uiState.isDocumentBatchActive),
            onToggleSelect = { viewModel.toggleDocPageSelection(it) },
            onSelectAllPending = { viewModel.selectAllPendingDocPages() },
            onClearSelection = { viewModel.clearDocPageSelection() },
            onTranslateSelected = { viewModel.translateSelectedDocumentPages() },
            onTranslateSinglePage = { viewModel.translateSingleDocumentPage(it) },
            onOpenPageInReader = { viewModel.openDocumentPageInReader(it) },
            onPause = { viewModel.pauseBatchTranslation() },
            onResume = { viewModel.resumeBatchTranslation { _, _ -> } },
            onStop = { viewModel.stopBatchTranslation() },
            onRetryFailed = { viewModel.retryFailedDocumentPages() },
            onRequestExportPdf = {
                val baseName = activeDoc.title.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]"), "_").take(36)
                createDocPdfLauncher.launch("${baseName}_translated.pdf")
            },
            onDismiss = { viewModel.closeDocumentGallery() }
        )
    }

    if (uiState.pendingTranslateAheadOptInDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissTranslateAheadOptIn() },
            title = {
                Text(
                    text = "Enable Translate Ahead?",
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text("Translates up to 2 pages ahead using your API key.")
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissTranslateAheadOptIn() }) {
                    Text("Cancel")
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmTranslateAheadOptIn() }) {
                    Text("Enable Ahead")
                }
            }
        )
    }

    if (uiState.isQuickSetupOpen) {
        ApiKeySetupDialog(
            initialConfig = uiState.config,
            onDismiss = { viewModel.closeQuickSetup() },
            onOpenSettings = {
                viewModel.closeQuickSetup()
                viewModel.selectTab(AppTab.SETTINGS)
            },
            onSave = { updated -> viewModel.updateConfig(updated) },
            onTestConnection = { testCfg -> viewModel.testConnection(testCfg) }
        )
    }

    if (showQuickControls) {
        QuickReaderControlsSheet(
            config = config,
            activeModelLabel = activeModelDisplayLabel,
            onUpdateConfig = { updated -> viewModel.updateConfig(updated, showMessage = false) },
            onDismiss = { showQuickControls = false }
        )
    }

    pendingPrivateModeChange?.let { enablePrivate ->
        AlertDialog(
            onDismissRequest = { pendingPrivateModeChange = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = if (enablePrivate) "Turn on Private mode?" else "Turn off Private mode?",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = if (enablePrivate) {
                        "Switching Private mode closes the current reader and clears active temporary data. Pages are not saved to Library while Private mode is on."
                    } else {
                        "Switching Private mode closes the current reader and clears private session pages so normal browsing can start cleanly."
                    },
                    fontSize = 13.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingPrivateModeChange = null
                        viewModel.updateConfig(config.copy(incognitoMode = enablePrivate), showMessage = false)
                    }
                ) {
                    Text(if (enablePrivate) "Turn on" else "Turn off", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPrivateModeChange = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun RecoverableBatchBanner(
    checkpoint: SavedBatchCheckpoint,
    onResume: () -> Unit,
    onDismiss: () -> Unit
) {
    Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Resume unfinished (${checkpoint.displayTitle}): ${checkpoint.completedKeys.size}/${checkpoint.queuedKeys.size} done",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = onResume,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text("Resume", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss", modifier = Modifier.size(14.dp))
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun ExpandableDiagnosticsPanel(
    metrics: PipelineMetrics,
    fallbackModelName: String,
    expanded: Boolean,
    onToggleExpand: () -> Unit
) {
    Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggleExpand() }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Diagnostics · ${metrics.totalMs} ms · ${metrics.regionCount} regions",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = "Toggle Diagnostics",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DiagnosticRow("Detection / OCR", "${metrics.detectMs} ms · ${metrics.ocrMs} ms")
                DiagnosticRow("Total Local Processing", "${metrics.localTotalMs} ms (inpaint ${metrics.inpaintMs}ms + render ${metrics.renderMs}ms)")
                DiagnosticRow("AI Translation", "${metrics.translateMs} ms")
                DiagnosticRow("Total Processing Time", "${metrics.totalMs} ms")
                DiagnosticRow("Regions / Model", "${metrics.regionCount} · ${metrics.modelUsed.ifBlank { fallbackModelName }}")
                if (metrics.imageWidth > 0 && metrics.imageHeight > 0) {
                    DiagnosticRow("Image Dimensions", "${metrics.imageWidth} × ${metrics.imageHeight} px")
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun BatchControlStrip(
    batchState: BatchTranslationState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onRetryFailed: () -> Unit
) {
    val statusLabel = when (batchState.status) {
        BatchStatus.PROCESSING -> "Processing"
        BatchStatus.PAUSING -> "Pausing…"
        BatchStatus.PAUSED -> "Paused"
        BatchStatus.CANCELLED -> "Stopped"
        BatchStatus.COMPLETED -> if (batchState.failedCount > 0) "Partial" else "Completed"
        BatchStatus.IDLE -> ""
    }

    val statusColor = when (batchState.status) {
        BatchStatus.PAUSED, BatchStatus.PAUSING -> MaterialTheme.colorScheme.secondary
        BatchStatus.CANCELLED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

    Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = statusColor.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = statusLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = buildString {
                        append("${batchState.completedCount} done · ${batchState.remainingCount} left")
                        if (batchState.failedCount > 0) append(" · ${batchState.failedCount} failed")
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (batchState.status == BatchStatus.PROCESSING) {
                    IconButton(onClick = onPause, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Pause, contentDescription = "Pause Batch", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onStop, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Stop, contentDescription = "Stop Batch", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                    }
                } else if (batchState.status == BatchStatus.PAUSING) {
                    IconButton(onClick = onStop, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Stop, contentDescription = "Stop Batch", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                    }
                } else if (batchState.status == BatchStatus.PAUSED) {
                    TextButton(
                        onClick = onResume,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Resume", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(onClick = onStop, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Stop, contentDescription = "Stop Batch", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                    }
                } else if (batchState.status == BatchStatus.CANCELLED && batchState.remainingCount > 0) {
                    TextButton(
                        onClick = onResume,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Continue", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                if (!batchState.isRunningOrPaused && batchState.failedCount > 0) {
                    OutlinedButton(
                        onClick = onRetryFailed,
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text("Retry (${batchState.failedCount})", fontSize = 11.sp)
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun HomeTopBar(
    modelSummary: String,
    isIncognito: Boolean,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenQuickControls: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isIncognito) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.secondaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Text(
                    text = "Incognito",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
        }

        Surface(
            onClick = onToggleTheme,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.size(34.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                    contentDescription = if (isDarkTheme) "Switch to Light mode" else "Switch to Dark mode",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp)
                )
            }
        }

        Spacer(Modifier.width(8.dp))

        Surface(
            onClick = onOpenQuickControls,
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(start = 12.dp, end = 10.dp, top = 6.dp, bottom = 6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondary)
                )
                Text(
                    text = modelSummary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 190.dp)
                )
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = "Quick translation controls",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun StandaloneImageTopBar(
    title: String,
    onOpenQuickControls: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                )

                IconButton(
                    onClick = onOpenQuickControls,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = "Quick translation controls",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close page",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun ReaderSlimOmnibar(
    value: String,
    activeHost: String,
    onValueChange: (String) -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    onGo: () -> Unit,
    canGoBack: Boolean,
    canGoForward: Boolean,
    isLoading: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onRefresh: () -> Unit,
    showShield: Boolean,
    isShieldActive: Boolean,
    blockedCountOnPage: Int = 0,
    onToggleShield: () -> Unit,
    showBookmarkAction: Boolean = false,
    isBookmarked: Boolean = false,
    onToggleBookmark: () -> Unit = {},
    isDesktopMode: Boolean = false,
    onToggleDesktopMode: () -> Unit = {},
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    smartScrollEnabled: Boolean,
    smartScrollMode: SmartScrollMode,
    onUpdateSmartScroll: (Boolean, SmartScrollMode) -> Unit,
    isIncognito: Boolean,
    onRequestTogglePrivateMode: (Boolean) -> Unit,
    bookmarks: List<SavedBookmark> = emptyList(),
    onOpenBookmark: (String) -> Unit = {},
    onOpenQuickControls: () -> Unit,
    onCloseReader: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    var isEditing by remember { mutableStateOf(false) }
    var sawFocus by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var menuPage by remember { mutableStateOf(BrowserMenuPage.MAIN) }
    var showShieldMenu by remember { mutableStateOf(false) }
    var textFieldValue by remember { mutableStateOf(TextFieldValue(value)) }

    LaunchedEffect(value, isEditing) {
        if (!isEditing && textFieldValue.text != value) {
            textFieldValue = TextFieldValue(value)
        }
    }

    LaunchedEffect(isEditing) {
        if (isEditing) {
            textFieldValue = TextFieldValue(
                text = value,
                selection = TextRange(0, value.length)
            )
            runCatching { focusRequester.requestFocus() }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Sleek pill URL bar: unfocused shows clean domain + Shield indicator, focused selects full URL
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(
                            width = 1.dp,
                            color = if (isEditing) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            shape = RoundedCornerShape(50)
                        )
                        .clickable(enabled = !isEditing) {
                            sawFocus = false
                            isEditing = true
                            onFocusChanged(true)
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        if (showShield && !isEditing) {
                            Box {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { showShieldMenu = true }
                                        .padding(horizontal = 3.dp, vertical = 2.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Shield,
                                            contentDescription = if (isShieldActive) "AdBlock active" else "AdBlock paused for site",
                                            tint = if (isShieldActive) {
                                                MaterialTheme.colorScheme.secondary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                            },
                                            modifier = Modifier.size(14.dp)
                                        )
                                        if (blockedCountOnPage > 0) {
                                            Text(
                                                text = "$blockedCountOnPage",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isShieldActive) {
                                                    MaterialTheme.colorScheme.secondary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            )
                                        }
                                    }
                                }

                                DropdownMenu(
                                    expanded = showShieldMenu,
                                    onDismissRequest = { showShieldMenu = false },
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.widthIn(min = 210.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = activeHost.ifBlank { "Site Protection" },
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isShieldActive) {
                                                "Shield ON · $blockedCountOnPage blocked on page"
                                            } else {
                                                "Shield paused for this site"
                                            },
                                            fontSize = 11.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (isShieldActive) "Pause Shield for Site" else "Resume Shield for Site",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = if (isShieldActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Shield,
                                                contentDescription = null,
                                                tint = if (isShieldActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(17.dp)
                                            )
                                        },
                                        onClick = {
                                            showShieldMenu = false
                                            onToggleShield()
                                        }
                                    )
                                }
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Default.Language,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                        }

                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (isEditing) {
                                if (textFieldValue.text.isEmpty()) {
                                    Text(
                                        text = "Search or enter comic URL…",
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = textFieldValue,
                                    onValueChange = { updated ->
                                        textFieldValue = updated
                                        onValueChange(updated.text)
                                    },
                                    singleLine = true,
                                    textStyle = LocalTextStyle.current.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 13.sp
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                    keyboardActions = KeyboardActions(
                                        onGo = {
                                            focusManager.clearFocus()
                                            sawFocus = false
                                            isEditing = false
                                            onFocusChanged(false)
                                            onGo()
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(focusRequester)
                                        .onFocusChanged { state ->
                                            if (state.isFocused) {
                                                sawFocus = true
                                                onFocusChanged(true)
                                            } else if (sawFocus) {
                                                sawFocus = false
                                                isEditing = false
                                                onFocusChanged(false)
                                            }
                                        }
                                )
                            } else {
                                val displayUrl = activeHost.ifBlank {
                                    value.removePrefix("https://").removePrefix("http://").ifBlank {
                                        "Enter manga or webtoon URL…"
                                    }
                                }
                                Text(
                                    text = displayUrl,
                                    fontSize = 13.sp,
                                    fontWeight = if (activeHost.isNotBlank()) FontWeight.Medium else FontWeight.Normal,
                                    color = if (activeHost.isNotBlank() || value.isNotBlank()) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (isEditing && textFieldValue.text.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        textFieldValue = TextFieldValue("")
                                        onValueChange("")
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear URL",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }

                // Dynamic action: Go arrow while editing non-empty URL, Refresh otherwise
                if (isEditing && textFieldValue.text.isNotBlank()) {
                    IconButton(
                        onClick = {
                            focusManager.clearFocus()
                            sawFocus = false
                            isEditing = false
                            onFocusChanged(false)
                            onGo()
                        },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Go",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    if (showBookmarkAction) {
                        IconButton(
                            onClick = onToggleBookmark,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                contentDescription = if (isBookmarked) "Remove bookmark" else "Bookmark site",
                                tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh page",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                // Compact browser overflow menu: 4-shortcut top strip + browser options & bookmarks
                Box {
                    val screenWidthDp = LocalConfiguration.current.screenWidthDp
                    val maxMenuWidth = (screenWidthDp - 20).coerceIn(220, 272).dp
                    val minMenuWidth = 240.dp.coerceAtMost(maxMenuWidth)

                    IconButton(
                        onClick = {
                            menuPage = BrowserMenuPage.MAIN
                            showMenu = true
                        },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Browser menu",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = {
                            showMenu = false
                            menuPage = BrowserMenuPage.MAIN
                        },
                        containerColor = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.widthIn(min = minMenuWidth, max = maxMenuWidth)
                    ) {
                        AnimatedContent(
                            targetState = menuPage,
                            transitionSpec = {
                                val forward = targetState != BrowserMenuPage.MAIN
                                val enterOffset: (Int) -> Int = { full -> if (forward) full / 6 else -full / 6 }
                                val exitOffset: (Int) -> Int = { full -> if (forward) -full / 6 else full / 6 }
                                (fadeIn(tween(150)) + slideInHorizontally(tween(150), enterOffset)) togetherWith
                                    (fadeOut(tween(110)) + slideOutHorizontally(tween(110), exitOffset))
                            },
                            label = "browser_menu_page"
                        ) { page ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                when (page) {
                                    BrowserMenuPage.MAIN -> {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                                .padding(horizontal = 6.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            OmnibarStripAction(
                                                icon = Icons.AutoMirrored.Filled.ArrowBack,
                                                label = "Back",
                                                enabled = canGoBack,
                                                tint = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    showMenu = false
                                                    menuPage = BrowserMenuPage.MAIN
                                                    onBack()
                                                }
                                            )
                                            OmnibarStripAction(
                                                icon = Icons.AutoMirrored.Filled.ArrowForward,
                                                label = "Forward",
                                                enabled = canGoForward,
                                                tint = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    showMenu = false
                                                    menuPage = BrowserMenuPage.MAIN
                                                    onForward()
                                                }
                                            )
                                            OmnibarStripAction(
                                                icon = Icons.Outlined.Home,
                                                label = "Home",
                                                enabled = true,
                                                tint = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    showMenu = false
                                                    menuPage = BrowserMenuPage.MAIN
                                                    onCloseReader()
                                                }
                                            )
                                            TranslationSettingsShortcutButton(
                                                onClick = {
                                                    showMenu = false
                                                    menuPage = BrowserMenuPage.MAIN
                                                    onOpenQuickControls()
                                                }
                                            )
                                        }

                                        HorizontalDivider(
                                            thickness = 1.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant
                                        )

                                        BrowserMenuNavRow(
                                            label = "Smart comic scrolling",
                                            value = smartScrollShortLabel(smartScrollEnabled, smartScrollMode),
                                            onClick = { menuPage = BrowserMenuPage.SMART_SCROLL }
                                        )
                                        HorizontalDivider(
                                            thickness = 1.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                        )
                                        BrowserMenuSwitchRow(
                                            label = "Dark mode",
                                            checked = isDarkTheme,
                                            onCheckedChange = { onToggleTheme() }
                                        )
                                        HorizontalDivider(
                                            thickness = 1.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                        )
                                        BrowserMenuSwitchRow(
                                            label = "Desktop site",
                                            checked = isDesktopMode,
                                            onCheckedChange = { onToggleDesktopMode() }
                                        )
                                        HorizontalDivider(
                                            thickness = 1.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                        )
                                        BrowserMenuSwitchRow(
                                            label = "Private mode",
                                            checked = isIncognito,
                                            onCheckedChange = { enablePrivate ->
                                                showMenu = false
                                                menuPage = BrowserMenuPage.MAIN
                                                onRequestTogglePrivateMode(enablePrivate)
                                            }
                                        )
                                        HorizontalDivider(
                                            thickness = 1.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                        )
                                        BrowserMenuNavRow(
                                            label = "Bookmarks",
                                            onClick = { menuPage = BrowserMenuPage.BOOKMARKS }
                                        )
                                    }

                                    BrowserMenuPage.SMART_SCROLL -> {
                                        BrowserMenuSubHeader(
                                            title = "Smart comic scrolling",
                                            onBack = { menuPage = BrowserMenuPage.MAIN }
                                        )
                                        HorizontalDivider(
                                            thickness = 1.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant
                                        )
                                        SmartScrollMode.entries.forEachIndexed { idx, sMode ->
                                            if (idx > 0) {
                                                HorizontalDivider(
                                                    thickness = 1.dp,
                                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                                )
                                            }
                                            val modeLabel = when (sMode) {
                                                SmartScrollMode.AUTO -> "Auto"
                                                SmartScrollMode.VERTICAL -> "Vertical"
                                                SmartScrollMode.HORIZONTAL -> "Horizontal"
                                            }
                                            BrowserMenuOptionRow(
                                                label = modeLabel,
                                                selected = smartScrollEnabled && smartScrollMode == sMode,
                                                onClick = {
                                                    onUpdateSmartScroll(true, sMode)
                                                    menuPage = BrowserMenuPage.MAIN
                                                }
                                            )
                                        }
                                        HorizontalDivider(
                                            thickness = 1.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                        )
                                        BrowserMenuOptionRow(
                                            label = "Off",
                                            selected = !smartScrollEnabled,
                                            onClick = {
                                                onUpdateSmartScroll(false, smartScrollMode)
                                                menuPage = BrowserMenuPage.MAIN
                                            }
                                        )
                                    }

                                    BrowserMenuPage.BOOKMARKS -> {
                                        BrowserMenuSubHeader(
                                            title = "Bookmarks",
                                            onBack = { menuPage = BrowserMenuPage.MAIN }
                                        )
                                        HorizontalDivider(
                                            thickness = 1.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant
                                        )
                                        when {
                                            isIncognito -> {
                                                Text(
                                                    text = "Bookmarks are hidden while Private mode is on.",
                                                    fontSize = 12.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp)
                                                )
                                            }
                                            bookmarks.isEmpty() -> {
                                                Text(
                                                    text = "No saved sites yet. Tap the bookmark icon beside the address bar to save one.",
                                                    fontSize = 12.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp)
                                                )
                                            }
                                            else -> {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(max = 260.dp)
                                                        .verticalScroll(rememberScrollState())
                                                ) {
                                                    bookmarks.forEachIndexed { idx, bm ->
                                                        if (idx > 0) {
                                                            HorizontalDivider(
                                                                thickness = 1.dp,
                                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                                            )
                                                        }
                                                        val host = remember(bm.url) {
                                                            runCatching {
                                                                android.net.Uri.parse(bm.url).host?.removePrefix("www.") ?: bm.url
                                                            }.getOrDefault(bm.url)
                                                        }
                                                        Column(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .heightIn(min = 46.dp)
                                                                .clickable {
                                                                    showMenu = false
                                                                    menuPage = BrowserMenuPage.MAIN
                                                                    onOpenBookmark(bm.url)
                                                                }
                                                                .padding(horizontal = 14.dp, vertical = 9.dp),
                                                            verticalArrangement = Arrangement.Center
                                                        ) {
                                                            Text(
                                                                text = bm.title.ifBlank { host },
                                                                fontSize = 13.5.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = MaterialTheme.colorScheme.onSurface,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            Text(
                                                                text = host,
                                                                fontSize = 11.5.sp,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isLoading) {
                LinearProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                )
            } else {
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

private enum class BrowserMenuPage {
    MAIN,
    SMART_SCROLL,
    BOOKMARKS
}

@Composable
private fun OmnibarStripAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
            }
        )
    }
}

@Composable
private fun TranslationSettingsShortcutButton(
    onClick: () -> Unit
) {
    val isDark = AnnaTheme.colors.isDark
    val circleBg = if (isDark) Color(0xFF1E3A5F) else MaterialTheme.colorScheme.primaryContainer
    val gearTint = if (isDark) Color(0xFF93C5FD) else MaterialTheme.colorScheme.primary
    val badgeBg = if (isDark) Color(0xFF0F172A) else Color(0xFFFFFFFF)
    val badgeBorder = if (isDark) Color(0xFF64748B) else Color(0xFFCBD5E1)
    val badgeText = if (isDark) Color(0xFFF8FAFC) else Color(0xFF1E293B)

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Translation settings" }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .offset(y = (-3).dp)
                .size(40.dp)
                .clip(CircleShape)
                .background(circleBg)
        ) {
            Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = null,
                tint = gearTint,
                modifier = Modifier
                    .offset(x = (-1).dp, y = (-1).dp)
                    .size(21.dp)
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = (-6).dp, y = (-7).dp)
                    .size(15.dp)
                    .clip(CircleShape)
                    .background(badgeBg)
                    .border(1.dp, badgeBorder, CircleShape)
            ) {
                Text(
                    text = "文",
                    fontSize = 8.sp,
                    lineHeight = 8.sp,
                    fontWeight = FontWeight.Bold,
                    color = badgeText,
                    style = LocalTextStyle.current.copy(
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    )
                )
            }
        }
    }
}

@Composable
private fun BrowserMenuNavRow(
    label: String,
    value: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (!value.isNullOrBlank()) {
            Text(
                text = value,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
            modifier = Modifier.size(17.dp)
        )
    }
}

@Composable
private fun CompactMenuSwitch(
    checked: Boolean,
    enabled: Boolean = true
) {
    val isDark = AnnaTheme.colors.isDark
    val targetTrack = when {
        !enabled && checked -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        !enabled -> if (isDark) Color(0xFF232C3C) else Color(0xFFE9EEF5)
        checked -> MaterialTheme.colorScheme.primary
        isDark -> Color(0xFF2B3548)
        else -> Color(0xFFE2E8F0)
    }
    val targetBorder = when {
        !enabled -> if (isDark) Color(0xFF475569).copy(alpha = 0.55f) else Color(0xFFCBD5E1)
        checked -> MaterialTheme.colorScheme.primary
        isDark -> Color(0xFF64748B)
        else -> Color(0xFF94A3B8)
    }
    val targetThumb = when {
        !enabled -> if (isDark) Color(0xFF94A3B8) else Color(0xFFF8FAFC)
        checked -> Color.White
        isDark -> Color(0xFFCBD5E1)
        else -> Color.White
    }
    val trackColor by animateColorAsState(targetTrack, tween(140), label = "compact_sw_track")
    val borderColor by animateColorAsState(targetBorder, tween(140), label = "compact_sw_border")
    val thumbColor by animateColorAsState(targetThumb, tween(140), label = "compact_sw_thumb")
    val thumbOffset by animateDpAsState(if (checked) 16.dp else 0.dp, tween(140), label = "compact_sw_offset")

    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .size(width = 38.dp, height = 22.dp)
            .clip(CircleShape)
            .background(trackColor)
            .border(1.25.dp, borderColor, CircleShape)
            .padding(horizontal = 3.dp)
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(16.dp)
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}

@Composable
private fun BrowserMenuSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = label,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        CompactMenuSwitch(checked = checked)
    }
}

@Composable
private fun BrowserMenuSubHeader(
    title: String,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 34.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onBack)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ChevronLeft,
                contentDescription = "Back to Browser menu",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Browser menu",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Text(
            text = title,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun BrowserMenuOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

@Composable
private fun MinimalHomeScreen(
    addressInput: String,
    activeDocTitle: String?,
    recentGroups: List<LibrarySeriesGroup>,
    bookmarks: List<SavedBookmark> = emptyList(),
    searchEngine: OmnibarSearchEngine = OmnibarSearchEngine.GOOGLE,
    onAddressChange: (String) -> Unit,
    onOpenBookmark: (String) -> Unit = {},
    onRemoveBookmark: (String) -> Unit = {},
    onPickImage: () -> Unit,
    onPasteImage: () -> Unit,
    onPickDocument: () -> Unit,
    onResumeOpenDocument: () -> Unit,
    onLoadSampleManga: () -> Unit,
    onLoadSampleWebtoon: () -> Unit,
    onOpenRecentGroup: (LibrarySeriesGroup) -> Unit,
    onOpenUrl: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painter = painterResource(id = R.drawable.anna_wordmark_logo),
                contentDescription = "AnnaTranslator",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .heightIn(min = 44.dp, max = 56.dp)
            )

            Spacer(Modifier.height(28.dp))

            // Sleek pill-shaped URL input bar with inline -> Go action
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
                    .padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Language,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (addressInput.isEmpty()) {
                        Text(
                            text = if (searchEngine == OmnibarSearchEngine.DUCKDUCKGO) {
                                "Search DuckDuckGo or enter comic URL…"
                            } else {
                                "Search Google or enter comic URL…"
                            },
                            fontSize = 13.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = addressInput,
                        onValueChange = onAddressChange,
                        singleLine = true,
                        textStyle = LocalTextStyle.current.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 13.5.sp
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(
                            onGo = {
                                focusManager.clearFocus()
                                onOpenUrl()
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                val canGo = addressInput.isNotBlank()
                Surface(
                    onClick = {
                        if (canGo) {
                            focusManager.clearFocus()
                            onOpenUrl()
                        }
                    },
                    enabled = canGo,
                    shape = CircleShape,
                    color = if (canGo) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Open URL",
                            tint = if (canGo) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (bookmarks.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    bookmarks.take(10).forEach { bm ->
                        Surface(
                            onClick = { onOpenBookmark(bm.url) },
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Bookmark,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = bm.title,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 120.dp)
                                )
                                IconButton(
                                    onClick = { onRemoveBookmark(bm.url) },
                                    modifier = Modifier.size(16.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove bookmark",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Three equal-width tonal quick-action tiles: Image | PDF / CBZ | Paste
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HomeQuickTile(
                    icon = Icons.Default.Image,
                    label = "Image",
                    onClick = onPickImage,
                    modifier = Modifier.weight(1f)
                )
                HomeQuickTile(
                    icon = Icons.Default.PictureAsPdf,
                    label = "PDF / CBZ",
                    onClick = onPickDocument,
                    modifier = Modifier.weight(1f)
                )
                HomeQuickTile(
                    icon = Icons.Default.ContentPaste,
                    label = "Paste",
                    onClick = onPasteImage,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                AssistChip(
                    onClick = onLoadSampleManga,
                    label = { Text("Try Sample Manga", fontSize = 11.5.sp) }
                )
                AssistChip(
                    onClick = onLoadSampleWebtoon,
                    label = { Text("Try Sample Webtoon", fontSize = 11.5.sp) }
                )
            }

            if (activeDocTitle != null) {
                Spacer(Modifier.height(14.dp))
                Surface(
                    onClick = onResumeOpenDocument,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Resume: $activeDocTitle",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (recentGroups.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Continue Reading",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    recentGroups.take(2).forEach { grp ->
                        Surface(
                            onClick = { onOpenRecentGroup(grp) },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = grp.title,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${grp.pages.size}p",
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    Icons.Default.Share,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = "Tip: Share any page or PDF to AnnaTranslator",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun HomeQuickTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.heightIn(min = 82.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(Modifier.height(7.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TopMinimalProgressIndicator(
    activeStage: TranslationStage?,
    rawProgressText: String,
    onStopSingle: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val batchPrefix = remember(rawProgressText) {
        Regex("^\\[(\\d+/\\d+)]").find(rawProgressText)?.groupValues?.getOrNull(1)
    }

    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        modifier = modifier.fillMaxWidth()
    ) {
        Column {
            if (activeStage != null) {
                val animatedFraction by animateFloatAsState(
                    targetValue = activeStage.fraction,
                    animationSpec = tween(durationMillis = 320),
                    label = "stage_progress"
                )
                LinearProgressIndicator(
                    progress = { animatedFraction },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                )
            } else {
                LinearProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val stageText = buildString {
                    if (batchPrefix != null) append("Page $batchPrefix · ")
                    append(activeStage?.label ?: "Preparing")
                }
                Text(
                    text = stageText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val activeIndex = activeStage?.ordinal ?: -1
                    TranslationStage.entries.forEach { stage ->
                        val active = stage.ordinal <= activeIndex
                        Box(
                            modifier = Modifier
                                .size(width = if (stage.ordinal == activeIndex) 14.dp else 6.dp, height = 6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline
                                )
                        )
                    }
                    if (onStopSingle != null) {
                        Spacer(Modifier.width(4.dp))
                        IconButton(onClick = onStopSingle, modifier = Modifier.size(22.dp)) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Cancel",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun EdgeEmojiProgressIndicator(
    activeStage: TranslationStage?,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "ring_motion")
    val spinAngle by infiniteTransition.animateFloat(
        initialValue = -90f,
        targetValue = 270f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "indeterminate_spin"
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ring_pulse"
    )

    val stageFraction by animateFloatAsState(
        targetValue = activeStage?.fraction ?: 0.12f,
        animationSpec = tween(durationMillis = 340),
        label = "emoji_stage_arc"
    )

    val displayEmoji = when (activeStage) {
        TranslationStage.DETECTION, null -> TranslationStage.DETECTION.emoji
        TranslationStage.RENDERING -> "\u2728\uFE0F"
        else -> activeStage.emoji
    }

    val ringTrackColor = MaterialTheme.colorScheme.outlineVariant
    val ringActiveColor = MaterialTheme.colorScheme.primary

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        shadowElevation = 2.dp,
        modifier = modifier.size(46.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp)
            ) {
                val strokePx = 2.5.dp.toPx()
                val strokeStyle = Stroke(width = strokePx, cap = StrokeCap.Round)
                drawCircle(color = ringTrackColor, style = strokeStyle)
                if (activeStage == null) {
                    drawArc(
                        color = ringActiveColor.copy(alpha = 0.88f),
                        startAngle = spinAngle,
                        sweepAngle = 84f,
                        useCenter = false,
                        style = strokeStyle
                    )
                } else {
                    drawArc(
                        color = ringActiveColor.copy(alpha = pulseAlpha),
                        startAngle = -90f,
                        sweepAngle = stageFraction * 360f,
                        useCenter = false,
                        style = strokeStyle
                    )
                }
            }

            AnimatedContent(
                targetState = displayEmoji,
                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
                label = "stage_emoji_swap"
            ) { emojiChar ->
                Text(
                    text = emojiChar,
                    style = LocalTextStyle.current.copy(
                        fontSize = 18.sp,
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    ),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun DocumentReaderNavBar(
    currentPageIndex: Int,
    totalPages: Int,
    enabled: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onOpenGallery: () -> Unit
) {
    Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(
                onClick = onPrev,
                enabled = enabled && currentPageIndex > 0,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp)
            ) {
                Icon(Icons.Default.ChevronLeft, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("Prev", fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
            }
            TextButton(
                onClick = onOpenGallery,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp)
            ) {
                Text(
                    text = "Page ${currentPageIndex + 1} / $totalPages",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            TextButton(
                onClick = onNext,
                enabled = enabled && currentPageIndex + 1 < totalPages,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp)
            ) {
                Text("Next", fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun LanguageVersionsBanner(
    targetLanguage: String,
    currentPageShownLanguage: String?,
    showingOriginal: Boolean,
    activeHistoryId: Long?,
    versions: List<TranslationHistoryEntity>,
    onTranslateToTarget: () -> Unit,
    onOpenLanguagePicker: () -> Unit,
    onShowOriginal: () -> Unit,
    onShowVersion: (TranslationHistoryEntity) -> Unit
) {
    val isLegacyTurkish = TranslationConfig.isLegacyTargetLanguage(targetLanguage)
    val labelCounts = remember(versions) {
        versions.groupingBy { TranslationConfig.targetLabel(it.targetLanguage) }.eachCount()
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        if (isLegacyTurkish) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.48f))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = "Turkish is no longer selectable. Choose a supported target language to translate.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onOpenLanguagePicker,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(26.dp)
                ) {
                    Text("Choose", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        } else if (currentPageShownLanguage == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Original",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onTranslateToTarget,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text(
                        text = "Translate to ${TranslationConfig.targetLabel(targetLanguage)}",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (versions.isNotEmpty()) {
            val seenIndex = mutableMapOf<String, Int>()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = showingOriginal || currentPageShownLanguage == null,
                    onClick = onShowOriginal,
                    label = { Text("Original", fontSize = 10.5.sp, maxLines = 1) },
                    modifier = Modifier.height(28.dp)
                )
                versions.forEach { entity ->
                    val baseLabel = TranslationConfig.targetLabel(entity.targetLanguage)
                    val totalWithLabel = labelCounts[baseLabel] ?: 1
                    val occurrence = (seenIndex[baseLabel] ?: 0) + 1
                    seenIndex[baseLabel] = occurrence
                    val chipText = if (totalWithLabel > 1) "$baseLabel #$occurrence" else baseLabel
                    val isSelected = !showingOriginal &&
                        currentPageShownLanguage == entity.targetLanguage &&
                        (activeHistoryId == null || activeHistoryId == entity.id)
                    FilterChip(
                        selected = isSelected,
                        onClick = { onShowVersion(entity) },
                        label = { Text(chipText, fontSize = 10.5.sp, maxLines = 1) },
                        modifier = Modifier.height(28.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun WebPageLoadErrorOverlay(
    errorState: WebLoadErrorState,
    onRetry: () -> Unit,
    onGoHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                tonalElevation = 2.dp,
                modifier = Modifier.widthIn(max = 360.dp)
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "Page could not load",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (errorState.failingUrl.isNotBlank()) {
                        Text(
                            text = errorState.failingUrl,
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                    Text(
                        text = errorState.description,
                        fontSize = 12.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onGoHome,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Go Home")
                        }
                        Button(
                            onClick = onRetry,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Retry")
                        }
                    }
                }
            }
        }
    }
}

private fun targetPickerLabel(language: String): String {
    val native = TranslationConfig.targetLabel(language)
    return if (native == language || language.isBlank()) native else "$language ($native)"
}

private enum class QuickSettingsPage {
    MAIN,
    TARGET,
    TONE,
    SOURCE,
    READING_ORDER
}

private fun sourceShortLabel(source: SourceLanguage): String = when (source) {
    SourceLanguage.AUTO -> "Auto"
    SourceLanguage.JAPANESE -> "Japanese"
    SourceLanguage.KOREAN -> "Korean"
    SourceLanguage.CHINESE -> "Chinese"
    SourceLanguage.ENGLISH -> "English"
}

private fun sourcePickerLabel(source: SourceLanguage): String = when (source) {
    SourceLanguage.AUTO -> "Auto (JP / KR / ZH / EN)"
    SourceLanguage.JAPANESE -> "Japanese"
    SourceLanguage.KOREAN -> "Korean"
    SourceLanguage.CHINESE -> "Chinese"
    SourceLanguage.ENGLISH -> "English"
}

private fun readingOrderShortLabel(mode: ReadingDirectionMode): String = when (mode) {
    ReadingDirectionMode.AUTO -> "Auto"
    ReadingDirectionMode.MANGA_RTL -> "Manga · RTL"
    ReadingDirectionMode.WEBTOON_VERTICAL -> "Webtoon"
    ReadingDirectionMode.COMIC_LTR -> "Comic · LTR"
}

private fun readingOrderPickerLabel(mode: ReadingDirectionMode): String = when (mode) {
    ReadingDirectionMode.AUTO -> "Auto"
    ReadingDirectionMode.MANGA_RTL -> "Manga · Right to left"
    ReadingDirectionMode.WEBTOON_VERTICAL -> "Webtoon · Top to bottom"
    ReadingDirectionMode.COMIC_LTR -> "Comic · Left to right"
}

private fun smartScrollShortLabel(enabled: Boolean, mode: SmartScrollMode): String =
    if (!enabled) "Off" else when (mode) {
        SmartScrollMode.AUTO -> "Auto"
        SmartScrollMode.VERTICAL -> "Vertical"
        SmartScrollMode.HORIZONTAL -> "Horizontal"
    }

@Composable
private fun QuickSettingsGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun QuickSettingsRow(
    label: String,
    value: String? = null,
    subtitle: String? = null,
    enabled: Boolean = true,
    showChevron: Boolean = true,
    onClick: () -> Unit
) {
    val labelColor = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
    val valueColor = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = valueColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!value.isNullOrBlank()) {
            Text(
                text = value,
                fontSize = 14.sp,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp)
            )
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = valueColor.copy(alpha = if (enabled) 0.75f else 0.4f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun QuickSettingsSwitchRow(
    label: String,
    checked: Boolean,
    subtitle: String? = null,
    trailingHint: String? = null,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    val isDark = AnnaTheme.colors.isDark
    val switchColors = SwitchDefaults.colors(
        uncheckedThumbColor = if (isDark) Color(0xFFCBD5E1) else Color.White,
        uncheckedTrackColor = if (isDark) Color(0xFF2B3548) else Color(0xFFE2E8F0),
        uncheckedBorderColor = if (isDark) Color(0xFF64748B) else Color(0xFF94A3B8),
        disabledUncheckedThumbColor = if (isDark) Color(0xFF94A3B8) else Color(0xFFF8FAFC),
        disabledUncheckedTrackColor = if (isDark) Color(0xFF232C3C) else Color(0xFFE9EEF5),
        disabledUncheckedBorderColor = if (isDark) Color(0xFF475569).copy(alpha = 0.55f) else Color(0xFFCBD5E1)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Switch) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!trailingHint.isNullOrBlank()) {
            Text(
                text = trailingHint,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = null,
            colors = switchColors
        )
    }
}

@Composable
private fun QuickSettingsOptionRow(
    label: String,
    selected: Boolean,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun QuickSettingsSubpageHeader(
    title: String,
    onBack: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onBack)
                .padding(end = 8.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ChevronLeft,
                contentDescription = "Back to Translation settings",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Translation settings",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Text(
            text = title,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
private fun QuickSettingsWarningCard(text: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = text,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickReaderControlsSheet(
    config: TranslationConfig,
    activeModelLabel: String,
    onUpdateConfig: (TranslationConfig) -> Unit,
    onDismiss: () -> Unit
) {
    var currentPage by remember { mutableStateOf(QuickSettingsPage.MAIN) }
    val isLegacyTurkish = TranslationConfig.isLegacyTargetLanguage(config.targetLanguage)
    val unsupportedReason = config.unsupportedReason()
    val warningMessage = when {
        isLegacyTurkish -> "Turkish is no longer selectable. Pick a supported target language before translating."
        unsupportedReason != null -> unsupportedReason
        else -> null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(top = 4.dp, bottom = 22.dp)
        ) {
            AnimatedContent(
                targetState = currentPage,
                transitionSpec = {
                    val forward = targetState != QuickSettingsPage.MAIN
                    val enterOffset: (Int) -> Int = { full -> if (forward) full / 6 else -full / 6 }
                    val exitOffset: (Int) -> Int = { full -> if (forward) -full / 6 else full / 6 }
                    (fadeIn(tween(180)) + slideInHorizontally(tween(180), enterOffset)) togetherWith
                        (fadeOut(tween(140)) + slideOutHorizontally(tween(140), exitOffset))
                },
                label = "translation_settings_page"
            ) { page ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (page) {
                        QuickSettingsPage.MAIN -> {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Translation settings",
                                    fontSize = 23.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = activeModelLabel,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(1.dp))
                                Text(
                                    text = "Language and tone apply to your next translation.",
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (warningMessage != null) {
                                QuickSettingsWarningCard(warningMessage)
                            }

                            QuickSettingsGroupCard {
                                QuickSettingsRow(
                                    label = "Translate to",
                                    value = TranslationConfig.targetLabel(config.targetLanguage),
                                    onClick = { currentPage = QuickSettingsPage.TARGET }
                                )
                                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                                QuickSettingsRow(
                                    label = "Translation tone",
                                    value = config.effectiveTone().label,
                                    onClick = { currentPage = QuickSettingsPage.TONE }
                                )
                                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                                QuickSettingsRow(
                                    label = "Source language",
                                    value = sourceShortLabel(config.sourceLanguage),
                                    onClick = { currentPage = QuickSettingsPage.SOURCE }
                                )
                                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                                QuickSettingsRow(
                                    label = "Reading order",
                                    value = readingOrderShortLabel(config.readingDirectionMode),
                                    onClick = { currentPage = QuickSettingsPage.READING_ORDER }
                                )
                            }

                            QuickSettingsGroupCard {
                                QuickSettingsSwitchRow(
                                    label = "Auto-save to Library",
                                    subtitle = if (config.incognitoMode) {
                                        "Paused while Private mode is on. Your saved preference is kept."
                                    } else {
                                        null
                                    },
                                    trailingHint = if (config.incognitoMode) "Paused" else null,
                                    checked = if (config.incognitoMode) false else config.autoSaveToGallery,
                                    enabled = !config.incognitoMode,
                                    onCheckedChange = { enableSave ->
                                        if (!config.incognitoMode) {
                                            onUpdateConfig(config.copy(autoSaveToGallery = enableSave))
                                        }
                                    }
                                )
                            }
                        }

                        QuickSettingsPage.TARGET -> {
                            QuickSettingsSubpageHeader(
                                title = "Translate to",
                                onBack = { currentPage = QuickSettingsPage.MAIN }
                            )

                            if (isLegacyTurkish) {
                                QuickSettingsWarningCard(
                                    "Turkish is no longer selectable. Choose a supported target language below."
                                )
                            }

                            QuickSettingsGroupCard {
                                TranslationConfig.translationTargets.forEachIndexed { idx, lang ->
                                    if (idx > 0) {
                                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                                    }
                                    QuickSettingsOptionRow(
                                        label = targetPickerLabel(lang),
                                        selected = config.targetLanguage == lang,
                                        onClick = { onUpdateConfig(config.copy(targetLanguage = lang)) }
                                    )
                                }
                            }

                            if (config.targetLanguage == "Hindi") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = config.hindiStyle == "natural",
                                        onClick = { onUpdateConfig(config.copy(hindiStyle = "natural")) },
                                        label = { Text("Natural Hindi", fontSize = 12.sp) }
                                    )
                                    FilterChip(
                                        selected = config.hindiStyle == "colloquial",
                                        onClick = { onUpdateConfig(config.copy(hindiStyle = "colloquial")) },
                                        label = { Text("Colloquial / Slang", fontSize = 12.sp) }
                                    )
                                }
                            }

                            Text(
                                text = "Translation versions stay in the Library when you change languages.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }

                        QuickSettingsPage.TONE -> {
                            QuickSettingsSubpageHeader(
                                title = "Translation tone",
                                onBack = { currentPage = QuickSettingsPage.MAIN }
                            )
                            val activeTone = config.effectiveTone()
                            QuickSettingsGroupCard {
                                TranslationTone.entries.forEachIndexed { idx, tone ->
                                    if (idx > 0) {
                                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                                    }
                                    QuickSettingsOptionRow(
                                        label = tone.label,
                                        subtitle = tone.examplePreview,
                                        selected = activeTone == tone,
                                        onClick = {
                                            onUpdateConfig(
                                                config.copy(
                                                    genreTone = tone.label,
                                                    isMatureUncensored = tone.isUncensored
                                                )
                                            )
                                        }
                                    )
                                }
                            }
                        }

                        QuickSettingsPage.SOURCE -> {
                            QuickSettingsSubpageHeader(
                                title = "Source language",
                                onBack = { currentPage = QuickSettingsPage.MAIN }
                            )
                            QuickSettingsGroupCard {
                                SourceLanguage.entries.forEachIndexed { idx, src ->
                                    if (idx > 0) {
                                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                                    }
                                    QuickSettingsOptionRow(
                                        label = sourcePickerLabel(src),
                                        selected = config.sourceLanguage == src,
                                        onClick = { onUpdateConfig(config.copy(sourceLanguage = src)) }
                                    )
                                }
                            }
                        }

                        QuickSettingsPage.READING_ORDER -> {
                            QuickSettingsSubpageHeader(
                                title = "Reading order",
                                onBack = { currentPage = QuickSettingsPage.MAIN }
                            )
                            QuickSettingsGroupCard {
                                ReadingDirectionMode.entries.forEachIndexed { idx, dir ->
                                    if (idx > 0) {
                                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                                    }
                                    QuickSettingsOptionRow(
                                        label = readingOrderPickerLabel(dir),
                                        selected = config.readingDirectionMode == dir,
                                        onClick = { onUpdateConfig(config.copy(readingDirectionMode = dir)) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DraggableReaderActionDockOverlay(
    barsShown: Boolean,
    barsAnimFraction: Float,
    bottomOverlayHeightPx: Int,
    translateAheadEnabled: Boolean,
    isPreparingNextPage: Boolean,
    selectedCount: Int,
    translateContentDescription: String,
    canOpenGallery: Boolean,
    showSaveToLibrary: Boolean,
    showDocPageActions: Boolean,
    canPrevDocPage: Boolean,
    canNextDocPage: Boolean,
    onToggleAhead: () -> Unit,
    onOpenGallery: () -> Unit,
    onSaveToLibrary: () -> Unit,
    onPrevDocPage: () -> Unit,
    onNextDocPage: () -> Unit,
    onTranslate: () -> Unit,
    onRevealBars: () -> Unit
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var userCollapsedManually by remember { mutableStateOf(false) }
    LaunchedEffect(barsShown) {
        if (!barsShown) {
            userCollapsedManually = false
        }
    }

    val isExpanded = barsShown && !userCollapsedManually
    val expandFraction by animateFloatAsState(
        targetValue = if (isExpanded) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.88f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "dock_collapse_morph"
    )
    var snapToRightEdge by rememberSaveable { mutableStateOf(true) }
    var customOffsetYPx by rememberSaveable { mutableFloatStateOf(0f) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val viewportW = constraints.maxWidth.toFloat()
        val viewportH = constraints.maxHeight.toFloat()

        var expandedDockHeightPx by remember { mutableIntStateOf(0) }
        var handleWidthPx by remember { mutableIntStateOf(0) }
        var handleHeightPx by remember { mutableIntStateOf(0) }

        val activeControlHeightPx = if (isExpanded) {
            expandedDockHeightPx.takeIf { it > 0 } ?: with(density) { 44.dp.toPx().roundToInt() }
        } else {
            handleHeightPx.takeIf { it > 0 } ?: with(density) { 42.dp.toPx().roundToInt() }
        }

        val defaultBottomMarginPx = with(density) { 10.dp.toPx() }
        val bottomClearancePx = (bottomOverlayHeightPx * barsAnimFraction) + defaultBottomMarginPx
        val topSafeMarginPx = with(density) { 10.dp.toPx() }
        val maxUpwardTravelPx = -(viewportH - topSafeMarginPx - bottomClearancePx - activeControlHeightPx).coerceAtLeast(0f)
        val clampedCustomY = customOffsetYPx.coerceIn(maxUpwardTravelPx, 0f)
        val effectiveYOffsetPx = (clampedCustomY - bottomClearancePx).roundToInt()

        val handleWidthResolved = if (handleWidthPx > 0) handleWidthPx.toFloat() else with(density) { 44.dp.toPx() }
        val maxHandleX = (viewportW - handleWidthResolved).coerceAtLeast(0f)
        val restingHandleX = if (snapToRightEdge) maxHandleX else 0f
        val animatedHandleX = remember { Animatable(restingHandleX) }
        var isDraggingHandle by remember { mutableStateOf(false) }

        LaunchedEffect(restingHandleX, isDraggingHandle) {
            if (!isDraggingHandle) {
                animatedHandleX.snapTo(restingHandleX)
            }
        }

        if (expandFraction > 0.02f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 12.dp)
                    .offset { IntOffset(0, effectiveYOffsetPx) }
                    .onGloballyPositioned { expandedDockHeightPx = it.size.height }
                    .graphicsLayer {
                        alpha = expandFraction
                        val s = 0.92f + (0.08f * expandFraction)
                        scaleX = s
                        scaleY = s
                    }
            ) {
                ChapterReaderActionDock(
                    translateAheadEnabled = translateAheadEnabled,
                    isPreparingNextPage = isPreparingNextPage,
                    selectedCount = selectedCount,
                    translateContentDescription = translateContentDescription,
                    canOpenGallery = canOpenGallery,
                    showSaveToLibrary = showSaveToLibrary,
                    showDocPageActions = showDocPageActions,
                    canPrevDocPage = canPrevDocPage,
                    canNextDocPage = canNextDocPage,
                    enabled = isExpanded,
                    onToggleAhead = onToggleAhead,
                    onOpenGallery = onOpenGallery,
                    onSaveToLibrary = onSaveToLibrary,
                    onPrevDocPage = onPrevDocPage,
                    onNextDocPage = onNextDocPage,
                    onTranslate = onTranslate,
                    onCollapse = { userCollapsedManually = true },
                    onVerticalDrag = { deltaY ->
                        customOffsetYPx = (customOffsetYPx + deltaY).coerceIn(maxUpwardTravelPx, 0f)
                    }
                )
            }
        }

        val currentViewportW by rememberUpdatedState(viewportW)
        val currentMaxHandleX by rememberUpdatedState(maxHandleX)
        val currentRestingHandleX by rememberUpdatedState(restingHandleX)
        val currentMaxUpwardTravelPx by rememberUpdatedState(maxUpwardTravelPx)
        val currentHandleWidthResolved by rememberUpdatedState(handleWidthResolved)
        val currentIsExpanded by rememberUpdatedState(isExpanded)

        if (expandFraction < 0.98f) {
            val tabFraction = (1f - expandFraction).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset { IntOffset(animatedHandleX.value.roundToInt(), effectiveYOffsetPx) }
                    .onGloballyPositioned {
                        handleWidthPx = it.size.width
                        handleHeightPx = it.size.height
                    }
                    .graphicsLayer {
                        val edgeSlidePx = handleWidthResolved * (1f - tabFraction)
                        translationX = if (snapToRightEdge) edgeSlidePx else -edgeSlidePx
                        alpha = tabFraction
                    }
                    .then(
                        if (!isExpanded) {
                            Modifier.pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = {
                                        if (!currentIsExpanded) isDraggingHandle = true
                                    },
                                    onDragEnd = {
                                        isDraggingHandle = false
                                        val center = animatedHandleX.value + (currentHandleWidthResolved / 2f)
                                        val targetRight = center >= (currentViewportW / 2f)
                                        snapToRightEdge = targetRight
                                        val targetX = if (targetRight) currentMaxHandleX else 0f
                                        scope.launch {
                                            animatedHandleX.animateTo(
                                                targetValue = targetX,
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                                    stiffness = Spring.StiffnessMedium
                                                )
                                            )
                                        }
                                    },
                                    onDragCancel = {
                                        isDraggingHandle = false
                                        scope.launch { animatedHandleX.snapTo(currentRestingHandleX) }
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val nextX = (animatedHandleX.value + dragAmount.x).coerceIn(0f, currentMaxHandleX)
                                        scope.launch { animatedHandleX.snapTo(nextX) }
                                        customOffsetYPx = (customOffsetYPx + dragAmount.y).coerceIn(currentMaxUpwardTravelPx, 0f)
                                    }
                                )
                            }
                        } else {
                            Modifier
                        }
                    )
            ) {
                CollapsedReaderEdgeHandle(
                    snappedRight = snapToRightEdge,
                    selectedCount = selectedCount,
                    translateAheadEnabled = translateAheadEnabled,
                    enabled = !isExpanded,
                    onClick = {
                        userCollapsedManually = false
                        onRevealBars()
                    }
                )
            }
        }
    }
}

@Composable
private fun CollapsedReaderEdgeHandle(
    snappedRight: Boolean,
    selectedCount: Int,
    translateAheadEnabled: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val isDark = AnnaTheme.colors.isDark
    val containerColor = if (isDark) Color(0xDF141A24) else Color(0xEFFFFFFF)
    val borderColor = if (isDark) Color(0x33FFFFFF) else MaterialTheme.colorScheme.outlineVariant
    val chevronTint = if (isDark) Color(0xFFCBD5E1) else MaterialTheme.colorScheme.onSurfaceVariant
    val sparkleTint = if (isDark) Color(0xFF60A5FA) else MaterialTheme.colorScheme.primary
    val shape = if (snappedRight) {
        RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)
    } else {
        RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp)
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        color = containerColor,
        shadowElevation = 4.dp,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = Modifier.height(42.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(
                start = if (snappedRight) 10.dp else 8.dp,
                end = if (snappedRight) 8.dp else 10.dp
            )
        ) {
            if (snappedRight) {
                Icon(
                    imageVector = Icons.Default.ChevronLeft,
                    contentDescription = "Expand translation controls",
                    tint = chevronTint,
                    modifier = Modifier.size(14.dp)
                )
            }
            Box(contentAlignment = Alignment.TopEnd) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = "Open translation bar",
                    tint = sparkleTint,
                    modifier = Modifier.size(17.dp)
                )
                if (selectedCount > 0 || translateAheadEnabled) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (selectedCount > 0) Color(0xFF34D399) else MaterialTheme.colorScheme.primary)
                    )
                }
            }
            if (!snappedRight) {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = "Expand translation controls",
                    tint = chevronTint,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun ChapterReaderActionDock(
    translateAheadEnabled: Boolean,
    isPreparingNextPage: Boolean,
    selectedCount: Int,
    translateContentDescription: String,
    canOpenGallery: Boolean,
    showSaveToLibrary: Boolean,
    showDocPageActions: Boolean,
    canPrevDocPage: Boolean,
    canNextDocPage: Boolean,
    enabled: Boolean,
    onToggleAhead: () -> Unit,
    onOpenGallery: () -> Unit,
    onSaveToLibrary: () -> Unit,
    onPrevDocPage: () -> Unit,
    onNextDocPage: () -> Unit,
    onTranslate: () -> Unit,
    onCollapse: () -> Unit,
    onVerticalDrag: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnVerticalDrag by rememberUpdatedState(onVerticalDrag)
    var showOverflowMenu by remember { mutableStateOf(false) }

    val isDark = AnnaTheme.colors.isDark
    val dockContainerColor = if (isDark) Color(0xEA141A24) else Color(0xF0FFFFFF)
    val dockBorderColor = if (isDark) Color(0x2EFFFFFF) else MaterialTheme.colorScheme.outlineVariant
    val dockContentColor = if (isDark) Color(0xFFF1F5F9) else MaterialTheme.colorScheme.onSurface
    val dockMutedColor = if (isDark) Color(0xB3CBD5E1) else MaterialTheme.colorScheme.onSurfaceVariant
    val splitPillBorderColor = if (isDark) Color(0x3DFFFFFF) else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val translateHalfBg = if (isDark) Color(0xCC1E3A5F) else MaterialTheme.colorScheme.primaryContainer
    val translateHalfFg = if (isDark) Color(0xFFEFF6FF) else MaterialTheme.colorScheme.onPrimaryContainer
    val translateIconTint = if (isDark) Color(0xFF93C5FD) else MaterialTheme.colorScheme.primary
    val aheadHalfBg = if (translateAheadEnabled) {
        MaterialTheme.colorScheme.primary
    } else if (isDark) {
        Color(0x22FFFFFF)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
    }
    val aheadHalfFg = if (translateAheadEnabled) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        dockContentColor
    }
    val dividerColor = if (translateAheadEnabled) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
    } else {
        splitPillBorderColor
    }
    val overflowBg = if (isDark) Color(0x1EFFFFFF) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
    ) {
        AnimatedVisibility(
            visible = isPreparingNextPage,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(140))
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = dockContainerColor,
                border = BorderStroke(0.75.dp, dockBorderColor),
                shadowElevation = 2.dp
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(10.dp),
                        strokeWidth = 1.5.dp,
                        color = translateIconTint
                    )
                    Text(
                        text = "Preparing next page…",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = dockContentColor,
                        maxLines = 1
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = dockContainerColor,
            shadowElevation = 6.dp,
            border = BorderStroke(0.75.dp, dockBorderColor),
            modifier = Modifier.then(
                if (enabled) {
                    Modifier.pointerInput(Unit) {
                        detectVerticalDragGestures { change, dragAmount ->
                            change.consume()
                            currentOnVerticalDrag(dragAmount)
                        }
                    }
                } else {
                    Modifier
                }
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 5.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.DragIndicator,
                    contentDescription = "Drag bar vertically",
                    tint = dockMutedColor,
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .size(16.dp)
                )

                // Split pill button: Translate | Ahead
                Surface(
                    shape = RoundedCornerShape(17.dp),
                    color = Color.Transparent,
                    border = BorderStroke(0.8.dp, splitPillBorderColor),
                    modifier = Modifier.height(34.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .fillMaxHeight()
                                .background(translateHalfBg)
                                .clickable(
                                    enabled = enabled,
                                    onClickLabel = translateContentDescription,
                                    onClick = onTranslate
                                )
                                .padding(start = 10.dp, end = 9.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = translateContentDescription,
                                tint = translateIconTint,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (selectedCount > 0) "Translate ($selectedCount)" else "Translate",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = translateHalfFg,
                                maxLines = 1,
                                softWrap = false
                            )
                        }

                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(20.dp)
                                .background(dividerColor)
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .fillMaxHeight()
                                .background(aheadHalfBg)
                                .clickable(
                                    enabled = enabled,
                                    onClickLabel = if (translateAheadEnabled) "Disable Translate Ahead" else "Enable Translate Ahead",
                                    onClick = onToggleAhead
                                )
                                .padding(start = 8.dp, end = 10.dp)
                        ) {
                            if (translateAheadEnabled) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = aheadHalfFg,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                            Text(
                                text = "Ahead",
                                fontSize = 12.sp,
                                fontWeight = if (translateAheadEnabled) FontWeight.SemiBold else FontWeight.Medium,
                                color = aheadHalfFg,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                Box {
                    Surface(
                        onClick = { showOverflowMenu = true },
                        enabled = enabled,
                        shape = CircleShape,
                        color = overflowBg,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.MoreHoriz,
                                contentDescription = "More reader actions",
                                tint = dockContentColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        DropdownMenuItem(
                            text = { Text("Page gallery", fontSize = 13.5.sp) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.PhotoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            enabled = canOpenGallery,
                            onClick = {
                                showOverflowMenu = false
                                onOpenGallery()
                            }
                        )
                        if (showSaveToLibrary) {
                            DropdownMenuItem(
                                text = { Text("Save to Library", fontSize = 13.5.sp) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.BookmarkAdd,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    onSaveToLibrary()
                                }
                            )
                        }
                        if (showDocPageActions) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            DropdownMenuItem(
                                text = { Text("Previous page", fontSize = 13.5.sp) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.ChevronLeft,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                enabled = canPrevDocPage,
                                onClick = {
                                    showOverflowMenu = false
                                    onPrevDocPage()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Next page", fontSize = 13.5.sp) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                enabled = canNextDocPage,
                                onClick = {
                                    showOverflowMenu = false
                                    onNextDocPage()
                                }
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        DropdownMenuItem(
                            text = { Text("Hide toolbar", fontSize = 13.5.sp) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.VisibilityOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onCollapse()
                            }
                        )
                    }
                }
            }
        }
    }
}
