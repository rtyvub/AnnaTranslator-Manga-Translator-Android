package com.mangatranslator.app.webview

import android.content.Context
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.net.URI

/**
 * Integrated EasyList + EasyPrivacy + Manga Popunder content-blocking facade for the in-app browser.
 * Preserves manga image CDNs, chapter loading, and normal website navigation while keeping CPU & RAM minimal.
 */
object AdBlocker {

    val engine = AdBlockEngine()

    private val authOrChallengeHosts = setOf(
        "challenges.cloudflare.com",
        "accounts.google.com",
        "hcaptcha.com",
        "recaptcha.net"
    )

    fun initialize(context: Context) {
        engine.initializeAsync(context)
    }

    fun getStats(): FilterRuleStats = engine.getStats()

    suspend fun reloadStatsOrCached(context: Context): FilterRuleStats {
        return if (engine.hasLoadedFromDisk()) engine.getStats() else engine.reloadFromDisk(context)
    }

    fun parseAllowlist(raw: String): Set<String> {
        if (raw.isBlank()) return emptySet()
        return raw.split(',', '\n', ';')
            .mapNotNull { AdBlockEngine.normalizeHost(it) }
            .toSet()
    }

    fun toggleHostInAllowlist(raw: String, host: String): String {
        val cleanHost = AdBlockEngine.normalizeHost(host) ?: return raw
        val current = parseAllowlist(raw).toMutableSet()
        if (cleanHost in current) {
            current.remove(cleanHost)
        } else {
            current.add(cleanHost)
        }
        return current.sorted().joinToString(", ")
    }

    fun isHostAllowlisted(host: String?, allowlist: Set<String>): Boolean =
        AdBlockEngine.isHostAllowlisted(host, allowlist)

    fun isBlockedDomain(host: String?): Boolean =
        engine.isBlockedDomain(host)

    fun extractRegistrableDomain(host: String?): String =
        AdBlockEngine.extractRegistrableDomain(host)

    fun isSameSite(urlA: String?, urlB: String?): Boolean {
        val hostA = urlA?.let { runCatching { URI(it).host }.getOrNull() } ?: return false
        val hostB = urlB?.let { runCatching { URI(it).host }.getOrNull() } ?: return false
        val regA = extractRegistrableDomain(hostA)
        val regB = extractRegistrableDomain(hostB)
        return regA.isNotBlank() && regA == regB
    }

    fun shouldBlockRequest(
        requestUrl: String,
        pageUrl: String?,
        allowlist: Set<String>,
        acceptHeader: String? = null,
        secFetchDest: String? = null,
        isMainFrame: Boolean = false
    ): Boolean {
        val kind = AdBlockEngine.inferResourceKind(requestUrl, acceptHeader, secFetchDest)
        return engine.shouldBlockRequest(
            requestUrl = requestUrl,
            pageUrl = pageUrl,
            allowlist = allowlist,
            resourceKind = kind,
            isMainFrame = isMainFrame
        )
    }

    fun isSafeHttpWebUrl(targetUrl: String?): Boolean {
        val raw = targetUrl?.trim() ?: return false
        if (raw.isEmpty()) return false
        val uri = runCatching { URI(raw) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        return !AdBlockEngine.normalizeHost(uri.host).isNullOrBlank()
    }

    fun isPopupOrRedirectUrl(targetUrl: String, currentPageUrl: String?, allowlist: Set<String>): Boolean {
        val targetUri = runCatching { URI(targetUrl) }.getOrNull() ?: return true
        val scheme = targetUri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return true
        }
        val targetHost = AdBlockEngine.normalizeHost(targetUri.host) ?: return false
        val pageHost = currentPageUrl?.let { runCatching { AdBlockEngine.normalizeHost(URI(it).host) }.getOrNull() }
        if (isHostAllowlisted(pageHost, allowlist) || isHostAllowlisted(targetHost, allowlist)) {
            return false
        }
        return engine.shouldBlockRequest(
            requestUrl = targetUrl,
            pageUrl = currentPageUrl,
            allowlist = allowlist,
            resourceKind = WebResourceKind.DOCUMENT,
            isMainFrame = true
        )
    }

    /**
     * Stops unsolicited JavaScript/HTTP cross-origin main-frame ad redirects (when !hasGesture)
     * without interfering with normal user clicks, same-site chapters, or Cloudflare challenges.
     */
    fun isUnsolicitedCrossSiteRedirect(
        targetUrl: String,
        currentPageUrl: String?,
        hasUserGesture: Boolean,
        pageHasFinished: Boolean,
        userExplicitNavHost: String?,
        allowlist: Set<String>,
        explicitNavOriginRegDomain: String? = null,
        explicitNavTimestampMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val targetUri = runCatching { URI(targetUrl) }.getOrNull() ?: return true
        val targetHost = AdBlockEngine.normalizeHost(targetUri.host) ?: return false
        if (engine.isBlockedDomain(targetHost)) return true

        if (hasUserGesture || !pageHasFinished) return false
        val currentUrl = currentPageUrl?.takeIf { it.startsWith("http") } ?: return false
        val pageHost = runCatching { AdBlockEngine.normalizeHost(URI(currentUrl).host) }.getOrNull() ?: return false

        if (isHostAllowlisted(pageHost, allowlist) || isHostAllowlisted(targetHost, allowlist)) return false
        if (AdBlockEngine.matchesDomainSet(targetHost, authOrChallengeHosts)) return false

        val targetReg = extractRegistrableDomain(targetHost)
        val pageReg = extractRegistrableDomain(pageHost)

        val withinGraceWindow = explicitNavTimestampMs > 0L &&
            (nowMs - explicitNavTimestampMs) in 0L..EXPLICIT_NAV_GRACE_MS
        if (withinGraceWindow) {
            if (!explicitNavOriginRegDomain.isNullOrBlank() && pageReg == explicitNavOriginRegDomain) {
                return false
            }
            if (!userExplicitNavHost.isNullOrBlank() && AdBlockEngine.matchesSingleDomain(targetHost, userExplicitNavHost)) {
                return false
            }
        } else if (!userExplicitNavHost.isNullOrBlank() &&
            explicitNavTimestampMs == 0L &&
            AdBlockEngine.matchesSingleDomain(targetHost, userExplicitNavHost)
        ) {
            return false
        }

        return targetReg.isNotBlank() && pageReg.isNotBlank() && targetReg != pageReg
    }

    const val EXPLICIT_NAV_GRACE_MS = 4000L

    /**
     * Returns a clean 200 OK empty response typed cleanly to avoid ad-script retry loops
     * or noisy console/CORS failures that waste CPU and battery.
     */
    fun getBlockedResponse(requestUrl: String = "", acceptHeader: String? = null): WebResourceResponse {
        val kind = AdBlockEngine.inferResourceKind(requestUrl, acceptHeader, null)
        val mime = when (kind) {
            WebResourceKind.SCRIPT -> "application/javascript"
            WebResourceKind.STYLESHEET -> "text/css"
            WebResourceKind.SUBDOCUMENT, WebResourceKind.DOCUMENT -> "text/html"
            else -> "text/plain"
        }
        val headers = mapOf(
            "Access-Control-Allow-Origin" to "*",
            "Cache-Control" to "no-store"
        )
        return WebResourceResponse(
            mime,
            "utf-8",
            200,
            "OK",
            headers,
            ByteArrayInputStream(ByteArray(0))
        )
    }

    /**
     * Legacy fallback inline CSS snippet for simple callers. Primary cosmetic + overlay guard lives in assets/ad_guard.js.
     */
    const val COSMETIC_AD_HIDE_JS = """
        (function() {
            try {
                if (document.getElementById('__manga_adblock_style')) return;
                var style = document.createElement('style');
                style.id = '__manga_adblock_style';
                style.textContent = [
                    'ins.adsbygoogle, [id^="google_ads_"], [id^="div-gpt-ad"],',
                    '.adsby, .ad-banner, .ad-overlay, .popup-overlay, .floating-ad,',
                    'iframe[src*="doubleclick"], iframe[src*="googlesyndication"],',
                    'iframe[src*="exoclick"], iframe[src*="adsterra"], iframe[src*="propeller"]',
                    '{ display: none !important; visibility: hidden !important; pointer-events: none !important; }'
                ].join(' ');
                (document.head || document.documentElement).appendChild(style);
            } catch (e) {}
        })();
    """
}
