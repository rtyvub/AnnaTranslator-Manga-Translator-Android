package com.mangatranslator.app.webview

import android.webkit.JavascriptInterface
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

class MangaJsBridge(
    private val onImagesFound: (List<DetectedWebImage>) -> Unit = {},
    private val onChapterSnapshotReceived: (WebChapterSnapshot) -> Unit = {},
    private val onOversize: () -> Unit = {}
) {
    private val json = Json { ignoreUnknownKeys = true }

    private var chunks = StringBuilder()
    private var expected = 0
    private var total = 0

    @JavascriptInterface
    fun onSnapshotTooLarge() = onOversize()

    @Synchronized
    @JavascriptInterface
    fun onSnapshotChunk(index: Int, count: Int, text: String) {
        if (index == 0) {
            expected = 0
            total = count
            chunks = StringBuilder()
        }
        if (index != expected || count != total || count !in 1..16 || text.length > 512_000 ||
            chunks.length + text.length > MAX_BRIDGE_JSON_CHARS) {
            chunks = StringBuilder()
            total = 0
            onOversize()
            return
        }
        chunks.append(text)
        expected++
        if (expected == count) {
            val snapshot = chunks.toString()
            chunks = StringBuilder()
            total = 0
            onChapterSnapshot(snapshot)
        }
    }

    @JavascriptInterface
    fun onChapterSnapshot(jsonString: String) {
        if (jsonString.length > MAX_BRIDGE_JSON_CHARS) return onOversize()
        try {
            val snapshot = json.decodeFromString<WebChapterSnapshot>(jsonString)
            onChapterSnapshotReceived(snapshot)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    @JavascriptInterface
    fun onImagesDetected(jsonString: String) {
        if (jsonString.length > MAX_BRIDGE_JSON_CHARS) return onOversize()
        try {
            val list = json.decodeFromString<List<DetectedWebImage>>(jsonString)
            onImagesFound(list)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    companion object {
        private const val MAX_BRIDGE_JSON_CHARS = 8_000_000
    }
}

@Serializable
data class WebChapterSnapshot(
    val epoch: Int = 1,
    val pageUrl: String = "",
    val reset: Boolean = false,
    val images: List<DetectedWebImage> = emptyList()
)

@Serializable
data class DetectedWebImage(
    val id: String,
    val src: String,
    val candidates: List<String> = emptyList(),
    val pageUrl: String = "",
    val width: Int,
    val height: Int,
    val pageY: Int = 0,
    val orderIndex: Int = 0,
    val pageEpoch: Int = 1,
    val alt: String = "",
    val isLikelyThumbnail: Boolean = false
)
