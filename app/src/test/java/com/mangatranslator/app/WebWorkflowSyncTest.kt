package com.mangatranslator.app

import com.mangatranslator.app.domain.model.ComicImageTarget
import com.mangatranslator.app.domain.model.DomSyncStatus
import com.mangatranslator.app.domain.model.OmnibarSearchEngine
import com.mangatranslator.app.domain.model.SmartScrollMode
import com.mangatranslator.app.domain.model.SourceImageState
import com.mangatranslator.app.domain.model.TranslatedOutputState
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.domain.model.TranslationInputState
import com.mangatranslator.app.ui.reader.ReaderViewModel
import com.mangatranslator.app.webview.DetectedWebImage
import com.mangatranslator.app.webview.WebChapterSessionFilter
import com.mangatranslator.app.webview.WebChapterSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WebWorkflowSyncTest {

    @Test
    fun threeImageStatesInvalidateStaleThumbnailOutputWhenHighResArrives() {
        // State 1: Initial thumbnail discovered on page
        val thumbTarget = ComicImageTarget(
            id = "manga_img_1",
            sourceState = SourceImageState(
                url = "https://example.com/ch1/thumb_01.jpg",
                candidateUrls = listOf(
                    "https://example.com/ch1/full_01.jpg",
                    "https://example.com/ch1/thumb_01.jpg"
                ),
                pageUrl = "https://example.com/ch1",
                width = 300,
                height = 420,
                isLikelyThumbnail = true,
                version = 1
            )
        )

        // State 2 & 3: Selected translation input & translated output recorded for version 1
        val translatedThumb = thumbTarget.copy(
            inputState = TranslationInputState(
                selectedUrl = "https://example.com/ch1/thumb_01.jpg",
                sourceVersion = 1,
                pixelWidth = 300,
                pixelHeight = 420,
                inputSha256 = "hash_v1"
            ),
            outputState = TranslatedOutputState(
                renderedDataUri = "data:image/png;base64,AAA",
                renderedFilePath = "/tmp/rendered_v1.png",
                historyId = 42L,
                sourceUrlUsed = "https://example.com/ch1/thumb_01.jpg",
                inputSha256 = "hash_v1",
                sourceVersion = 1,
                domSyncStatus = DomSyncStatus.PENDING
            )
        )
        assertTrue(translatedThumb.isTranslated)
        assertEquals(DomSyncStatus.PENDING, translatedThumb.outputState?.domSyncStatus)

        // When webpage upgrades the DOM slot to the full-res image (version 2),
        // stale v1 output must no longer count as valid translation for current source!
        val upgradedHighRes = translatedThumb.copy(
            sourceState = translatedThumb.sourceState.copy(
                url = "https://example.com/ch1/full_01.jpg",
                width = 1200,
                height = 1800,
                isLikelyThumbnail = false,
                version = 2
            )
        )
        assertFalse(upgradedHighRes.isTranslated)
        assertEquals("https://example.com/ch1/full_01.jpg", upgradedHighRes.originalSrc)
        assertEquals("hash_v1", upgradedHighRes.inputState?.inputSha256)
    }

    @Test
    fun mangaBridgeScriptSupportsCandidateRankingUpgradesAndDomReplacementStatus() {
        val bridgeFile = listOf(
            File("app/src/main/assets/manga_bridge.js"),
            File("src/main/assets/manga_bridge.js")
        ).firstOrNull { it.exists() }
        assertTrue("manga_bridge.js must exist", bridgeFile != null)
        val js = bridgeFile!!.readText()
        assertTrue(js.contains("collectCandidates"))
        assertTrue(js.contains("THUMBNAIL_PATTERN"))
        assertTrue(js.contains("HIGHRES_PATTERN"))
        assertTrue(js.contains("data-full-src"))
        assertTrue(js.contains("data-manga-orig-srcset"))
        assertTrue(js.contains("mangaTranslated"))
        assertTrue(js.contains("mangaIsCanvas"))
        assertTrue(js.contains("querySelectorAll(\"canvas\")"))
        assertTrue(js.contains("return \"OK\""))
        assertTrue(js.contains("return \"NOT_FOUND\""))
        assertTrue(js.contains("mangaResetChapterSession"))
        assertTrue(js.contains("onChapterSnapshot"))
        assertTrue(js.contains("EXCLUDED_ZONE_SELECTOR"))
        assertTrue(js.contains("isElementVisibleInDom"))
    }

    @Test
    fun chapterSessionFilterIsolatesChaptersPreservesOrderAndExcludesThumbnails() {
        val ch1Url = "https://example-manga.com/series-a/chapter-1?utm_source=home#top"
        val ch2Url = "https://example-manga.com/series-a/chapter-2"

        assertTrue(
            WebChapterSessionFilter.isSameChapterUrl(
                ch1Url,
                "https://www.example-manga.com/series-a/chapter-1/"
            )
        )
        assertFalse(WebChapterSessionFilter.isSameChapterUrl(ch1Url, ch2Url))

        // Out-of-order incoming pages + homepage thumbnail + wide ad banner inside Chapter 2
        val snap = WebChapterSnapshot(
            epoch = 2,
            pageUrl = ch2Url,
            images = listOf(
                DetectedWebImage(
                    id = "manga_img_2_3",
                    src = "https://cdn.example-manga.com/ch2/page_03.jpg",
                    pageUrl = ch2Url,
                    width = 900,
                    height = 1400,
                    orderIndex = 2,
                    pageEpoch = 2
                ),
                DetectedWebImage(
                    id = "thumb_sidebar",
                    src = "https://cdn.example-manga.com/thumbs/other_series_thumb.jpg",
                    pageUrl = ch2Url,
                    width = 200,
                    height = 280,
                    orderIndex = 99,
                    pageEpoch = 2,
                    isLikelyThumbnail = true
                ),
                DetectedWebImage(
                    id = "wide_banner",
                    src = "https://example-manga.com/promo_banner.png",
                    pageUrl = ch2Url,
                    width = 728,
                    height = 90,
                    orderIndex = 100,
                    pageEpoch = 2
                ),
                DetectedWebImage(
                    id = "manga_img_2_1",
                    src = "https://cdn.example-manga.com/ch2/page_01.jpg",
                    pageUrl = ch2Url,
                    width = 900,
                    height = 1400,
                    orderIndex = 0,
                    pageEpoch = 2
                ),
                DetectedWebImage(
                    id = "stale_ch1_page",
                    src = "https://cdn.example-manga.com/ch1/page_12.jpg",
                    pageUrl = ch1Url,
                    width = 900,
                    height = 1400,
                    orderIndex = 1,
                    pageEpoch = 1
                )
            )
        )

        val merged = WebChapterSessionFilter.reconcileChapterSnapshot(
            snapshot = snap,
            activeChapterUrl = ch2Url,
            highestEpochSeen = 2,
            existingTargets = emptyList(),
            currentSelectedIds = setOf("old_ch1_img")
        )
        assertTrue(merged.accepted)
        assertEquals(listOf("manga_img_2_1", "manga_img_2_3"), merged.targets.map { it.id })
        assertTrue("Stale selection IDs must be pruned", merged.prunedSelectionIds.isEmpty())

        // Delayed snapshot from Chapter 1 must be rejected cleanly
        val staleSnap = WebChapterSnapshot(
            epoch = 1,
            pageUrl = ch1Url,
            images = listOf(
                DetectedWebImage(
                    id = "manga_img_1_1",
                    src = "https://cdn.example-manga.com/ch1/page_01.jpg",
                    pageUrl = ch1Url,
                    width = 900,
                    height = 1400,
                    orderIndex = 0,
                    pageEpoch = 1
                )
            )
        )
        val rejected = WebChapterSessionFilter.reconcileChapterSnapshot(
            snapshot = staleSnap,
            activeChapterUrl = ch2Url,
            highestEpochSeen = 2,
            existingTargets = merged.targets,
            currentSelectedIds = emptySet()
        )
        assertFalse(rejected.accepted)
        assertEquals(2, rejected.targets.size)

        // Toggle 'All' selects only the current chapter's valid untranslated pages, then clears on second tap
        val selectAll = WebChapterSessionFilter.toggleSelectAllChapterIds(merged.targets, emptySet())
        assertEquals(setOf("manga_img_2_1", "manga_img_2_3"), selectAll)
        val clearAll = WebChapterSessionFilter.toggleSelectAllChapterIds(merged.targets, selectAll)
        assertTrue(clearAll.isEmpty())
    }

    @Test
    fun smartScrollDefaultsOffAndSupportsVerticalHorizontalAndGalleryStreams() {
        val defaultCfg = TranslationConfig()
        assertFalse(defaultCfg.smartScrollEnabled)
        assertEquals(SmartScrollMode.AUTO, defaultCfg.smartScrollMode)

        val smartJsFile = listOf(
            File("app/src/main/assets/smart_scroll.js"),
            File("src/main/assets/smart_scroll.js")
        ).firstOrNull { it.exists() }
        assertTrue("smart_scroll.js must exist", smartJsFile != null)
        val smartJs = smartJsFile!!.readText()
        assertTrue(smartJs.contains("mangaApplySmartScroll"))
        assertTrue(smartJs.contains("teardownSmartScroll"))
        assertTrue(smartJs.contains("layout-vertical"))
        assertTrue(smartJs.contains("layout-horizontal-rtl"))
        assertTrue(smartJs.contains("layout-horizontal-ltr"))
        assertTrue(smartJs.contains("FORMAT_FALLBACKS"))
        assertTrue(smartJs.contains("window.mangaRescan"))
    }

    @Test
    fun deriveSeriesKeyUnifiesWebtoonsAndSeriesSlugsWithoutCollapsingFlatChapterRoutes() {
        // Webtoons episodes of the same comic share one series key across mobile/desktop hosts
        val wtEp1 = WebChapterSessionFilter.deriveSeriesKey(
            "https://m.webtoons.com/en/sports/the-boxer/ep-1-the-genius/viewer?title_no=2027&episode_no=1"
        )
        val wtEp2 = WebChapterSessionFilter.deriveSeriesKey(
            "https://www.webtoons.com/en/sports/the-boxer/ep-2-champion/viewer?title_no=2027&episode_no=2"
        )
        assertEquals("webseries:webtoons.com:title_no=2027", wtEp1)
        assertEquals(wtEp1, wtEp2)

        // Slug-based comic sites share one series key across chapter URLs
        val slugCh1 = WebChapterSessionFilter.deriveSeriesKey("https://example.org/manga/solo-leveling/chapter-1")
        val slugCh42 = WebChapterSessionFilter.deriveSeriesKey("https://example.org/manga/solo-leveling/ep-42-awakening")
        assertEquals("webseries:example.org:/manga/solo-leveling", slugCh1)
        assertEquals(slugCh1, slugCh42)

        // Flat UUID or bare-ID chapter URLs must NEVER collapse to bare host or generic /chapter /read routes
        val uuidChA = WebChapterSessionFilter.deriveSeriesKey(
            "https://mangadex.org/chapter/f47ac10b-58cc-4372-a567-0e02b2c3d479"
        )
        val uuidChB = WebChapterSessionFilter.deriveSeriesKey(
            "https://mangadex.org/chapter/11111111-2222-3333-4444-555555555555/3"
        )
        assertNotEquals(uuidChA, uuidChB)
        assertTrue(uuidChA.contains("f47ac10b-58cc-4372-a567-0e02b2c3d479"))
        assertTrue(uuidChB.contains("11111111-2222-3333-4444-555555555555"))

        val readChA = WebChapterSessionFilter.deriveSeriesKey("https://reader.example.net/read/101")
        val readChB = WebChapterSessionFilter.deriveSeriesKey("https://reader.example.net/read/202")
        assertNotEquals(readChA, readChB)
        assertTrue(readChA.startsWith("webchapter:"))
    }

    @Test
    fun omnibarResolverRoutesPlainQueriesToSearchEngineAndPreservesDomainsAndRejectsUnsafeSchemes() {
        assertEquals(
            "https://www.google.com/search?q=one+piece+manga",
            ReaderViewModel.resolveNavigationTarget("one piece manga", OmnibarSearchEngine.GOOGLE)
        )
        assertEquals(
            "https://duckduckgo.com/?q=solo+leveling",
            ReaderViewModel.resolveNavigationTarget("solo leveling", OmnibarSearchEngine.DUCKDUCKGO)
        )
        assertEquals(
            "https://pixiv.net",
            ReaderViewModel.resolveNavigationTarget("pixiv.net", OmnibarSearchEngine.GOOGLE)
        )
        assertEquals(
            "https://www.webtoons.com/en/fantasy",
            ReaderViewModel.resolveNavigationTarget("https://www.webtoons.com/en/fantasy", OmnibarSearchEngine.GOOGLE)
        )
        assertEquals(null, ReaderViewModel.resolveNavigationTarget("file:///etc/passwd", OmnibarSearchEngine.GOOGLE))
        assertEquals(null, ReaderViewModel.resolveNavigationTarget("javascript:alert(1)", OmnibarSearchEngine.GOOGLE))
    }
}
