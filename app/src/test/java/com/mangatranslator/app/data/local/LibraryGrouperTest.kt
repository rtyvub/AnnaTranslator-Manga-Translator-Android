package com.mangatranslator.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryGrouperTest {

    private fun fakeEntity(
        id: Long,
        url: String,
        title: String,
        sessionGroup: String = "",
        pageOrder: Int = 0,
        ts: Long = id * 1000L
    ) = TranslationHistoryEntity(
        id = id,
        sourceUrl = url,
        sourceHash = "hash_$id",
        pageTitle = title,
        backendMode = "MOBILE_HYBRID",
        modelName = "gemini-3.8-flash",
        readingOrder = "RTL",
        regionCount = 3,
        regionsJson = "[]",
        originalImagePath = "/tmp/o_$id.png",
        inpaintedImagePath = "/tmp/i_$id.png",
        renderedImagePath = "/tmp/r_$id.png",
        detectMs = 100,
        ocrMs = 80,
        translateMs = 200,
        inpaintMs = 10,
        renderMs = 10,
        totalMs = 400,
        timestamp = ts,
        sessionGroup = sessionGroup,
        pageOrder = pageOrder
    )

    @Test
    fun `groups legacy web chapter pages in ascending page order without dropping entries`() {
        val p2 = fakeEntity(2, "https://example.com/ch1", "example.com (2)", pageOrder = 0, ts = 2000L)
        val p1 = fakeEntity(1, "https://example.com/ch1/", "example.com (1)", pageOrder = 0, ts = 1000L)
        val solo = fakeEntity(3, "local://image", "Imported Comic Page", ts = 5000L)

        val groups = LibraryGrouper.groupEntries(listOf(p2, p1, solo))
        assertEquals(2, groups.size)

        // Groups sorted newest-first; solo is newest
        assertEquals("Imported Comic Page", groups[0].title)
        assertEquals(1, groups[0].pages.size)

        val webGroup = groups[1]
        assertEquals("example.com", webGroup.title)
        assertEquals(listOf(1L, 2L), webGroup.pages.map { it.id })
    }

    @Test
    fun `cleans web and doc session group titles and filters unorganized gallery continue reading`() {
        val messyWeb = fakeEntity(
            id = 10,
            url = "https://mangadex.org/chapter/abc-123",
            title = "Chainsaw Man Ch 180 (1)",
            sessionGroup = "web:mangadex.org:https://mangadex.org/chapter/abc-123",
            ts = 10000L
        )
        val messyGallerySingle = fakeEntity(
            id = 11,
            url = "https://example.org/gallery/999/",
            title = "https://example.org/gallery/999/",
            sessionGroup = "web:example.org:https://example.org/gallery/999",
            ts = 11000L
        )
        val docPage = fakeEntity(
            id = 12,
            url = "doc://sess-1/0",
            title = "Solo Leveling (Page 1)",
            sessionGroup = "doc:sess-1:Solo Leveling Vol 1.cbz",
            ts = 9000L
        )

        val groups = LibraryGrouper.groupEntries(listOf(messyWeb, messyGallerySingle, docPage))
        val byKey = groups.associateBy { it.groupKey }

        assertEquals("Chainsaw Man Ch 180", byKey["session:web:mangadex.org:https://mangadex.org/chapter/abc-123"]?.title)
        assertEquals("Solo Leveling Vol 1.cbz", byKey["session:doc:sess-1:Solo Leveling Vol 1.cbz"]?.title)
        assertFalse(
            "Group title must not keep raw web:host:https:// prefix",
            byKey.values.any { it.title.contains("://") }
        )

        val continueList = LibraryGrouper.selectContinueReadingGroups(groups, limit = 4)
        assertTrue(continueList.any { it.title == "Solo Leveling Vol 1.cbz" })
        assertTrue(continueList.any { it.title == "Chainsaw Man Ch 180" })
        assertFalse(continueList.any { it.webUrl?.contains("/gallery/") == true && it.pages.size == 1 })
    }
}
