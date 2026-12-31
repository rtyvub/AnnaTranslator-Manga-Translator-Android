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
import com.mangatranslator.app.data.document.DocumentPageLanguageOutput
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    val config: TranslationConfig = TranslationConfig(),
    val translateAheadEnabled: Boolean = false,
    val pendingTranslateAheadOptInDialog: Boolean = false,
    val isPreparingNextPage: Boolean = false,
    val aheadQueuedKeys: List<String> = emptyList(),
    val activePageVersions: List<TranslationHistoryEntity> = emptyList(),
    val currentPageShownLanguage: String? = null,
    val activeDocPageIndex: Int? = null,
    val pendingAheadError: String? = null,
    val pendingWebOriginalRestoreIds: Set<String> = emptySet()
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
    private var activePageLoadJob: Job? = null
    private var webVersionsJob: Job? = null
    private var standaloneVersionsJob: Job? = null
    private var aheadJob: Job? = null
    @Volatile private var aheadSessionToken: Long = 0L
    private var activeWebViewportImageId: String? = null
    private val aheadFailedDocPages = mutableMapOf<String, MutableSet<Int>>()
    private val aheadFailedWebIds = mutableMapOf<String, MutableSet<String>>()
    private var highestJsEpochForCurrentChapter: Int = 0
    private var lastPopupNoticeAtMs: Long = 0L
    private var lastPopupNoticeHost: String = ""

    private data class InMemoryTranslatedPage(
        val originalBitmap: Bitmap,
        val translatedBitmap: Bitmap,
        val targetLanguage: String,
        val regions: List<DetectedRegion>,
        val readingOrder: ReadingOrder,
        val title: String,
        val sourceUrl: String = "",
        val sourcePageKey: String = "",
        val sessionGroup: String = "",
        val pageOrder: Int = 0,
        val metrics: PipelineMetrics = PipelineMetrics(),
        val savedHistoryId: Long? = null
    )

    private data class TemporaryDocumentPage(
        val targetLanguage: String,
        val renderedPath: String,
        val regions: List<DetectedRegion>,
        val readingOrder: ReadingOrder,
        val metrics: PipelineMetrics
    )

    private data class StandaloneLanguageVersion(
        val translatedBitmap: Bitmap,
        val regions: List<DetectedRegion>,
        val historyId: Long?,
        val metrics: PipelineMetrics
    )

    private val temporaryDocPages = mutableMapOf<Pair<Int, String>, TemporaryDocumentPage>()
    private val standaloneTranslations = mutableMapOf<String, StandaloneLanguageVersion>()
    private var standaloneSourceHash: String? = null
    private var standalonePageKey: String? = null
    private var editorJob: Job? = null
    // Only retain editable originals up to a fraction of the heap. The translated
    // data URI remains available for preview and DOM display after eviction.
    private val incognitoWebPages = linkedMapOf<Pair<String, String>, InMemoryTranslatedPage>()
    private fun rememberWebPage(id: String, targetLanguage: String, page: InMemoryTranslatedPage) {
        val key = id to targetLanguage
        incognitoWebPages.remove(key)
        incognitoWebPages[key] = page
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
        cancelAheadJob(silent = true)
        stopBatchTranslationIfRunning()
        activeWebViewportImageId = null
        webVersionsJob?.cancel()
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
                pendingDeepSeekFallback = null,
                activePageVersions = emptyList(),
                currentPageShownLanguage = null,
                pendingWebOriginalRestoreIds = emptySet()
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
        cancelAheadJob(silent = true)
        stopBatchTranslationIfRunning()
        activePageLoadJob?.cancel()
        webVersionsJob?.cancel()
        standaloneVersionsJob?.cancel()
        activeWebViewportImageId = null
        standaloneTranslations.clear()
        standaloneSourceHash = null
        standalonePageKey = null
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
                activeDocPageIndex = null,
                standaloneOriginalBitmap = null,
                standaloneTranslatedBitmap = null,
                standaloneShowOriginal = false,
                activePageVersions = emptyList(),
                currentPageShownLanguage = null,
                pendingAheadError = null,
                pendingWebOriginalRestoreIds = emptySet(),
                lastMetrics = null
            )
        }
    }

    fun refreshActiveWebPage() {
        val current = _uiState.value.currentUrl ?: return
        cancelAheadJob(silent = true)
        stopBatchTranslationIfRunning()
        webVersionsJob?.cancel()
        activeWebViewportImageId = null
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
                activePageVersions = emptyList(),
                currentPageShownLanguage = null,
                pendingAheadError = null,
                pendingWebOriginalRestoreIds = emptySet(),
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
            cancelAheadJob(silent = true)
            stopBatchTranslationIfRunning()
            webVersionsJob?.cancel()
            activeWebViewportImageId = null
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
                    lastTranslatedWebImageId = null,
                    activePageVersions = if (state.standaloneOriginalBitmap == null) emptyList() else state.activePageVersions,
                    currentPageShownLanguage = if (state.standaloneOriginalBitmap == null) null else state.currentPageShownLanguage,
                    pendingAheadError = null,
                    pendingWebOriginalRestoreIds = emptySet()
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
        cancelAheadJob(silent = true)
        stopBatchTranslationIfRunning()
        activePageLoadJob?.cancel()
        webVersionsJob?.cancel()
        standaloneVersionsJob?.cancel()
        activeWebViewportImageId = null
        aheadFailedDocPages.clear()
        aheadFailedWebIds.clear()
        standaloneTranslations.clear()
        standaloneSourceHash = null
        standalonePageKey = null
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
                activeDocPageIndex = null,
                standaloneOriginalBitmap = null,
                standaloneTranslatedBitmap = null,
                standaloneShowOriginal = false,
                activePageVersions = emptyList(),
                currentPageShownLanguage = null,
                pendingAheadError = null,
                pendingWebOriginalRestoreIds = emptySet(),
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
        cancelAheadJob(silent = true)
        stopBatchTranslationIfRunning()
        activePageLoadJob?.cancel()
        standaloneVersionsJob?.cancel()
        standaloneTranslations.clear()
        standaloneSourceHash = null
        standalonePageKey = null
        // Never show a distracting black bar on normal image load; image renders immediately in canvas
        _uiState.update {
            it.copy(
                activeTab = AppTab.READER,
                standaloneSourceLabel = label,
                standaloneDocIndex = null,
                activeDocPageIndex = null,
                standaloneOriginalBitmap = bmp,
                standaloneTranslatedBitmap = null,
                standaloneShowOriginal = false,
                lastTranslatedHistoryId = null,
                lastTranslatedWebImageId = null,
                lastTranslatedRegions = emptyList(),
                activePageVersions = emptyList(),
                currentPageShownLanguage = null,
                pendingAheadError = null,
                pendingWebOriginalRestoreIds = emptySet(),
                editorSession = null,
                isWebGalleryOpen = false,
                lastMetrics = null
            )
        }
        standaloneVersionsJob = viewModelScope.launch {
            val hash = withContext(Dispatchers.Default) {
                runCatching { ImageExporter.computeBitmapSha256(bmp) }.getOrDefault("")
            }
            if (_uiState.value.standaloneOriginalBitmap !== bmp || hash.isBlank()) return@launch
            val pageKey = localPageKey(hash)
            standaloneSourceHash = hash
            standalonePageKey = pageKey
            val versions = repository.findVersionsForPage(pageKey, hash)
            if (_uiState.value.standaloneOriginalBitmap !== bmp) return@launch
            val targetLang = _uiState.value.config.targetLanguage
            val matched = versions.firstOrNull { it.targetLanguage == targetLang && it.targetLanguage.isNotBlank() }
            if (matched != null) {
                val full = repository.getHistoryItem(matched.id) ?: matched
                val transBmp = withContext(Dispatchers.IO) {
                    ClipboardImageHelper.decodeFileSafely(full.renderedImagePath)
                }
                if (_uiState.value.standaloneOriginalBitmap !== bmp || _uiState.value.config.targetLanguage != targetLang) {
                    transBmp?.recycle()
                    return@launch
                }
                val regions = repository.decodeRegionsJson(full.regionsJson)
                if (transBmp != null) {
                    val metrics = metricsFromEntity(full, transBmp)
                    standaloneTranslations[targetLang] = StandaloneLanguageVersion(transBmp, regions, full.id, metrics)
                    _uiState.update {
                        it.copy(
                            activePageVersions = versions,
                            standaloneTranslatedBitmap = transBmp,
                            standaloneShowOriginal = false,
                            currentPageShownLanguage = targetLang,
                            lastTranslatedHistoryId = full.id,
                            lastTranslatedRegions = regions,
                            lastMetrics = metrics
                        )
                    }
                    return@launch
                }
            }
            _uiState.update { it.copy(activePageVersions = versions) }
        }
    }

    fun exitStandaloneImageMode() {
        cancelAheadJob(silent = true)
        stopBatchTranslationIfRunning()
        activePageLoadJob?.cancel()
        standaloneVersionsJob?.cancel()
        standaloneTranslations.clear()
        standaloneSourceHash = null
        standalonePageKey = null
        if (_uiState.value.config.incognitoMode) {
            contextCarryover.clear()
        }
        val vpId = activeWebViewportImageId
        _uiState.update { state ->
            val vpTarget = vpId?.let { id -> state.detectedImages.firstOrNull { it.id == id } }
            val vpShown = vpTarget?.outputState?.takeIf { vpTarget.isTranslated }?.targetLanguage
            state.copy(
                standaloneSourceLabel = null,
                standaloneDocIndex = null,
                activeDocPageIndex = null,
                standaloneOriginalBitmap = null,
                standaloneTranslatedBitmap = null,
                standaloneShowOriginal = false,
                lastTranslatedHistoryId = null,
                lastTranslatedRegions = emptyList(),
                activePageVersions = emptyList(),
                currentPageShownLanguage = if (state.currentUrl != null) vpShown else null,
                pendingAheadError = null,
                lastMetrics = null
            )
        }
        if (vpId != null && _uiState.value.currentUrl != null) {
            refreshWebVersionsForViewport(vpId)
        }
    }

    fun toggleStandaloneOriginal() {
        _uiState.update { state ->
            val nextShowOrig = !state.standaloneShowOriginal
            val nextShownLang = when {
                nextShowOrig -> null
                state.standaloneTranslatedBitmap == null -> null
                else -> state.currentPageShownLanguage
            }
            state.copy(
                standaloneShowOriginal = nextShowOrig,
                currentPageShownLanguage = nextShownLang
            )
        }
    }

    // --- Translate Ahead Opt-In & Saved Language Version Switching ---

    fun requestToggleTranslateAhead() {
        val state = _uiState.value
        if (!state.translateAheadEnabled) {
            if (!state.config.translateAheadOptInConfirmed) {
                _uiState.update { it.copy(pendingTranslateAheadOptInDialog = true) }
            } else {
                _uiState.update { it.copy(translateAheadEnabled = true, pendingAheadError = null) }
                triggerAheadRefill()
            }
        } else {
            cancelAheadJob(silent = true, clearQueued = true)
            _uiState.update {
                it.copy(
                    translateAheadEnabled = false,
                    isPreparingNextPage = false,
                    aheadQueuedKeys = emptyList(),
                    pendingAheadError = null
                )
            }
        }
    }

    fun confirmTranslateAheadOptIn() {
        val nextConfig = _uiState.value.config.copy(translateAheadOptInConfirmed = true)
        updateConfig(nextConfig, showMessage = false)
        _uiState.update {
            it.copy(
                pendingTranslateAheadOptInDialog = false,
                translateAheadEnabled = true,
                pendingAheadError = null
            )
        }
        triggerAheadRefill()
    }

    fun dismissTranslateAheadOptIn() {
        _uiState.update {
            it.copy(
                pendingTranslateAheadOptInDialog = false,
                translateAheadEnabled = false
            )
        }
    }

    fun consumeWebOriginalRestoreIds(ids: Set<String>) {
        if (ids.isEmpty()) return
        _uiState.update { it.copy(pendingWebOriginalRestoreIds = it.pendingWebOriginalRestoreIds - ids) }
    }

    fun onViewportWebImageChanged(imageId: String) {
        if (imageId.isBlank()) return
        val changed = activeWebViewportImageId != imageId
        activeWebViewportImageId = imageId
        val state = _uiState.value
        val target = state.detectedImages.firstOrNull { it.id == imageId }
        if (state.standaloneOriginalBitmap == null) {
            val shown = target?.outputState?.takeIf { target.isTranslated }?.targetLanguage
            _uiState.update { it.copy(currentPageShownLanguage = shown) }
        }
        if (changed) {
            refreshWebVersionsForViewport(imageId)
        }
        if (state.translateAheadEnabled && state.standaloneOriginalBitmap == null) {
            triggerAheadRefill()
        }
    }

    private fun refreshWebVersionsForViewport(imageId: String) {
        webVersionsJob?.cancel()
        val state = _uiState.value
        val target = state.detectedImages.firstOrNull { it.id == imageId } ?: return
        val chapterUrl = state.currentUrl
        val pageKey = webPageKey(chapterUrl, target.originalSrc)
        val hash = target.sourceState.fetchedSha256
        webVersionsJob = viewModelScope.launch {
            val versions = repository.findVersionsForPage(pageKey, hash)
            if (activeWebViewportImageId != imageId) return@launch
            if (WebChapterSessionFilter.canonicalChapterUrl(_uiState.value.currentUrl) !=
                WebChapterSessionFilter.canonicalChapterUrl(chapterUrl)
            ) return@launch
            if (_uiState.value.standaloneOriginalBitmap == null) {
                _uiState.update { it.copy(activePageVersions = versions) }
            }
        }
    }

    fun showSavedVersionInReader(entity: TranslationHistoryEntity) {
        activePageLoadJob?.cancel()
        standaloneVersionsJob?.cancel()
        activePageLoadJob = viewModelScope.launch {
            val full = repository.getHistoryItem(entity.id) ?: entity
            val (orig, trans) = withContext(Dispatchers.IO) {
                ClipboardImageHelper.decodeFileSafely(full.originalImagePath) to
                    ClipboardImageHelper.decodeFileSafely(full.renderedImagePath)
            }
            if (trans == null) {
                orig?.recycle()
                _uiState.update { it.copy(statusMessage = "Saved version image file is missing.") }
                return@launch
            }
            val regions = repository.decodeRegionsJson(full.regionsJson)
            val metrics = metricsFromEntity(full, trans)
            val existingVersions = _uiState.value.activePageVersions
            val mergedVersions = (listOf(full) + existingVersions)
                .distinctBy { it.id }
                .sortedWith(compareByDescending<TranslationHistoryEntity> { it.timestamp }.thenByDescending { it.id })
            _uiState.update { state ->
                state.copy(
                    isDocumentGalleryOpen = false,
                    isWebGalleryOpen = false,
                    standaloneSourceLabel = state.standaloneSourceLabel ?: full.pageTitle,
                    standaloneOriginalBitmap = orig ?: trans,
                    standaloneTranslatedBitmap = trans,
                    standaloneShowOriginal = false,
                    currentPageShownLanguage = full.targetLanguage,
                    lastTranslatedHistoryId = full.id,
                    lastTranslatedRegions = regions,
                    lastMetrics = metrics,
                    activePageVersions = mergedVersions
                )
            }
        }
    }

    fun showOriginalForActivePage() {
        val state = _uiState.value
        if (state.standaloneOriginalBitmap != null) {
            _uiState.update {
                it.copy(
                    standaloneShowOriginal = true,
                    currentPageShownLanguage = null
                )
            }
            return
        }
        val imgId = activeWebViewportImageId
        _uiState.update { s ->
            if (imgId == null) {
                s.copy(standaloneShowOriginal = true, currentPageShownLanguage = null)
            } else {
                s.copy(
                    currentPageShownLanguage = null,
                    pendingWebOriginalRestoreIds = s.pendingWebOriginalRestoreIds + imgId,
                    detectedImages = s.detectedImages.map { target ->
                        if (target.id == imgId) {
                            val preserved = preserveCurrentOutputInMap(target)
                            target.copy(outputState = null, translationsByLanguage = preserved)
                        } else target
                    }
                )
            }
        }
    }

    // --- PDF & CBZ/ZIP Document Workflow ---

    fun openDocumentUri(uri: Uri) {
        cancelAheadJob(silent = true)
        stopBatchTranslationIfRunning()
        activePageLoadJob?.cancel()
        documentOpenJob?.cancel()
        documentOpenJob = viewModelScope.launch {
            _uiState.update { it.copy(activeTab = AppTab.READER, statusMessage = null) }
            when (val res = ComicDocumentManager.openDocument(getApplication(), uri, _uiState.value.config.incognitoMode)) {
                is DocumentOpenResult.Success -> {
                    contextCarryover.clear()
                    temporaryDocPages.clear()
                    aheadFailedDocPages.clear()
                    withContext(Dispatchers.IO) { ComicDocumentManager.clearTemporaryRenders(getApplication()) }
                    _uiState.update {
                        it.copy(
                            activeDocumentSession = res.session,
                            standaloneDocIndex = null,
                            activeDocPageIndex = null,
                            selectedDocPageIndices = emptySet(),
                            isDocumentGalleryOpen = true,
                            isDocumentBatchActive = false,
                            batchState = BatchTranslationState(),
                            lastTranslatedRegions = emptyList(),
                            activePageVersions = emptyList(),
                            currentPageShownLanguage = null,
                            pendingAheadError = null,
                            pendingWebOriginalRestoreIds = emptySet()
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
            val targetLang = state.config.targetLanguage
            val pending = doc.pages.filter { !isDocPageTranslatedForTarget(doc, it.pageIndex, targetLang) }.map { it.pageIndex }.toSet()
            state.copy(selectedDocPageIndices = pending)
        }
    }

    fun clearDocPageSelection() {
        _uiState.update { it.copy(selectedDocPageIndices = emptySet()) }
    }

    fun viewTranslatedDocPageInReader(pageIndex: Int) {
        openDocumentPageInReader(pageIndex)
    }

    fun openDocumentPageInReader(pageIndex: Int) {
        val doc = _uiState.value.activeDocumentSession ?: return
        if (doc.pages.getOrNull(pageIndex) == null) return
        val targetLang = _uiState.value.config.targetLanguage
        cancelAheadJob(silent = true, clearQueued = true)
        reloadActiveDocPageForTarget(pageIndex = pageIndex, targetLang = targetLang, allowAheadRefill = true)
    }

    private fun reloadActiveDocPageForTarget(
        pageIndex: Int,
        targetLang: String,
        allowAheadRefill: Boolean
    ) {
        val doc = _uiState.value.activeDocumentSession ?: return
        val pageInfo = doc.pages.getOrNull(pageIndex) ?: return
        activePageLoadJob?.cancel()
        standaloneVersionsJob?.cancel()
        standaloneTranslations.clear()
        standaloneSourceHash = null
        standalonePageKey = null

        _uiState.update {
            it.copy(
                isDocumentGalleryOpen = false,
                isWebGalleryOpen = false,
                standaloneSourceLabel = "${doc.title} · ${pageInfo.label}",
                standaloneDocIndex = pageIndex,
                activeDocPageIndex = pageIndex,
                lastTranslatedWebImageId = null,
                pendingWebOriginalRestoreIds = emptySet()
            )
        }

        activePageLoadJob = viewModelScope.launch {
            val original = ComicDocumentManager.renderHighResPage(doc, pageIndex)
            val origHash = withContext(Dispatchers.Default) {
                original?.let { runCatching { ImageExporter.computeBitmapSha256(it) }.getOrDefault("") }.orEmpty()
            }
            val pageKey = docPageKey(doc, pageIndex)
            val versions = repository.findVersionsForPage(pageKey, origHash)

            if (_uiState.value.activeDocumentSession?.sessionId != doc.sessionId ||
                _uiState.value.activeDocPageIndex != pageIndex ||
                _uiState.value.config.targetLanguage != targetLang
            ) {
                original?.recycle()
                return@launch
            }

            var matchedBitmap: Bitmap? = null
            var matchedHistoryId: Long? = null
            var matchedRegions: List<DetectedRegion> = emptyList()
            var matchedMetrics: PipelineMetrics? = null

            val mappedOutput = pageInfo.outputForLanguage(targetLang)
            if (mappedOutput != null) {
                val histId = mappedOutput.historyId
                if (histId != null && histId > 0) {
                    val entity = repository.getHistoryItem(histId)
                    if (entity != null && entity.targetLanguage == targetLang && entity.targetLanguage.isNotBlank()) {
                        val decoded = withContext(Dispatchers.IO) {
                            ClipboardImageHelper.decodeFileSafely(entity.renderedImagePath)
                        }
                        if (decoded != null) {
                            matchedBitmap = decoded
                            matchedHistoryId = entity.id
                            matchedRegions = repository.decodeRegionsJson(entity.regionsJson)
                            matchedMetrics = metricsFromEntity(entity, decoded)
                        }
                    }
                } else if (!mappedOutput.renderedImagePath.isNullOrBlank()) {
                    val decoded = withContext(Dispatchers.IO) {
                        ClipboardImageHelper.decodeFileSafely(mappedOutput.renderedImagePath)
                    }
                    if (decoded != null) {
                        val tempPage = temporaryDocPages[pageIndex to targetLang]
                        matchedBitmap = decoded
                        matchedRegions = tempPage?.regions.orEmpty()
                        matchedMetrics = tempPage?.metrics
                    }
                }
            }

            if (matchedBitmap == null) {
                val tempPage = temporaryDocPages[pageIndex to targetLang]
                if (tempPage != null) {
                    val decoded = withContext(Dispatchers.IO) {
                        ClipboardImageHelper.decodeFileSafely(tempPage.renderedPath)
                    }
                    if (decoded != null) {
                        matchedBitmap = decoded
                        matchedRegions = tempPage.regions
                        matchedMetrics = tempPage.metrics
                    }
                }
            }

            if (matchedBitmap == null && targetLang.isNotBlank()) {
                val roomMatch = versions.firstOrNull { it.targetLanguage == targetLang && it.targetLanguage.isNotBlank() }
                if (roomMatch != null) {
                    val full = repository.getHistoryItem(roomMatch.id) ?: roomMatch
                    val decoded = withContext(Dispatchers.IO) {
                        ClipboardImageHelper.decodeFileSafely(full.renderedImagePath)
                    }
                    if (decoded != null) {
                        matchedBitmap = decoded
                        matchedHistoryId = full.id
                        matchedRegions = repository.decodeRegionsJson(full.regionsJson)
                        matchedMetrics = metricsFromEntity(full, decoded)
                    }
                }
            }

            if (_uiState.value.activeDocumentSession?.sessionId != doc.sessionId ||
                _uiState.value.activeDocPageIndex != pageIndex ||
                _uiState.value.config.targetLanguage != targetLang
            ) {
                original?.recycle()
                matchedBitmap?.recycle()
                return@launch
            }

            if (original == null && matchedBitmap == null) {
                _uiState.update {
                    it.copy(
                        standaloneOriginalBitmap = null,
                        standaloneTranslatedBitmap = null,
                        standaloneShowOriginal = false,
                        currentPageShownLanguage = null,
                        activePageVersions = versions,
                        lastTranslatedHistoryId = null,
                        lastTranslatedRegions = emptyList(),
                        statusMessage = "Could not load ${pageInfo.label}."
                    )
                }
                return@launch
            }

            val finalMatched = matchedBitmap
            val finalHistoryId = matchedHistoryId
            val finalRegions = matchedRegions
            val finalMetrics = matchedMetrics
            _uiState.update { state ->
                val updatedDoc = if (finalMatched != null && state.activeDocumentSession?.sessionId == doc.sessionId) {
                    val existingPath = finalHistoryId?.let { id -> versions.firstOrNull { it.id == id }?.renderedImagePath }
                        ?: temporaryDocPages[pageIndex to targetLang]?.renderedPath
                    updateDocumentPageStatus(
                        doc = state.activeDocumentSession,
                        pageIndex = pageIndex,
                        isTranslated = true,
                        historyId = finalHistoryId,
                        renderedPath = existingPath,
                        errorReason = null,
                        targetLanguage = targetLang,
                        setAsPrimary = true
                    )
                } else state.activeDocumentSession

                state.copy(
                    activeDocumentSession = updatedDoc,
                    standaloneOriginalBitmap = original ?: finalMatched,
                    standaloneTranslatedBitmap = finalMatched,
                    standaloneShowOriginal = false,
                    currentPageShownLanguage = if (finalMatched != null) targetLang else null,
                    activePageVersions = versions,
                    lastTranslatedHistoryId = finalHistoryId,
                    lastTranslatedRegions = if (finalMatched != null) finalRegions else emptyList(),
                    lastMetrics = finalMetrics ?: state.lastMetrics
                )
            }

            if (allowAheadRefill && _uiState.value.translateAheadEnabled) {
                triggerAheadRefill()
            }
        }
    }

    fun translateSingleDocumentPage(pageIndex: Int) {
        val doc = _uiState.value.activeDocumentSession ?: return
        if (!hasRequiredCredentials(_uiState.value.config)) return
        if (activeTranslationJob?.isActive == true) return
        cancelAheadJob(silent = true)
        runDocumentBatchQueue(doc, listOf(pageIndex), preserveCompletedKeys = emptySet())
    }

    fun translateSelectedDocumentPages() {
        val state = _uiState.value
        val doc = state.activeDocumentSession ?: return
        if (!hasRequiredCredentials(state.config)) return
        if (activeTranslationJob?.isActive == true) return

        val indices = state.selectedDocPageIndices.sorted()
        if (indices.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "Select one or more pages to translate.") }
            return
        }
        cancelAheadJob(silent = true)
        runDocumentBatchQueue(doc, indices, preserveCompletedKeys = emptySet())
    }

    fun retryFailedDocumentPages() {
        val state = _uiState.value
        val doc = state.activeDocumentSession ?: return
        if (!hasRequiredCredentials(state.config) || activeTranslationJob?.isActive == true) return
        val (updatedBatch, failedToRun) = state.batchState.prepareRetryFailed()
        if (failedToRun.isEmpty()) return
        cancelAheadJob(silent = true)
        val allIndices = updatedBatch.queuedIds.mapNotNull { it.removePrefix("doc_").toIntOrNull() }
        runDocumentBatchQueue(doc, allIndices, preserveCompletedKeys = updatedBatch.completedIds)
    }

    @Deprecated("Translate Ahead is now managed via requestToggleTranslateAhead() and TranslateAheadQueue.")
    suspend fun translateAheadWhileReading(documentId: String, index: Int) {
        val state = _uiState.value
        if (!state.translateAheadEnabled) return
        val doc = state.activeDocumentSession ?: return
        if (doc.sessionId != documentId || state.activeDocPageIndex != index || state.isDocumentGalleryOpen) return
        triggerAheadRefill()
    }

    private fun runDocumentBatchQueue(
        docSession: ComicDocumentSession,
        pageIndices: List<Int>,
        preserveCompletedKeys: Set<String>,
        ahead: Boolean = false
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
                isDocumentBatchActive = !ahead,
                batchState = if (ahead) it.batchState else initialBatch,
                progressStage = if (ahead) "Translating next page…" else "Starting document translation…",
                activeStage = null
            )
        }
        if (!ahead) persistDocumentCheckpoint(docSession, initialBatch)

        lateinit var docJob: Job
        docJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            var abortedByDocSwitch = false
            try {
                for (pageIndex in pageIndices) {
                    val key = "doc_$pageIndex"
                    if (!ahead && key in _uiState.value.batchState.completedIds) continue
                    awaitIfPaused()

                    val currentDoc = _uiState.value.activeDocumentSession
                    if (currentDoc == null || currentDoc.sessionId != docSession.sessionId) {
                        abortedByDocSwitch = true
                        break
                    }
                    val pageInfo = currentDoc.pages.getOrNull(pageIndex) ?: continue
                    val batchSnap = if (ahead) null else _uiState.value.batchState
                    val totalCount = batchSnap?.totalCount ?: 1
                    val pos = if (batchSnap != null) (batchSnap.completedCount + 1).coerceAtMost(batchSnap.totalCount) else 1
                    val prefix = if (totalCount > 1) "[$pos/$totalCount]" else ""

                    _uiState.update {
                        it.copy(
                            isTranslating = true,
                            progressStage = when {
                                ahead -> "Translating next page…"
                                prefix.isNotEmpty() -> "$prefix Rendering ${pageInfo.label}…"
                                else -> "Rendering ${pageInfo.label}…"
                            },
                            activeStage = null,
                            batchState = if (ahead) it.batchState else it.batchState.copy(currentImageId = key)
                        )
                    }

                    val highResBmp = ComicDocumentManager.renderHighResPage(currentDoc, pageIndex)
                    if (highResBmp == null) {
                        val updatedDoc = updateDocumentPageStatus(
                            doc = _uiState.value.activeDocumentSession ?: currentDoc,
                            pageIndex = pageIndex,
                            isTranslated = false,
                            historyId = null,
                            renderedPath = null,
                            errorReason = "Could not render ${pageInfo.label}"
                        )
                        if (ahead) {
                            _uiState.update { it.copy(activeDocumentSession = updatedDoc) }
                        } else {
                            val failedBatch = _uiState.value.batchState.markFailed(key, "Could not render ${pageInfo.label}")
                            _uiState.update { it.copy(activeDocumentSession = updatedDoc, batchState = failedBatch) }
                            persistDocumentCheckpoint(updatedDoc, failedBatch)
                        }
                        continue
                    }

                    var keepOriginalBitmap = false
                    try {
                        awaitIfPaused()

                        val currentCfg = _uiState.value.config
                        val targetLang = currentCfg.targetLanguage
                        val docCastContext = buildSeriesCastPrompt(currentDoc.title, currentCfg)
                        val res = repository.translateImage(
                            originalBitmap = highResBmp,
                            config = currentCfg,
                            sourceUrl = "doc://${currentDoc.sessionId}/${pageInfo.pageIndex}",
                            sourcePageKey = docPageKey(currentDoc, pageInfo.pageIndex),
                            pageTitle = "${currentDoc.title} (${pageInfo.label})",
                            sessionGroup = "doc:${currentDoc.sessionId}:${currentDoc.title}",
                            pageOrder = pageIndex + 1,
                            previousPageContext = contextCarryover.toList(),
                            seriesCastContext = docCastContext,
                            onBeforeRemoteCall = { awaitIfPaused() },
                            onStageProgress = { st -> applyStageProgress(st, batchPrefix = prefix) }
                        )

                        when (res) {
                            is NetworkResult.Success -> {
                                if (!ahead) {
                                    updateCarryover(res.data.extractedLinesForContext)
                                    mergeAutoGlossary(currentDoc.title, res.data.glossaryUpdates, _uiState.value.config)
                                }
                                val updatedHistory = if (res.data.historyId > 0) repository.getHistoryItem(res.data.historyId) else null
                                val renderedPath = updatedHistory?.renderedImagePath ?: try {
                                    // Keep one compressed render in app cache. The staged document supplies the original.
                                    ImageExporter.saveInternalPng(getApplication(), res.data.translatedBitmap, "page", temporary = true)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    if (ahead) {
                                        val failedDoc = updateDocumentPageStatus(
                                            doc = _uiState.value.activeDocumentSession ?: currentDoc,
                                            pageIndex = pageIndex,
                                            isTranslated = false,
                                            historyId = null,
                                            renderedPath = null,
                                            errorReason = "Temporary storage full",
                                            targetLanguage = targetLang,
                                            setAsPrimary = false
                                        )
                                        _uiState.update { it.copy(activeDocumentSession = failedDoc) }
                                    } else {
                                        _uiState.update { it.copy(batchState = it.batchState.markFailed(key, "Temporary storage full")) }
                                    }
                                    continue
                                }
                                if (updatedHistory == null) {
                                    val order = runCatching { ReadingOrder.valueOf(res.data.readingOrder) }.getOrDefault(ReadingOrder.RTL)
                                    temporaryDocPages[pageIndex to targetLang] = TemporaryDocumentPage(
                                        targetLanguage = targetLang,
                                        renderedPath = renderedPath,
                                        regions = res.data.regions,
                                        readingOrder = order,
                                        metrics = res.data.metrics
                                    )
                                } else {
                                    temporaryDocPages.remove(pageIndex to targetLang)
                                }
                                val updatedDoc = updateDocumentPageStatus(
                                    doc = _uiState.value.activeDocumentSession ?: currentDoc,
                                    pageIndex = pageIndex,
                                    isTranslated = true,
                                    historyId = res.data.historyId.takeIf { it > 0 },
                                    renderedPath = renderedPath,
                                    errorReason = null,
                                    targetLanguage = targetLang,
                                    setAsPrimary = _uiState.value.config.targetLanguage == targetLang
                                )
                                if (ahead) {
                                    _uiState.update {
                                        it.copy(activeDocumentSession = updatedDoc)
                                    }
                                } else {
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
                                    if (totalCount == 1) {
                                        keepOriginalBitmap = true
                                        val versions = repository.findVersionsForPage(docPageKey(updatedDoc, pageIndex), res.data.sourceHash)
                                        _uiState.update {
                                            it.copy(
                                                standaloneSourceLabel = "${updatedDoc.title} · ${pageInfo.label}",
                                                isDocumentGalleryOpen = false,
                                                standaloneDocIndex = pageIndex,
                                                activeDocPageIndex = pageIndex,
                                                lastTranslatedWebImageId = null,
                                                standaloneOriginalBitmap = highResBmp,
                                                standaloneTranslatedBitmap = res.data.translatedBitmap,
                                                standaloneShowOriginal = false,
                                                currentPageShownLanguage = targetLang,
                                                activePageVersions = versions,
                                                lastTranslatedRegions = res.data.regions
                                            )
                                        }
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
                                if (ahead) {
                                    _uiState.update { it.copy(activeDocumentSession = updatedDoc) }
                                } else {
                                    val nextBatch = _uiState.value.batchState.markFailed(key, res.message)
                                    _uiState.update {
                                        it.copy(
                                            activeDocumentSession = updatedDoc,
                                            batchState = nextBatch
                                        )
                                    }
                                    persistDocumentCheckpoint(updatedDoc, nextBatch)
                                }
                            }
                            is NetworkResult.Loading -> {}
                        }
                    } finally {
                        if (!keepOriginalBitmap && !highResBmp.isRecycled) {
                            highResBmp.recycle()
                        }
                    }
                }

                if (ahead) {
                    _uiState.update {
                        it.copy(
                            isTranslating = false,
                            isDocumentBatchActive = false,
                            progressStage = "",
                            activeStage = null
                        )
                    }
                } else {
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
                }
            } catch (_: CancellationException) {
                if (activeTranslationJob !== docJob) return@launch
                if (ahead) {
                    _uiState.update {
                        it.copy(
                            isTranslating = false,
                            isDocumentBatchActive = false,
                            progressStage = "",
                            activeStage = null
                        )
                    }
                } else {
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
                }
            } finally {
                if (activeTranslationJob === docJob) {
                    activeTranslationJob = null
                    pauseRequestedFlow.value = false
                }
                if (!ahead && !abortedByDocSwitch && _uiState.value.translateAheadEnabled && pageIndices.size == 1) {
                    triggerAheadRefill()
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
        errorReason: String?,
        targetLanguage: String = "",
        setAsPrimary: Boolean = true
    ): ComicDocumentSession {
        val updatedPages = doc.pages.map { p ->
            if (p.pageIndex == pageIndex) {
                val updatedMap = if (isTranslated && targetLanguage.isNotBlank()) {
                    p.translationsByLanguage + (targetLanguage to DocumentPageLanguageOutput(
                        targetLanguage = targetLanguage,
                        historyId = historyId,
                        renderedImagePath = renderedPath
                    ))
                } else {
                    p.translationsByLanguage
                }
                val preservedLegacy = if (
                    p.legacyHistoryId == null &&
                    p.isTranslated &&
                    p.translationsByLanguage.isEmpty() &&
                    p.historyId != null
                ) {
                    p.historyId
                } else {
                    p.legacyHistoryId
                }
                p.copy(
                    isTranslated = isTranslated || p.isTranslated,
                    historyId = if (isTranslated && setAsPrimary) historyId else p.historyId,
                    renderedImagePath = if (isTranslated && setAsPrimary) renderedPath else p.renderedImagePath,
                    errorReason = errorReason,
                    translationsByLanguage = updatedMap,
                    legacyHistoryId = preservedLegacy
                )
            } else p
        }
        return doc.copy(pages = updatedPages)
    }

    fun exportActiveDocumentToPdf(destinationUri: Uri) {
        val state = _uiState.value
        val doc = state.activeDocumentSession ?: return
        val targetLang = state.config.targetLanguage
        val translatedPages = doc.pages.filter { it.isTranslated }
        val chosenPages = if (state.selectedDocPageIndices.isNotEmpty()) {
            translatedPages.filter { it.pageIndex in state.selectedDocPageIndices }
        } else {
            translatedPages
        }
        val paths = chosenPages.map {
            it.outputForLanguage(targetLang)?.renderedImagePath ?: it.renderedImagePath.orEmpty()
        }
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
                            val updatedMap = if (entry != null && path != null && entry.targetLanguage.isNotBlank()) {
                                page.translationsByLanguage + (entry.targetLanguage to DocumentPageLanguageOutput(
                                    targetLanguage = entry.targetLanguage,
                                    historyId = entry.id,
                                    renderedImagePath = path
                                ))
                            } else {
                                page.translationsByLanguage
                            }
                            val legacyId = if (entry != null && path != null && entry.targetLanguage.isBlank()) {
                                entry.id
                            } else {
                                page.legacyHistoryId
                            }
                            page.copy(
                                isTranslated = path != null,
                                historyId = entry?.id,
                                renderedImagePath = path,
                                translationsByLanguage = updatedMap,
                                legacyHistoryId = legacyId
                            )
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
        var accepted = false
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
                accepted = true
                if (snapshot.epoch > highestJsEpochForCurrentChapter) {
                    highestJsEpochForCurrentChapter = snapshot.epoch
                }
                current.copy(
                    detectedImages = merged.targets,
                    selectedWebImageIds = merged.prunedSelectionIds
                )
            }
        }
        if (accepted && _uiState.value.translateAheadEnabled && _uiState.value.standaloneOriginalBitmap == null) {
            triggerAheadRefill()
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
        val targetLang = state.config.targetLanguage
        val output = target.outputForLanguage(targetLang) ?: target.outputState ?: return
        val outputLang = output.targetLanguage
        val memPage = incognitoWebPages[imageId to outputLang]
        viewModelScope.launch {
            val origBmp = memPage?.originalBitmap ?: repository.fetchBitmapFromSource(
                target.originalSrc,
                refererUrl = state.currentUrl,
                privateMode = state.config.incognitoMode,
                userAgent = state.webViewUserAgent
            )
            val transBmp = when {
                output.renderedFilePath.isNotBlank() -> withContext(Dispatchers.IO) {
                    com.mangatranslator.app.data.export.ClipboardImageHelper.decodeFileSafely(output.renderedFilePath)
                }
                memPage != null -> memPage.translatedBitmap
                output.renderedDataUri.isNotBlank() -> repository.fetchBitmapFromSource(output.renderedDataUri)
                else -> null
            }
            if (transBmp == null) {
                _uiState.update { it.copy(statusMessage = "Could not load translated image preview. Check Library or re-translate.") }
                return@launch
            }
            val versions = repository.findVersionsForPage(
                webPageKey(state.currentUrl, target.originalSrc),
                target.sourceState.fetchedSha256
            )
            _uiState.update {
                it.copy(
                    isWebGalleryOpen = false,
                    standaloneSourceLabel = "${derivePageTitle(state.currentUrl.orEmpty())} · Translated Page",
                    standaloneDocIndex = null,
                    activeDocPageIndex = null,
                    standaloneOriginalBitmap = origBmp ?: transBmp,
                    standaloneTranslatedBitmap = transBmp,
                    standaloneShowOriginal = false,
                    currentPageShownLanguage = outputLang,
                    activePageVersions = versions,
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
            val targetLang = state.config.targetLanguage
            val ids = state.detectedImages
                .filter { it.outputForLanguage(targetLang) == null && (!it.sourceState.isLikelyThumbnail || it.sourceState.width >= 460) }
                .sortedWith(compareBy<ComicImageTarget> { it.sourceState.orderIndex }.thenBy { it.id })
                .map { it.id }
                .toSet()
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
        cancelAheadJob(silent = true)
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
        val targetLang = state.config.targetLanguage
        val activeCanon = WebChapterSessionFilter.canonicalChapterUrl(state.currentUrl)
        val selected = state.detectedImages
            .filter { item ->
                item.id in state.selectedWebImageIds &&
                    item.outputForLanguage(targetLang) == null &&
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
        cancelAheadJob(silent = true)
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
            cancelAheadJob(silent = true)
            val targetLang = activeConfig.targetLanguage
            val activeDoc = state.activeDocumentSession
            val activeDocIdx = state.activeDocPageIndex
            val isActiveDocPage = activeDoc != null && activeDocIdx != null
            val forceRefreshSameLang = state.standaloneTranslatedBitmap != null && state.currentPageShownLanguage == targetLang

            lateinit var standaloneJob: Job
            standaloneJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
                var finishedNormally = false
                try {
                    _uiState.update {
                        it.copy(
                            isTranslating = true,
                            pendingDeepSeekFallback = null,
                            progressStage = "Starting…",
                            activeStage = null
                        )
                    }
                    val origHash = withContext(Dispatchers.Default) {
                        runCatching { ImageExporter.computeBitmapSha256(standaloneBmp) }.getOrDefault("")
                    }
                    val sourceUrl: String
                    val sourcePageKey: String
                    val pageTitle: String
                    val sessionGroup: String
                    val pageOrder: Int
                    val seriesKey: String
                    if (isActiveDocPage && activeDoc != null && activeDocIdx != null) {
                        val pageLabel = activeDoc.pages.getOrNull(activeDocIdx)?.label ?: "Page ${activeDocIdx + 1}"
                        sourceUrl = "doc://${activeDoc.sessionId}/$activeDocIdx"
                        sourcePageKey = docPageKey(activeDoc, activeDocIdx)
                        pageTitle = "${activeDoc.title} ($pageLabel)"
                        sessionGroup = "doc:${activeDoc.sessionId}:${activeDoc.title}"
                        pageOrder = activeDocIdx + 1
                        seriesKey = activeDoc.title
                    } else {
                        sourceUrl = "local://${state.standaloneSourceLabel ?: "image"}"
                        sourcePageKey = if (origHash.isNotBlank()) localPageKey(origHash) else ""
                        pageTitle = state.standaloneSourceLabel ?: "Local Comic Page"
                        sessionGroup = "local:${state.standaloneSourceLabel ?: "Imported"}"
                        pageOrder = 0
                        seriesKey = state.standaloneSourceLabel ?: "local"
                    }
                    val standaloneCastContext = buildSeriesCastPrompt(seriesKey, activeConfig)
                    val res = repository.translateImage(
                        originalBitmap = standaloneBmp,
                        config = activeConfig,
                        sourceUrl = sourceUrl,
                        sourcePageKey = sourcePageKey,
                        pageTitle = pageTitle,
                        sessionGroup = sessionGroup,
                        pageOrder = pageOrder,
                        previousPageContext = contextCarryover.toList(),
                        seriesCastContext = standaloneCastContext,
                        forceRefresh = forceRefreshSameLang,
                        onStageProgress = { stage -> applyStageProgress(stage) }
                    )
                    when (res) {
                        is NetworkResult.Success -> {
                            finishedNormally = true
                            updateCarryover(res.data.extractedLinesForContext)
                            mergeAutoGlossary(seriesKey, res.data.glossaryUpdates, activeConfig)
                            val savedHistId = res.data.historyId.takeIf { id -> id > 0 }
                            val versions = repository.findVersionsForPage(sourcePageKey, res.data.sourceHash)
                            if (isActiveDocPage && activeDoc != null && activeDocIdx != null) {
                                val updatedHistory = savedHistId?.let { repository.getHistoryItem(it) }
                                val renderedPath = updatedHistory?.renderedImagePath ?: runCatching {
                                    ImageExporter.saveInternalPng(getApplication(), res.data.translatedBitmap, "page", temporary = true)
                                }.getOrNull()
                                if (updatedHistory == null && !renderedPath.isNullOrBlank()) {
                                    val order = runCatching { ReadingOrder.valueOf(res.data.readingOrder) }.getOrDefault(ReadingOrder.RTL)
                                    temporaryDocPages[activeDocIdx to targetLang] = TemporaryDocumentPage(
                                        targetLanguage = targetLang,
                                        renderedPath = renderedPath,
                                        regions = res.data.regions,
                                        readingOrder = order,
                                        metrics = res.data.metrics
                                    )
                                } else if (updatedHistory != null) {
                                    temporaryDocPages.remove(activeDocIdx to targetLang)
                                }
                                _uiState.update { st ->
                                    val updatedDoc = if (st.activeDocumentSession?.sessionId == activeDoc.sessionId) {
                                        updateDocumentPageStatus(
                                            doc = st.activeDocumentSession,
                                            pageIndex = activeDocIdx,
                                            isTranslated = true,
                                            historyId = savedHistId,
                                            renderedPath = renderedPath,
                                            errorReason = null,
                                            targetLanguage = targetLang,
                                            setAsPrimary = st.config.targetLanguage == targetLang
                                        )
                                    } else st.activeDocumentSession
                                    st.copy(
                                        isTranslating = false,
                                        progressStage = "",
                                        activeStage = null,
                                        activeDocumentSession = updatedDoc,
                                        standaloneTranslatedBitmap = res.data.translatedBitmap,
                                        standaloneShowOriginal = false,
                                        currentPageShownLanguage = targetLang,
                                        activePageVersions = versions,
                                        lastTranslatedHistoryId = savedHistId,
                                        lastTranslatedRegions = res.data.regions,
                                        lastMetrics = res.data.metrics,
                                        pendingDeepSeekFallback = null
                                    )
                                }
                            } else {
                                standaloneSourceHash = res.data.sourceHash.ifBlank { origHash }
                                standalonePageKey = sourcePageKey
                                standaloneTranslations[targetLang] = StandaloneLanguageVersion(
                                    translatedBitmap = res.data.translatedBitmap,
                                    regions = res.data.regions,
                                    historyId = savedHistId,
                                    metrics = res.data.metrics
                                )
                                _uiState.update {
                                    it.copy(
                                        isTranslating = false,
                                        progressStage = "",
                                        activeStage = null,
                                        standaloneTranslatedBitmap = res.data.translatedBitmap,
                                        standaloneShowOriginal = false,
                                        currentPageShownLanguage = targetLang,
                                        activePageVersions = versions,
                                        lastTranslatedHistoryId = savedHistId,
                                        lastTranslatedRegions = res.data.regions,
                                        lastMetrics = res.data.metrics,
                                        pendingDeepSeekFallback = null
                                    )
                                }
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
                    if (finishedNormally && isActiveDocPage && _uiState.value.translateAheadEnabled) {
                        triggerAheadRefill()
                    }
                }
            }
            activeTranslationJob = standaloneJob
            standaloneJob.start()
            return
        }

        val targetLang = activeConfig.targetLanguage
        val activeCanon = WebChapterSessionFilter.canonicalChapterUrl(state.currentUrl)
        val targets = state.detectedImages.filter { item ->
            activeCanon.isBlank() || item.sourceState.pageUrl.isBlank() ||
                WebChapterSessionFilter.canonicalChapterUrl(item.sourceState.pageUrl) == activeCanon
        }
        val target = preferredWebImageId?.let { id -> targets.firstOrNull { it.id == id } }
            ?: activeWebViewportImageId?.let { id -> targets.firstOrNull { it.id == id && it.outputForLanguage(targetLang) == null } }
            ?: targets.firstOrNull { it.outputForLanguage(targetLang) == null }
            ?: activeWebViewportImageId?.let { id -> targets.firstOrNull { it.id == id } }

        if (target == null) {
            _uiState.update {
                it.copy(
                    statusMessage = if (targets.isEmpty()) {
                        "No full-res chapter pages detected here yet. Open a chapter page or scroll."
                    } else {
                        "All ${targets.size} chapter pages are already translated in ${TranslationConfig.targetLabel(targetLang)}!"
                    }
                )
            }
            return
        }

        cancelAheadJob(silent = true)
        val order = targets.indexOfFirst { it.id == target.id } + 1
        val forceSingle = target.outputForLanguage(targetLang) != null
        runBatchQueue(
            queueIds = listOf(target.id),
            preserveCompletedFrom = emptySet(),
            pageOrderLookup = mapOf(target.id to order),
            configOverride = activeConfig,
            forceRefresh = forceSingle,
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
        forceRefresh: Boolean = false,
        onWebImageTranslated: (imageId: String, dataUri: String) -> Unit
    ) {
        if (queueIds.isEmpty()) return
        cancelAheadJob(silent = true)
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
                    val currentCfg = configOverride ?: _uiState.value.config
                    val batchTargetLang = currentCfg.targetLanguage
                    if (!forceRefresh && target.outputForLanguage(batchTargetLang) != null) {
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

                    var keepSelectionBitmap = false
                    try {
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
                        val webCastContext = buildSeriesCastPrompt(webSeriesKey, currentCfg)
                        val pageBaseTitle = derivePageTitle(activeUrl)
                        val pageKey = webPageKey(activeUrl, target.originalSrc)
                        val res = repository.translateImage(
                            originalBitmap = selection.bitmap,
                            config = currentCfg,
                            sourceUrl = activeUrl,
                            sourcePageKey = pageKey,
                            pageTitle = "$pageBaseTitle ($pageOrd)",
                            sessionGroup = webSessionGroup,
                            pageOrder = pageOrd,
                            previousPageContext = contextCarryover.toList(),
                            seriesCastContext = webCastContext,
                            forceRefresh = forceRefresh,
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
                                    keepSelectionBitmap = true
                                    val order = runCatching { ReadingOrder.valueOf(res.data.readingOrder) }.getOrDefault(ReadingOrder.RTL)
                                    rememberWebPage(
                                        target.id,
                                        batchTargetLang,
                                        InMemoryTranslatedPage(
                                            originalBitmap = selection.bitmap,
                                            translatedBitmap = res.data.translatedBitmap,
                                            targetLanguage = batchTargetLang,
                                            regions = res.data.regions,
                                            readingOrder = order,
                                            title = "$pageBaseTitle ($pageOrd)",
                                            sourceUrl = activeUrl,
                                            sourcePageKey = pageKey,
                                            sessionGroup = webSessionGroup,
                                            pageOrder = pageOrd,
                                            metrics = res.data.metrics
                                        )
                                    )
                                }
                                val stillSameTarget = _uiState.value.config.targetLanguage == batchTargetLang
                                val outputState = TranslatedOutputState(
                                    renderedDataUri = res.data.dataUri,
                                    renderedFilePath = res.data.renderedFilePath,
                                    historyId = res.data.historyId.takeIf { id -> id > 0 },
                                    sourceUrlUsed = selection.resolvedUrl,
                                    inputSha256 = selection.sha256,
                                    sourceVersion = target.sourceState.version,
                                    configSignature = res.data.configSignature,
                                    domSyncStatus = DomSyncStatus.PENDING,
                                    targetLanguage = batchTargetLang
                                )
                                val versions = if (activeWebViewportImageId == target.id || batchSnapshot.totalCount == 1) {
                                    repository.findVersionsForPage(pageKey, selection.sha256)
                                } else null
                                val nextBatch = _uiState.value.batchState.markCompleted(target.id)
                                _uiState.update { st ->
                                    st.copy(
                                        detectedImages = st.detectedImages.map { item ->
                                            if (item.id == target.id) {
                                                withLanguageOutput(item, batchTargetLang, outputState, makeActiveDisplay = stillSameTarget)
                                            } else item
                                        },
                                        pendingWebOriginalRestoreIds = if (stillSameTarget) {
                                            st.pendingWebOriginalRestoreIds - target.id
                                        } else st.pendingWebOriginalRestoreIds,
                                        currentPageShownLanguage = if (stillSameTarget && (activeWebViewportImageId == target.id || batchSnapshot.totalCount == 1)) {
                                            batchTargetLang
                                        } else st.currentPageShownLanguage,
                                        activePageVersions = versions ?: st.activePageVersions,
                                        lastTranslatedWebImageId = target.id,
                                        lastTranslatedHistoryId = res.data.historyId.takeIf { id -> id > 0 },
                                        lastTranslatedRegions = res.data.regions,
                                        lastMetrics = res.data.metrics,
                                        batchState = nextBatch,
                                        selectedWebImageIds = st.selectedWebImageIds - target.id
                                    )
                                }
                                if (stillSameTarget && res.data.dataUri.isNotBlank()) onWebImageTranslated(target.id, res.data.dataUri)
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
                    } finally {
                        if (!keepSelectionBitmap && !selection.bitmap.isRecycled) {
                            selection.bitmap.recycle()
                        }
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
                if (!abortedByNavigation && _uiState.value.translateAheadEnabled && queueIds.size == 1) {
                    triggerAheadRefill()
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
            val activeLang = state.currentPageShownLanguage ?: state.config.targetLanguage
            val memWeb = webId?.let { incognitoWebPages[it to activeLang] }
            when {
                state.standaloneOriginalBitmap != null && state.lastTranslatedRegions.isNotEmpty() -> {
                    _uiState.update {
                        it.copy(
                            editorSession = ActiveEditorSession(
                                historyId = -1L,
                                webImageId = state.lastTranslatedWebImageId,
                                title = state.standaloneSourceLabel ?: "Incognito Page",
                                readingOrder = state.standaloneDocIndex?.let { temporaryDocPages[it to activeLang]?.readingOrder } ?: ReadingOrder.RTL,
                                originalBitmap = state.standaloneOriginalBitmap,
                                previewBitmap = state.standaloneTranslatedBitmap ?: state.standaloneOriginalBitmap,
                                regions = state.lastTranslatedRegions,
                                targetLanguage = state.currentPageShownLanguage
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
                                regions = memWeb.regions,
                                targetLanguage = memWeb.targetLanguage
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
                    com.mangatranslator.app.data.export.ClipboardImageHelper.decodeFileSafely(page.originalImagePath),
                    com.mangatranslator.app.data.export.ClipboardImageHelper.decodeFileSafely(page.renderedImagePath),
                    repository.decodeRegionsJson(page.regionsJson)
                )
            }
            if (regions.isEmpty() || origBmp == null || previewBmp == null) {
                _uiState.update { it.copy(statusMessage = "No editable regions or missing page. For PC translations use JSON mode.") }
                return@launch
            }
            val order = runCatching { ReadingOrder.valueOf(page.readingOrder) }.getOrDefault(ReadingOrder.RTL)
            val resolvedTarget = page.targetLanguage.takeIf { it.isNotBlank() }
                ?: page.backendMode.removePrefix("edited:").split(':').getOrNull(1)
                    ?.takeIf { it in TranslationConfig.translationTargets }
            _uiState.update {
                it.copy(
                    editorSession = ActiveEditorSession(
                        historyId = page.id,
                        webImageId = webImageId,
                        title = page.pageTitle,
                        targetLanguage = resolvedTarget,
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
                val editLang = session.targetLanguage ?: _uiState.value.config.targetLanguage
                var tempEditPath: String? = null
                session.webImageId?.let { webId ->
                    val key = webId to editLang
                    incognitoWebPages[key]?.let { prev ->
                        incognitoWebPages[key] = prev.copy(translatedBitmap = newBmp, regions = updatedRegions)
                    }
                }
                val docIndex = _uiState.value.standaloneDocIndex
                if (session.historyId < 0 && docIndex != null && session.webImageId == null) {
                    val previous = temporaryDocPages[docIndex to editLang] ?: return@launch
                    tempEditPath = try {
                        ImageExporter.saveInternalPng(getApplication(), newBmp, "edit", temporary = true)
                    } catch (_: Exception) {
                        _uiState.update { it.copy(statusMessage = "Could not save temporary page.") }
                        return@launch
                    }
                    temporaryDocPages[docIndex to editLang] = previous.copy(
                        renderedPath = tempEditPath,
                        regions = updatedRegions
                    )
                }
                val updatedDetected = session.webImageId?.let { webId ->
                    _uiState.value.detectedImages.map { item ->
                        if (item.id == webId) {
                            val prevOut = item.translationsByLanguage[editLang]
                                ?: item.outputState
                                ?: TranslatedOutputState(renderedDataUri = dataUri, targetLanguage = editLang)
                            val updatedOut = prevOut.copy(
                                renderedDataUri = dataUri,
                                renderedFilePath = freshEntity?.renderedImagePath.orEmpty(),
                                sourceVersion = item.sourceState.version,
                                domSyncStatus = DomSyncStatus.PENDING,
                                errorMessage = null,
                                targetLanguage = freshEntity?.targetLanguage ?: prevOut.targetLanguage
                            )
                            val makeActive = item.outputState?.historyId == session.historyId ||
                                _uiState.value.config.targetLanguage == editLang
                            withLanguageOutput(item, updatedOut.targetLanguage, updatedOut, makeActiveDisplay = makeActive)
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
                        updateDocumentPageStatus(
                            doc = doc,
                            pageIndex = doc.pages.firstOrNull { it.historyId == freshEntity.id || it.outputForLanguage(freshEntity.targetLanguage)?.historyId == freshEntity.id }?.pageIndex ?: -1,
                            isTranslated = true,
                            historyId = freshEntity.id,
                            renderedPath = freshEntity.renderedImagePath,
                            errorReason = null,
                            targetLanguage = freshEntity.targetLanguage,
                            setAsPrimary = doc.pages.any { it.historyId == freshEntity.id }
                        )
                    } else if (tempEditPath != null && docIndex != null) {
                        updateDocumentPageStatus(
                            doc = doc,
                            pageIndex = docIndex,
                            isTranslated = true,
                            historyId = null,
                            renderedPath = tempEditPath,
                            errorReason = null,
                            targetLanguage = editLang,
                            setAsPrimary = _uiState.value.config.targetLanguage == editLang
                        )
                    } else doc
                }

                _uiState.update {
                    val syncedVersions = if (freshEntity != null) {
                        it.activePageVersions.map { v -> if (v.id == freshEntity.id) freshEntity else v }
                    } else it.activePageVersions
                    it.copy(
                        detectedImages = updatedDetected,
                        editorSession = session.copy(previewBitmap = newBmp, regions = updatedRegions, reTranslatingRegionId = null),
                        standaloneTranslatedBitmap = updatedStandalone,
                        lastTranslatedRegions = if (session.historyId < 0 || it.lastTranslatedHistoryId == session.historyId) updatedRegions else it.lastTranslatedRegions,
                        libraryReaderSession = updatedLibSession,
                        activeDocumentSession = updatedDocSession,
                        activePageVersions = syncedVersions,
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
        val pageLang = state.currentPageShownLanguage ?: state.config.targetLanguage
        val memPage = webImgId?.let { incognitoWebPages[it to pageLang] }
        val docIndex = state.standaloneDocIndex
        val doc = state.activeDocumentSession?.takeIf { docIndex != null }
        val temporaryPage = docIndex?.let { temporaryDocPages[it to pageLang] }
        val sourceUrl = memPage?.sourceUrl?.takeIf { it.isNotBlank() }
            ?: doc?.let { "doc://${it.sessionId}/$docIndex" }
            ?: "local://${state.standaloneSourceLabel ?: "image"}"
        val sourcePageKey = memPage?.sourcePageKey?.takeIf { it.isNotBlank() }
            ?: if (doc != null && docIndex != null) docPageKey(doc, docIndex)
            else standalonePageKey.orEmpty()
        val sessionGrp = memPage?.sessionGroup?.takeIf { it.isNotBlank() }
            ?: doc?.let { "doc:${it.sessionId}:${it.title}" }
            ?: "local:${state.standaloneSourceLabel ?: "Imported"}"
        val title = memPage?.title?.takeIf { it.isNotBlank() }
            ?: state.standaloneSourceLabel
            ?: "Comic Page"
        viewModelScope.launch {
            runCatching {
                val resolvedPageKey = sourcePageKey.ifBlank {
                    val hash = withContext(Dispatchers.Default) { ImageExporter.computeBitmapSha256(origBmp) }
                    localPageKey(hash)
                }
                repository.saveManualPageToLibrary(
                    originalBitmap = origBmp,
                    translatedBitmap = transBmp,
                    regions = state.lastTranslatedRegions,
                    config = state.config.copy(targetLanguage = pageLang),
                    sourceUrl = sourceUrl,
                    sourcePageKey = resolvedPageKey,
                    pageTitle = title,
                    sessionGroup = sessionGrp,
                    pageOrder = memPage?.pageOrder ?: docIndex?.plus(1) ?: 0,
                    readingOrder = memPage?.readingOrder ?: temporaryPage?.readingOrder ?: ReadingOrder.RTL,
                    metrics = state.lastMetrics ?: PipelineMetrics()
                )
            }.onSuccess { saved ->
                if (_uiState.value.standaloneTranslatedBitmap !== transBmp) return@onSuccess
                if (webImgId != null && memPage != null) {
                    incognitoWebPages[webImgId to pageLang] = memPage.copy(savedHistoryId = saved.id)
                }
                val versions = repository.findVersionsForPage(saved.sourcePageKey, saved.sourceHash)
                _uiState.update { s ->
                    val updatedImgs = if (webImgId != null) {
                        s.detectedImages.map { t ->
                            if (t.id == webImgId) {
                                val prev = t.outputForLanguage(pageLang) ?: t.outputState
                                if (prev != null) {
                                    val updatedOut = prev.copy(historyId = saved.id, targetLanguage = pageLang)
                                    withLanguageOutput(t, pageLang, updatedOut, makeActiveDisplay = s.config.targetLanguage == pageLang)
                                } else t
                            } else t
                        }
                    } else s.detectedImages
                    s.copy(
                        activeDocumentSession = if (docIndex != null && doc != null && s.activeDocumentSession?.sessionId == doc.sessionId)
                            updateDocumentPageStatus(
                                doc = s.activeDocumentSession,
                                pageIndex = docIndex,
                                isTranslated = true,
                                historyId = saved.id,
                                renderedPath = saved.renderedImagePath,
                                errorReason = null,
                                targetLanguage = pageLang,
                                setAsPrimary = s.config.targetLanguage == pageLang
                            )
                        else s.activeDocumentSession,
                        detectedImages = updatedImgs,
                        activePageVersions = versions,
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
        val targetLang = state.config.targetLanguage
        val target = state.detectedImages.firstOrNull { it.id == imageId }
        val memKey = imageId to targetLang
        val existingHistoryId = target?.outputForLanguage(targetLang)?.historyId?.takeIf { it > 0 }
            ?: incognitoWebPages[memKey]?.savedHistoryId
        if (existingHistoryId != null) {
            _uiState.update { it.copy(statusMessage = "Already saved in Library.") }
            return
        }
        val memPage = incognitoWebPages[memKey]
            ?: if (state.lastTranslatedWebImageId == imageId) {
                state.currentPageShownLanguage?.let { incognitoWebPages[imageId to it] }
            } else null
        if (memPage == null) {
            _uiState.update { it.copy(statusMessage = "Translated image is no longer in temporary memory.") }
            return
        }
        val saveLang = memPage.targetLanguage.ifBlank { targetLang }
        val resolvedPageKey = memPage.sourcePageKey.ifBlank {
            target?.let { webPageKey(memPage.sourceUrl.ifBlank { state.currentUrl }, it.originalSrc) }.orEmpty()
        }
        viewModelScope.launch {
            runCatching {
                repository.saveManualPageToLibrary(
                    originalBitmap = memPage.originalBitmap,
                    translatedBitmap = memPage.translatedBitmap,
                    regions = memPage.regions,
                    config = state.config.copy(targetLanguage = saveLang),
                    sourceUrl = memPage.sourceUrl.ifBlank { state.currentUrl.orEmpty() },
                    sourcePageKey = resolvedPageKey,
                    pageTitle = memPage.title,
                    sessionGroup = memPage.sessionGroup.ifBlank { deriveWebSessionGroup(state.currentUrl.orEmpty()) },
                    pageOrder = memPage.pageOrder,
                    readingOrder = memPage.readingOrder,
                    metrics = memPage.metrics
                )
            }.onSuccess { saved ->
                incognitoWebPages[imageId to saveLang] = memPage.copy(savedHistoryId = saved.id)
                _uiState.update { s ->
                    val updatedImgs = s.detectedImages.map { t ->
                        if (t.id == imageId) {
                            val prev = t.outputForLanguage(saveLang) ?: t.outputState
                            if (prev != null) {
                                val updatedOut = prev.copy(historyId = saved.id, targetLanguage = saveLang)
                                withLanguageOutput(t, saveLang, updatedOut, makeActiveDisplay = s.config.targetLanguage == saveLang)
                            } else t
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
                ?: state.lastTranslatedWebImageId?.let { id ->
                    incognitoWebPages[id to (state.currentPageShownLanguage ?: state.config.targetLanguage)]?.translatedBitmap
                }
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
                ?: state.lastTranslatedWebImageId?.let { id ->
                    incognitoWebPages[id to (state.currentPageShownLanguage ?: state.config.targetLanguage)]?.translatedBitmap
                }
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
                    activePageVersions = state.activePageVersions.filterNot { it.id == entity.id },
                    lastTranslatedHistoryId = if (state.lastTranslatedHistoryId == entity.id) null else state.lastTranslatedHistoryId,
                    standaloneTranslatedBitmap = if (state.lastTranslatedHistoryId == entity.id) null else state.standaloneTranslatedBitmap,
                    currentPageShownLanguage = if (state.lastTranslatedHistoryId == entity.id) null else state.currentPageShownLanguage,
                    statusMessage = "Removed page from Library."
                )
            }
        }
    }

    fun clearAllHistory() {
        cancelAheadJob(silent = true)
        stopBatchTranslationIfRunning()
        activePageLoadJob?.cancel()
        webVersionsJob?.cancel()
        standaloneVersionsJob?.cancel()
        documentOpenJob?.cancel()
        closeEditor()
        enqueueWrite { checkpointStore.clearCheckpoint() }
        viewModelScope.launch {
            repository.clearAllHistory()
            seriesAutoCast.clear()
            contextCarryover.clear()
            temporaryDocPages.clear()
            incognitoWebPages.clear()
            standaloneTranslations.clear()
            aheadFailedDocPages.clear()
            aheadFailedWebIds.clear()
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
                    standaloneDocIndex = null,
                    activeDocPageIndex = null,
                    activePageVersions = emptyList(),
                    currentPageShownLanguage = null,
                    pendingAheadError = null,
                    pendingWebOriginalRestoreIds = emptySet(),
                    recoverableCheckpoint = null,
                    lastTranslatedHistoryId = null,
                    statusMessage = "Library cache & pages cleared."
                )
            }
        }
    }

    fun updateConfig(newConfig: TranslationConfig, showMessage: Boolean = true) {
        val prevConfig = _uiState.value.config
        val prevIncognito = prevConfig.incognitoMode
        val targetChanged = newConfig.targetLanguage != prevConfig.targetLanguage
        if (targetChanged) {
            cancelAheadJob(silent = true, clearQueued = true)
            stopBatchTranslationIfRunning()
            seriesAutoCast.clear()
            contextCarryover.clear()
            activeSeriesKey = ""
            aheadFailedDocPages.clear()
            aheadFailedWebIds.clear()
        }
        if (prevIncognito != newConfig.incognitoMode) {
            cancelAheadJob(silent = true, clearQueued = true)
            activePageLoadJob?.cancel()
            webVersionsJob?.cancel()
            standaloneVersionsJob?.cancel()
            temporaryDocPages.clear()
            incognitoWebPages.clear()
            standaloneTranslations.clear()
            aheadFailedDocPages.clear()
            aheadFailedWebIds.clear()
            documentOpenJob?.cancel()
            exitReaderToEmptyState()
            closeEditor()
            activeSeriesKey = ""
            _uiState.update {
                it.copy(
                    activeDocumentSession = null,
                    isDocumentGalleryOpen = false,
                    selectedDocPageIndices = emptySet(),
                    isDocumentBatchActive = false,
                    standaloneDocIndex = null,
                    activeDocPageIndex = null,
                    activePageVersions = emptyList(),
                    currentPageShownLanguage = null,
                    pendingAheadError = null,
                    pendingWebOriginalRestoreIds = emptySet(),
                    recoverableCheckpoint = null
                )
            }
            enqueueWrite { ComicDocumentManager.clearTemporaryDocuments(getApplication()) }
            seriesAutoCast.clear()
            contextCarryover.clear()
            enqueueWrite { checkpointStore.clearCheckpoint() }
        }
        _uiState.update { state ->
            val restoreIds = mutableSetOf<String>()
            val matchedIds = mutableSetOf<String>()
            val switchedTargets = if (targetChanged && state.detectedImages.isNotEmpty()) {
                state.detectedImages.map { target ->
                    val preservedMap = preserveCurrentOutputInMap(target)
                    val withPreserved = target.copy(translationsByLanguage = preservedMap)
                    val matched = withPreserved.outputForLanguage(newConfig.targetLanguage)
                    if (matched != null) {
                        matchedIds.add(target.id)
                        withPreserved.copy(outputState = matched.copy(domSyncStatus = DomSyncStatus.PENDING))
                    } else {
                        if (target.outputState != null) {
                            restoreIds.add(target.id)
                        }
                        withPreserved.copy(outputState = null)
                    }
                }
            } else {
                state.detectedImages
            }
            val nextShownLang = if (targetChanged && state.standaloneOriginalBitmap == null) {
                val vpTarget = activeWebViewportImageId?.let { id -> switchedTargets.firstOrNull { it.id == id } }
                vpTarget?.outputState?.takeIf { vpTarget.isTranslated }?.targetLanguage
            } else {
                state.currentPageShownLanguage
            }
            state.copy(
                config = newConfig,
                detectedImages = switchedTargets,
                pendingWebOriginalRestoreIds = (state.pendingWebOriginalRestoreIds - matchedIds) + restoreIds,
                currentPageShownLanguage = nextShownLang,
                recoverableCheckpoint = if (newConfig.incognitoMode) null else state.recoverableCheckpoint,
                statusMessage = when {
                    secureStorage == null -> "Secure storage unavailable. Settings and keys are temporary."
                    showMessage -> "Settings saved."
                    else -> state.statusMessage
                }
            )
        }
        // Persist to EncryptedSharedPreferences on IO thread to avoid blocking main thread
        enqueueWrite {
            secureStorage?.saveConfig(newConfig)
        }
        if (targetChanged && prevIncognito == newConfig.incognitoMode) {
            val snapshot = _uiState.value
            val docIdx = snapshot.activeDocPageIndex
            when {
                docIdx != null && snapshot.activeDocumentSession != null -> {
                    reloadActiveDocPageForTarget(
                        pageIndex = docIdx,
                        targetLang = newConfig.targetLanguage,
                        allowAheadRefill = false
                    )
                }
                snapshot.standaloneOriginalBitmap != null -> {
                    refreshStandalonePageForTarget(newConfig.targetLanguage)
                }
                else -> {
                    activeWebViewportImageId?.let { refreshWebVersionsForViewport(it) }
                }
            }
        }
    }

    private fun refreshStandalonePageForTarget(targetLang: String) {
        standaloneVersionsJob?.cancel()
        val origBmp = _uiState.value.standaloneOriginalBitmap ?: return
        val cached = standaloneTranslations[targetLang]
        if (cached != null) {
            _uiState.update {
                it.copy(
                    standaloneTranslatedBitmap = cached.translatedBitmap,
                    standaloneShowOriginal = false,
                    currentPageShownLanguage = targetLang,
                    lastTranslatedHistoryId = cached.historyId,
                    lastTranslatedRegions = cached.regions,
                    lastMetrics = cached.metrics
                )
            }
            return
        }
        val webId = _uiState.value.lastTranslatedWebImageId
        val memWeb = webId?.let { incognitoWebPages[it to targetLang] }
        if (memWeb != null) {
            _uiState.update {
                it.copy(
                    standaloneTranslatedBitmap = memWeb.translatedBitmap,
                    standaloneShowOriginal = false,
                    currentPageShownLanguage = targetLang,
                    lastTranslatedHistoryId = memWeb.savedHistoryId,
                    lastTranslatedRegions = memWeb.regions,
                    lastMetrics = memWeb.metrics
                )
            }
            return
        }
        standaloneVersionsJob = viewModelScope.launch {
            val hash = standaloneSourceHash ?: withContext(Dispatchers.Default) {
                runCatching { ImageExporter.computeBitmapSha256(origBmp) }.getOrDefault("")
            }.also { if (it.isNotBlank()) standaloneSourceHash = it }
            val key = standalonePageKey ?: if (hash.isNotBlank()) localPageKey(hash).also { standalonePageKey = it } else ""
            val webTarget = webId?.let { id -> _uiState.value.detectedImages.firstOrNull { it.id == id } }
            val resolvedKey = webTarget?.let { webPageKey(_uiState.value.currentUrl, it.originalSrc) } ?: key
            val versions = repository.findVersionsForPage(resolvedKey, hash)
            if (_uiState.value.standaloneOriginalBitmap !== origBmp ||
                _uiState.value.config.targetLanguage != targetLang
            ) return@launch

            val matched = versions.firstOrNull { it.targetLanguage == targetLang && it.targetLanguage.isNotBlank() }
            if (matched != null) {
                val full = repository.getHistoryItem(matched.id) ?: matched
                val bmp = withContext(Dispatchers.IO) { ClipboardImageHelper.decodeFileSafely(full.renderedImagePath) }
                if (_uiState.value.standaloneOriginalBitmap !== origBmp ||
                    _uiState.value.config.targetLanguage != targetLang
                ) {
                    bmp?.recycle()
                    return@launch
                }
                if (bmp != null) {
                    val regions = repository.decodeRegionsJson(full.regionsJson)
                    val metrics = metricsFromEntity(full, bmp)
                    standaloneTranslations[targetLang] = StandaloneLanguageVersion(bmp, regions, full.id, metrics)
                    _uiState.update {
                        it.copy(
                            activePageVersions = versions,
                            standaloneTranslatedBitmap = bmp,
                            standaloneShowOriginal = false,
                            currentPageShownLanguage = targetLang,
                            lastTranslatedHistoryId = full.id,
                            lastTranslatedRegions = regions,
                            lastMetrics = metrics
                        )
                    }
                    return@launch
                }
            }
            _uiState.update {
                it.copy(
                    activePageVersions = versions,
                    standaloneTranslatedBitmap = null,
                    standaloneShowOriginal = false,
                    currentPageShownLanguage = null,
                    lastTranslatedHistoryId = null,
                    lastTranslatedRegions = emptyList()
                )
            }
        }
    }

    // --- 2-Page Translate Ahead Queue Runner ---

    private fun currentAheadScopeKey(): String {
        val state = _uiState.value
        val doc = state.activeDocumentSession
        return when {
            doc != null && state.activeDocPageIndex != null && !state.isDocumentGalleryOpen ->
                docScopeKey(doc)
            !state.currentUrl.isNullOrBlank() && state.standaloneOriginalBitmap == null && !state.isWebGalleryOpen ->
                webScopeKey(state.currentUrl)
            else -> ""
        }
    }

    private fun currentAheadStamp(): AheadSessionStamp = AheadSessionStamp(
        token = aheadSessionToken,
        scopeKey = currentAheadScopeKey(),
        targetLanguage = _uiState.value.config.targetLanguage
    )

    private fun cancelAheadJob(silent: Boolean = true, clearQueued: Boolean = true) {
        aheadSessionToken++
        aheadJob?.cancel()
        aheadJob = null
        _uiState.update { state ->
            state.copy(
                isPreparingNextPage = false,
                aheadQueuedKeys = if (clearQueued) emptyList() else state.aheadQueuedKeys,
                pendingAheadError = if (silent) null else state.pendingAheadError
            )
        }
    }

    private fun computePendingAheadKeys(): List<String> {
        val state = _uiState.value
        if (!state.translateAheadEnabled) return emptyList()
        val cfg = state.config
        if (cfg.unsupportedReason() != null) return emptyList()
        if (cfg.processingMode == ProcessingMode.MOBILE_HYBRID && cfg.apiKey.isBlank()) return emptyList()
        if (activeTranslationJob?.isActive == true) return emptyList()

        val targetLang = cfg.targetLanguage
        val doc = state.activeDocumentSession
        val docIdx = state.activeDocPageIndex
        if (doc != null && docIdx != null && !state.isDocumentGalleryOpen) {
            val failed = aheadFailedDocPages["${doc.sessionId}|$targetLang"].orEmpty()
            return TranslateAheadQueue.planDocumentAhead(
                currentPageIndex = docIdx,
                totalPages = doc.totalPages,
                isTranslatedForTarget = { idx -> isDocPageTranslatedForTarget(doc, idx, targetLang) },
                failedOrSkipped = failed
            ).map { "doc:$it" }
        }

        val activeUrl = state.currentUrl
        if (!activeUrl.isNullOrBlank() && state.standaloneOriginalBitmap == null && !state.isWebGalleryOpen) {
            val canon = WebChapterSessionFilter.canonicalChapterUrl(activeUrl)
            val orderedTargets = state.detectedImages
                .filter { item ->
                    canon.isBlank() || item.sourceState.pageUrl.isBlank() ||
                        WebChapterSessionFilter.canonicalChapterUrl(item.sourceState.pageUrl) == canon
                }
                .sortedWith(compareBy<ComicImageTarget> { it.sourceState.orderIndex }.thenBy { it.id })
            val orderedIds = orderedTargets.map { it.id }
            val byId = orderedTargets.associateBy { it.id }
            val failed = aheadFailedWebIds["$canon|$targetLang"].orEmpty()
            return TranslateAheadQueue.planWebAhead(
                currentImageId = activeWebViewportImageId,
                orderedIds = orderedIds,
                isTranslatedForTarget = { id -> byId[id]?.outputForLanguage(targetLang) != null },
                failedOrSkipped = failed
            )
        }
        return emptyList()
    }

    private fun triggerAheadRefill() {
        val state = _uiState.value
        if (!state.translateAheadEnabled) return
        if (activeTranslationJob?.isActive == true) return
        val planned = computePendingAheadKeys()
        _uiState.update { it.copy(aheadQueuedKeys = planned) }
        if (aheadJob?.isActive == true) return
        if (planned.isEmpty()) return

        val startStamp = currentAheadStamp()
        if (startStamp.scopeKey.isBlank()) return

        lateinit var runnerJob: Job
        runnerJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (!_uiState.value.translateAheadEnabled) break
                    if (activeTranslationJob?.isActive == true) break
                    if (!startStamp.isStillValid(currentAheadStamp())) break

                    val cfg = _uiState.value.config
                    if (cfg.unsupportedReason() != null) break
                    if (cfg.processingMode == ProcessingMode.MOBILE_HYBRID && cfg.apiKey.isBlank()) break

                    val nextQueue = computePendingAheadKeys()
                    _uiState.update { it.copy(aheadQueuedKeys = nextQueue) }
                    val nextKey = nextQueue.firstOrNull() ?: break

                    _uiState.update { it.copy(isPreparingNextPage = true, pendingAheadError = null) }
                    if (nextKey.startsWith("doc:")) {
                        val pageIndex = nextKey.removePrefix("doc:").toIntOrNull() ?: break
                        runSingleAheadDocumentPage(startStamp, cfg, pageIndex)
                    } else {
                        runSingleAheadWebImage(startStamp, cfg, nextKey)
                    }
                    _uiState.update { it.copy(isPreparingNextPage = false) }
                }
            } catch (_: CancellationException) {
                // Silent cancellation on Ahead off, language switch, navigation, or manual override.
            } finally {
                if (aheadJob === runnerJob) {
                    aheadJob = null
                    _uiState.update { it.copy(isPreparingNextPage = false, aheadQueuedKeys = emptyList()) }
                }
            }
        }
        aheadJob = runnerJob
        runnerJob.start()
    }

    private suspend fun runSingleAheadDocumentPage(
        stamp: AheadSessionStamp,
        cfg: TranslationConfig,
        pageIndex: Int
    ) {
        val doc = _uiState.value.activeDocumentSession ?: return
        if (docScopeKey(doc) != stamp.scopeKey) return
        val pageInfo = doc.pages.getOrNull(pageIndex) ?: return
        val targetLang = stamp.targetLanguage
        val failKey = "${doc.sessionId}|$targetLang"

        val highResBmp = ComicDocumentManager.renderHighResPage(doc, pageIndex)
        if (highResBmp == null) {
            aheadFailedDocPages.getOrPut(failKey) { mutableSetOf() }.add(pageIndex)
            _uiState.update { it.copy(pendingAheadError = "Skipped ${pageInfo.label}") }
            return
        }
        try {
            if (!stamp.isStillValid(currentAheadStamp())) return
            val res = repository.translateImage(
                originalBitmap = highResBmp,
                config = cfg.copy(targetLanguage = targetLang),
                sourceUrl = "doc://${doc.sessionId}/$pageIndex",
                sourcePageKey = docPageKey(doc, pageIndex),
                pageTitle = "${doc.title} (${pageInfo.label})",
                sessionGroup = "doc:${doc.sessionId}:${doc.title}",
                pageOrder = pageIndex + 1,
                previousPageContext = emptyList(),
                seriesCastContext = "",
                onBeforeRemoteCall = {
                    currentCoroutineContext().ensureActive()
                    if (!stamp.isStillValid(currentAheadStamp())) throw CancellationException("Ahead stamp expired")
                },
                onStageProgress = {}
            )
            if (!stamp.isStillValid(currentAheadStamp())) return

            when (res) {
                is NetworkResult.Success -> {
                    val savedHistId = res.data.historyId.takeIf { it > 0 }
                    val renderedPath = res.data.renderedFilePath.takeIf { it.isNotBlank() } ?: runCatching {
                        ImageExporter.saveInternalPng(getApplication(), res.data.translatedBitmap, "page", temporary = true)
                    }.getOrNull()
                    if (renderedPath.isNullOrBlank()) {
                        aheadFailedDocPages.getOrPut(failKey) { mutableSetOf() }.add(pageIndex)
                        _uiState.update { it.copy(pendingAheadError = "Temporary storage full") }
                        return
                    }
                    if (savedHistId == null) {
                        val order = runCatching { ReadingOrder.valueOf(res.data.readingOrder) }.getOrDefault(ReadingOrder.RTL)
                        temporaryDocPages[pageIndex to targetLang] = TemporaryDocumentPage(
                            targetLanguage = targetLang,
                            renderedPath = renderedPath,
                            regions = res.data.regions,
                            readingOrder = order,
                            metrics = res.data.metrics
                        )
                    } else {
                        temporaryDocPages.remove(pageIndex to targetLang)
                    }
                    _uiState.update { state ->
                        val activeDoc = state.activeDocumentSession
                        if (activeDoc == null || activeDoc.sessionId != doc.sessionId || !stamp.isStillValid(currentAheadStamp())) {
                            state
                        } else {
                            state.copy(
                                activeDocumentSession = updateDocumentPageStatus(
                                    doc = activeDoc,
                                    pageIndex = pageIndex,
                                    isTranslated = true,
                                    historyId = savedHistId,
                                    renderedPath = renderedPath,
                                    errorReason = null,
                                    targetLanguage = targetLang,
                                    setAsPrimary = state.config.targetLanguage == targetLang
                                )
                            )
                        }
                    }
                }
                is NetworkResult.Error -> {
                    aheadFailedDocPages.getOrPut(failKey) { mutableSetOf() }.add(pageIndex)
                    _uiState.update { it.copy(pendingAheadError = res.message) }
                }
                is NetworkResult.Loading -> {}
            }
        } finally {
            if (!highResBmp.isRecycled) highResBmp.recycle()
        }
    }

    private suspend fun runSingleAheadWebImage(
        stamp: AheadSessionStamp,
        cfg: TranslationConfig,
        imageId: String
    ) {
        val state = _uiState.value
        val activeUrl = state.currentUrl ?: return
        val canon = WebChapterSessionFilter.canonicalChapterUrl(activeUrl)
        if (webScopeKey(activeUrl) != stamp.scopeKey) return
        val target = state.detectedImages.firstOrNull { it.id == imageId } ?: return
        val capturedVersion = target.sourceState.version
        val targetLang = stamp.targetLanguage
        val failKey = "$canon|$targetLang"

        val selection = repository.fetchBestBitmapForTarget(
            primaryUrl = target.originalSrc,
            candidateUrls = target.sourceState.candidateUrls,
            refererUrl = activeUrl,
            userAgent = state.webViewUserAgent,
            privateMode = cfg.incognitoMode,
            bypassHttpCache = true
        )
        if (selection == null) {
            aheadFailedWebIds.getOrPut(failKey) { mutableSetOf() }.add(imageId)
            _uiState.update { it.copy(pendingAheadError = "Could not download upcoming page") }
            return
        }

        var keepBitmap = false
        try {
            if (!stamp.isStillValid(currentAheadStamp())) return
            val pageOrd = state.detectedImages.indexOfFirst { it.id == imageId }.takeIf { it >= 0 }?.plus(1) ?: 1
            val pageKey = webPageKey(activeUrl, target.originalSrc)
            val res = repository.translateImage(
                originalBitmap = selection.bitmap,
                config = cfg.copy(targetLanguage = targetLang),
                sourceUrl = activeUrl,
                sourcePageKey = pageKey,
                pageTitle = "${derivePageTitle(activeUrl)} ($pageOrd)",
                sessionGroup = deriveWebSessionGroup(activeUrl),
                pageOrder = pageOrd,
                previousPageContext = emptyList(),
                seriesCastContext = "",
                onBeforeRemoteCall = {
                    currentCoroutineContext().ensureActive()
                    if (!stamp.isStillValid(currentAheadStamp())) throw CancellationException("Ahead stamp expired")
                },
                onStageProgress = {}
            )
            if (!stamp.isStillValid(currentAheadStamp())) return
            val stillValidTarget = _uiState.value.detectedImages.any {
                it.id == imageId && it.sourceState.version == capturedVersion
            }
            if (!stillValidTarget) return

            when (res) {
                is NetworkResult.Success -> {
                    val savedHistId = res.data.historyId.takeIf { it > 0 }
                    if (savedHistId == null) {
                        keepBitmap = true
                        val order = runCatching { ReadingOrder.valueOf(res.data.readingOrder) }.getOrDefault(ReadingOrder.RTL)
                        rememberWebPage(
                            imageId,
                            targetLang,
                            InMemoryTranslatedPage(
                                originalBitmap = selection.bitmap,
                                translatedBitmap = res.data.translatedBitmap,
                                targetLanguage = targetLang,
                                regions = res.data.regions,
                                readingOrder = order,
                                title = "${derivePageTitle(activeUrl)} ($pageOrd)",
                                sourceUrl = activeUrl,
                                sourcePageKey = pageKey,
                                sessionGroup = deriveWebSessionGroup(activeUrl),
                                pageOrder = pageOrd,
                                metrics = res.data.metrics
                            )
                        )
                    }
                    val outputState = TranslatedOutputState(
                        renderedDataUri = res.data.dataUri,
                        renderedFilePath = res.data.renderedFilePath,
                        historyId = savedHistId,
                        sourceUrlUsed = selection.resolvedUrl,
                        inputSha256 = selection.sha256,
                        sourceVersion = capturedVersion,
                        configSignature = res.data.configSignature,
                        domSyncStatus = DomSyncStatus.PENDING,
                        targetLanguage = targetLang
                    )
                    _uiState.update { st ->
                        if (!stamp.isStillValid(currentAheadStamp())) {
                            st
                        } else {
                            st.copy(
                                detectedImages = st.detectedImages.map { item ->
                                    if (item.id == imageId && item.sourceState.version == capturedVersion) {
                                        withLanguageOutput(
                                            target = item,
                                            targetLang = targetLang,
                                            newOutput = outputState,
                                            makeActiveDisplay = st.config.targetLanguage == targetLang
                                        )
                                    } else item
                                },
                                pendingWebOriginalRestoreIds = st.pendingWebOriginalRestoreIds - imageId
                            )
                        }
                    }
                }
                is NetworkResult.Error -> {
                    aheadFailedWebIds.getOrPut(failKey) { mutableSetOf() }.add(imageId)
                    _uiState.update { it.copy(pendingAheadError = res.message) }
                }
                is NetworkResult.Loading -> {}
            }
        } finally {
            if (!keepBitmap && !selection.bitmap.isRecycled) selection.bitmap.recycle()
        }
    }

    private fun isDocPageTranslatedForTarget(
        doc: ComicDocumentSession,
        pageIndex: Int,
        targetLang: String
    ): Boolean {
        if (targetLang.isBlank()) return false
        val page = doc.pages.getOrNull(pageIndex) ?: return false
        val out = page.outputForLanguage(targetLang)
        if (out != null && (out.historyId != null || !out.renderedImagePath.isNullOrBlank())) {
            return true
        }
        return temporaryDocPages.containsKey(pageIndex to targetLang)
    }

    private fun preserveCurrentOutputInMap(target: ComicImageTarget): Map<String, TranslatedOutputState> {
        val out = target.outputState ?: return target.translationsByLanguage
        val hasContent = out.renderedDataUri.isNotBlank() || out.renderedFilePath.isNotBlank()
        if (!hasContent || out.sourceVersion != target.sourceState.version) {
            return target.translationsByLanguage
        }
        val key = out.targetLanguage
        if (key.isBlank() && target.translationsByLanguage.containsKey("")) {
            return target.translationsByLanguage
        }
        return target.translationsByLanguage + (key to out)
    }

    private fun withLanguageOutput(
        target: ComicImageTarget,
        targetLang: String,
        newOutput: TranslatedOutputState,
        makeActiveDisplay: Boolean
    ): ComicImageTarget {
        val preserved = preserveCurrentOutputInMap(target) + (targetLang to newOutput)
        return if (makeActiveDisplay) {
            target.copy(outputState = newOutput, translationsByLanguage = preserved)
        } else {
            target.copy(translationsByLanguage = preserved)
        }
    }

    private fun docPageKey(doc: ComicDocumentSession, pageIndex: Int): String =
        "doc:${doc.sessionId}:$pageIndex"

    private fun docScopeKey(doc: ComicDocumentSession): String =
        "doc:${doc.sessionId}"

    private fun webPageKey(chapterUrl: String?, originalSrc: String): String =
        "web:${WebChapterSessionFilter.canonicalChapterUrl(chapterUrl)}:$originalSrc"

    private fun webScopeKey(chapterUrl: String?): String =
        "web:${WebChapterSessionFilter.canonicalChapterUrl(chapterUrl)}"

    private fun localPageKey(sourceHash: String): String =
        "local:$sourceHash"

    private fun metricsFromEntity(entity: TranslationHistoryEntity, bmp: Bitmap): PipelineMetrics =
        PipelineMetrics(
            detectMs = entity.detectMs,
            ocrMs = entity.ocrMs,
            translateMs = entity.translateMs,
            inpaintMs = entity.inpaintMs,
            renderMs = entity.renderMs,
            totalMs = entity.totalMs,
            backendLabel = entity.modelName,
            modelUsed = entity.modelName,
            imageWidth = bmp.width,
            imageHeight = bmp.height,
            regionCount = entity.regionCount
        )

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
        config.unsupportedReason()?.let { error ->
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
        cancelAheadJob(silent = true)
        activePageLoadJob?.cancel()
        webVersionsJob?.cancel()
        standaloneVersionsJob?.cancel()
        activeTranslationJob?.cancel()
        writes.close()
        ComicDocumentManager.clearTemporaryDocuments(getApplication())
        contextCarryover.clear()
        seriesAutoCast.clear()
        standaloneTranslations.clear()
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
