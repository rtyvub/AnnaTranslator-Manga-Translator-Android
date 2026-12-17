package com.mangatranslator.app.webview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class AdBlockEngineTest {

    private lateinit var engine: AdBlockEngine

    private fun resolveAssetFile(relative: String): File {
        return listOf(
            File("app/src/main/assets/$relative"),
            File("src/main/assets/$relative")
        ).first { it.exists() }
    }

    @Before
    fun setUp() {
        engine = AdBlockEngine()
        val combinedLines = listOf(
            "adblock/core_ad_shield.txt",
            "adblock/core_privacy_shield.txt"
        ).flatMap { rel -> resolveAssetFile(rel).readLines() }
        engine.loadRulesForTesting(combinedLines.asSequence())
    }

    @Test
    fun blocksAdExchangesTrackersAndPopunderNetworks() {
        val page = "https://mangadex.org/chapter/abc-123"
        val allow = emptySet<String>()

        assertTrue(engine.getStats().totalRules > 150)

        // Programmatic ad exchanges
        assertTrue(engine.shouldBlockRequest("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js", page, allow, WebResourceKind.SCRIPT))
        assertTrue(engine.shouldBlockRequest("https://securepubads.g.doubleclick.net/tag/js/gpt.js", page, allow, WebResourceKind.SCRIPT))
        assertTrue(engine.shouldBlockRequest("https://cdn.taboola.com/libtrc/site/loader.js", page, allow, WebResourceKind.SCRIPT))

        // Privacy trackers & beacons
        assertTrue(engine.shouldBlockRequest("https://www.google-analytics.com/g/collect?v=2", page, allow, WebResourceKind.XHR))
        assertTrue(engine.shouldBlockRequest("https://www.clarity.ms/tag/abcde", page, allow, WebResourceKind.SCRIPT))
        assertTrue(engine.shouldBlockRequest("https://connect.facebook.net/en_US/fbevents.js", page, allow, WebResourceKind.SCRIPT))
        assertTrue(engine.shouldBlockRequest("https://s10.histats.com/js15.js", page, allow, WebResourceKind.SCRIPT))

        // Popunder / banner / overlay / shortener networks
        assertTrue(engine.shouldBlockRequest("https://c1.popads.net/pop.js", page, allow, WebResourceKind.SCRIPT))
        assertTrue(engine.shouldBlockRequest("https://a.magsrv.com/ad-provider.js", page, allow, WebResourceKind.SCRIPT))
        assertTrue(engine.shouldBlockRequest("https://main.exoclick.com/tag.php", page, allow, WebResourceKind.SUBDOCUMENT))
        assertTrue(engine.shouldBlockRequest("https://www.highcpmgate.com/abc123/invoke.js", page, allow, WebResourceKind.SCRIPT))
        assertTrue(engine.shouldBlockRequest("https://alwingulla.com/88/tag.min.js", page, allow, WebResourceKind.SCRIPT))
        assertTrue(engine.shouldBlockRequest("https://ouo.io/go/12345", page, allow, WebResourceKind.DOCUMENT))

        // Third-party path rules
        assertTrue(engine.shouldBlockRequest("https://cdn.other-host.com/ads/banner/top.js", page, allow, WebResourceKind.SCRIPT))
        assertTrue(engine.shouldBlockRequest("https://stats.other-host.com/popunder/v2.js", page, allow, WebResourceKind.SCRIPT))
    }

    @Test
    fun preservesComicImagesChapterLoadingAndExceptions() {
        val page = "https://mangadex.org/chapter/1"
        val allow = emptySet<String>()

        assertFalse(engine.shouldBlockRequest("https://cdn.example-comics.com/galleries/998877/1.jpg", page, allow, WebResourceKind.IMAGE))
        assertFalse(engine.shouldBlockRequest("https://uploads.mangadex.org/data/abcd/1-paradise.webp", page, allow, WebResourceKind.IMAGE))
        assertFalse(engine.shouldBlockRequest("https://gg.asuracomic.net/storage/media/1/05.webp", "https://asuracomic.net/series/ch1", allow, WebResourceKind.IMAGE))
        // Path containing substrings inside chapter slug must never break genuine comic CDN images
        assertFalse(engine.shouldBlockRequest("https://cdn.reader-site.com/chapters/dark_advisor_ep4/02.jpg", "https://reader-site.com/ch/4", allow, WebResourceKind.IMAGE))
        // Cloudflare challenge protection
        assertFalse(engine.shouldBlockRequest("https://challenges.cloudflare.com/turnstile/v0/api.js", page, allow, WebResourceKind.SCRIPT))
    }

    @Test
    fun stopsUnsolicitedCrossSiteRedirectsWhileAllowingNormalNavigation() {
        val current = "https://asuracomic.net/series/solo-ch-10"
        val allow = emptySet<String>()

        // Unsolicited JS redirect after page load to an external domain -> BLOCKED
        assertTrue(
            AdBlocker.isUnsolicitedCrossSiteRedirect(
                targetUrl = "https://random-promo-spin.xyz/bonus?id=1",
                currentPageUrl = current,
                hasUserGesture = false,
                pageHasFinished = true,
                userExplicitNavHost = null,
                allowlist = allow
            )
        )

        // Same registrable site CDN/chapter switch -> ALLOWED
        assertFalse(
            AdBlocker.isUnsolicitedCrossSiteRedirect(
                targetUrl = "https://asuracomic.net/series/solo-ch-11",
                currentPageUrl = current,
                hasUserGesture = false,
                pageHasFinished = true,
                userExplicitNavHost = null,
                allowlist = allow
            )
        )

        // Explicit user tap -> ALLOWED unless URL itself matches blocklist
        assertFalse(
            AdBlocker.isUnsolicitedCrossSiteRedirect(
                targetUrl = "https://mangadex.org/title/123",
                currentPageUrl = current,
                hasUserGesture = true,
                pageHasFinished = true,
                userExplicitNavHost = null,
                allowlist = allow
            )
        )

        // Cloudflare Turnstile challenge -> ALLOWED
        assertFalse(
            AdBlocker.isUnsolicitedCrossSiteRedirect(
                targetUrl = "https://challenges.cloudflare.com/cdn-cgi/challenge",
                currentPageUrl = current,
                hasUserGesture = false,
                pageHasFinished = true,
                userExplicitNavHost = null,
                allowlist = allow
            )
        )

        // Non-http schemes (including file://, javascript:, intent:, market:) -> BLOCKED by popup & scheme guard
        assertTrue(AdBlocker.isPopupOrRedirectUrl("intent://details?id=com.casino#Intent;end", current, allow))
        assertTrue(AdBlocker.isPopupOrRedirectUrl("market://details?id=com.spam", current, allow))
        assertTrue(AdBlocker.isPopupOrRedirectUrl("file:///etc/hosts", current, allow))
        assertTrue(AdBlocker.isPopupOrRedirectUrl("javascript:alert(1)", current, allow))

        assertTrue(AdBlocker.isSafeHttpWebUrl("https://mangadex.org/title/123"))
        assertTrue(AdBlocker.isSafeHttpWebUrl("http://localhost:5003"))
        assertFalse(AdBlocker.isSafeHttpWebUrl("file:///sdcard/Download/test.html"))
        assertFalse(AdBlocker.isSafeHttpWebUrl("javascript:alert(1)"))
        assertFalse(AdBlocker.isSafeHttpWebUrl("content://com.android.providers/1"))
    }

    @Test
    fun adGuardScriptIncludesWindowOpenBeaconAndTransparentOverlayProtection() {
        val guardJs = resolveAssetFile("ad_guard.js").readText()
        assertTrue(guardJs.contains("__mangaAdGuardApply"))
        assertTrue(guardJs.contains("window.open"))
        assertTrue(guardJs.contains("sendBeacon"))
        assertTrue(guardJs.contains("mangaOverlayNeutralized"))
        assertTrue(guardJs.contains("MutationObserver"))
        assertTrue(guardJs.contains("requestIdleCallback"))
        assertTrue(guardJs.contains("cleanPixivPromos"))
        assertTrue(guardJs.contains("ads-pixiv.net"))
    }

    @Test
    fun blocksPixivAndJapaneseAdNetworksWhilePreservingPixivArtworkImages() {
        val page = "https://www.pixiv.net/en/artworks/123456"
        val allow = emptySet<String>()

        assertTrue(engine.shouldBlockRequest("https://ads-pixiv.net/ad/banner.js", page, allow, WebResourceKind.SCRIPT))
        assertTrue(engine.shouldBlockRequest("https://pixon.ads-pixiv.net/show?zone=1", page, allow, WebResourceKind.XHR))
        assertTrue(engine.shouldBlockRequest("https://imp.pixiv.net/track", page, allow, WebResourceKind.IMAGE))
        assertTrue(engine.shouldBlockRequest("https://d.pixiv.org/widget/frame.html", page, allow, WebResourceKind.SUBDOCUMENT))
        assertTrue(engine.shouldBlockRequest("https://sp.i-mobile.co.jp/script/ad.js", page, allow, WebResourceKind.SCRIPT))
        assertTrue(engine.shouldBlockRequest("https://js1.nend.net/js/nendAdLoader.js", page, allow, WebResourceKind.SCRIPT))
        assertTrue(engine.shouldBlockRequest("https://cdn.fluct.jp/tag.js", page, allow, WebResourceKind.SCRIPT))

        // Genuine Pixiv manga/artwork CDN images must stay untouched
        assertFalse(engine.shouldBlockRequest("https://i.pximg.net/img-master/img/2026/12/05/123456_p0_master1200.jpg", page, allow, WebResourceKind.IMAGE))
    }

    @Test
    fun redirectGraceAllowsExplicitInitialPortalRedirectLikeWebtoonWhileBlockingAdDomains() {
        val allow = emptySet<String>()
        val t0 = 1_000_000L

        // Within 4000ms grace window after user submitted webtoon.com -> redirect to m.webtoons.com ALLOWED
        assertFalse(
            AdBlocker.isUnsolicitedCrossSiteRedirect(
                targetUrl = "https://m.webtoons.com/en/",
                currentPageUrl = "https://webtoon.com/",
                hasUserGesture = false,
                pageHasFinished = true,
                userExplicitNavHost = "webtoon.com",
                allowlist = allow,
                explicitNavOriginRegDomain = "webtoon.com",
                explicitNavTimestampMs = t0,
                nowMs = t0 + 800L
            )
        )

        // Even during grace window, redirecting to a known ad domain MUST stay BLOCKED
        assertTrue(
            AdBlocker.isUnsolicitedCrossSiteRedirect(
                targetUrl = "https://main.exoclick.com/pop",
                currentPageUrl = "https://webtoon.com/",
                hasUserGesture = false,
                pageHasFinished = true,
                userExplicitNavHost = "webtoon.com",
                allowlist = allow,
                explicitNavOriginRegDomain = "webtoon.com",
                explicitNavTimestampMs = t0,
                nowMs = t0 + 800L
            )
        )

        // Once grace window expires (> 4000ms), unsolicited cross-domain redirect is BLOCKED again
        assertTrue(
            AdBlocker.isUnsolicitedCrossSiteRedirect(
                targetUrl = "https://m.webtoons.com/en/",
                currentPageUrl = "https://webtoon.com/",
                hasUserGesture = false,
                pageHasFinished = true,
                userExplicitNavHost = "webtoon.com",
                allowlist = allow,
                explicitNavOriginRegDomain = "webtoon.com",
                explicitNavTimestampMs = t0,
                nowMs = t0 + 5000L
            )
        )
    }

    @Test
    fun extraCosmeticSelectorsPutDomainRulesFirstAheadOfGlobalEasyListRules() {
        val fakeRules = (1..260).map { "##.global-ad-$it" } + listOf(
            "pixiv.net##div[id^=\"adsdk--\"]",
            "pixiv.net##[data-gtm-recommend-ad]"
        )
        engine.loadRulesForTesting(fakeRules.asSequence())
        val selectors = engine.extraCosmeticSelectorsForHost("www.pixiv.net")
            .split(',')
            .map { it.trim() }

        assertTrue(selectors.contains("div[id^=\"adsdk--\"]"))
        assertTrue(selectors.contains("[data-gtm-recommend-ad]"))
        assertEquals("div[id^=\"adsdk--\"]", selectors[0])
        assertEquals("[data-gtm-recommend-ad]", selectors[1])
        assertEquals(222, selectors.size) // 2 domain rules + 220 capped global rules
    }

    @Test
    fun blocksAggregatorAdNetworksAndZoneImagesWhilePreservingComicCdns() {
        val page = "https://example-manga.net/g/555111/"
        val allow = emptySet<String>()

        assertTrue(engine.shouldBlockRequest("https://poweredby.jads.co/ad.js", page, allow, WebResourceKind.SCRIPT))
        assertTrue(engine.shouldBlockRequest("https://cdn.trafficjunky.net/banner/a.js", page, allow, WebResourceKind.SCRIPT))
        assertTrue(engine.shouldBlockRequest("https://syndication.realsrv.com/splash.php", page, allow, WebResourceKind.SUBDOCUMENT))
        assertTrue(engine.shouldBlockRequest("https://ad.pemsrv.com/zone.js", page, allow, WebResourceKind.SCRIPT))
        assertTrue(engine.shouldBlockRequest("https://ads.thirdparty-rotator.com/delivery/ck.php?zoneid=99", page, allow, WebResourceKind.IMAGE))

        assertFalse(engine.shouldBlockRequest("https://i.nhentai.net/galleries/123456/1.webp", page, allow, WebResourceKind.IMAGE))
    }

    @Test
    fun smartScrollAndAdGuardScriptsContainDuplicationAndCosmeticFixes() {
        val smartScroll = resolveAssetFile("smart_scroll.js").readText()
        assertTrue(smartScroll.contains("slot.dataset.slotLoaded"))
        assertTrue(smartScroll.contains("slot.dataset.nextTriggered"))
        assertTrue(smartScroll.contains("img.onload = null"))
        assertTrue(smartScroll.contains("flex-direction: column"))

        val bridgeJs = resolveAssetFile("manga_bridge.js").readText()
        assertTrue(bridgeJs.contains("mangaSetBottomClearance"))
        assertTrue(bridgeJs.contains("img.onload = null"))

        val guardJs = resolveAssetFile("ad_guard.js").readText()
        assertTrue(guardJs.contains("__manga_adblock_extra_style"))
        assertTrue(guardJs.contains("isValidCssSelector"))
        assertTrue(guardJs.contains("HTMLAnchorElement.prototype.click"))
        assertTrue(guardJs.contains("attachObserverIfReady"))
    }
}
