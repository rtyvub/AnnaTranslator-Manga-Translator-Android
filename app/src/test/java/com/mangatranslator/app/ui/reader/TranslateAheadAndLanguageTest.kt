package com.mangatranslator.app.ui.reader

import com.mangatranslator.app.data.document.ComicDocumentPageInfo
import com.mangatranslator.app.data.document.DocumentPageLanguageOutput
import com.mangatranslator.app.domain.model.ComicImageTarget
import com.mangatranslator.app.domain.model.SourceImageState
import com.mangatranslator.app.domain.model.TranslatedOutputState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslateAheadAndLanguageTest {

    @Test
    fun `document ahead buffer stays strictly ahead and caps at two pages`() {
        assertEquals(2, TranslateAheadQueue.MAX_BUFFER_AHEAD)

        // Zero-based index 11 is page 12; next two untranslated pages are indices 12 and 13 (pages 13 and 14)
        val initial = TranslateAheadQueue.planDocumentAhead(
            currentPageIndex = 11,
            totalPages = 20,
            isTranslatedForTarget = { false }
        )
        assertEquals(listOf(12, 13), initial)

        // Skip already-translated page 13 (index 12) and queue 14 and 15 (indices 13 and 14)
        val skippingTranslated = TranslateAheadQueue.planDocumentAhead(
            currentPageIndex = 11,
            totalPages = 20,
            isTranslatedForTarget = { idx -> idx == 12 }
        )
        assertEquals(listOf(13, 14), skippingTranslated)

        // Never queue earlier or current pages even if they are untranslated, and skip failed indices
        val skippingFailed = TranslateAheadQueue.planDocumentAhead(
            currentPageIndex = 11,
            totalPages = 20,
            isTranslatedForTarget = { idx -> idx < 11 },
            failedOrSkipped = setOf(12, 14)
        )
        assertEquals(listOf(13, 15), skippingFailed)

        assertEquals(
            listOf(19),
            TranslateAheadQueue.planDocumentAhead(
                currentPageIndex = 18,
                totalPages = 20,
                isTranslatedForTarget = { false }
            )
        )
        assertEquals(
            emptyList<Int>(),
            TranslateAheadQueue.planDocumentAhead(
                currentPageIndex = 19,
                totalPages = 20,
                isTranslatedForTarget = { false }
            )
        )
        assertEquals(
            emptyList<Int>(),
            TranslateAheadQueue.planDocumentAhead(
                currentPageIndex = -1,
                totalPages = 20,
                isTranslatedForTarget = { false }
            )
        )
        assertEquals(
            emptyList<Int>(),
            TranslateAheadQueue.planDocumentAhead(
                currentPageIndex = 0,
                totalPages = 0,
                isTranslatedForTarget = { false }
            )
        )
    }

    @Test
    fun `web ahead buffer waits for known viewport id and handles lazy growth`() {
        val ordered = listOf("p1", "p2", "p3", "p4", "p5", "p6")

        assertEquals(
            emptyList<String>(),
            TranslateAheadQueue.planWebAhead(
                currentImageId = null,
                orderedIds = ordered,
                isTranslatedForTarget = { false }
            )
        )
        assertEquals(
            emptyList<String>(),
            TranslateAheadQueue.planWebAhead(
                currentImageId = "unknown",
                orderedIds = ordered,
                isTranslatedForTarget = { false }
            )
        )

        val planned = TranslateAheadQueue.planWebAhead(
            currentImageId = "p2",
            orderedIds = ordered,
            isTranslatedForTarget = { it == "p3" },
            failedOrSkipped = setOf("p4")
        )
        assertEquals(listOf("p5", "p6"), planned)

        // Duplicate entries in detected list never consume both ahead slots
        val deduped = TranslateAheadQueue.planWebAhead(
            currentImageId = "p1",
            orderedIds = listOf("p1", "p2", "p2", "p3", "p4"),
            isTranslatedForTarget = { false }
        )
        assertEquals(listOf("p2", "p3"), deduped)

        // Lazy-loading growth from 2 items to 4 items queues the newly appended pages
        assertEquals(
            emptyList<String>(),
            TranslateAheadQueue.planWebAhead("p2", listOf("p1", "p2"), isTranslatedForTarget = { false })
        )
        assertEquals(
            listOf("p3", "p4"),
            TranslateAheadQueue.planWebAhead("p2", listOf("p1", "p2", "p3", "p4"), isTranslatedForTarget = { false })
        )
    }

    @Test
    fun `ahead session stamp invalidates when token scope or target language changes`() {
        val base = AheadSessionStamp(token = 7L, scopeKey = "doc:sess-1", targetLanguage = "Indonesian")
        assertTrue(base.isStillValid(AheadSessionStamp(7L, "doc:sess-1", "Indonesian")))
        assertFalse(base.isStillValid(AheadSessionStamp(8L, "doc:sess-1", "Indonesian")))
        assertFalse(base.isStillValid(AheadSessionStamp(7L, "doc:sess-2", "Indonesian")))
        assertFalse(base.isStillValid(AheadSessionStamp(7L, "doc:sess-1", "Arabic")))
    }

    @Test
    fun `image and document models isolate outputs strictly per target language`() {
        val arabic = TranslatedOutputState(
            renderedDataUri = "data:image/png;base64,AR",
            sourceVersion = 2,
            targetLanguage = "Arabic"
        )
        val turkish = TranslatedOutputState(
            renderedDataUri = "data:image/png;base64,TR",
            sourceVersion = 2,
            targetLanguage = "Turkish"
        )
        val legacy = TranslatedOutputState(
            renderedDataUri = "data:image/png;base64,OLD",
            sourceVersion = 2,
            targetLanguage = ""
        )
        val staleIndonesian = TranslatedOutputState(
            renderedDataUri = "data:image/png;base64,ID_STALE",
            sourceVersion = 1,
            targetLanguage = "Indonesian"
        )

        val target = ComicImageTarget(
            id = "img-1",
            sourceState = SourceImageState(url = "https://example.com/1.png", version = 2),
            outputState = arabic,
            translationsByLanguage = mapOf(
                "Arabic" to arabic,
                "Turkish" to turkish,
                "" to legacy,
                "Indonesian" to staleIndonesian
            )
        )

        assertEquals(arabic, target.outputForLanguage("Arabic"))
        assertEquals(turkish, target.outputForLanguage("Turkish"))
        assertNull(target.outputForLanguage("Korean"))
        assertNull(target.outputForLanguage("Indonesian"))
        assertNull(target.outputForLanguage(""))
        assertNotNull(target.legacyOutput())
        assertEquals(legacy, target.legacyOutput())

        val docPage = ComicDocumentPageInfo(
            pageIndex = 0,
            label = "Page 1",
            width = 800,
            height = 1200,
            translationsByLanguage = mapOf(
                "Arabic" to DocumentPageLanguageOutput("Arabic", historyId = 10L, renderedImagePath = "/tmp/ar.png"),
                "Turkish" to DocumentPageLanguageOutput("Turkish", historyId = 11L, renderedImagePath = "/tmp/tr.png")
            )
        )
        assertEquals(10L, docPage.outputForLanguage("Arabic")?.historyId)
        assertEquals(11L, docPage.outputForLanguage("Turkish")?.historyId)
        assertNull(docPage.outputForLanguage("Indonesian"))
        assertNull(docPage.outputForLanguage(""))
    }
}
