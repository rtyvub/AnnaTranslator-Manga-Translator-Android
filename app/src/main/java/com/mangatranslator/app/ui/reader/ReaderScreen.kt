package com.mangatranslator.app.ui.reader

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color as AndroidColor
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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mangatranslator.app.R
import com.mangatranslator.app.core.AppConstants
import com.mangatranslator.app.data.local.LibrarySeriesGroup
import com.mangatranslator.app.data.local.SavedBatchCheckpoint
import com.mangatranslator.app.domain.model.AppThemeMode
import com.mangatranslator.app.domain.model.DomSyncStatus
import com.mangatranslator.app.domain.model.PipelineMetrics
import com.mangatranslator.app.domain.model.ProcessingMode
import com.mangatranslator.app.domain.model.ProgressEdge
import com.mangatranslator.app.domain.model.ReadingDirectionMode
import com.mangatranslator.app.domain.model.SmartScrollMode
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.ui.editor.RegionEditorScreen
import com.mangatranslator.app.ui.history.HistoryScreen
import com.mangatranslator.app.ui.settings.ApiKeySetupDialog
import com.mangatranslator.app.ui.settings.SettingsScreen
import com.mangatranslator.app.ui.theme.AnnaTheme
import com.mangatranslator.app.webview.AdBlocker
import com.mangatranslator.app.webview.MangaJsBridge
import com.mangatranslator.app.webview.MangaWebViewClient

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ReaderScreen(
    viewModel: ReaderViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val historyItems by viewModel.historyItems.collectAsState()
    val libraryGroups by viewModel.libraryGroups.collectAsState()

    // Extract stable sub-values to prevent unnecessary recompositions in child composables.
    // When batch progress updates change `isTranslating` or `progressStage`, only the reader
    // tab's progress indicator recomposes — the bottom bar, settings tab, and library tab
    // read these stable values and skip recomposition when they haven't changed.
    val activeTab = uiState.activeTab
    val config = uiState.config

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var webViewClientRef by remember { mutableStateOf<MangaWebViewClient?>(null) }
    var factoryInitialLoadedUrl by remember { mutableStateOf<String?>(null) }
    var showQuickControls by remember { mutableStateOf(false) }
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

    // Reactive DOM sync: automatically applies completed translations to the live WebView DOM
    // even if translation finished while viewing Library or Settings.
    LaunchedEffect(activeTab, uiState.standaloneOriginalBitmap, uiState.detectedImages, webViewRef, webViewClientRef) {
        if (activeTab != AppTab.READER || uiState.standaloneOriginalBitmap != null) return@LaunchedEffect
        val wv = webViewRef ?: return@LaunchedEffect
        val client = webViewClientRef ?: return@LaunchedEffect
        uiState.detectedImages.forEach { target ->
            val output = target.outputState
            if (target.isTranslated && output != null && output.domSyncStatus == DomSyncStatus.PENDING) {
                client.replaceImageInDom(
                    webView = wv,
                    imageId = target.id,
                    dataUri = output.renderedDataUri,
                    fallbackOriginalSrc = target.originalSrc
                ) { success, reason ->
                    viewModel.markDomSyncResult(target.id, target.sourceState.version, success, reason)
                }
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
                viewModel.reTranslateEditorRegion(regionId, currentRegions) { imageId, dataUri ->
                    val client = webViewClientRef
                    val webView = webViewRef
                    if (client != null && webView != null) {
                        val orig = uiState.detectedImages.firstOrNull { it.id == imageId }?.originalSrc.orEmpty()
                        client.replaceImageInDom(webView, imageId, dataUri, orig)
                    }
                }
            },
            onRunOcrForBox = { box2d -> viewModel.runOcrOnEditorRegion(box2d) },
            onRegionsUpdated = { updatedRegions ->
                viewModel.applyRegionEdits(updatedRegions) { imageId, dataUri ->
                    val client = webViewClientRef
                    val webView = webViewRef
                    if (client != null && webView != null) {
                        val orig = uiState.detectedImages.firstOrNull { it.id == imageId }?.originalSrc.orEmpty()
                        client.replaceImageInDom(webView, imageId, dataUri, orig)
                    }
                }
            },
            onExportPng = { viewModel.exportCurrentOrHistory() },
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
    var topOverlayHeightPx by remember { mutableIntStateOf(0) }
    var topOverlayTotalHeightPx by remember { mutableIntStateOf(0) }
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
        animationSpec = tween(durationMillis = 220),
        label = "reader_chrome_anim"
    )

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
            allowlistRaw = config.adBlockAllowlist
        )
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

                        MinimalHomeScreen(
                            addressInput = uiState.addressBarInput,
                            activeDocTitle = uiState.activeDocumentSession?.let { "${it.title} (${it.translatedCount}/${it.totalPages})" },
                            recentGroups = libraryGroups.take(2),
                            onAddressChange = { viewModel.updateAddressInput(it) },
                            onPickImage = { imagePickerLauncher.launch("image/*") },
                            onPasteImage = { viewModel.pasteImageFromClipboard() },
                            onPickDocument = {
                                val doc = uiState.activeDocumentSession
                                if (doc != null) {
                                    viewModel.openActiveDocumentGallery()
                                } else {
                                    launchDocumentPicker()
                                }
                            },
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
                    // Full-bleed Reader Viewport (never resized on scroll, avoiding WebView reflow jitter)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(readerCanvasColor)
                            .statusBarsPadding()
                            .navigationBarsPadding()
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
                                        .graphicsLayer {
                                            translationY = barsAnimState.value * topOverlayHeightPx
                                        }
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
                                }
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
                                                layoutParams = ViewGroup.LayoutParams(
                                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                                    ViewGroup.LayoutParams.MATCH_PARENT
                                                )
                                                setBackgroundColor(readerCanvasColor.toArgb())
                                                settings.apply {
                                                    javaScriptEnabled = true
                                                    domStorageEnabled = true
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
                                                    cacheMode = WebSettings.LOAD_DEFAULT
                                                }
                                                viewModel.setUserAgent(settings.userAgentString)

                                                var scrollAccum = 0
                                                setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
                                                    val dy = scrollY - oldScrollY
                                                    if (scrollY <= 24) {
                                                        scrollAccum = 0
                                                        readerBarsVisible = true
                                                        return@setOnScrollChangeListener
                                                    }
                                                    if ((dy > 0 && scrollAccum < 0) || (dy < 0 && scrollAccum > 0)) {
                                                        scrollAccum = 0
                                                    }
                                                    scrollAccum += dy
                                                    if (scrollAccum > 48) {
                                                        readerBarsVisible = false
                                                        scrollAccum = 0
                                                    } else if (scrollAccum < -32) {
                                                        readerBarsVisible = true
                                                        scrollAccum = 0
                                                    }
                                                }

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
                                                    }
                                                ).apply {
                                                    updateAdBlockConfig(
                                                        enabled = config.adBlockEnabled,
                                                        strictPopups = config.popupBlockStrict,
                                                        allowlistRaw = config.adBlockAllowlist
                                                    )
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

                                                    override fun onCreateWindow(
                                                        view: WebView?,
                                                        isDialog: Boolean,
                                                        isUserGesture: Boolean,
                                                        resultMsg: android.os.Message?
                                                    ): Boolean {
                                                        val hit = view?.hitTestResult
                                                        val hitExtra = hit?.extra
                                                        if (!isUserGesture && (client.isSiteShieldActive() || client.popupBlockStrict)) {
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
                                                        viewModel.reportBlockedPopup(dlUrl)
                                                    }
                                                }

                                                val bridge = MangaJsBridge(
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
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            translationY = barsAnimState.value * topOverlayHeightPx
                                        }
                                )
                            }
                        }

                        // Seamless surface backing directly under the sliding top bar so transitions never flash canvas background
                        if (topOverlayHeightPx > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .height(with(density) { topOverlayHeightPx.toDp() })
                                    .graphicsLayer {
                                        translationY = -(1f - barsAnimState.value) * topOverlayHeightPx
                                    }
                                    .background(MaterialTheme.colorScheme.surface)
                            )
                        }

                        // Subtle reveal handle at top edge when reader bars auto-hide (helps on horizontal/nested scroll sites)
                        if (!barsShown && !uiState.isTranslating) {
                            Surface(
                                onClick = { readerBarsVisible = true },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                                shadowElevation = 2.dp,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = "Show Controls",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .padding(horizontal = 12.dp, vertical = 2.dp)
                                        .size(16.dp)
                                )
                            }
                        }

                        // Redesigned compact floating Chapter Action Dock (tucks cleanly downward when bottom bars slide away)
                        val showFloatingTranslate = hasActiveContent &&
                            !uiState.isTranslating &&
                            !isBatchBusy &&
                            (uiState.standaloneOriginalBitmap == null || uiState.standaloneTranslatedBitmap == null)

                        if (showFloatingTranslate) {
                            val chapterImages = uiState.detectedImages
                            val untranslatedIds = remember(chapterImages) {
                                chapterImages.filter { !it.isTranslated }.map { it.id }.toSet()
                            }
                            val untranslatedCount = untranslatedIds.size
                            val validSelectedCount = remember(chapterImages, uiState.selectedWebImageIds) {
                                uiState.selectedWebImageIds.count { id -> id in untranslatedIds }
                            }
                            val isAllSelected = untranslatedCount > 1 &&
                                untranslatedIds.isNotEmpty() &&
                                uiState.selectedWebImageIds.containsAll(untranslatedIds)

                            ChapterReaderActionDock(
                                isWebMode = uiState.standaloneOriginalBitmap == null,
                                totalChapterPages = chapterImages.size,
                                translatedPages = chapterImages.count { it.isTranslated },
                                untranslatedCount = untranslatedCount,
                                selectedCount = validSelectedCount,
                                isAllSelected = isAllSelected,
                                onOpenGallery = { viewModel.openWebGallery() },
                                onToggleAll = { viewModel.toggleSelectAllWebImages() },
                                onTranslate = {
                                    val client = webViewClientRef
                                    val webView = webViewRef
                                    if (uiState.standaloneOriginalBitmap != null || (client != null && webView != null)) {
                                        if (validSelectedCount > 0 && uiState.standaloneOriginalBitmap == null && client != null && webView != null) {
                                            viewModel.translateSelectedWebImages { _, _ -> }
                                        } else if (client != null && webView != null && uiState.standaloneOriginalBitmap == null) {
                                            client.getCurrentViewportImageId(webView) { visibleId ->
                                                viewModel.translateActiveContent(visibleId) { _, _ -> }
                                            }
                                        } else {
                                            viewModel.translateActiveContent(null) { _, _ -> }
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .graphicsLayer {
                                        translationY = -((bottomNavOnlyHeightPx + bottomToolsHeightPx) * barsAnimState.value)
                                    }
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
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .graphicsLayer {
                                            translationY = barsAnimState.value * topOverlayHeightPx
                                        }
                                )
                            }
                        }
                    }

                    // Top Overlay Chrome (slim omnibar or standalone bar, smoothly translates off-screen on scroll)
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .onGloballyPositioned { topOverlayTotalHeightPx = it.size.height }
                            .graphicsLayer {
                                val slidePx = if (topOverlayTotalHeightPx > 0) topOverlayTotalHeightPx else topOverlayHeightPx
                                translationY = -(1f - barsAnimState.value) * slidePx
                                alpha = (barsAnimState.value * 2f).coerceIn(0f, 1f)
                            }
                            .background(MaterialTheme.colorScheme.surface)
                            .statusBarsPadding()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { topOverlayHeightPx = it.size.height }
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
                                onToggleShield = {
                                    if (activeHost.isNotBlank()) {
                                        viewModel.toggleAdBlockForCurrentSite(activeHost)
                                    }
                                },
                                modelSummary = activeModelSummary,
                                isDarkTheme = isDarkActive,
                                onToggleTheme = onQuickToggleTheme,
                                onOpenQuickControls = { showQuickControls = true },
                                onResetSeriesCast = { viewModel.resetActiveSeriesCastMemory() },
                                onImportImage = { imagePickerLauncher.launch("image/*") },
                                onImportDocument = { launchDocumentPicker() },
                                onPasteImage = { viewModel.pasteImageFromClipboard() },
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
                    onExport = { entity -> viewModel.exportCurrentOrHistory(entity) },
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
                    val diagnosticsMetrics = uiState.lastMetrics
                    if (uiState.config.advancedDiagnosticsEnabled && diagnosticsMetrics != null && hasTranslated && !uiState.isTranslating) {
                        ExpandableDiagnosticsPanel(
                            metrics = diagnosticsMetrics,
                            fallbackModelName = uiState.config.modelName,
                            expanded = uiState.isDiagnosticsExpanded,
                            onToggleExpand = { viewModel.toggleDiagnosticsExpanded() }
                        )
                    }

                    if (hasTranslated && !uiState.isTranslating) {
                        TranslatedPageToolbar(
                            showingOriginal = uiState.standaloneShowOriginal,
                            showReTranslate = uiState.standaloneOriginalBitmap != null,
                            onToggleOriginal = {
                                if (uiState.standaloneOriginalBitmap != null) {
                                    viewModel.toggleStandaloneOriginal()
                                } else {
                                    val client = webViewClientRef
                                    val webView = webViewRef
                                    val targetId = uiState.lastTranslatedWebImageId
                                        ?: uiState.detectedImages.firstOrNull { it.isTranslated }?.id
                                    if (client != null && webView != null && targetId != null) {
                                        val orig = uiState.detectedImages.firstOrNull { it.id == targetId }?.originalSrc.orEmpty()
                                        client.toggleOriginalInDom(webView, targetId, orig)
                                    }
                                }
                            },
                            onReTranslate = {
                                viewModel.translateActiveContent(null) { _, _ -> }
                            },
                            onEdit = { viewModel.openEditorForCurrentPage() },
                            onSave = { viewModel.exportCurrentOrHistory() },
                            onShare = { viewModel.shareCurrentOrHistory() }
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
            onDismiss = { viewModel.closeWebGallery() }
        )
    }

    if (uiState.isDocumentGalleryOpen && uiState.activeDocumentSession != null) {
        val activeDoc = uiState.activeDocumentSession!!
        DocumentGalleryModal(
            session = activeDoc,
            selectedIndices = uiState.selectedDocPageIndices,
            batchState = uiState.batchState,
            isDocumentBatchRunning = uiState.isDocumentBatchActive || (uiState.isTranslating && uiState.isDocumentBatchActive),
            onToggleSelect = { viewModel.toggleDocPageSelection(it) },
            onSelectAllPending = { viewModel.selectAllPendingDocPages() },
            onClearSelection = { viewModel.clearDocPageSelection() },
            onTranslateSelectedOrAll = { viewModel.translateSelectedDocumentPages() },
            onTranslateSinglePage = { viewModel.translateSingleDocumentPage(it) },
            onViewTranslatedPage = { viewModel.viewTranslatedDocPageInReader(it) },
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
        val activeHost = remember(uiState.currentUrl) {
            runCatching { android.net.Uri.parse(uiState.currentUrl).host?.lowercase()?.removePrefix("www.") }.getOrNull().orEmpty()
        }
        QuickReaderControlsSheet(
            config = config,
            activeHost = activeHost,
            hasSeriesResetAction = hasActiveContent,
            onUpdateConfig = { updated -> viewModel.updateConfig(updated, showMessage = false) },
            onToggleSiteAdBlock = {
                if (activeHost.isNotBlank()) viewModel.toggleAdBlockForCurrentSite(activeHost)
            },
            onResetSeriesCast = { viewModel.resetActiveSeriesCastMemory() },
            onDismiss = { showQuickControls = false }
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
    onToggleShield: () -> Unit,
    modelSummary: String,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenQuickControls: () -> Unit,
    onResetSeriesCast: () -> Unit,
    onImportImage: () -> Unit,
    onImportDocument: () -> Unit,
    onPasteImage: () -> Unit,
    onCloseReader: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    var isEditing by remember { mutableStateOf(false) }
    var sawFocus by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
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
                                        text = "Enter manga or webtoon URL…",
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

                // Overflow menu with Chrome-style quick strip, model info, import actions & Close Reader
                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Reader menu",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.widthIn(min = 236.dp)
                    ) {
                        // Chrome-style 4-icon strip: Back | Forward | Shield | Controls
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OmnibarStripAction(
                                icon = Icons.AutoMirrored.Filled.ArrowBack,
                                label = "Back",
                                enabled = canGoBack,
                                tint = MaterialTheme.colorScheme.onSurface,
                                onClick = {
                                    showMenu = false
                                    onBack()
                                }
                            )
                            OmnibarStripAction(
                                icon = Icons.AutoMirrored.Filled.ArrowForward,
                                label = "Forward",
                                enabled = canGoForward,
                                tint = MaterialTheme.colorScheme.onSurface,
                                onClick = {
                                    showMenu = false
                                    onForward()
                                }
                            )
                            OmnibarStripAction(
                                icon = Icons.Default.Shield,
                                label = if (isShieldActive) "Shield" else "Paused",
                                enabled = showShield,
                                tint = if (isShieldActive) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                onClick = {
                                    showMenu = false
                                    onToggleShield()
                                }
                            )
                            OmnibarStripAction(
                                icon = Icons.Default.Tune,
                                label = "Controls",
                                enabled = true,
                                tint = MaterialTheme.colorScheme.primary,
                                onClick = {
                                    showMenu = false
                                    onOpenQuickControls()
                                }
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        text = "Active Translator",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = modelSummary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showMenu = false
                                onOpenQuickControls()
                            }
                        )

                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (isDarkTheme) "Dark Mode: On" else "Dark Mode: Off",
                                    fontSize = 13.5.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showMenu = false
                                onToggleTheme()
                            }
                        )

                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Reset Series Cast Memory",
                                    fontSize = 13.5.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showMenu = false
                                onResetSeriesCast()
                            }
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        DropdownMenuItem(
                            text = { Text("Import Image", fontSize = 13.5.sp) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Image,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showMenu = false
                                onImportImage()
                            }
                        )

                        DropdownMenuItem(
                            text = { Text("Import PDF / CBZ", fontSize = 13.5.sp) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.PictureAsPdf,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showMenu = false
                                onImportDocument()
                            }
                        )

                        DropdownMenuItem(
                            text = { Text("Paste Image", fontSize = 13.5.sp) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.ContentPaste,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showMenu = false
                                onPasteImage()
                            }
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Close Reader / Home",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showMenu = false
                                onCloseReader()
                            }
                        )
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

@Composable
private fun OmnibarStripAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
            }
        )
    }
}

@Composable
private fun MinimalHomeScreen(
    addressInput: String,
    activeDocTitle: String?,
    recentGroups: List<LibrarySeriesGroup>,
    onAddressChange: (String) -> Unit,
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
                            text = "Enter comic URL or paste link…",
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
private fun TranslatedPageToolbar(
    showingOriginal: Boolean,
    showReTranslate: Boolean,
    onToggleOriginal: () -> Unit,
    onReTranslate: () -> Unit,
    onEdit: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit
) {
    Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(
                onClick = onToggleOriginal,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Icon(
                    Icons.Default.Compare,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (showingOriginal) "Show Translated" else "Original",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (showReTranslate) {
                    IconButton(onClick = onReTranslate, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Refresh, contentDescription = "Re-translate Page", modifier = Modifier.size(18.dp))
                    }
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit Regions", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onSave, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.SaveAlt, contentDescription = "Save PNG", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onShare, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Share, contentDescription = "Share PNG", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun QuickReaderControlsSheet(
    config: TranslationConfig,
    activeHost: String,
    hasSeriesResetAction: Boolean,
    onUpdateConfig: (TranslationConfig) -> Unit,
    onToggleSiteAdBlock: () -> Unit,
    onResetSeriesCast: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Quick Reader Controls",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            Text("Target Language", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("English", "Hindi").forEach { lang ->
                    FilterChip(
                        selected = config.targetLanguage == lang,
                        onClick = { onUpdateConfig(config.copy(targetLanguage = lang)) },
                        label = { Text(lang, fontSize = 12.sp) }
                    )
                }
            }

            if (config.targetLanguage == "Hindi") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = config.hindiStyle == "natural",
                        onClick = { onUpdateConfig(config.copy(hindiStyle = "natural")) },
                        label = { Text("Natural Hindi", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = config.hindiStyle == "colloquial",
                        onClick = { onUpdateConfig(config.copy(hindiStyle = "colloquial")) },
                        label = { Text("Colloquial / Slang", fontSize = 11.sp) }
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
                        selected = config.readingDirectionMode == dir,
                        onClick = { onUpdateConfig(config.copy(readingDirectionMode = dir)) },
                        label = { Text(dir.label, fontSize = 11.sp) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Smart Comic Scrolling", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(
                        if (config.smartScrollEnabled) "Enhanced Vertical/Horizontal comic mode ON" else "OFF — Website's original scroll unchanged",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = config.smartScrollEnabled,
                    onCheckedChange = { onUpdateConfig(config.copy(smartScrollEnabled = it)) }
                )
            }

            if (config.smartScrollEnabled) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SmartScrollMode.entries.forEach { sMode ->
                        FilterChip(
                            selected = config.smartScrollMode == sMode,
                            onClick = { onUpdateConfig(config.copy(smartScrollMode = sMode)) },
                            label = { Text(sMode.label, fontSize = 11.sp) }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("RAM-Only Incognito Mode", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "Do not save new pages to Library",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = config.incognitoMode,
                    onCheckedChange = { onUpdateConfig(config.copy(incognitoMode = it)) }
                )
            }

            if (activeHost.isNotBlank()) {
                val allowSet = remember(config.adBlockAllowlist) {
                    AdBlocker.parseAllowlist(config.adBlockAllowlist)
                }
                val isSiteProtected = config.adBlockEnabled && !AdBlocker.isHostAllowlisted(activeHost, allowSet)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Ad & Popup Blocking ($activeHost)", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(
                            if (isSiteProtected) "Active on this website" else "Paused / Allowlisted",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = isSiteProtected,
                        onCheckedChange = {
                            if (!config.adBlockEnabled) {
                                onUpdateConfig(config.copy(adBlockEnabled = true))
                            } else {
                                onToggleSiteAdBlock()
                            }
                        }
                    )
                }
            }

            Text("App Theme", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = config.appThemeMode == mode,
                        onClick = { onUpdateConfig(config.copy(appThemeMode = mode)) },
                        label = { Text(mode.label, fontSize = 12.sp) }
                    )
                }
            }

            if (hasSeriesResetAction) {
                OutlinedButton(
                    onClick = {
                        onResetSeriesCast()
                        onDismiss()
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Reset Series Cast & Gender Memory", fontSize = 12.5.sp)
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ChapterReaderActionDock(
    isWebMode: Boolean,
    totalChapterPages: Int,
    translatedPages: Int,
    untranslatedCount: Int,
    selectedCount: Int,
    isAllSelected: Boolean,
    onOpenGallery: () -> Unit,
    onToggleAll: () -> Unit,
    onTranslate: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp)
        ) {
            if (isWebMode && totalChapterPages > 0) {
                Surface(
                    onClick = onOpenGallery,
                    shape = RoundedCornerShape(17.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.height(34.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = "Chapter Images",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (selectedCount > 0 && !isAllSelected) "Selected" else "Images",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        val countBadgeText = when {
                            selectedCount > 0 && !isAllSelected -> "$selectedCount/$totalChapterPages"
                            translatedPages > 0 -> "$translatedPages/$totalChapterPages"
                            else -> "$totalChapterPages"
                        }
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = countBadgeText,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                if (untranslatedCount > 1) {
                    Surface(
                        onClick = onToggleAll,
                        shape = RoundedCornerShape(17.dp),
                        color = if (isAllSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        },
                        border = if (isAllSelected) {
                            BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                        } else null,
                        modifier = Modifier.height(34.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DoneAll,
                                contentDescription = "Select all chapter pages",
                                tint = if (isAllSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "All",
                                fontSize = 12.sp,
                                fontWeight = if (isAllSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isAllSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Surface(
                onClick = onTranslate,
                shape = RoundedCornerShape(17.dp),
                color = Color.Transparent,
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(brush = AnnaTheme.colors.heroTranslateGradient)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(horizontal = 14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                    val translateLabel = when {
                        !isWebMode -> "Translate"
                        selectedCount > 0 -> "Translate ($selectedCount)"
                        else -> "Translate"
                    }
                    Text(
                        text = translateLabel,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
