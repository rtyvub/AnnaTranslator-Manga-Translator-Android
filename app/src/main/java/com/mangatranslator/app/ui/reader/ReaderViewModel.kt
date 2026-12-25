package com.mangatranslator.app.ui.reader

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mangatranslator.app.core.NetworkResult
import com.mangatranslator.app.data.document.ComicDocumentManager
import com.mangatranslator.app.data.document.ComicDocumentSession
import com.mangatranslator.app.data.document.DocumentOpenResult
import com.mangatranslator.app.data.document.PdfExporter
import com.mangatranslator.app.data.export.ClipboardImageHelper
import com.mangatranslator.app.data.export.ClipboardImageResult
import com.mangatranslator.app.data.export.ImageExporter
import com.mangatranslator.app.data.local.BatchCheckpointStore
import com.mangatranslator.app.data.local.LibraryGrouper
import com.mangatranslator.app.data.local.LibrarySeriesGroup
import com.mangatranslator.app.data.local.SavedBatchCheckpoint
import com.mangatranslator.app.data.local.TranslationHistoryEntity
import com.mangatranslator.app.data.repository.TranslationRepository
import com.mangatranslator.app.data.security.SavedBookmark
import com.mangatranslator.app.data.security.SecureStorageManager
import com.mangatranslator.app.domain.engine.ProviderRegistry
import com.mangatranslator.app.domain.engine.TextBatchTranslator
import com.mangatranslator.app.domain.model.ApiProvider
import com.mangatranslator.app.domain.model.ComicImageTarget
import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.DomSyncStatus
import com.mangatranslator.app.domain.model.OmnibarSearchEngine
import com.mangatranslator.app.domain.model.PipelineMetrics
import com.mangatranslator.app.domain.model.ProcessingMode
import com.mangatranslator.app.domain.model.ReadingOrder
import com.mangatranslator.app.domain.model.SourceImageState
import com.mangatranslator.app.domain.model.TranslatedOutputState
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.domain.model.TranslationInputState
import com.mangatranslator.app.webview.DetectedWebImage
import com.mangatranslator.app.webview.WebChapterSessionFilter
import com.mangatranslator.app.webview.WebChapterSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URI

enum class AppTab { READER, LIBRARY, SETTINGS }

enum class TranslationStage(
    val label: String,
    val emoji: String,
    val fraction: Float
) {
    DETECTION("Detection", "\uD83D\uDD0D", 0.20f),
    OCR("OCR", "\uD83D\uDCDD", 0.42f),
    TRANSLATION("Translation", "\uD83C\uDF10", 0.65f),
    RESTORATION("Image Restoration", "\uD83E\uDDF9", 0.84f),
    RENDERING("Text Rendering", "\u2728", 0.96f);

    companion object {
        fun fromStageMessage(message: String): TranslationStage? {
            val normalized = message.lowercase()
            return when {
                "detect" in normalized -> DETECTION
                "ocr" in normalized || "reading cjk" in normalized -> OCR
                "translating" in normalized || "uploading page" in normalized || "vision api" in normalized -> TRANSLATION
                "clean" in normalized || "restor" in normalized || "lama" in normalized || "inpaint" in normalized -> RESTORATION
                "typeset" in normalized || "render" in normalized -> RENDERING
                else -> null
            }
        }
    }
}

data class ActiveEditorSession(
    val historyId: Long,
    val webImageId: String?,
    val title: String,
    val readingOrder: ReadingOrder,
    val originalBitmap: Bitmap?,
    val previewBitmap: Bitmap?,
    val regions: List<DetectedRegion>,
    val targetLanguage: String? = null,
    val reTranslatingRegionId: Int? = null
)

data class LibraryReaderSession(
    val groupKey: String,
    val title: String,
    val pages: List<TranslationHistoryEntity>,
    val initialPageIndex: Int = 0,
    val isVerticalScrollMode: Boolean = false,
    val showOriginal: Boolean = false,
    val webUrl: String? = null
)

enum class WebNavAction { LOAD_URL, RELOAD, BACK, FORWARD }

data class WebNavigationCommand(
    val nonce: Long,
    val action: WebNavAction,
    val url: String? = null
)

data class WebLoadErrorState(
    val failingUrl: String,
    val description: String
)

data class PendingDeepSeekFallback(
    val message: String,
    val standaloneMode: Boolean = false,
    val webImageIds: List<String> = emptyList()
)

data class ReaderUiState(
    val activeTab: AppTab = AppTab.READER,
    val currentUrl: String? = null,
    val addressBarInput: String = "",
    val pendingWebCommand: WebNavigationCommand? = null,
    val webCanGoBack: Boolean = false,
    val webCanGoForward: Boolean = false,
    val isWebLoading: Boolean = false,
    val webViewUserAgent: String? = null,
    val webChapterEpoch: Long = 1L,
    val detectedImages: List<ComicImageTarget> = emptyList(),
    val selectedWebImageIds: Set<String> = emptySet(),
    val isWebGalleryOpen: Boolean = false,
    val activeDocumentSession: ComicDocumentSession? = null,
    val selectedDocPageIndices: Set<Int> = emptySet(),
    val isDocumentGalleryOpen: Boolean = false,
    val isDocumentBatchActive: Boolean = false,
    val lastTranslatedWebImageId: String? = null,
    val lastTranslatedHistoryId: Long? = null,
    val lastTranslatedRegions: List<DetectedRegion> = emptyList(),
    val standaloneSourceLabel: String? = null,
    val standaloneDocIndex: Int? = null,
    val standaloneOriginalBitmap: Bitmap? = null,
    val standaloneTranslatedBitmap: Bitmap? = null,
    val standaloneShowOriginal: Boolean = false,
    val isTranslating: Boolean = false,
    val progressStage: String = "",
    val activeStage: TranslationStage? = null,
    val batchState: BatchTranslationState = BatchTranslationState(),
    val lastMetrics: PipelineMetrics? = null,
    val isDiagnosticsExpanded: Boolean = false,
    val recoverableCheckpoint: SavedBatchCheckpoint? = null,
    val statusMessage: String? = null,
    val isQuickSetupOpen: Boolean = false,
    val editorSession: ActiveEditorSession? = null,
    val libraryReaderSession: LibraryReaderSession? = null,
    val libraryRenderVersion: Int = 0,
    val pendingShareIntent: Intent? = null,
    val bookmarks: List<SavedBookmark> = emptyList(),
    val isDesktopMode: Boolean = false,
    val webLoadError: WebLoadErrorState? = null,
    val blockedAdsCountOnPage: Int = 0,
    val currentWebPageTitle: String = "",
    val pendingDeepSeekFallback: PendingDeepSeekFallback? = null,
    val settingsReady: Boolean = false,
    val config: TranslationConfig = TranslationConfig()
)

class ReaderViewModel(
    application: Application
) : AndroidViewModel(application) {

    private val repository = TranslationRepository(application.applicationContext)
    @Volatile private var secureStorage: SecureStorageManager? = null
    private val writes = kotlinx.coroutines.channels.Channel<() -> Unit>(kotlinx.coroutines.channels.Channel.UNLIMITED)
    private fun enqueueWrite(write: () -> Unit) {
        writes.trySend(write)
    }
    private var documentOpenJob: Job? = null
    private val checkpointStore = BatchCheckpointStore(application.applicationContext)
    private val docJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    val historyItems: StateFlow<List<TranslationHistoryEntity>> =
        repository.observeHistory().stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val libraryGroups: StateFlow<List<LibrarySeriesGroup>> =
        historyItems
            .map { LibraryGrouper.groupEntries(it) }
            .flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    private val contextCarryover = mutableListOf<String>()
    private val seriesAutoCast = linkedMapOf<String, TextBatchTranslator.SeriesGlossaryEntry>()
    private var activeSeriesKey: String = ""
    private val pauseRequestedFlow = MutableStateFlow(false)
    private var activeTranslationJob: Job? = null
    private var highestJsEpochForCurrentChapter: Int = 0
    private var lastPopupNoticeAtMs: Long = 0L
    private var lastPopupNoticeHost: String = ""

    private data class InMemoryTranslatedPage(
        val originalBitmap: Bitmap,
        val translatedBitmap: Bitmap,
        val regions: List<DetectedRegion>,
        val readingOrder: ReadingOrder,
        val title: String,
        val sourceUrl: String = "",
        val sessionGroup: String = "",
        val pageOrder: Int = 0,
        val metrics: PipelineMetrics = PipelineMetrics(),
        val savedHistoryId: Long? = null
    )

    private data class TemporaryDocumentPage(
        val regions: List<DetectedRegion>,
        val readingOrder: ReadingOrder,
        val metrics: PipelineMetrics
    )
    private val temporaryDocPages = mutableMapOf<Int, TemporaryDocumentPage>()
    private var editorJob: Job? = null
    // Only retain editable originals up to a fraction of the heap. The translated
    // data URI remains available for preview and DOM display after eviction.
    private val incognitoWebPages = linkedMapOf<String, InMemoryTranslatedPage>()
    private fun rememberWebPage(id: String, page: InMemoryTranslatedPage) {
        incognitoWebPages.remove(id)
        incognitoWebPages[id] = page
        val limit = Runtime.getRuntime().maxMemory() / 5
        fun bytes() = incognitoWebPages.values.sumOf {
            it.originalBitmap.byteCount.toLong() + it.translatedBitmap.byteCount
        }
        while (incognitoWebPages.size > 1 && (incognitoWebPages.size > 20 || bytes() > limit)) {
            incognitoWebPages.remove(incognitoWebPages.keys.first())
        }
    }

    init {
        com.mangatranslator.app.webview.AdBlocker.initialize(application.applicationContext)
        viewModelScope.launch(Dispatchers.IO) {
            for (write in writes) {
                try { write() } catch (_: Exception) {
                    _uiState.update { it.copy(statusMessage = "Unable to save local settings or progress.") }
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            val context = application.applicationContext
            ComicDocumentManager.clearTemporaryDocuments(context)
            val manager = runCatching { SecureStorageManager(context) }.getOrNull()
            val config = runCatching { manager?.loadConfig() }.getOrNull()
            if (config != null) secureStorage = manager
            val loadedConfig = config ?: TranslationConfig(incognitoMode = true)
            val checkpoint = if (loadedConfig.incognitoMode) null else runCatching { checkpointStore.loadCheckpoint() }.getOrNull()
            val savedBookmarks = runCatching { secureStorage?.loadBookmarks() }.getOrNull().orEmpty()
            _uiState.update {
                it.copy(
                    settingsReady = true,
                    statusMessage = if (config == null) "Secure storage unavailable. Settings and keys are temporary." else null,
                    config = loadedConfig,
                    recoverableCheckpoint = checkpoint,
                    bookmarks = savedBookmarks
                )
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun setUserAgent(ua: String?) {
        _uiState.update { it.copy(webViewUserAgent = ua) }
    }

    fun updateAddressInput(text: String) {
        _uiState.update { it.copy(addressBarInput = text) }
    }

    fun toggleDiagnosticsExpanded() {
        _uiState.update { it.copy(isDiagnosticsExpanded = !it.isDiagnosticsExpanded) }
    }

    fun toggleDesktopMode() {
        _uiState.update { state ->
            val next = !state.isDesktopMode
            state.copy(
                isDesktopMode = next,
                webLoadError = null,
                statusMessage = if (next) "Desktop site mode ON" else "Mobile site mode ON"
            )
        }
    }

    fun onWebPageTitleChanged(title: String) {
        val clean = title.trim()
        if (clean.isBlank() || clean.equals("about:blank", ignoreCase = true)) return
        _uiState.update { it.copy(currentWebPageTitle = clean) }
    }

    fun onBlockedCountChanged(count: Int) {
        _uiState.update { it.copy(blockedAdsCountOnPage = count.coerceAtLeast(0)) }
    }

    fun onMainFrameWebError(failingUrl: String, description: String) {
        _uiState.update {
            it.copy(
                isWebLoading = false,
                webLoadError = WebLoadErrorState(
                    failingUrl = failingUrl.ifBlank { it.currentUrl.orEmpty() },
                    description = description.ifBlank { "Unable to load webpage" }
                )
            )
        }
    }

    fun retryLastWebPage() {
        _uiState.update { it.copy(webLoadError = null) }
        refreshActiveWebPage()
    }

    fun closeFailedWebPageToHome() {
        stopBatchTranslationIfRunning()
        _uiState.update {
            it.copy(
                currentUrl = null,
                addressBarInput = "",
                webLoadError = null,
                isWebLoading = false,
                detectedImages = emptyList(),
                selectedWebImageIds = emptySet(),
                blockedAdsCountOnPage = 0,
                currentWebPageTitle = "",
                pendingDeepSeekFallback = null
            )
        }
    }

    fun toggleBookmarkCurrentPage() {
        val state = _uiState.value
        val url = state.currentUrl?.takeIf { it.startsWith("http") } ?: return
        if (state.config.incognitoMode) {
            _uiState.update { it.copy(statusMessage = "Disable Incognito Mode to save bookmarks.") }
            return
        }
        val normalized = LibraryGrouper.normalizeWebChapterUrl(url)
        val existing = state.bookmarks.firstOrNull { LibraryGrouper.normalizeWebChapterUrl(it.url) == normalized }
        val updated = if (existing != null) {
            state.bookmarks.filterNot { LibraryGrouper.normalizeWebChapterUrl(it.url) == normalized }
        } else {
            val cleanTitle = state.currentWebPageTitle.trim()
                .takeIf { it.isNotBlank() && !it.startsWith("http", ignoreCase = true) }
                ?: Uri.parse(url).host?.removePrefix("www.")
                ?: "Saved Site"
            listOf(SavedBookmark(title = cleanTitle.take(42), url = url)) + state.bookmarks
        }
        _uiState.update {
            it.copy(
                bookmarks = updated,
                statusMessage = if (existing != null) "Removed bookmark." else "Site bookmarked!"
            )
        }
        enqueueWrite {
            secureStorage?.saveBookmarks(updated)
        }
    }

    fun removeBookmark(url: String) {
        val normalized = LibraryGrouper.normalizeWebChapterUrl(url)
        val updated = _uiState.value.bookmarks.filterNot {
            LibraryGrouper.normalizeWebChapterUrl(it.url) == normalized
        }
        _uiState.update { it.copy(bookmarks = updated) }
        enqueueWrite {
            secureStorage?.saveBookmarks(updated)
        }
    }

    fun navigateToInputUrl() {
        val raw = _uiState.value.addressBarInput.trim()
        if (raw.isBlank()) return
        val lower = raw.lowercase()
        if (lower.startsWith("file:") ||
            lower.startsWith("javascript:") ||
            lower.startsWith("content:") ||
            lower.startsWith("intent:") ||
            lower.startsWith("data:")
        ) {
            _uiState.update {
                it.copy(statusMessage = "Blocked unsupported URL scheme. Enter an http:// or https:// web link.")
            }
            return
        }
        val target = resolveNavigationTarget(raw, _uiState.value.config.omnibarSearchEngine)
            ?: return
        loadUrl(target)
    }

    fun loadUrl(url: String) {
        if (!com.mangatranslator.app.webview.AdBlocker.isSafeHttpWebUrl(url)) {
            _uiState.update {
                it.copy(statusMessage = "Only valid http:// and https:// pages can open in the browser.")
            }
            return
        }
        stopBatchTranslationIfRunning()
        contextCarryover.clear()
        highestJsEpochForCurrentChapter = 0
        _uiState.update {
            it.copy(
                activeTab = AppTab.READER,
                currentUrl = url,
                addressBarInput = url,
                pendingWebCommand = WebNavigationCommand(System.nanoTime(), WebNavAction.LOAD_URL, url),
                isWebLoading = true,
                webLoadError = null,
                blockedAdsCountOnPage = 0,
                currentWebPageTitle = "",
                pendingDeepSeekFallback = null,
                webChapterEpoch = it.webChapterEpoch + 1,
                detectedImages = emptyList(),
                selectedWebImageIds = emptySet(),
                isWebGalleryOpen = false,
                batchState = BatchTranslationState(),
                lastTranslatedWebImageId = null,
                lastTranslatedHistoryId = null,
                lastTranslatedRegions = emptyList(),
                standaloneSourceLabel = null,
                standaloneDocIndex = null,
                standaloneOriginalBitmap = null,
                standaloneTranslatedBitmap = null,
                standaloneShowOriginal = false,
                lastMetrics = null
            )
        }
    }

    fun refreshActiveWebPage() {
        val current = _uiState.value.currentUrl ?: return
        stopBatchTranslationIfRunning()
        highestJsEpochForCurrentChapter = 0
        _uiState.update {
            it.copy(
                pendingWebCommand = WebNavigationCommand(System.nanoTime(), WebNavAction.RELOAD, current),
                isWebLoading = true,
                webLoadError = null,
                blockedAdsCountOnPage = 0,
                pendingDeepSeekFallback = null,
                webChapterEpoch = it.webChapterEpoch + 1,
                detectedImages = emptyList(),
                selectedWebImageIds = emptySet(),
                batchState = BatchTranslationState(),
                lastTranslatedWebImageId = null,
                lastTranslatedRegions = emptyList(),
                editorSession = null
            )
        }
        incognitoWebPages.clear()
    }

    fun navigateWebBack() {
        _uiState.update {
            it.copy(pendingWebCommand = WebNavigationCommand(System.nanoTime(), WebNavAction.BACK))
        }
    }

    fun navigateWebForward() {
        _uiState.update {
            it.copy(pendingWebCommand = WebNavigationCommand(System.nanoTime(), WebNavAction.FORWARD))
        }
    }

    fun consumeWebNavigationCommand(nonce: Long) {
        _uiState.update { state ->
            if (state.pendingWebCommand?.nonce == nonce) {
                state.copy(pendingWebCommand = null)
            } else state
        }
    }

    fun onWebPageStarted(url: String, canGoBack: Boolean, canGoForward: Boolean) {
        _uiState.update { it.copy(webLoadError = null) }
        transitionWebNavigation(url, canGoBack, canGoForward, isFinished = false)
    }

    fun onWebPageFinished(url: String, canGoBack: Boolean, canGoForward: Boolean) {
        transitionWebNavigation(url, canGoBack, canGoForward, isFinished = true)
    }

    private fun transitionWebNavigation(
        url: String,
        canGoBack: Boolean,
        canGoForward: Boolean,
        isFinished: Boolean
    ) {
        val prevUrl = _uiState.value.currentUrl
        val normOld = WebChapterSessionFilter.canonicalChapterUrl(prevUrl)
        val normNew = WebChapterSessionFilter.canonicalChapterUrl(url)
        val navigatedToDifferentChapter = normOld.isNotBlank() && normNew.isNotBlank() && normNew != normOld

        if (navigatedToDifferentChapter) {
            stopBatchTranslationIfRunning()
            contextCarryover.clear()
            highestJsEpochForCurrentChapter = 0
        }

        _uiState.update { state ->
            if (navigatedToDifferentChapter) {
                state.copy(
                    currentUrl = url,
                    addressBarInput = if (!isFinished || state.activeTab == AppTab.READER) url else state.addressBarInput,
                    webCanGoBack = canGoBack,
                    webCanGoForward = canGoForward,
                    isWebLoading = !isFinished,
                    blockedAdsCountOnPage = if (!isFinished) 0 else state.blockedAdsCountOnPage,
                    currentWebPageTitle = if (!isFinished) "" else state.currentWebPageTitle,
                    pendingDeepSeekFallback = null,
                    webChapterEpoch = state.webChapterEpoch + 1,
                    detectedImages = emptyList(),
                    selectedWebImageIds = emptySet(),
                    isWebGalleryOpen = false,
                    batchState = BatchTranslationState(),
                    lastTranslatedWebImageId = null
                )
            } else {
                val syncedTargets = if (isFinished) {
                    state.detectedImages.map { target ->
                        val out = target.outputState
                        val targetCanon = WebChapterSessionFilter.canonicalChapterUrl(target.sourceState.pageUrl)
                        if (target.isTranslated && out != null && (targetCanon.isBlank() || targetCanon == normNew)) {
                            target.copy(outputState = out.copy(domSyncStatus = DomSyncStatus.PENDING))
                        } else target
                    }
                } else {
                    state.detectedImages
                }
                state.copy(
                    currentUrl = url,
                    addressBarInput = if (!isFinished || state.activeTab == AppTab.READER) url else state.addressBarInput,
                    webCanGoBack = canGoBack,
                    webCanGoForward = canGoForward,
                    isWebLoading = !isFinished,
                    detectedImages = syncedTargets
                )
            }
        }
    }

    fun updateWebNavState(canGoBack: Boolean, canGoForward: Boolean) {
        _uiState.update { it.copy(webCanGoBack = canGoBack, webCanGoForward = canGoForward) }
    }

    fun exitReaderToEmptyState() {
        stopBatchTranslationIfRunning()
        contextCarryover.clear()
        if (_uiState.value.config.incognitoMode) {
            seriesAutoCast.clear()
        }
        incognitoWebPages.clear()
        _uiState.update {
            it.copy(
                currentUrl = null,
                addressBarInput = "",
                pendingWebCommand = null,
                webCanGoBack = false,
                webCanGoForward = false,
                isWebLoading = false,
                webLoadError = null,
                blockedAdsCountOnPage = 0,
                currentWebPageTitle = "",
                pendingDeepSeekFallback = null,
                detectedImages = emptyList(),
                selectedWebImageIds = emptySet(),
                isWebGalleryOpen = false,
                batchState = BatchTranslationState(),
                lastTranslatedWebImageId = null,
                lastTranslatedHistoryId = null,
                lastTranslatedRegions = emptyList(),
                standaloneSourceLabel = null,
                standaloneDocIndex = null,
                standaloneOriginalBitmap = null,
                standaloneTranslatedBitmap = null,
                standaloneShowOriginal = false,
                lastMetrics = null
            )
        }
    }

    fun loadLocalOrSharedImage(uri: Uri, label: String = "Imported Comic Page") {
        viewModelScope.launch {
            val bmp = repository.fetchBitmapFromSource(uri.toString())
            if (bmp == null) {
                _uiState.update { it.copy(statusMessage = "Could not load selected image.") }
                return@launch
            }
            loadStandaloneBitmap(bmp, label)
        }
    }

    fun pasteImageFromClipboard() {
        viewModelScope.launch {
            when (val res = ClipboardImageHelper.readImageFromClipboard(getApplication())) {
                is ClipboardImageResult.Success -> {
                    loadStandaloneBitmap(res.bitmap, res.label)
                }
                is ClipboardImageResult.NoImage -> {
                    _uiState.update { it.copy(statusMessage = res.message) }
                }
            }
        }
    }

    fun loadBundledSampleAsset(assetPath: String, label: String) {
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }
            if (bmp != null) {
                loadStandaloneBitmap(bmp, label)
            } else {
                _uiState.update { it.copy(statusMessage = "Could not load sample image.") }
            }
        }
    }

    private fun loadStandaloneBitmap(bmp: Bitmap, label: String) {
        stopBatchTranslationIfRunning()
        // Never show a distracting black bar on normal image load; image renders immediately in canvas
        _uiState.update {
            it.copy(
                activeTab = AppTab.READER,
                standaloneSourceLabel = label,
                standaloneDocIndex = null,
                standaloneOriginalBitmap = bmp,
                standaloneTranslatedBitmap = null,
                standaloneShowOriginal = false,
                lastTranslatedHistoryId = null,
                lastTranslatedWebImageId = null,
                lastTranslatedRegions = emptyList(),
                editorSession = null,
                isWebGalleryOpen = false,
                lastMetrics = null
            )
        }
    }

    fun exitStandaloneImageMode() {
        stopBatchTranslationIfRunning()
        if (_uiState.value.config.incognitoMode) {
            contextCarryover.clear()
        }
        _uiState.update {
            it.copy(
                standaloneSourceLabel = null,
                standaloneDocIndex = null,
                standaloneOriginalBitmap = null,
                standaloneTranslatedBitmap = null,
                standaloneShowOriginal = false,
                lastTranslatedHistoryId = null,
                lastTranslatedRegions = emptyList(),
                lastMetrics = null
            )
        }
    }

    fun toggleStandaloneOriginal() {
        _uiState.update { it.copy(standaloneShowOriginal = !it.standaloneShowOriginal) }
    }

    // --- PDF & CBZ/ZIP Document Workflow ---

    fun openDocumentUri(uri: Uri) {
        stopBatchTranslationIfRunning()
        documentOpenJob?.cancel()
        documentOpenJob = viewModelScope.launch {
            _uiState.update { it.copy(activeTab = AppTab.READER, statusMessage = null) }
            when (val res = ComicDocumentManager.openDocument(getApplication(), uri, _uiState.value.config.incognitoMode)) {
                is DocumentOpenResult.Success -> {
                    contextCarryover.clear()
                    temporaryDocPages.clear()
                    withContext(Dispatchers.IO) { ComicDocumentManager.clearTemporaryRenders(getApplication()) }
                    _uiState.update {
                        it.copy(
                            activeDocumentSession = res.session,
                            standaloneDocIndex = null,
                            selectedDocPageIndices = emptySet(),
                            isDocumentGalleryOpen = true,
                            isDocumentBatchActive = false,
                            batchState = BatchTranslationState(),
                            lastTranslatedRegions = emptyList()
                        )
                    }
                }
                is DocumentOpenResult.Failure -> {
                    _uiState.update { it.copy(statusMessage = res.message) }
                }
            }
        }
    }

    fun openActiveDocumentGallery() {
        if (_uiState.value.activeDocumentSession != null) {
            _uiState.update { it.copy(isDocumentGalleryOpen = true) }
        }
    }

    fun closeDocumentGallery() {
        _uiState.update { it.copy(isDocumentGalleryOpen = false) }
    }

    fun toggleDocPageSelection(pageIndex: Int) {
        _uiState.update { state ->
            val updated = if (pageIndex in state.selectedDocPageIndices) {
                state.selectedDocPageIndices - pageIndex
            } else {
                state.selectedDocPageIndices + pageIndex
            }
            state.copy(selectedDocPageIndices = updated)
        }
    }

    fun selectAllPendingDocPages() {
        _uiState.update { state ->
            val doc = state.activeDocumentSession ?: return@update state
            val pending = doc.pages.filter { !it.isTranslated }.map { it.pageIndex }.toSet()
            state.copy(selectedDocPageIndices = pending)
        }
    }

    fun clearDocPageSelection() {
        _uiState.update { it.copy(selectedDocPageIndices = emptySet()) }
    }

    fun viewTranslatedDocPageInReader(pageIndex: Int) {
        val doc = _uiState.value.activeDocumentSession ?: return
        val pageInfo = doc.pages.getOrNull(pageIndex) ?: return
        val histId = pageInfo.historyId
        if (histId == null) {
            val page = temporaryDocPages[pageIndex] ?: return
            viewModelScope.launch {
                val original = ComicDocumentManager.renderHighResPage(doc, pageIndex)
                val rendered = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(pageInfo.renderedImagePath) }
                if (_uiState.value.activeDocumentSession?.sessionId != doc.sessionId) return@launch
                if (original == null || rendered == null) {
                    _uiState.update { it.copy(statusMessage = "Temporary page unavailable. Translate it again.") }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        isDocumentGalleryOpen = false,
                        standaloneSourceLabel = "${doc.title} · ${pageInfo.label}",
                        standaloneDocIndex = pageIndex,
                        standaloneOriginalBitmap = original,
                        standaloneTranslatedBitmap = rendered,
                        standaloneShowOriginal = false,
                        lastTranslatedHistoryId = null,
                        lastTranslatedWebImageId = null,
                        lastMetrics = page.metrics,
                        lastTranslatedRegions = page.regions
                    )
                }
            }
            return
        }
        viewModelScope.launch {
            val entity = repository.getHistoryItem(histId) ?: return@launch
            val (orig, trans) = withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(entity.originalImagePath) to BitmapFactory.decodeFile(entity.renderedImagePath)
            }
            if (_uiState.value.activeDocumentSession?.sessionId != doc.sessionId) return@launch
            _uiState.update {
                it.copy(
                    isDocumentGalleryOpen = false,
                    standaloneSourceLabel = "${doc.title} · ${pageInfo.label}",
                    standaloneDocIndex = pageIndex,
                    lastTranslatedWebImageId = null,
                    standaloneOriginalBitmap = orig ?: trans,
                    standaloneTranslatedBitmap = trans,
                    standaloneShowOriginal = false,
                    lastTranslatedHistoryId = histId
                )
            }
        }
    }

    fun translateSingleDocumentPage(pageIndex: Int) {
        val doc = _uiState.value.activeDocumentSession ?: return
        if (!hasRequiredCredentials(_uiState.value.config)) return
        if (activeTranslationJob?.isActive == true) return
        runDocumentBatchQueue(doc, listOf(pageIndex), preserveCompletedKeys = emptySet())
    }

    fun translateSelectedDocumentPages() {
        val state = _uiState.value
        val doc = state.activeDocumentSession ?: return
        if (!hasRequiredCredentials(state.config)) return
        if (activeTranslationJob?.isActive == true) return

        val indices = if (state.selectedDocPageIndices.isNotEmpty()) {
            state.selectedDocPageIndices.sorted()
        } else {
            doc.pages.filter { !it.isTranslated }.map { it.pageIndex }
        }
        if (indices.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "No remaining pages selected in ${doc.title}.") }
            return
        }
        runDocumentBatchQueue(doc, indices, preserveCompletedKeys = emptySet())
    }

    fun retryFailedDocumentPages() {
        val state = _uiState.value
        val doc = state.activeDocumentSession ?: return
        if (!hasRequiredCredentials(state.config) || activeTranslationJob?.isActive == true) return
        val (updatedBatch, failedToRun) = state.batchState.prepareRetryFailed()
        if (failedToRun.isEmpty()) return
        val allIndices = updatedBatch.queuedIds.mapNotNull { it.removePrefix("doc_").toIntOrNull() }
        runDocumentBatchQueue(doc, allIndices, preserveCompletedKeys = updatedBatch.completedIds)
    }

    private fun runDocumentBatchQueue(
        docSession: ComicDocumentSession,
        pageIndices: List<Int>,
        preserveCompletedKeys: Set<String>
    ) {
        pauseRequestedFlow.value = false
        val queueIds = pageIndices.map { "doc_$it" }
        val filteredCompleted = preserveCompletedKeys.filterTo(HashSet()) { it in queueIds }
        val initialBatch = BatchTranslationState(
            status = BatchStatus.PROCESSING,
            queuedIds = queueIds,
            completedIds = filteredCompleted
        )
        _uiState.update {
            it.copy(
                isTranslating = true,
                isDocumentBatchActive = true,
                batchState = initialBatch,
                progressStage = "Starting document translation…",
                activeStage = null
            )
        }
        persistDocumentCheckpoint(docSession, initialBatch)

        lateinit var docJob: Job
        docJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            var abortedByDocSwitch = false
            try {
                for (pageIndex in pageIndices) {
                    val key = "doc_$pageIndex"
                    if (key in _uiState.value.batchState.completedIds) continue
                    awaitIfPaused()

                    val currentDoc = _uiState.value.activeDocumentSession
                    if (currentDoc == null || currentDoc.sessionId != docSession.sessionId) {
                        abortedByDocSwitch = true
                        break
                    }
                    val pageInfo = currentDoc.pages.getOrNull(pageIndex) ?: continue
                    val batchSnap = _uiState.value.batchState
                    val pos = (batchSnap.completedCount + 1).coerceAtMost(batchSnap.totalCount)
                    val prefix = if (batchSnap.totalCount > 1) "[$pos/${batchSnap.totalCount}]" else ""

                    _uiState.update {
                        it.copy(
                            isTranslating = true,
                            progressStage = if (prefix.isNotEmpty()) "$prefix Rendering ${pageInfo.label}…" else "Rendering ${pageInfo.label}…",
                            activeStage = null,
                            batchState = it.batchState.copy(currentImageId = key)
                        )
                    }

                    val highResBmp = ComicDocumentManager.renderHighResPage(currentDoc, pageIndex)
                    if (highResBmp == null) {
                        val failedBatch = _uiState.value.batchState.markFailed(key, "Could not render ${pageInfo.label}")
                        _uiState.update { it.copy(batchState = failedBatch) }
                        persistDocumentCheckpoint(currentDoc, failedBatch)
                        continue
                    }

                    awaitIfPaused()

                    val res = try {
                        val currentCfg = _uiState.value.config
                        val docCastContext = buildSeriesCastPrompt(currentDoc.title, currentCfg)
                        repository.translateImage(
                            originalBitmap = highResBmp,
                            config = currentCfg,
                            sourceUrl = "doc://${currentDoc.sessionId}/${pageInfo.pageIndex}",
                            pageTitle = "${currentDoc.title} (${pageInfo.label})",
                            sessionGroup = "doc:${currentDoc.sessionId}:${currentDoc.title}",
                            pageOrder = pageIndex + 1,
                            previousPageContext = contextCarryover.toList(),
                            seriesCastContext = docCastContext,
                            onBeforeRemoteCall = { awaitIfPaused() },
                            onStageProgress = { st -> applyStageProgress(st, batchPrefix = prefix) }
                        )
                    } finally {
                        if (!highResBmp.isRecycled && batchSnap.totalCount > 1) {
                            // Incremental memory cleanup on multi-page PDF/CBZ batches
                            highResBmp.recycle()
                        }
                    }

                    when (res) {
                        is NetworkResult.Success -> {
                            updateCarryover(res.data.extractedLinesForContext)
                            mergeAutoGlossary(currentDoc.title, res.data.glossaryUpdates, _uiState.value.config)
                            val updatedHistory = if (res.data.historyId > 0) repository.getHistoryItem(res.data.historyId) else null
                        val renderedPath = updatedHistory?.renderedImagePath ?: try {
                            // Keep one compressed render in app cache. The staged document supplies the original.
                            ImageExporter.saveInternalPng(getApplication(), res.data.translatedBitmap, "page", temporary = true)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            _uiState.update { it.copy(batchState = it.batchState.markFailed(key, "Temporary storage full")) }
                            continue
                        }
                        if (updatedHistory == null) {
                            val order = runCatching { ReadingOrder.valueOf(res.data.readingOrder) }.getOrDefault(ReadingOrder.RTL)
                            temporaryDocPages[pageIndex] = TemporaryDocumentPage(res.data.regions, order, res.data.metrics)
                        } else temporaryDocPages.remove(pageIndex)
                            val updatedDoc = updateDocumentPageStatus(
                                doc = _uiState.value.activeDocumentSession ?: currentDoc,
                                pageIndex = pageIndex,
                                isTranslated = true,
                                historyId = res.data.historyId.takeIf { it > 0 },
                                renderedPath = renderedPath,
                                errorReason = null
                            )
                            val nextBatch = _uiState.value.batchState.markCompleted(key)
                            _uiState.update {
                                it.copy(
                                    activeDocumentSession = updatedDoc,
                                    selectedDocPageIndices = it.selectedDocPageIndices - pageIndex,
                                    batchState = nextBatch,
                                    lastTranslatedHistoryId = res.data.historyId.takeIf { id -> id > 0 },
                                    lastMetrics = res.data.metrics
                                )
                            }
                            persistDocumentCheckpoint(updatedDoc, nextBatch)

                            // If single-page document translate was run cleanly, display preview in standalone viewer too
                            if (batchSnap.totalCount == 1) {
                                val origBmp = highResBmp
                                _uiState.update {
                                    it.copy(
                                        standaloneSourceLabel = "${updatedDoc.title} · ${pageInfo.label}",
                                        standaloneDocIndex = pageIndex,
                                        lastTranslatedWebImageId = null,
                                        standaloneOriginalBitmap = origBmp,
                                        standaloneTranslatedBitmap = res.data.translatedBitmap,
                                        standaloneShowOriginal = false,
                                        lastTranslatedRegions = res.data.regions
                                    )
                                }
                            }
                        }
                        is NetworkResult.Error -> {
                            val updatedDoc = updateDocumentPageStatus(
                                doc = _uiState.value.activeDocumentSession ?: currentDoc,
                                pageIndex = pageIndex,
                                isTranslated = false,
                                historyId = null,
                                renderedPath = null,
                                errorReason = res.message
                            )
                            val nextBatch = _uiState.value.batchState.markFailed(key, res.message)
                            _uiState.update {
                                it.copy(
                                    activeDocumentSession = updatedDoc,
                                    batchState = nextBatch
                                )
                            }
                            persistDocumentCheckpoint(updatedDoc, nextBatch)
                        }
                        is NetworkResult.Loading -> {}
                    }
                }

                val finishedBatch = _uiState.value.batchState
                if (abortedByDocSwitch) {
                    _uiState.update {
                        it.copy(
                            isTranslating = false,
                            isDocumentBatchActive = false,
                            progressStage = "",
                            activeStage = null,
                            batchState = finishedBatch.copy(status = BatchStatus.CANCELLED, currentImageId = null)
                        )
                    }
                } else {
                    if (finishedBatch.failedCount == 0) {
                        enqueueWrite { checkpointStore.clearCheckpoint() }
                    }
                    _uiState.update {
                        it.copy(
                            isTranslating = false,
                            isDocumentBatchActive = false,
                            progressStage = "",
                            activeStage = null,
                            batchState = finishedBatch.copy(status = BatchStatus.COMPLETED, currentImageId = null),
                            statusMessage = if (finishedBatch.failedCount > 0) {
                                "Document finished with ${finishedBatch.failedCount} failed page(s)."
                            } else if (finishedBatch.totalCount > 1) {
                                "Translated ${finishedBatch.completedCount} document pages!"
                            } else null
                        )
                    }
                }
            } catch (_: CancellationException) {
                if (activeTranslationJob !== docJob) return@launch
                val snap = _uiState.value.batchState
                _uiState.update {
                    it.copy(
                        isTranslating = false,
                        isDocumentBatchActive = false,
                        progressStage = "",
                        activeStage = null,
                        batchState = snap.copy(status = BatchStatus.CANCELLED, currentImageId = null)
                    )
                }
            } finally {
                if (activeTranslationJob === docJob) {
                    activeTranslationJob = null
                    pauseRequestedFlow.value = false
                }
            }
        }
        activeTranslationJob = docJob
        docJob.start()
    }

    private fun updateDocumentPageStatus(
        doc: ComicDocumentSession,
        pageIndex: Int,
        isTranslated: Boolean,
        historyId: Long?,
        renderedPath: String?,
        errorReason: String?
    ): ComicDocumentSession {
        val updatedPages = doc.pages.map { p ->
            if (p.pageIndex == pageIndex) {
                p.copy(
                    isTranslated = isTranslated || p.isTranslated,
                historyId = if (isTranslated) historyId else p.historyId,
                renderedImagePath = if (isTranslated) renderedPath else p.renderedImagePath,
                    errorReason = errorReason
                )
            } else p
        }
        return doc.copy(pages = updatedPages)
    }

    fun exportActiveDocumentToPdf(destinationUri: Uri) {
        val state = _uiState.value
        val doc = state.activeDocumentSession ?: return
        val translatedPages = doc.pages.filter { it.isTranslated }
        val chosenPages = if (state.selectedDocPageIndices.isNotEmpty()) {
            translatedPages.filter { it.pageIndex in state.selectedDocPageIndices }
        } else {
            translatedPages
        }
        val paths = chosenPages.map { it.renderedImagePath.orEmpty() }
        exportPathsToPdf(paths, destinationUri, doc.title)
    }

    fun exportLibraryGroupToPdf(group: LibrarySeriesGroup, destinationUri: Uri) {
        val paths = group.pages.map { it.renderedImagePath }
        exportPathsToPdf(paths, destinationUri, group.title)
    }

    private fun exportPathsToPdf(paths: List<String>, destUri: Uri, label: String) {
        if (paths.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "Translate at least one page before exporting PDF.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "Building PDF for $label…") }
            val result = PdfExporter.exportImagePathsToPdf(getApplication(), paths, destUri)
            result.onSuccess { count ->
                _uiState.update { it.copy(statusMessage = "Exported $count pages to new PDF!") }
            }.onFailure { err ->
                _uiState.update { it.copy(statusMessage = "PDF export failed: ${err.localizedMessage}") }
            }
        }
    }

    // --- Unexpected Crash / App Kill Checkpoint Recovery ---

    fun resumeRecoverableBatch() {
        val cp = _uiState.value.recoverableCheckpoint ?: return
        _uiState.update { it.copy(recoverableCheckpoint = null) }

        if (cp.kind == "DOC" && cp.docSessionJson.isNotBlank()) {
            viewModelScope.launch {
                val restoredDoc = withContext(Dispatchers.IO) {
                    runCatching {
                        val saved = docJson.decodeFromString<ComicDocumentSession>(cp.docSessionJson)
                        check(java.io.File(saved.stagedFilePath).isFile)
                        saved.copy(pages = saved.pages.map { page ->
                            val entry = page.historyId?.let { repository.getHistoryItem(it) }
                            val path = entry?.renderedImagePath?.takeIf { java.io.File(it).isFile }
                            page.copy(isTranslated = path != null, historyId = entry?.id, renderedImagePath = path)
                        })
                    }.getOrNull()
                }
                if (restoredDoc != null) {
                    val completedSet = restoredDoc.pages.filter { it.isTranslated }.map { "doc_${it.pageIndex}" }.toSet()
                    val allDocIndices = cp.queuedKeys.mapNotNull { it.removePrefix("doc_").toIntOrNull() }
                    val hasPending = cp.queuedKeys.any { it !in completedSet }
                    _uiState.update {
                        it.copy(
                            activeTab = AppTab.READER,
                            activeDocumentSession = restoredDoc,
                            isDocumentGalleryOpen = true
                        )
                    }
                    if (hasPending && allDocIndices.isNotEmpty() && hasRequiredCredentials(_uiState.value.config)) {
                        runDocumentBatchQueue(restoredDoc, allDocIndices, preserveCompletedKeys = completedSet)
                    }
                } else {
                    dismissRecoverableBatch()
                    _uiState.update { it.copy(statusMessage = "Source file expired. Open the original document again.") }
                }
            }
            return
        }

        if (cp.kind == "WEB" && cp.sourceIdentifier.startsWith("http")) {
            loadUrl(cp.sourceIdentifier)
            _uiState.update {
                it.copy(
                    statusMessage = "Reloaded chapter (${cp.completedKeys.size} previous pages are cached in Library)."
                )
            }
        }
    }

    fun dismissRecoverableBatch() {
        enqueueWrite { checkpointStore.clearCheckpoint() }
        _uiState.update { it.copy(recoverableCheckpoint = null) }
    }

    // --- Webpage Image Discovery & Selection ---

    fun reportOversizeChapter() {
        _uiState.update { it.copy(statusMessage = "Chapter images are too large to scan. Import a page directly.") }
    }

    fun onWebChapterSnapshot(snapshot: WebChapterSnapshot) {
        _uiState.update { current ->
            val merged = WebChapterSessionFilter.reconcileChapterSnapshot(
                snapshot = snapshot,
                activeChapterUrl = current.currentUrl,
                highestEpochSeen = highestJsEpochForCurrentChapter,
                existingTargets = current.detectedImages,
                currentSelectedIds = current.selectedWebImageIds
            )
            if (!merged.accepted) {
                current
            } else {
                if (snapshot.epoch > highestJsEpochForCurrentChapter) {
                    highestJsEpochForCurrentChapter = snapshot.epoch
                }
                current.copy(
                    detectedImages = merged.targets,
                    selectedWebImageIds = merged.prunedSelectionIds
                )
            }
        }
    }

    fun onImagesDetected(webImages: List<DetectedWebImage>) {
        if (webImages.isEmpty()) return
        onWebChapterSnapshot(
            WebChapterSnapshot(
                epoch = webImages.maxOf { it.pageEpoch },
                pageUrl = webImages.firstOrNull { it.pageUrl.isNotBlank() }?.pageUrl.orEmpty(),
                reset = false,
                images = webImages
            )
        )
    }

    fun markDomSyncResult(imageId: String, sourceVersion: Int, success: Boolean, reason: String) {
        _uiState.update { state ->
            var changed = false
            val updated = state.detectedImages.map { target ->
                val out = target.outputState
                if (target.id == imageId && out != null && target.sourceState.version == sourceVersion) {
                    val targetStatus = if (success) DomSyncStatus.APPLIED else DomSyncStatus.FAILED
                    if (out.domSyncStatus != targetStatus) {
                        changed = true
                        target.copy(
                            outputState = out.copy(
                                domSyncStatus = targetStatus,
                                errorMessage = if (success) null else "DOM sync error ($reason)"
                            )
                        )
                    } else target
                } else target
            }
            if (!changed) state else state.copy(
                detectedImages = updated,
                statusMessage = if (!success) "Translation complete. Webpage display needs retry ($reason)." else state.statusMessage
            )
        }
    }

    fun requestRetryDomSync() {
        _uiState.update { state ->
            val updated = state.detectedImages.map { target ->
                val out = target.outputState
                if (out != null && target.isTranslated && out.domSyncStatus != DomSyncStatus.APPLIED) {
                    target.copy(outputState = out.copy(domSyncStatus = DomSyncStatus.PENDING, errorMessage = null))
                } else target
            }
            state.copy(detectedImages = updated)
        }
    }

    fun openTranslatedWebImageStandalone(imageId: String) {
        val state = _uiState.value
        val target = state.detectedImages.firstOrNull { it.id == imageId } ?: return
        val output = target.outputState ?: return
        val memPage = incognitoWebPages[imageId]
        viewModelScope.launch {
            val origBmp = memPage?.originalBitmap ?: repository.fetchBitmapFromSource(
                target.originalSrc,
                refererUrl = state.currentUrl,
                privateMode = state.config.incognitoMode,
                userAgent = state.webViewUserAgent
            )
            val transBmp = when {
                output.renderedFilePath.isNotBlank() -> withContext(Dispatchers.IO) {
                    BitmapFactory.decodeFile(output.renderedFilePath)
                }
                memPage != null -> memPage.translatedBitmap
                output.renderedDataUri.isNotBlank() -> repository.fetchBitmapFromSource(output.renderedDataUri)
                else -> null
            }
            if (transBmp == null) {
                _uiState.update { it.copy(statusMessage = "Could not load translated image preview. Check Library or re-translate.") }
                return@launch
            }
            _uiState.update {
                it.copy(
                    isWebGalleryOpen = false,
                    standaloneSourceLabel = "${derivePageTitle(state.currentUrl.orEmpty())} · Translated Page",
                standaloneDocIndex = null,
                    standaloneOriginalBitmap = origBmp ?: transBmp,
                    standaloneTranslatedBitmap = transBmp,
                    standaloneShowOriginal = false,
                    lastTranslatedWebImageId = target.id,
                    lastTranslatedHistoryId = output.historyId,
                    lastTranslatedRegions = memPage?.regions ?: it.lastTranslatedRegions
                )
            }
        }
    }

    fun openWebGallery() {
        _uiState.update { it.copy(isWebGalleryOpen = true) }
    }

    fun closeWebGallery() {
        _uiState.update { it.copy(isWebGalleryOpen = false) }
    }

    fun toggleWebImageSelection(imageId: String) {
        _uiState.update { state ->
            val updated = if (imageId in state.selectedWebImageIds) {
                state.selectedWebImageIds - imageId
            } else {
                state.selectedWebImageIds + imageId
            }
            state.copy(selectedWebImageIds = updated)
        }
    }

    fun selectAllUntranslatedWebImages() {
        _uiState.update { state ->
            val ids = WebChapterSessionFilter.validUntranslatedChapterIds(state.detectedImages).toSet()
            state.copy(selectedWebImageIds = ids)
        }
    }

    fun toggleSelectAllWebImages() {
        _uiState.update { state ->
            val next = WebChapterSessionFilter.toggleSelectAllChapterIds(
                targets = state.detectedImages,
                currentSelectedIds = state.selectedWebImageIds
            )
            state.copy(selectedWebImageIds = next)
        }
    }

    fun clearWebImageSelection() {
        _uiState.update { it.copy(selectedWebImageIds = emptySet()) }
    }

    fun translateSingleWebImage(
        imageId: String,
        onWebImageTranslated: (imageId: String, dataUri: String) -> Unit
    ) {
        val state = _uiState.value
        val activeCanon = WebChapterSessionFilter.canonicalChapterUrl(state.currentUrl)
        val target = state.detectedImages.firstOrNull { item ->
            item.id == imageId &&
                (activeCanon.isBlank() || item.sourceState.pageUrl.isBlank() ||
                    WebChapterSessionFilter.canonicalChapterUrl(item.sourceState.pageUrl) == activeCanon)
        } ?: return
        if (!hasRequiredCredentials(state.config)) return
        if (activeTranslationJob?.isActive == true) {
            _uiState.update { it.copy(statusMessage = "Translation in progress. Pause or Stop it first.") }
            return
        }
        _uiState.update { it.copy(isWebGalleryOpen = false) }
        val idx = state.detectedImages.indexOfFirst { it.id == imageId } + 1
        runBatchQueue(
            queueIds = listOf(target.id),
            preserveCompletedFrom = emptySet(),
            pageOrderLookup = mapOf(target.id to idx),
            onWebImageTranslated = onWebImageTranslated
        )
    }

    fun translateSelectedWebImages(
        onWebImageTranslated: (imageId: String, dataUri: String) -> Unit
    ) {
        val state = _uiState.value
        val activeCanon = WebChapterSessionFilter.canonicalChapterUrl(state.currentUrl)
        val selected = state.detectedImages
            .filter { item ->
                item.id in state.selectedWebImageIds &&
                    !item.isTranslated &&
                    (activeCanon.isBlank() || item.sourceState.pageUrl.isBlank() ||
                        WebChapterSessionFilter.canonicalChapterUrl(item.sourceState.pageUrl) == activeCanon)
            }
            .sortedBy { it.sourceState.orderIndex }
        if (selected.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "Tap one or more chapter pages to select them first.") }
            return
        }
        if (!hasRequiredCredentials(state.config)) return
        if (activeTranslationJob?.isActive == true) {
            _uiState.update { it.copy(statusMessage = "Translation already in progress. Pause or Stop first.") }
            return
        }
        _uiState.update { it.copy(isWebGalleryOpen = false) }
        val orderLookup = state.detectedImages.mapIndexed { i, img -> img.id to (i + 1) }.toMap()
        runBatchQueue(
            queueIds = selected.map { it.id },
            preserveCompletedFrom = emptySet(),
            pageOrderLookup = orderLookup,
            onWebImageTranslated = onWebImageTranslated
        )
    }

    fun translateActiveContent(
        preferredWebImageId: String? = null,
        configOverride: TranslationConfig? = null,
        onWebImageTranslated: (imageId: String, dataUri: String) -> Unit
    ) {
        val state = _uiState.value
        val activeConfig = configOverride ?: state.config
        if (activeTranslationJob?.isActive == true || state.isTranslating) return
        if (!hasRequiredCredentials(activeConfig)) return

        val standaloneBmp = state.standaloneOriginalBitmap
        if (standaloneBmp != null) {
            lateinit var standaloneJob: Job
            standaloneJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
                try {
                    _uiState.update {
                        it.copy(
                            isTranslating = true,
                            pendingDeepSeekFallback = null,
                            progressStage = "Starting…",
                            activeStage = null
                        )
                    }
                    val seriesKey = state.standaloneSourceLabel ?: "local"
                    val standaloneCastContext = buildSeriesCastPrompt(seriesKey, activeConfig)
                    val res = repository.translateImage(
                        originalBitmap = standaloneBmp,
                    config = if (state.standaloneTranslatedBitmap != null) activeConfig.copy(enableTranslationCache = false) else activeConfig,
                        sourceUrl = "local://${state.standaloneSourceLabel ?: "image"}",
                        pageTitle = state.standaloneSourceLabel ?: "Local Comic Page",
                        sessionGroup = "local:${state.standaloneSourceLabel ?: "Imported"}",
                        previousPageContext = contextCarryover.toList(),
                        seriesCastContext = standaloneCastContext,
                        onStageProgress = { stage -> applyStageProgress(stage) }
                    )
                    when (res) {
                        is NetworkResult.Success -> {
                            updateCarryover(res.data.extractedLinesForContext)
                            mergeAutoGlossary(seriesKey, res.data.glossaryUpdates, activeConfig)
                            // Never show ugly dark timing bar on normal completion; surface via optional Diagnostics panel
                            _uiState.update {
                                it.copy(
                                    isTranslating = false,
                                    progressStage = "",
                                    activeStage = null,
                                    standaloneTranslatedBitmap = res.data.translatedBitmap,
                                    standaloneShowOriginal = false,
                                    lastTranslatedHistoryId = res.data.historyId.takeIf { id -> id > 0 },
                                    lastTranslatedRegions = res.data.regions,
                                    lastMetrics = res.data.metrics,
                                    pendingDeepSeekFallback = null
                                )
                            }
                        }
                        is NetworkResult.Error -> {
                            val isGeminiSafetyBlock = res.message.contains("[GEMINI_SAFETY_BLOCK]")
                            val cleanMsg = res.message.replace("[GEMINI_SAFETY_BLOCK]", "").trim()
                            val hasDeepSeek = state.config.keyFor(ApiProvider.DEEPSEEK).isNotBlank()
                            val fallback = if (isGeminiSafetyBlock && hasDeepSeek && activeConfig.provider == ApiProvider.GEMINI) {
                                PendingDeepSeekFallback(
                                    message = cleanMsg,
                                    standaloneMode = true
                                )
                            } else null
                            _uiState.update {
                                it.copy(
                                    isTranslating = false,
                                    progressStage = "",
                                    activeStage = null,
                                    pendingDeepSeekFallback = fallback,
                                    statusMessage = "Failed: $cleanMsg"
                                )
                            }
                        }
                        is NetworkResult.Loading -> {}
                    }
                } catch (_: CancellationException) {
                    if (activeTranslationJob !== standaloneJob) return@launch
                    _uiState.update {
                        it.copy(
                            isTranslating = false,
                            progressStage = "",
                            activeStage = null,
                            statusMessage = "Translation cancelled."
                        )
                    }
                } finally {
                    if (activeTranslationJob === standaloneJob) {
                        activeTranslationJob = null
                        pauseRequestedFlow.value = false
                    }
                }
            }
            activeTranslationJob = standaloneJob
            standaloneJob.start()
            return
        }

        val activeCanon = WebChapterSessionFilter.canonicalChapterUrl(state.currentUrl)
        val targets = state.detectedImages.filter { item ->
            activeCanon.isBlank() || item.sourceState.pageUrl.isBlank() ||
                WebChapterSessionFilter.canonicalChapterUrl(item.sourceState.pageUrl) == activeCanon
        }
        val target = preferredWebImageId?.let { id -> targets.firstOrNull { it.id == id && !it.isTranslated } }
            ?: targets.firstOrNull { !it.isTranslated }

        if (target == null) {
            _uiState.update {
                it.copy(
                    statusMessage = if (targets.isEmpty()) {
                        "No full-res chapter pages detected here yet. Open a chapter page or scroll."
                    } else {
                        "All ${targets.size} chapter pages are already translated!"
                    }
                )
            }
            return
        }

        val order = targets.indexOfFirst { it.id == target.id } + 1
        runBatchQueue(
            queueIds = listOf(target.id),
            preserveCompletedFrom = emptySet(),
            pageOrderLookup = mapOf(target.id to order),
            onWebImageTranslated = onWebImageTranslated
        )
    }

    // --- Batch Queue Controls (Web + Document Unified Pause / Resume / Stop / Retry) ---

    fun pauseBatchTranslation() {
        val currentStatus = _uiState.value.batchState.status
        if (currentStatus != BatchStatus.PROCESSING) return
        pauseRequestedFlow.value = true
        _uiState.update {
            it.copy(
                batchState = it.batchState.copy(status = BatchStatus.PAUSING),
                progressStage = "Pausing after current step…"
            )
        }
    }

    fun resumeBatchTranslation(
        onWebImageTranslated: (imageId: String, dataUri: String) -> Unit
    ) {
        val state = _uiState.value
        val batch = state.batchState
        if (batch.status == BatchStatus.PAUSED && activeTranslationJob?.isActive == true) {
            pauseRequestedFlow.value = false
            _uiState.update {
                it.copy(batchState = it.batchState.copy(status = BatchStatus.PROCESSING))
            }
            return
        }

        if (batch.status == BatchStatus.CANCELLED && batch.remainingCount > 0) {
            if (!hasRequiredCredentials(state.config)) return
            if (state.isDocumentBatchActive || (batch.queuedIds.firstOrNull()?.startsWith("doc_") == true)) {
                val doc = state.activeDocumentSession ?: return
                val allDocIndices = batch.queuedIds.mapNotNull { it.removePrefix("doc_").toIntOrNull() }
                runDocumentBatchQueue(doc, allDocIndices, preserveCompletedKeys = batch.completedIds)
            } else {
                val orderLookup = state.detectedImages.mapIndexed { idx, img -> img.id to (idx + 1) }.toMap()
                runBatchQueue(
                    queueIds = batch.queuedIds,
                    preserveCompletedFrom = batch.completedIds,
                    pageOrderLookup = orderLookup,
                    onWebImageTranslated = onWebImageTranslated
                )
            }
        }
    }

    fun stopBatchTranslation() {
        val state = _uiState.value
        if (activeTranslationJob?.isActive != true && !state.isTranslating && !state.batchState.isRunningOrPaused) {
            return
        }
        pauseRequestedFlow.value = false
        activeTranslationJob?.cancel()
        activeTranslationJob = null
        enqueueWrite { checkpointStore.clearCheckpoint() }
        val done = state.batchState.completedCount
        val rem = state.batchState.remainingCount
        _uiState.update {
            it.copy(
                isTranslating = false,
                isDocumentBatchActive = false,
                progressStage = "",
                activeStage = null,
                recoverableCheckpoint = null,
                batchState = it.batchState.copy(
                    status = BatchStatus.CANCELLED,
                    currentImageId = null
                ),
                statusMessage = if (it.batchState.totalCount > 1) {
                    "Stopped: $done done preserved, $rem remaining."
                } else {
                    "Translation cancelled."
                }
            )
        }
    }

    fun retryFailedWebImages(
        onWebImageTranslated: (imageId: String, dataUri: String) -> Unit
    ) {
        val state = _uiState.value
        if (activeTranslationJob?.isActive == true) return
        if (!hasRequiredCredentials(state.config)) return
        val (updatedBatch, failedToRun) = state.batchState.prepareRetryFailed()
        if (failedToRun.isEmpty()) return

        val orderLookup = state.detectedImages.mapIndexed { idx, img -> img.id to (idx + 1) }.toMap()
        runBatchQueue(
            queueIds = updatedBatch.queuedIds,
            preserveCompletedFrom = updatedBatch.completedIds,
            pageOrderLookup = orderLookup,
            onWebImageTranslated = onWebImageTranslated
        )
    }

    private fun stopBatchTranslationIfRunning() {
        if (activeTranslationJob?.isActive == true || _uiState.value.isTranslating) {
            pauseRequestedFlow.value = false
            activeTranslationJob?.cancel()
            activeTranslationJob = null
            enqueueWrite { checkpointStore.clearCheckpoint() }
            _uiState.update {
                it.copy(isTranslating = false, isDocumentBatchActive = false, progressStage = "", activeStage = null)
            }
        }
    }

    private fun runBatchQueue(
        queueIds: List<String>,
        preserveCompletedFrom: Set<String>,
        pageOrderLookup: Map<String, Int>,
        configOverride: TranslationConfig? = null,
        onWebImageTranslated: (imageId: String, dataUri: String) -> Unit
    ) {
        if (queueIds.isEmpty()) return
        pauseRequestedFlow.value = false

        val initialBatch = BatchTranslationState(
            status = BatchStatus.PROCESSING,
            queuedIds = queueIds,
            completedIds = preserveCompletedFrom
        )
        _uiState.update {
            it.copy(
                isTranslating = true,
                isDocumentBatchActive = false,
                pendingDeepSeekFallback = null,
                batchState = initialBatch,
                progressStage = "Starting…",
                activeStage = null
            )
        }

        val activeUrlInitial = _uiState.value.currentUrl.orEmpty()
        val sessionChapterCanon = WebChapterSessionFilter.canonicalChapterUrl(activeUrlInitial)
        if (initialBatch.totalCount > 1 && activeUrlInitial.startsWith("http")) {
            persistWebCheckpoint(activeUrlInitial, initialBatch)
        }

        lateinit var webJob: Job
        webJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            var abortedByNavigation = false
            val safetyBlockedIds = mutableListOf<String>()
            var lastSafetyMessage = ""
            try {
                val pending = initialBatch.nextPendingIds()
                for (targetId in pending) {
                    awaitIfPaused()

                    val currentState = _uiState.value
                    val nowChapterCanon = WebChapterSessionFilter.canonicalChapterUrl(currentState.currentUrl)
                    if (sessionChapterCanon.isNotBlank() && nowChapterCanon != sessionChapterCanon) {
                        // User switched comic or chapter mid-batch: abort cleanly without saving wrong chapter
                        abortedByNavigation = true
                        break
                    }
                    val target = currentState.detectedImages.firstOrNull { it.id == targetId }
                    if (target == null) {
                        _uiState.update { it.copy(batchState = it.batchState.markFailed(targetId, "Page no longer available")) }
                        continue
                    }
                    val targetChapterCanon = WebChapterSessionFilter.canonicalChapterUrl(target.sourceState.pageUrl)
                    if (sessionChapterCanon.isNotBlank() && targetChapterCanon.isNotBlank() && targetChapterCanon != sessionChapterCanon) {
                        _uiState.update { it.copy(batchState = it.batchState.markFailed(targetId, "Chapter changed")) }
                        continue
                    }
                    if (target.isTranslated) {
                        _uiState.update {
                            it.copy(batchState = it.batchState.markCompleted(target.id))
                        }
                        continue
                    }

                    val batchSnapshot = _uiState.value.batchState
                    val positionInBatch = (batchSnapshot.completedCount + 1).coerceAtMost(batchSnapshot.totalCount)
                    val prefix = if (batchSnapshot.totalCount > 1) "[$positionInBatch/${batchSnapshot.totalCount}]" else ""

                    _uiState.update {
                        it.copy(
                            isTranslating = true,
                            progressStage = if (prefix.isNotEmpty()) "$prefix Loading image…" else "Loading image…",
                            activeStage = null,
                            batchState = it.batchState.copy(currentImageId = target.id)
                        )
                    }

                    val activeUrl = _uiState.value.currentUrl.orEmpty()
                    val selection = repository.fetchBestBitmapForTarget(
                        primaryUrl = target.originalSrc,
                        candidateUrls = target.sourceState.candidateUrls,
                        refererUrl = activeUrl,
                        userAgent = _uiState.value.webViewUserAgent,
                    privateMode = _uiState.value.config.incognitoMode,
                        bypassHttpCache = true
                    )
                    if (selection == null) {
                        val failedBatch = _uiState.value.batchState.markFailed(target.id, "Could not download image")
                        _uiState.update { it.copy(batchState = failedBatch) }
                        if (batchSnapshot.totalCount > 1 && activeUrl.startsWith("http")) {
                            persistWebCheckpoint(activeUrl, failedBatch)
                        }
                        continue
                    }

                    // Record State 1 fetched hash & State 2 exact Selected Translation Input
                    val inputState = TranslationInputState(
                        selectedUrl = selection.resolvedUrl,
                        sourceVersion = target.sourceState.version,
                        pixelWidth = selection.bitmap.width,
                        pixelHeight = selection.bitmap.height,
                        inputSha256 = selection.sha256
                    )
                    _uiState.update { st ->
                        st.copy(
                            detectedImages = st.detectedImages.map { item ->
                                if (item.id == target.id) {
                                    item.copy(
                                        sourceState = item.sourceState.copy(fetchedSha256 = selection.sha256),
                                        inputState = inputState
                                    )
                                } else item
                            }
                        )
                    }

                    awaitIfPaused()

                    val pageOrd = pageOrderLookup[target.id] ?: positionInBatch
                    val webSessionGroup = deriveWebSessionGroup(activeUrl)
                    val webSeriesKey = WebChapterSessionFilter.deriveSeriesKey(activeUrl)
                    val currentCfg = configOverride ?: _uiState.value.config
                    val webCastContext = buildSeriesCastPrompt(webSeriesKey, currentCfg)
                    val pageBaseTitle = derivePageTitle(activeUrl)
                    val res = repository.translateImage(
                        originalBitmap = selection.bitmap,
                        config = currentCfg,
                        sourceUrl = activeUrl,
                        pageTitle = "$pageBaseTitle ($pageOrd)",
                        sessionGroup = webSessionGroup,
                        pageOrder = pageOrd,
                        previousPageContext = contextCarryover.toList(),
                        seriesCastContext = webCastContext,
                        onBeforeRemoteCall = { awaitIfPaused() },
                        onStageProgress = { stage -> applyStageProgress(stage, batchPrefix = prefix) }
                    )
                    if (_uiState.value.detectedImages.none { it.id == targetId && it.sourceState.version == target.sourceState.version }) {
                        _uiState.update { it.copy(batchState = it.batchState.markFailed(targetId, "Page changed. Retry translation.")) }
                        continue
                    }

                    when (res) {
                        is NetworkResult.Success -> {
                            updateCarryover(res.data.extractedLinesForContext)
                            mergeAutoGlossary(webSeriesKey, res.data.glossaryUpdates, currentCfg)
                            if (res.data.historyId <= 0) {
                                val order = runCatching { ReadingOrder.valueOf(res.data.readingOrder) }.getOrDefault(ReadingOrder.RTL)
                                rememberWebPage(target.id, InMemoryTranslatedPage(
                                    originalBitmap = selection.bitmap,
                                    translatedBitmap = res.data.translatedBitmap,
                                    regions = res.data.regions,
                                    readingOrder = order,
                                    title = "$pageBaseTitle ($pageOrd)",
                                    sourceUrl = activeUrl,
                                    sessionGroup = webSessionGroup,
                                    pageOrder = pageOrd,
                                    metrics = res.data.metrics
                                ))
                            }
                            val outputState = TranslatedOutputState(
                                renderedDataUri = res.data.dataUri,
                                renderedFilePath = res.data.renderedFilePath,
                                historyId = res.data.historyId.takeIf { id -> id > 0 },
                                sourceUrlUsed = selection.resolvedUrl,
                                inputSha256 = selection.sha256,
                                sourceVersion = target.sourceState.version,
                                configSignature = res.data.configSignature,
                                domSyncStatus = DomSyncStatus.PENDING
                            )
                            val nextBatch = _uiState.value.batchState.markCompleted(target.id)
                            _uiState.update { st ->
                                st.copy(
                                    detectedImages = st.detectedImages.map { item ->
                                        if (item.id == target.id) item.copy(outputState = outputState) else item
                                    },
                                    lastTranslatedWebImageId = target.id,
                                    lastTranslatedHistoryId = res.data.historyId.takeIf { id -> id > 0 },
                                    lastTranslatedRegions = res.data.regions,
                                    lastMetrics = res.data.metrics,
                                    batchState = nextBatch,
                                    selectedWebImageIds = st.selectedWebImageIds - target.id
                                )
                            }
                            if (res.data.dataUri.isNotBlank()) onWebImageTranslated(target.id, res.data.dataUri)
                            if (batchSnapshot.totalCount > 1 && activeUrl.startsWith("http")) {
                                persistWebCheckpoint(activeUrl, nextBatch)
                            }
                        }
                        is NetworkResult.Error -> {
                            val isGeminiSafety = res.message.contains("[GEMINI_SAFETY_BLOCK]") &&
                                currentCfg.provider == ApiProvider.GEMINI
                            val cleanErr = res.message.replace("[GEMINI_SAFETY_BLOCK]", "").trim()
                            if (isGeminiSafety) {
                                safetyBlockedIds.add(target.id)
                                lastSafetyMessage = cleanErr
                            }
                            val nextBatch = _uiState.value.batchState.markFailed(target.id, cleanErr)
                            _uiState.update {
                                it.copy(
                                    batchState = nextBatch,
                                    statusMessage = if (it.batchState.totalCount == 1) "Failed: $cleanErr" else it.statusMessage
                                )
                            }
                            if (batchSnapshot.totalCount > 1 && activeUrl.startsWith("http")) {
                                persistWebCheckpoint(activeUrl, nextBatch)
                            }
                        }
                        is NetworkResult.Loading -> {}
                    }
                }

                val finishedBatch = _uiState.value.batchState
                if (abortedByNavigation) {
                    _uiState.update {
                        it.copy(
                            isTranslating = false,
                            progressStage = "",
                            activeStage = null,
                            batchState = finishedBatch.copy(status = BatchStatus.CANCELLED, currentImageId = null)
                        )
                    }
                } else {
                    if (finishedBatch.failedCount == 0) {
                        enqueueWrite { checkpointStore.clearCheckpoint() }
                    }
                    val hasDeepSeek = _uiState.value.config.keyFor(ApiProvider.DEEPSEEK).isNotBlank()
                    val dsFallback = if (safetyBlockedIds.isNotEmpty() && hasDeepSeek) {
                        PendingDeepSeekFallback(
                            message = lastSafetyMessage.ifBlank {
                                "${safetyBlockedIds.size} page(s) blocked by Gemini safety filters."
                            },
                            standaloneMode = false,
                            webImageIds = safetyBlockedIds.toList()
                        )
                    } else null
                    val summaryMsg = when {
                        finishedBatch.failedCount > 0 && finishedBatch.totalCount > 1 ->
                            "Done: ${finishedBatch.completedCount}/${finishedBatch.totalCount} translated · ${finishedBatch.failedCount} failed"
                        finishedBatch.totalCount > 1 ->
                            "Completed ${finishedBatch.completedCount}/${finishedBatch.totalCount} pages!"
                        else -> null
                    }
                    _uiState.update {
                        it.copy(
                            isTranslating = false,
                            progressStage = "",
                            activeStage = null,
                            batchState = finishedBatch.copy(status = BatchStatus.COMPLETED, currentImageId = null),
                            pendingDeepSeekFallback = dsFallback,
                            statusMessage = summaryMsg
                        )
                    }
                }
            } catch (_: CancellationException) {
                if (activeTranslationJob !== webJob) return@launch
                val snap = _uiState.value.batchState
                _uiState.update {
                    it.copy(
                        isTranslating = false,
                        progressStage = "",
                        activeStage = null,
                        batchState = snap.copy(status = BatchStatus.CANCELLED, currentImageId = null)
                    )
                }
            } finally {
                if (activeTranslationJob === webJob) {
                    activeTranslationJob = null
                    pauseRequestedFlow.value = false
                }
            }
        }
        activeTranslationJob = webJob
        webJob.start()
    }

    private fun persistDocumentCheckpoint(doc: ComicDocumentSession, batch: BatchTranslationState) {
        if (_uiState.value.config.incognitoMode) return
        if (batch.totalCount <= 1 && !batch.isRunningOrPaused) return
        enqueueWrite {
            val docRaw = runCatching { docJson.encodeToString(doc) }.getOrDefault("")
            checkpointStore.saveCheckpoint(
                SavedBatchCheckpoint(
                    kind = "DOC",
                    sourceIdentifier = doc.stagedFilePath,
                    displayTitle = doc.title,
                    queuedKeys = batch.queuedIds,
                    completedKeys = batch.completedIds.toList(),
                    failedKeys = batch.failedIds,
                    docSessionJson = docRaw
                )
            )
        }
    }

    private fun persistWebCheckpoint(url: String, batch: BatchTranslationState) {
        if (_uiState.value.config.incognitoMode) return
        enqueueWrite {
            checkpointStore.saveCheckpoint(
                SavedBatchCheckpoint(
                    kind = "WEB",
                    sourceIdentifier = url,
                    displayTitle = derivePageTitle(url),
                    queuedKeys = batch.queuedIds,
                    completedKeys = batch.completedIds.toList(),
                    failedKeys = batch.failedIds
                )
            )
        }
    }

    private suspend fun awaitIfPaused() {
        if (pauseRequestedFlow.value) {
            _uiState.update {
                it.copy(
                    batchState = it.batchState.copy(status = BatchStatus.PAUSED),
                    progressStage = "Paused (${it.batchState.completedCount} done · ${it.batchState.remainingCount} left)"
                )
            }
            pauseRequestedFlow.first { !it }
            _uiState.update {
                it.copy(
                    batchState = it.batchState.copy(status = BatchStatus.PROCESSING)
                )
            }
        }
    }

    // --- Library Full-Screen Reader ---

    fun openLibraryReader(group: LibrarySeriesGroup, initialPageIndex: Int = 0) {
        val cfg = _uiState.value.config
        val defaultVertical = when {
            !cfg.smartScrollEnabled -> false
            cfg.smartScrollMode == com.mangatranslator.app.domain.model.SmartScrollMode.VERTICAL -> true
            cfg.smartScrollMode == com.mangatranslator.app.domain.model.SmartScrollMode.HORIZONTAL -> false
            else -> group.pages.any { it.readingOrder == ReadingOrder.VERTICAL_SCROLL.name } ||
                cfg.readingDirectionMode == com.mangatranslator.app.domain.model.ReadingDirectionMode.WEBTOON_VERTICAL
        }
        _uiState.update {
            it.copy(
                activeTab = AppTab.LIBRARY,
                libraryReaderSession = LibraryReaderSession(
                    groupKey = group.groupKey,
                    title = group.title,
                    pages = group.pages,
                    initialPageIndex = initialPageIndex.coerceIn(0, (group.pages.size - 1).coerceAtLeast(0)),
                    isVerticalScrollMode = defaultVertical,
                    webUrl = group.webUrl
                )
            )
        }
    }

    fun closeLibraryReader() {
        _uiState.update { it.copy(libraryReaderSession = null) }
    }

    fun toggleLibraryReaderScrollMode() {
        _uiState.update { state ->
            state.libraryReaderSession?.let { sess ->
                state.copy(libraryReaderSession = sess.copy(isVerticalScrollMode = !sess.isVerticalScrollMode))
            } ?: state
        }
    }

    fun toggleLibraryReaderOriginal() {
        _uiState.update { state ->
            state.libraryReaderSession?.let { sess ->
                state.copy(libraryReaderSession = sess.copy(showOriginal = !sess.showOriginal))
            } ?: state
        }
    }

    fun continueChapterInWebReader(url: String) {
        val normIncoming = WebChapterSessionFilter.canonicalChapterUrl(url)
        val normCurrent = WebChapterSessionFilter.canonicalChapterUrl(_uiState.value.currentUrl)
        _uiState.update { it.copy(libraryReaderSession = null, activeTab = AppTab.READER) }
        if (normIncoming.isNotBlank() && normIncoming != normCurrent) {
            loadUrl(url)
        }
    }

    // --- Interactive Region Editor & Single-Region Re-Translation ---

    fun openEditorForCurrentPage() {
        val state = _uiState.value
        val id = state.lastTranslatedHistoryId
        if (id == null) {
            val webId = state.lastTranslatedWebImageId
            val memWeb = webId?.let { incognitoWebPages[it] }
            when {
                state.standaloneOriginalBitmap != null && state.lastTranslatedRegions.isNotEmpty() -> {
                    _uiState.update {
                        it.copy(
                            editorSession = ActiveEditorSession(
                                historyId = -1L,
                                webImageId = state.lastTranslatedWebImageId,
                                title = state.standaloneSourceLabel ?: "Incognito Page",
                            readingOrder = state.standaloneDocIndex?.let { temporaryDocPages[it]?.readingOrder } ?: ReadingOrder.RTL,
                                originalBitmap = state.standaloneOriginalBitmap,
                                previewBitmap = state.standaloneTranslatedBitmap ?: state.standaloneOriginalBitmap,
                                regions = state.lastTranslatedRegions
                            )
                        )
                    }
                }
                memWeb != null && memWeb.regions.isNotEmpty() -> {
                    _uiState.update {
                        it.copy(
                            editorSession = ActiveEditorSession(
                                historyId = -1L,
                                webImageId = webId,
                                title = memWeb.title,
                                readingOrder = memWeb.readingOrder,
                                originalBitmap = memWeb.originalBitmap,
                                previewBitmap = memWeb.translatedBitmap,
                                regions = memWeb.regions
                            )
                        )
                    }
                }
                else -> {
                    _uiState.update { it.copy(statusMessage = "No editable regions. For PC translations use JSON mode.") }
                }
            }
            return
        }
        editorJob?.cancel()
        editorJob = viewModelScope.launch {
            val entity = repository.getHistoryItem(id) ?: return@launch
            openEditor(entity, state.lastTranslatedWebImageId)
        }
    }

    suspend fun runOcrOnEditorRegion(box2d: List<Int>): String {
        val orig = _uiState.value.editorSession?.originalBitmap ?: return ""
        return repository.runOcrOnCrop(orig, box2d, _uiState.value.config)
    }

    fun openEditor(entity: TranslationHistoryEntity, webImageId: String? = null) {
        editorJob?.cancel()
        editorJob = viewModelScope.launch {
            val page = repository.getHistoryItem(entity.id)
            if (page == null) {
                _uiState.update { it.copy(statusMessage = "No editable regions. For PC translations use JSON mode.") }
                return@launch
            }
            val (origBmp, previewBmp, regions) = withContext(Dispatchers.IO) {
                Triple(
                    BitmapFactory.decodeFile(page.originalImagePath),
                    BitmapFactory.decodeFile(page.renderedImagePath),
                    repository.decodeRegionsJson(page.regionsJson)
                )
            }
            if (regions.isEmpty() || origBmp == null || previewBmp == null) {
                _uiState.update { it.copy(statusMessage = "No editable regions or missing page. For PC translations use JSON mode.") }
                return@launch
            }
            val order = runCatching { ReadingOrder.valueOf(page.readingOrder) }.getOrDefault(ReadingOrder.RTL)
            _uiState.update {
                it.copy(
                    editorSession = ActiveEditorSession(
                        historyId = page.id,
                        webImageId = webImageId,
                        title = page.pageTitle,
                        targetLanguage = page.backendMode.removePrefix("edited:").split(':').getOrNull(1)
                            ?.takeIf { it in TranslationConfig.translationTargets },
                        readingOrder = order,
                        originalBitmap = origBmp,
                        previewBitmap = previewBmp,
                        regions = regions
                    )
                )
            }
        }
    }

    fun closeEditor() {
        editorJob?.cancel()
        _uiState.update { it.copy(editorSession = null) }
    }

    fun reTranslateEditorRegion(
        regionId: Int,
        currentRegions: List<DetectedRegion>
    ) {
        val session = _uiState.value.editorSession ?: return
        val config = _uiState.value.config.let { it.copy(targetLanguage = session.targetLanguage ?: it.targetLanguage) }
        if (!hasRequiredCredentials(config)) return
        val target = currentRegions.firstOrNull { it.id == regionId } ?: return
        if (target.originalText.isBlank()) {
            _uiState.update { it.copy(statusMessage = "Region #${regionId} has no source OCR text to re-translate.") }
            return
        }

        editorJob?.cancel()
        editorJob = viewModelScope.launch {
            _uiState.update {
                it.copy(editorSession = session.copy(regions = currentRegions, reTranslatingRegionId = regionId))
            }
            val result = repository.reTranslateSingleRegion(
                targetRegion = target,
                surroundingRegions = currentRegions,
                readingOrder = session.readingOrder,
                config = config
            )
            when (result) {
                is NetworkResult.Success -> {
                    val clean = result.data.takeUnless { it == "_UNCERTAIN_" } ?: target.englishTranslation
                    val updatedRegions = currentRegions.map { r ->
                        if (r.id == regionId) r.copy(englishTranslation = clean) else r
                    }
                    _uiState.update {
                        it.copy(editorSession = it.editorSession?.copy(regions = updatedRegions, reTranslatingRegionId = null))
                    }
                    applyRegionEdits(updatedRegions)
                }
                is NetworkResult.Error -> {
                    _uiState.update {
                        it.copy(
                            editorSession = it.editorSession?.copy(reTranslatingRegionId = null),
                            statusMessage = "Re-translate failed: ${result.message}"
                        )
                    }
                }
                is NetworkResult.Loading -> {}
            }
        }
    }

    fun applyRegionEdits(
        updatedRegions: List<DetectedRegion>
    ) {
        val session = _uiState.value.editorSession ?: return
        editorJob?.cancel()
        editorJob = viewModelScope.launch {
            val activeConfig = _uiState.value.config.let { it.copy(targetLanguage = session.targetLanguage ?: it.targetLanguage) }
            val needsDataUri = session.webImageId != null && session.historyId < 0
            val res = if (session.historyId < 0 && session.originalBitmap != null) {
                repository.reRenderInMemoryPage(session.originalBitmap, updatedRegions, activeConfig, includeDataUri = needsDataUri)
            } else {
                repository.reRenderEditedPage(session.historyId, updatedRegions, activeConfig, includeDataUri = needsDataUri)
            }
            res.onSuccess { (newBmp, dataUri) ->
                val freshEntity = if (session.historyId > 0) repository.getHistoryItem(session.historyId) else null
                if (_uiState.value.editorSession !== session) return@launch
                var tempEditPath: String? = null
                session.webImageId?.let { webId ->
                    incognitoWebPages[webId]?.let { prev ->
                        incognitoWebPages[webId] = prev.copy(translatedBitmap = newBmp, regions = updatedRegions)
                    }
                }
                val docIndex = _uiState.value.standaloneDocIndex
                if (session.historyId < 0 && docIndex != null && session.webImageId == null) {
                    val previous = temporaryDocPages[docIndex] ?: return@launch
                    tempEditPath = try {
                        ImageExporter.saveInternalPng(getApplication(), newBmp, "edit", temporary = true)
                    } catch (_: Exception) {
                        _uiState.update { it.copy(statusMessage = "Could not save temporary page.") }
                        return@launch
                    }
                    temporaryDocPages[docIndex] = previous.copy(regions = updatedRegions)
                }
                val updatedDetected = session.webImageId?.let { webId ->
                    _uiState.value.detectedImages.map { item ->
                        if (item.id == webId) {
                            val prevOut = item.outputState ?: TranslatedOutputState(renderedDataUri = dataUri)
                            item.copy(
                                outputState = prevOut.copy(
                                    renderedDataUri = dataUri,
                                    renderedFilePath = freshEntity?.renderedImagePath.orEmpty(),
                                    sourceVersion = item.sourceState.version,
                                    domSyncStatus = DomSyncStatus.PENDING,
                                    errorMessage = null
                                )
                            )
                        } else item
                    }
                } ?: _uiState.value.detectedImages
                val updatedStandalone = if ((_uiState.value.lastTranslatedHistoryId == session.historyId || session.historyId < 0) &&
                    _uiState.value.standaloneOriginalBitmap != null
                ) newBmp else _uiState.value.standaloneTranslatedBitmap

                val updatedLibSession = _uiState.value.libraryReaderSession?.let { lib ->
                    if (freshEntity != null) {
                        lib.copy(pages = lib.pages.map { p -> if (p.id == freshEntity.id) freshEntity else p })
                    } else lib
                }
                val updatedDocSession = _uiState.value.activeDocumentSession?.let { doc ->
                    if (freshEntity != null) {
                        doc.copy(pages = doc.pages.map { p ->
                            if (p.historyId == freshEntity.id) p.copy(renderedImagePath = freshEntity.renderedImagePath) else p
                        })
                    } else if (tempEditPath != null) {
                        doc.copy(pages = doc.pages.map { p ->
                            if (p.pageIndex == docIndex) p.copy(renderedImagePath = tempEditPath) else p
                        })
                    } else doc
                }

                _uiState.update {
                    it.copy(
                        detectedImages = updatedDetected,
                        editorSession = session.copy(previewBitmap = newBmp, regions = updatedRegions, reTranslatingRegionId = null),
                        standaloneTranslatedBitmap = updatedStandalone,
                        lastTranslatedRegions = if (session.historyId < 0 || it.lastTranslatedHistoryId == session.historyId) updatedRegions else it.lastTranslatedRegions,
                        libraryReaderSession = updatedLibSession,
                        activeDocumentSession = updatedDocSession,
                        libraryRenderVersion = it.libraryRenderVersion + 1,
                        statusMessage = "Updated page layout & re-rendered!"
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(statusMessage = "Edit failed: ${err.localizedMessage}") }
            }
        }
    }

    // --- Export, Share, Manual Save, Library Management ---

    fun saveCurrentPageToLibrary() {
        val state = _uiState.value
        if (state.config.incognitoMode) {
            _uiState.update { it.copy(statusMessage = "Disable Incognito Mode to save pages to Library.") }
            return
        }
        val webImgId = state.lastTranslatedWebImageId
        if (webImgId != null && state.standaloneOriginalBitmap == null) {
            saveWebImageToLibrary(webImgId)
            return
        }
        val origBmp = state.standaloneOriginalBitmap
        val transBmp = state.standaloneTranslatedBitmap
        if (origBmp == null || transBmp == null) {
            _uiState.update { it.copy(statusMessage = "Translate a page first before saving to Library.") }
            return
        }
        if (state.lastTranslatedHistoryId != null) {
            _uiState.update { it.copy(statusMessage = "Already saved in Library.") }
            return
        }
        val memPage = webImgId?.let { incognitoWebPages[it] }
        val docIndex = state.standaloneDocIndex
        val doc = state.activeDocumentSession?.takeIf { docIndex != null }
        val temporaryPage = temporaryDocPages[docIndex]
        val sourceUrl = memPage?.sourceUrl?.takeIf { it.isNotBlank() }
            ?: doc?.let { "doc://${it.sessionId}/$docIndex" }
            ?: "local://${state.standaloneSourceLabel ?: "image"}"
        val sessionGrp = memPage?.sessionGroup?.takeIf { it.isNotBlank() }
            ?: doc?.let { "doc:${it.sessionId}:${it.title}" }
            ?: "local:${state.standaloneSourceLabel ?: "Imported"}"
        val title = memPage?.title?.takeIf { it.isNotBlank() }
            ?: state.standaloneSourceLabel
            ?: "Comic Page"
        viewModelScope.launch {
            runCatching {
                repository.saveManualPageToLibrary(
                    originalBitmap = origBmp,
                    translatedBitmap = transBmp,
                    regions = state.lastTranslatedRegions,
                    config = state.config,
                    sourceUrl = sourceUrl,
                    pageTitle = title,
                    sessionGroup = sessionGrp,
                    pageOrder = memPage?.pageOrder ?: docIndex?.plus(1) ?: 0,
                    readingOrder = memPage?.readingOrder ?: temporaryPage?.readingOrder ?: ReadingOrder.RTL,
                    metrics = state.lastMetrics ?: PipelineMetrics()
                )
            }.onSuccess { saved ->
                if (_uiState.value.standaloneTranslatedBitmap !== transBmp) return@onSuccess
                if (webImgId != null && memPage != null) {
                    incognitoWebPages[webImgId] = memPage.copy(savedHistoryId = saved.id)
                }
                _uiState.update { s ->
                    val updatedImgs = if (webImgId != null) {
                        s.detectedImages.map { t ->
                            if (t.id == webImgId && t.outputState != null) {
                                t.copy(outputState = t.outputState.copy(historyId = saved.id))
                            } else t
                        }
                    } else s.detectedImages
                    s.copy(
                        activeDocumentSession = if (docIndex != null && doc != null && s.activeDocumentSession?.sessionId == doc.sessionId)
                            updateDocumentPageStatus(s.activeDocumentSession, docIndex, true, saved.id, saved.renderedImagePath, null)
                        else s.activeDocumentSession,
                        detectedImages = updatedImgs,
                        lastTranslatedHistoryId = saved.id,
                        statusMessage = "Saved to Library!"
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(statusMessage = "Could not save: ${err.localizedMessage}") }
            }
        }
    }

    fun saveWebImageToLibrary(imageId: String) {
        val state = _uiState.value
        if (state.config.incognitoMode) {
            _uiState.update { it.copy(statusMessage = "Disable Incognito Mode to save pages to Library.") }
            return
        }
        val target = state.detectedImages.firstOrNull { it.id == imageId }
        val existingHistoryId = target?.outputState?.historyId?.takeIf { it > 0 }
            ?: incognitoWebPages[imageId]?.savedHistoryId
        if (existingHistoryId != null) {
            _uiState.update { it.copy(statusMessage = "Already saved in Library.") }
            return
        }
        val memPage = incognitoWebPages[imageId]
        if (memPage == null) {
            _uiState.update { it.copy(statusMessage = "Translated image is no longer in temporary memory.") }
            return
        }
        viewModelScope.launch {
            runCatching {
                repository.saveManualPageToLibrary(
                    originalBitmap = memPage.originalBitmap,
                    translatedBitmap = memPage.translatedBitmap,
                    regions = memPage.regions,
                    config = state.config,
                    sourceUrl = memPage.sourceUrl.ifBlank { state.currentUrl.orEmpty() },
                    pageTitle = memPage.title,
                    sessionGroup = memPage.sessionGroup.ifBlank { deriveWebSessionGroup(state.currentUrl.orEmpty()) },
                    pageOrder = memPage.pageOrder,
                    readingOrder = memPage.readingOrder,
                    metrics = memPage.metrics
                )
            }.onSuccess { saved ->
                incognitoWebPages[imageId] = memPage.copy(savedHistoryId = saved.id)
                _uiState.update { s ->
                    val updatedImgs = s.detectedImages.map { t ->
                        if (t.id == imageId && t.outputState != null) {
                            t.copy(outputState = t.outputState.copy(historyId = saved.id))
                        } else t
                    }
                    s.copy(
                        detectedImages = updatedImgs,
                        lastTranslatedHistoryId = if (s.lastTranslatedWebImageId == imageId) saved.id else s.lastTranslatedHistoryId,
                        statusMessage = "Saved page to Library!"
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(statusMessage = "Could not save page: ${err.localizedMessage}") }
            }
        }
    }

    fun dismissDeepSeekFallback() {
        _uiState.update { it.copy(pendingDeepSeekFallback = null) }
    }

    fun retryWithDeepSeekFallback(onWebImageTranslated: (imageId: String, dataUri: String) -> Unit = { _, _ -> }) {
        val state = _uiState.value
        val fallback = state.pendingDeepSeekFallback ?: return
        val deepSeekKey = state.config.keyFor(ApiProvider.DEEPSEEK)
        if (deepSeekKey.isBlank()) {
            _uiState.update {
                it.copy(
                    pendingDeepSeekFallback = null,
                    statusMessage = "Add a DeepSeek API key in Settings first."
                )
            }
            return
        }
        val dsConfig = state.config.withSelectedProvider(ApiProvider.DEEPSEEK)
        _uiState.update { it.copy(pendingDeepSeekFallback = null) }
        if (fallback.standaloneMode) {
            translateActiveContent(configOverride = dsConfig, onWebImageTranslated = onWebImageTranslated)
        } else if (fallback.webImageIds.isNotEmpty()) {
            val orderLookup = state.detectedImages.mapIndexed { idx, img -> img.id to (idx + 1) }.toMap()
            runBatchQueue(
                queueIds = fallback.webImageIds,
                preserveCompletedFrom = emptySet(),
                pageOrderLookup = orderLookup,
                configOverride = dsConfig,
                onWebImageTranslated = onWebImageTranslated
            )
        }
    }

    fun exportCurrentOrHistory(entity: TranslationHistoryEntity? = null) {
        viewModelScope.launch {
            if (entity != null) {
                repository.exportHistoryToGallery(entity)
                    .onSuccess { _uiState.update { it.copy(statusMessage = "Saved PNG to Pictures/MangaTranslator!") } }
                    .onFailure { e -> _uiState.update { it.copy(statusMessage = "Export failed: ${e.localizedMessage}") } }
                return@launch
            }
            val state = _uiState.value
            val currentBmp = state.editorSession?.previewBitmap
                ?: state.standaloneTranslatedBitmap
                ?: state.lastTranslatedWebImageId?.let { incognitoWebPages[it]?.translatedBitmap }
            if (currentBmp != null) {
                ImageExporter.exportToGallery(getApplication(), currentBmp)
                    .onSuccess { _uiState.update { it.copy(statusMessage = "Saved PNG to Pictures/MangaTranslator!") } }
                    .onFailure { e -> _uiState.update { it.copy(statusMessage = "Export failed: ${e.localizedMessage}") } }
                return@launch
            }
            val histId = state.lastTranslatedHistoryId ?: return@launch
            val hist = repository.getHistoryItem(histId) ?: return@launch
            repository.exportHistoryToGallery(hist)
                .onSuccess { _uiState.update { it.copy(statusMessage = "Saved PNG to Pictures/MangaTranslator!") } }
                .onFailure { e -> _uiState.update { it.copy(statusMessage = "Export failed: ${e.localizedMessage}") } }
        }
    }

    fun shareCurrentOrHistory(entity: TranslationHistoryEntity? = null) {
        viewModelScope.launch {
            if (entity != null) {
                repository.createShareIntentForHistory(entity)
                    .onSuccess { intent -> _uiState.update { it.copy(pendingShareIntent = intent) } }
                    .onFailure { e -> _uiState.update { it.copy(statusMessage = "Share failed: ${e.localizedMessage}") } }
                return@launch
            }
            val state = _uiState.value
            val currentBmp = state.editorSession?.previewBitmap
                ?: state.standaloneTranslatedBitmap
                ?: state.lastTranslatedWebImageId?.let { incognitoWebPages[it]?.translatedBitmap }
            if (currentBmp != null) {
                ImageExporter.createShareIntent(getApplication(), currentBmp)
                    .onSuccess { intent -> _uiState.update { it.copy(pendingShareIntent = intent) } }
                    .onFailure { e -> _uiState.update { it.copy(statusMessage = "Share failed: ${e.localizedMessage}") } }
                return@launch
            }
            val histId = state.lastTranslatedHistoryId ?: return@launch
            val hist = repository.getHistoryItem(histId) ?: return@launch
            repository.createShareIntentForHistory(hist)
                .onSuccess { intent -> _uiState.update { it.copy(pendingShareIntent = intent) } }
                .onFailure { e -> _uiState.update { it.copy(statusMessage = "Share failed: ${e.localizedMessage}") } }
        }
    }

    fun consumePendingShareIntent() {
        _uiState.update { it.copy(pendingShareIntent = null) }
    }

    fun deleteHistoryItem(entity: TranslationHistoryEntity) {
        viewModelScope.launch {
            repository.deleteHistoryItem(entity)
            _uiState.update { state ->
                val syncedLibSession = state.libraryReaderSession?.let { lib ->
                    val remaining = lib.pages.filterNot { it.id == entity.id }
                    if (remaining.isEmpty()) null else lib.copy(
                        pages = remaining,
                        initialPageIndex = lib.initialPageIndex.coerceIn(0, remaining.lastIndex)
                    )
                }
                state.copy(
                    libraryReaderSession = syncedLibSession,
                    lastTranslatedHistoryId = if (state.lastTranslatedHistoryId == entity.id) null else state.lastTranslatedHistoryId,
                    statusMessage = "Removed page from Library."
                )
            }
        }
    }

    fun clearAllHistory() {
        stopBatchTranslationIfRunning()
        documentOpenJob?.cancel()
        closeEditor()
        enqueueWrite { checkpointStore.clearCheckpoint() }
        viewModelScope.launch {
            repository.clearAllHistory()
            seriesAutoCast.clear()
            contextCarryover.clear()
            temporaryDocPages.clear()
            incognitoWebPages.clear()
            withContext(Dispatchers.IO) {
                secureStorage?.clearAllSeriesGlossaries()
                ComicDocumentManager.clearTemporaryDocuments(getApplication())
                java.io.File(getApplication<Application>().filesDir, "doc_staging")
                    .listFiles()?.forEach { if (it.isFile) it.delete() }
            }
            _uiState.update {
                it.copy(
                    libraryReaderSession = null,
                    activeDocumentSession = null,
                    isDocumentGalleryOpen = false,
                    recoverableCheckpoint = null,
                    lastTranslatedHistoryId = null,
                    statusMessage = "Library cache & pages cleared."
                )
            }
        }
    }

    fun updateConfig(newConfig: TranslationConfig, showMessage: Boolean = true) {
        val prevIncognito = _uiState.value.config.incognitoMode
        if (newConfig.targetLanguage != _uiState.value.config.targetLanguage) {
            stopBatchTranslationIfRunning()
            seriesAutoCast.clear()
            contextCarryover.clear()
            activeSeriesKey = ""
        }
        if (prevIncognito != newConfig.incognitoMode) {
            temporaryDocPages.clear()
            incognitoWebPages.clear()
            documentOpenJob?.cancel()
            exitReaderToEmptyState()
            closeEditor()
            activeSeriesKey = ""
            _uiState.update { it.copy(activeDocumentSession = null, isDocumentGalleryOpen = false,
                selectedDocPageIndices = emptySet(), isDocumentBatchActive = false, recoverableCheckpoint = null) }
            enqueueWrite { ComicDocumentManager.clearTemporaryDocuments(getApplication()) }
            seriesAutoCast.clear()
            contextCarryover.clear()
            enqueueWrite { checkpointStore.clearCheckpoint() }
        }
        _uiState.update {
            it.copy(
                config = newConfig,
                recoverableCheckpoint = if (newConfig.incognitoMode) null else it.recoverableCheckpoint,
                statusMessage = when {
                    secureStorage == null -> "Secure storage unavailable. Settings and keys are temporary."
                    showMessage -> "Settings saved."
                    else -> it.statusMessage
                }
            )
        }
        // Persist to EncryptedSharedPreferences on IO thread to avoid blocking main thread
        enqueueWrite {
            secureStorage?.saveConfig(newConfig)
        }
    }

    suspend fun testConnection(config: TranslationConfig): NetworkResult<String> =
        repository.testConnection(config)

    suspend fun testSelfHostedServer(serverUrl: String): NetworkResult<String> =
        repository.testSelfHostedServer(serverUrl)

    fun closeQuickSetup() {
        _uiState.update { it.copy(isQuickSetupOpen = false) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun hasRequiredCredentials(config: TranslationConfig): Boolean {
        config.targetError()?.let { error ->
            _uiState.update { it.copy(statusMessage = error) }
            return false
        }
        if (config.processingMode == ProcessingMode.MOBILE_HYBRID && config.apiKey.isBlank()) {
            _uiState.update {
                it.copy(
                    isQuickSetupOpen = true,
                    statusMessage = "Set your AI API key in Quick Setup or Settings to translate."
                )
            }
            return false
        }
        return true
    }

    fun toggleAdBlockForCurrentSite(host: String) {
        val current = _uiState.value.config
        val updatedAllowlist = com.mangatranslator.app.webview.AdBlocker.toggleHostInAllowlist(current.adBlockAllowlist, host)
        val isNowAllowlisted = com.mangatranslator.app.webview.AdBlocker.isHostAllowlisted(
            host,
            com.mangatranslator.app.webview.AdBlocker.parseAllowlist(updatedAllowlist)
        )
        val nextConfig = current.copy(adBlockAllowlist = updatedAllowlist)
        _uiState.update {
            it.copy(
                config = nextConfig,
                statusMessage = if (isNowAllowlisted) "Ad blocking paused for $host" else "Ad blocking enabled for $host"
            )
        }
        enqueueWrite {
            secureStorage?.saveConfig(nextConfig)
        }
    }

    fun reportBlockedPopup(url: String) {
        val host = runCatching { URI(url).host?.lowercase()?.removePrefix("www.") }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: "ad popup"
        val now = System.currentTimeMillis()
        if (host == lastPopupNoticeHost && now - lastPopupNoticeAtMs < 4000L) return
        if (now - lastPopupNoticeAtMs < 2500L) return
        lastPopupNoticeAtMs = now
        lastPopupNoticeHost = host
        _uiState.update { it.copy(statusMessage = "Blocked popup/redirect: $host") }
    }

    fun resetActiveSeriesCastMemory() {
        val state = _uiState.value
        val key = when {
            !state.currentUrl.isNullOrBlank() -> WebChapterSessionFilter.deriveSeriesKey(state.currentUrl)
            state.activeDocumentSession != null -> state.activeDocumentSession.title
            !state.standaloneSourceLabel.isNullOrBlank() -> state.standaloneSourceLabel
            else -> activeSeriesKey
        }.ifBlank { activeSeriesKey }

        seriesAutoCast.clear()
        contextCarryover.clear()
        if (key.isNotBlank() && !state.config.incognitoMode) {
            enqueueWrite {
                secureStorage?.clearSeriesGlossary(glossaryKey(key, state.config))
            }
        }
        _uiState.update { it.copy(statusMessage = "Series cast & gender memory reset.") }
    }

    private fun glossaryKey(key: String, config: TranslationConfig): String =
        if (config.targetLanguage == "English") key else "${config.targetLanguage}:$key"

    private fun ensureSeriesCastLoaded(seriesKey: String, base: TranslationConfig) {
        if (seriesKey.isBlank() || activeSeriesKey == seriesKey) return
        activeSeriesKey = seriesKey
        seriesAutoCast.clear()
        if (base.incognitoMode) return

        val saved = secureStorage?.loadSeriesGlossary(glossaryKey(seriesKey, base)).orEmpty()
        saved.lines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isBlank()) return@forEach
            val tabParts = trimmed.split('\t')
            if (tabParts.size >= 2) {
                val src = tabParts[0].trim()
                val tr = tabParts[1].trim()
                val rawNote = tabParts.getOrNull(2)?.trim().orEmpty()
                val note = if (rawNote == "Male" || rawNote == "Female") rawNote else ""
                if (src.isNotBlank() && tr.isNotBlank()) {
                    seriesAutoCast[src] = TextBatchTranslator.SeriesGlossaryEntry(src, tr, note)
                }
            } else {
                val eqParts = trimmed.split("=", limit = 2)
                if (eqParts.size == 2) {
                    val s = eqParts[0].trim()
                    val t = eqParts[1].trim()
                    if (s.isNotBlank() && t.isNotBlank()) {
                        seriesAutoCast[s] = TextBatchTranslator.SeriesGlossaryEntry(s, t)
                    }
                }
            }
        }
    }

    private fun buildSeriesCastPrompt(seriesKey: String, base: TranslationConfig): String {
        if (seriesKey.isBlank()) return ""
        ensureSeriesCastLoaded(seriesKey, base)
        if (seriesAutoCast.isEmpty()) return ""

        // Manual Glossary entries always override auto-learned series cast entries
        val manualSources = base.glossaryEntries.lines()
            .mapNotNull { it.substringBefore("=").trim().takeIf { s -> s.isNotBlank() } }
            .toSet()

        return seriesAutoCast.values
            .filter { it.source !in manualSources }
            .take(MAX_SERIES_CAST_ENTRIES)
            .joinToString("; ") { entry ->
                if (entry.genderNote.isNotBlank()) {
                    "${entry.source} = ${entry.translation} (${entry.genderNote})"
                } else {
                    "${entry.source} = ${entry.translation}"
                }
            }
    }

    private fun mergeAutoGlossary(
        seriesKey: String,
        updates: List<TextBatchTranslator.SeriesGlossaryEntry>,
        config: TranslationConfig
    ) {
        if (updates.isEmpty() || seriesKey.isBlank()) return
        ensureSeriesCastLoaded(seriesKey, config)
        var changed = false

        for (item in updates) {
            val src = item.source.replace('\t', ' ').trim()
            val tr = item.translation.replace('\t', ' ').trim()
            val gender = if (item.genderNote == "Male" || item.genderNote == "Female") item.genderNote else ""
            if (src.isBlank() || tr.isBlank() || src == tr) continue

            val existing = seriesAutoCast[src]
            if (existing == null) {
                if (seriesAutoCast.size >= MAX_SERIES_CAST_ENTRIES) {
                    val evictKey = seriesAutoCast.entries.firstOrNull { it.value.genderNote.isBlank() }?.key
                        ?: seriesAutoCast.keys.firstOrNull()
                    if (evictKey != null) seriesAutoCast.remove(evictKey)
                }
                seriesAutoCast[src] = TextBatchTranslator.SeriesGlossaryEntry(src, tr, gender)
                changed = true
            } else if (existing.genderNote.isBlank() && gender.isNotBlank()) {
                // Upgrade previously un-gendered character entry once gender is explicitly confirmed
                seriesAutoCast[src] = existing.copy(genderNote = gender)
                changed = true
            }
        }

        if (changed && !config.incognitoMode) {
            val serialized = seriesAutoCast.values
                .take(MAX_SERIES_CAST_ENTRIES)
                .joinToString("\n") { "${it.source}\t${it.translation}\t${it.genderNote}" }
            enqueueWrite {
                secureStorage?.saveSeriesGlossary(glossaryKey(seriesKey, config), serialized)
            }
        }
    }

    private fun updateCarryover(lines: List<String>) {
        if (lines.isEmpty()) return
        contextCarryover.addAll(lines)
        while (contextCarryover.size > MAX_CONTEXT_CARRYOVER_LINES) {
            contextCarryover.removeAt(0)
        }
    }

    private fun applyStageProgress(rawStage: String, batchPrefix: String = "") {
        val mappedStage = TranslationStage.fromStageMessage(rawStage)
        val formattedText = if (batchPrefix.isBlank()) rawStage else "$batchPrefix $rawStage"
        _uiState.update { current ->
            current.copy(
                progressStage = formattedText,
                activeStage = mappedStage ?: current.activeStage
            )
        }
    }

    private fun derivePageTitle(url: String): String {
        val webTitle = _uiState.value.currentWebPageTitle.trim()
        if (webTitle.isNotBlank() &&
            !webTitle.startsWith("http://", ignoreCase = true) &&
            !webTitle.startsWith("https://", ignoreCase = true)
        ) {
            return webTitle.take(64)
        }
        if (url.isBlank()) return "Web Comic"
        return Uri.parse(url).host?.removePrefix("www.") ?: "Web Comic"
    }

    private fun deriveWebSessionGroup(url: String): String {
        if (url.isBlank()) return "local:Imported"
        val host = Uri.parse(url).host?.removePrefix("www.").orEmpty()
        val norm = LibraryGrouper.normalizeWebChapterUrl(url)
        return if (host.isNotBlank()) "web:$host:$norm" else "web:$norm"
    }

    override fun onCleared() {
        super.onCleared()
        activeTranslationJob?.cancel()
        ComicDocumentManager.clearTemporaryDocuments(getApplication())
        contextCarryover.clear()
        seriesAutoCast.clear()
        repository.close()
    }

    companion object {
        private const val MAX_CONTEXT_CARRYOVER_LINES = 18
        private const val MAX_SERIES_CAST_ENTRIES = 28

        private val HOST_OR_DOMAIN_REGEX = Regex(
            pattern = "^(?:localhost|(?:[A-Za-z0-9-]+\\.)+[A-Za-z]{2,}|(?:\\d{1,3}\\.){3}\\d{1,3})(?::\\d+)?(?:/.*|\\?.*|#.*)?$",
            option = RegexOption.IGNORE_CASE
        )

        /**
         * Resolves omnibar input into an HTTPS URL if it resembles a valid URL/domain,
         * or routes plain-text queries to the configured search engine (Google by default).
         */
        fun resolveNavigationTarget(
            rawInput: String,
            searchEngine: OmnibarSearchEngine = OmnibarSearchEngine.GOOGLE
        ): String? {
            val trimmed = rawInput.trim()
            if (trimmed.isBlank()) return null
            val lower = trimmed.lowercase()
            if (lower.startsWith("file:") ||
                lower.startsWith("javascript:") ||
                lower.startsWith("content:") ||
                lower.startsWith("intent:") ||
                lower.startsWith("data:")
            ) {
                return null
            }
            if ((lower.startsWith("http://") || lower.startsWith("https://")) && !trimmed.any(Char::isWhitespace)) {
                return trimmed
            }
            if (!trimmed.any(Char::isWhitespace) && HOST_OR_DOMAIN_REGEX.matches(trimmed)) {
                return "https://$trimmed"
            }
            val encoded = java.net.URLEncoder.encode(trimmed, "UTF-8")
            return when (searchEngine) {
                OmnibarSearchEngine.GOOGLE -> "https://www.google.com/search?q=$encoded"
                OmnibarSearchEngine.DUCKDUCKGO -> "https://duckduckgo.com/?q=$encoded"
            }
        }
    }
}
