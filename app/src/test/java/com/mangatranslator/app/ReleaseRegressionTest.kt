package com.mangatranslator.app

import com.mangatranslator.app.data.local.LibraryGrouper
import com.mangatranslator.app.data.repository.translationSignature
import com.mangatranslator.app.domain.model.ComicImageTarget
import com.mangatranslator.app.domain.model.ReadingDirectionMode
import com.mangatranslator.app.domain.model.SourceImageState
import com.mangatranslator.app.domain.model.TranslatedOutputState
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.webview.MangaJsBridge
import com.mangatranslator.app.webview.WebChapterSessionFilter
import org.junit.Assert.*
import org.junit.Test

class ReleaseRegressionTest {
    @Test fun pageCacheSeparatesContextsButIgnoresSecretsAndDisplaySettings() {
        val config = TranslationConfig(targetLanguage = "Turkish")
        fun key(c: TranslationConfig = config, chapter: String = "one", cast: String = "a", lines: List<String> = listOf("b")) =
            translationSignature(c, chapter, "series", 1, lines, cast)
        assertEquals(key(), key(config.copy(apiKey = "ignored", apiKeys = mapOf(config.provider to "other"), smartScrollEnabled = true)))
        assertNotEquals(key(), key(config.copy(targetLanguage = "English")))
        assertNotEquals(key(), key(config.copy(readingDirectionMode = ReadingDirectionMode.MANGA_RTL)))
        assertNotEquals(key(), key(config.copy(storyContextHint = "private")))
        assertFalse(key(config.copy(storyContextHint = "private")).contains("private"))
        assertNotEquals(key(), key(chapter = "two"))
        assertNotEquals(key(), key(cast = "c"))
        assertNotEquals(key(lines = listOf("a", "bc")), key(lines = listOf("ab", "c")))
    }

    @Test fun persistedWebImageCanDropBase64AndStillTracksSourceChanges() {
        val source = SourceImageState("https://reader.example/page.png")
        val page = ComicImageTarget("a", source, outputState = TranslatedOutputState("", renderedFilePath = "page.png"))
        assertTrue(page.isTranslated)
        assertFalse(page.copy(sourceState = source.copy(version = 2)).isTranslated)
        assertFalse(page.copy(outputState = TranslatedOutputState("")).isTranslated)
    }

    @Test fun chapterRoutesRemainDistinctButOrdinaryAnchorsDoNot() {
        val url = "https://reader.example/Series"
        val one = "$url#/A"
        val two = "$url#/a"
        assertNotEquals(LibraryGrouper.normalizeWebChapterUrl(one), LibraryGrouper.normalizeWebChapterUrl(two))
        assertNotEquals(WebChapterSessionFilter.canonicalChapterUrl(one), WebChapterSessionFilter.canonicalChapterUrl(two))
        assertEquals(url, LibraryGrouper.normalizeWebChapterUrl("$url#top"))
    }

    @Test fun bridgeRejectsOutOfOrderChunksAndRecovers() {
        var errors = 0
        val epochs = mutableListOf<Int>()
        val bridge = MangaJsBridge(onChapterSnapshotReceived = { epochs.add(it.epoch) }, onOversize = { errors++ })
        bridge.onSnapshotChunk(1, 2, "}")
        bridge.onSnapshotChunk(0, 17, "too many")
        bridge.onSnapshotChunk(0, 2, """{"epoch":""")
        assertTrue(epochs.isEmpty())
        bridge.onSnapshotChunk(1, 2, """7,"images":[]}""")
        assertEquals(listOf(7), epochs)
        assertEquals(2, errors)
    }
}
