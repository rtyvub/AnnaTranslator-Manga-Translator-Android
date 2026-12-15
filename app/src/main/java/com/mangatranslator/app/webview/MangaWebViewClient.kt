package com.mangatranslator.app.webview

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.mangatranslator.app.domain.model.ReadingDirectionMode
import com.mangatranslator.app.domain.model.SmartScrollMode
import org.json.JSONObject
import java.net.URI

class MangaWebViewClient(
    private val context: Context,
    private val onPageStartedCallback: (url: String, canGoBack: Boolean, canGoForward: Boolean) -> Unit = { _, _, _ -> },
    private val onPageFinishedCallback: (url: String, canGoBack: Boolean, canGoForward: Boolean) -> Unit = { _, _, _ -> },
    private val onPopupBlockedCallback: (blockedUrl: String) -> Unit = {}
) : WebViewClient() {

    init {
        AdBlocker.initialize(context)
    }

    @Volatile
    var adBlockEnabled: Boolean = true
    @Volatile
    var popupBlockStrict: Boolean = true
    @Volatile
    private var lastAllowlistRaw: String = ""
    @Volatile
    private var allowlist: Set<String> = emptySet()

    @Volatile
    var currentPageUrl: String? = null
    @Volatile
    private var userExplicitNavHost: String? = null
    @Volatile
    private var explicitNavOriginRegDomain: String? = null
    @Volatile
    private var explicitNavTimestampMs: Long = 0L
    @Volatile
    private var pageHasFinishedForCurrentUrl: Boolean = false

    @Volatile
    var smartScrollEnabled: Boolean = false
    @Volatile
    var smartScrollMode: SmartScrollMode = SmartScrollMode.AUTO
    @Volatile
    var readingDirectionMode: ReadingDirectionMode = ReadingDirectionMode.AUTO

    fun markExplicitUserNavigation(url: String, nowMs: Long = System.currentTimeMillis()) {
        val normalizedHost = runCatching { AdBlockEngine.normalizeHost(URI(url).host) }.getOrNull()
        userExplicitNavHost = normalizedHost
        explicitNavOriginRegDomain = normalizedHost
            ?.let { AdBlocker.extractRegistrableDomain(it) }
            ?.takeIf { it.isNotBlank() }
        explicitNavTimestampMs = if (normalizedHost != null) nowMs else 0L
        pageHasFinishedForCurrentUrl = false
    }

    fun isSiteShieldActive(url: String? = currentPageUrl): Boolean {
        if (!adBlockEnabled) return false
        val host = url?.let { runCatching { URI(it).host }.getOrNull() }
        return !AdBlocker.isHostAllowlisted(host, allowlist)
    }

    fun isAdBlockOrPopupUrl(targetUrl: String): Boolean {
        return AdBlocker.isPopupOrRedirectUrl(targetUrl, currentPageUrl, allowlist)
    }

    fun isSameSiteLink(targetUrl: String): Boolean {
        return AdBlocker.isSameSite(targetUrl, currentPageUrl)
    }

    fun updateAdBlockConfig(enabled: Boolean, strictPopups: Boolean, allowlistRaw: String) {
        adBlockEnabled = enabled
        popupBlockStrict = strictPopups
        if (allowlistRaw != lastAllowlistRaw) {
            lastAllowlistRaw = allowlistRaw
            allowlist = AdBlocker.parseAllowlist(allowlistRaw)
        }
    }

    fun updateSmartScrollConfig(
        webView: WebView?,
        enabled: Boolean,
        mode: SmartScrollMode,
        readingDir: ReadingDirectionMode
    ) {
        val changed = smartScrollEnabled != enabled || smartScrollMode != mode || readingDirectionMode != readingDir
        smartScrollEnabled = enabled
        smartScrollMode = mode
        readingDirectionMode = readingDir
        if (webView != null && changed) {
            applySmartScrollInDom(webView)
        }
    }

    private val adGuardJs: String by lazy {
        runCatching {
            context.assets.open("ad_guard.js").bufferedReader().use { it.readText() }
        }.getOrDefault("")
    }

    private val bridgeJs: String by lazy {
        runCatching {
            context.assets.open("manga_bridge.js").bufferedReader().use { it.readText() }
        }.getOrDefault("")
    }

    private val smartScrollJs: String by lazy {
        runCatching {
            context.assets.open("smart_scroll.js").bufferedReader().use { it.readText() }
        }.getOrDefault("")
    }

    private fun applyAdGuardInDom(webView: WebView?, url: String?) {
        if (webView == null) return
        val shieldActive = isSiteShieldActive(url ?: currentPageUrl)
        val pageHost = (url ?: currentPageUrl)?.let { runCatching { URI(it).host }.getOrNull() }
        val extraCss = if (shieldActive) AdBlocker.engine.extraCosmeticSelectorsForHost(pageHost) else ""
        val cfgJson = JSONObject().apply {
            put("adBlockEnabled", shieldActive)
            put("popupStrict", shieldActive && popupBlockStrict)
            put("extraCssSelectors", extraCss)
        }.toString()

        webView.post {
            if (!shieldActive) {
                webView.evaluateJavascript(
                    "window.__mangaAdGuardApply && window.__mangaAdGuardApply($cfgJson);",
                    null
                )
                return@post
            }
            webView.evaluateJavascript(
                "(function(){if(typeof window.__mangaAdGuardApply==='function'){window.__mangaAdGuardApply($cfgJson);return 'OK';}return 'MISSING';})()"
            ) { result ->
                if (result != "\"OK\"") {
                    if (adGuardJs.isNotBlank()) {
                        webView.evaluateJavascript(adGuardJs, null)
                    } else {
                        webView.evaluateJavascript(AdBlocker.COSMETIC_AD_HIDE_JS, null)
                    }
                    webView.evaluateJavascript(
                        "window.__mangaAdGuardApply && window.__mangaAdGuardApply($cfgJson);",
                        null
                    )
                }
            }
        }
    }

    private fun applySmartScrollInDom(webView: WebView) {
        val en = if (smartScrollEnabled) "true" else "false"
        val modeArg = JSONObject.quote(smartScrollMode.name)
        val dirArg = JSONObject.quote(readingDirectionMode.name)
        webView.post {
            if (!smartScrollEnabled) {
                webView.evaluateJavascript(
                    "window.mangaApplySmartScroll && window.mangaApplySmartScroll(false, $modeArg, $dirArg);",
                    null
                )
                return@post
            }
            webView.evaluateJavascript(
                "(function(){if(typeof window.mangaApplySmartScroll==='function'){window.mangaApplySmartScroll($en,$modeArg,$dirArg);return 'OK';}return 'MISSING';})()"
            ) { result ->
                if (result != "\"OK\"") {
                    if (smartScrollJs.isNotBlank()) {
                        webView.evaluateJavascript(smartScrollJs, null)
                    }
                    webView.evaluateJavascript(
                        "window.mangaApplySmartScroll && window.mangaApplySmartScroll($en, $modeArg, $dirArg);",
                        null
                    )
                }
            }
        }
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        if (url != null) {
            currentPageUrl = url
            pageHasFinishedForCurrentUrl = false
            onPageStartedCallback(url, view?.canGoBack() == true, view?.canGoForward() == true)
        }
    }

    override fun onPageCommitVisible(view: WebView?, url: String?) {
        super.onPageCommitVisible(view, url)
        if (url != null) {
            currentPageUrl = url
        }
        applyAdGuardInDom(view, url)
    }

    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        super.doUpdateVisitedHistory(view, url, isReload)
        if (url != null) {
            val wasAlreadyFinished = pageHasFinishedForCurrentUrl
            val prevCanon = WebChapterSessionFilter.canonicalChapterUrl(currentPageUrl)
            val nextCanon = WebChapterSessionFilter.canonicalChapterUrl(url)
            currentPageUrl = url
            if (prevCanon.isNotBlank() && nextCanon.isNotBlank() && prevCanon != nextCanon) {
                pageHasFinishedForCurrentUrl = false
                val urlJson = JSONObject.quote(url)
                view?.evaluateJavascript(
                    "window.mangaResetChapterSession && window.mangaResetChapterSession($urlJson);",
                    null
                )
            }
            // Only notify URL-finished immediately for SPA pushState transitions; full navigations fire onPageFinished
            if (wasAlreadyFinished) {
                onPageFinishedCallback(url, view?.canGoBack() == true, view?.canGoForward() == true)
            }
        }
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        if (url != null) {
            currentPageUrl = url
        }
        pageHasFinishedForCurrentUrl = true
        val nowMs = System.currentTimeMillis()
        val finishedReg = url?.let {
            runCatching { AdBlocker.extractRegistrableDomain(URI(it).host) }.getOrNull()
        }
        val originReg = explicitNavOriginRegDomain
        val graceExpired = explicitNavTimestampMs > 0L &&
            (nowMs - explicitNavTimestampMs) > AdBlocker.EXPLICIT_NAV_GRACE_MS
        val landedOffOrigin = !originReg.isNullOrBlank() &&
            !finishedReg.isNullOrBlank() &&
            finishedReg != originReg
        if (graceExpired || landedOffOrigin) {
            userExplicitNavHost = null
            explicitNavOriginRegDomain = null
            explicitNavTimestampMs = 0L
        }

        applyAdGuardInDom(view, url)
        if (bridgeJs.isNotBlank()) {
            view?.evaluateJavascript(bridgeJs, null)
        }
        if (smartScrollEnabled && view != null) {
            applySmartScrollInDom(view)
        }
        url?.let { onPageFinishedCallback(it, view?.canGoBack() == true, view?.canGoForward() == true) }
    }

    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
        if (!adBlockEnabled || request == null) return super.shouldInterceptRequest(view, request)
        val reqUrl = request.url?.toString() ?: return super.shouldInterceptRequest(view, request)
        if (request.isForMainFrame) return super.shouldInterceptRequest(view, request)

        val headers = request.requestHeaders
        val pageUrl = headers?.get("Referer")?.takeIf { it.isNotBlank() } ?: currentPageUrl
        val acceptHeader = headers?.get("Accept")
        val secFetchDest = headers?.get("Sec-Fetch-Dest")

        if (AdBlocker.shouldBlockRequest(reqUrl, pageUrl, allowlist, acceptHeader, secFetchDest, isMainFrame = false)) {
            return AdBlocker.getBlockedResponse(reqUrl, acceptHeader)
        }
        return super.shouldInterceptRequest(view, request)
    }

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val urlStr = request?.url?.toString() ?: return false
        val scheme = request.url?.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            if (adBlockEnabled || popupBlockStrict) onPopupBlockedCallback(urlStr)
            return true
        }
        val activePageUrl = currentPageUrl
        if (adBlockEnabled && AdBlocker.isPopupOrRedirectUrl(urlStr, activePageUrl, allowlist)) {
            onPopupBlockedCallback(urlStr)
            return true
        }
        if (adBlockEnabled && popupBlockStrict && request.isForMainFrame) {
            val hasGesture = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) request.hasGesture() else true
            if (AdBlocker.isUnsolicitedCrossSiteRedirect(
                    targetUrl = urlStr,
                    currentPageUrl = activePageUrl,
                    hasUserGesture = hasGesture,
                    pageHasFinished = pageHasFinishedForCurrentUrl,
                    userExplicitNavHost = userExplicitNavHost,
                    allowlist = allowlist,
                    explicitNavOriginRegDomain = explicitNavOriginRegDomain,
                    explicitNavTimestampMs = explicitNavTimestampMs
                )
            ) {
                onPopupBlockedCallback(urlStr)
                return true
            }
        }
        return false
    }

    fun requestRescan(webView: WebView) {
        webView.post {
            if (bridgeJs.isNotBlank()) {
                webView.evaluateJavascript(bridgeJs, null)
            }
            webView.evaluateJavascript("window.mangaRescan && window.mangaRescan();", null)
        }
    }

    fun getCurrentViewportImageId(webView: WebView, onResult: (String?) -> Unit) {
        webView.post {
            webView.evaluateJavascript("window.mangaGetViewportImageId && window.mangaGetViewportImageId();") { raw ->
                val clean = raw?.trim()?.trim('"')?.takeIf { it.isNotEmpty() && it != "null" }
                onResult(clean)
            }
        }
    }

    fun replaceImageInDom(
        webView: WebView,
        imageId: String,
        dataUri: String,
        fallbackOriginalSrc: String = "",
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val idJson = JSONObject.quote(imageId)
        val uriJson = JSONObject.quote(dataUri)
        val origJson = JSONObject.quote(fallbackOriginalSrc)
        val script = "window.mangaReplaceImage ? window.mangaReplaceImage($idJson, $uriJson, $origJson) : 'BRIDGE_MISSING';"
        webView.post {
            webView.evaluateJavascript(script) { raw ->
                val clean = raw?.trim()?.trim('"').orEmpty()
                onResult(clean == "OK", clean)
            }
        }
    }

    fun toggleOriginalInDom(webView: WebView, imageId: String, fallbackOriginalSrc: String = "") {
        val idJson = JSONObject.quote(imageId)
        val origJson = JSONObject.quote(fallbackOriginalSrc)
        val script = "window.mangaToggleOriginal && window.mangaToggleOriginal($idJson, $origJson);"
        webView.post {
            webView.evaluateJavascript(script, null)
        }
    }
}
