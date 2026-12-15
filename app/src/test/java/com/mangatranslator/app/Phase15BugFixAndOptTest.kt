package com.mangatranslator.app

import com.mangatranslator.app.data.document.ComicDocumentManager
import com.mangatranslator.app.data.export.ClipboardImageHelper
import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.TextType
import com.mangatranslator.app.imageprocessing.BubbleInpainter
import com.mangatranslator.app.imageprocessing.TypesettingLayoutPlanner
import com.mangatranslator.app.imageprocessing.WordTextMeasurer
import com.mangatranslator.app.webview.AdBlockEngine
import com.mangatranslator.app.webview.WebResourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase15BugFixAndOptTest {

    @Test
    fun `inpainter border analysis walks each edge independently without false top-bottom transitions`() {
        val white = 0xFFFFFFFF.toInt()
        val softShade = 0xFFAFAFAF.toInt() // 80 lum shift (> 52 threshold)
        // Top edge uniform bright, bottom edge uniform soft shade, sides ramp smoothly
        val topEdge = IntArray(17) { white }
        val bottomEdge = IntArray(17) { softShade }
        val leftEdge = IntArray(17) { idx ->
            val v = (255 - idx * 5).coerceIn(175, 255)
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val rightEdge = leftEdge.copyOf()

        val stats = BubbleInpainter.computeBorderStatsFromEdges(arrayOf(topEdge, bottomEdge, leftEdge, rightEdge))
        assertFalse(
            "Smooth top-to-bottom bubble shading must not be falsely flagged as complex screentone artwork",
            stats.isComplexArtwork
        )
    }

    @Test
    fun `inpainter flags genuinely high-frequency alternating artwork borders`() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val checkerboardEdge = IntArray(17) { idx -> if (idx % 2 == 0) black else white }

        val stats = BubbleInpainter.computeBorderStatsFromEdges(
            arrayOf(checkerboardEdge, checkerboardEdge, checkerboardEdge, checkerboardEdge)
        )
        assertTrue(stats.isComplexArtwork)
    }

    @Test
    fun `adblock prefix index matches substring tokens embedded inside longer path segments`() {
        val engine = AdBlockEngine()
        engine.loadRulesForTesting(
            sequenceOf(
                "adserver\$script",
                "popunder\$third-party"
            )
        )
        // Before disk load, diskLoaded flag remains false so AdBlocker reloads real lists instead of stopping early
        assertFalse(engine.hasLoadedFromDisk())

        val page = "https://reader-site.com/chapter/1"
        assertTrue(
            engine.shouldBlockRequest(
                "https://cdn.other.net/v2/myadserver123.js",
                page,
                emptySet(),
                WebResourceKind.SCRIPT
            )
        )
        assertTrue(
            engine.shouldBlockRequest(
                "https://cdn.other.net/assets/openpopunderbundle.js",
                page,
                emptySet(),
                WebResourceKind.SCRIPT
            )
        )
    }

    @Test
    fun `pixel budget preserves tall 800x8000 webtoon strips while safely downscaling 4k scans`() {
        // Tall webtoon strip (800 x 8000 = 6.4M px, width 800 <= 2200) -> untouched 1.0x scale
        assertNull(ClipboardImageHelper.computeSafeTargetDimensions(800, 8000))
        assertEquals(1, ClipboardImageHelper.computeSafeInSampleSize(800, 8000))

        // Huge 4000 x 6000 scan (24M px, short side 4000 > 2200) -> downscaled cleanly within cap
        val safeScan = ClipboardImageHelper.computeSafeTargetDimensions(4000, 6000)
        requireNotNull(safeScan)
        assertTrue(safeScan.first <= 2200)
        assertTrue(safeScan.first.toLong() * safeScan.second.toLong() <= ClipboardImageHelper.MAX_COMIC_PIXELS)
        assertEquals(2, ClipboardImageHelper.computeSafeInSampleSize(4000, 6000))

        // Thumbnail subsampling hits target cleanly (1600 / 4 = 400 vs 280 -> sample 4)
        assertEquals(4, ComicDocumentManager.calculateInSampleSize(1600, 1200, 280))
    }

    @Test
    fun `layout planner handles dense paragraphs and forced narrow splits cleanly with binary search`() {
        val simpleMeasurer = object : WordTextMeasurer {
            override fun measureWidth(text: String, textSizePx: Float, boldItalic: Boolean): Float =
                text.length * textSizePx * 0.56f

            override fun measureLineHeight(textSizePx: Float, lineSpacingMult: Float, boldItalic: Boolean): Float =
                textSizePx * 1.18f * lineSpacingMult
        }
        val planner = TypesettingLayoutPlanner(simpleMeasurer)

        val dense = DetectedRegion(
            id = 10,
            box2d = listOf(100, 100, 450, 480),
            originalText = "長文セリフ",
            englishTranslation = List(30) { "dialogue" }.joinToString(" "),
            textType = TextType.DIALOGUE
        )
        val narrowToken = DetectedRegion(
            id = 11,
            box2d = listOf(500, 100, 700, 145), // only 45px wide on 1000w page -> forces clean split
            originalText = "スーパー",
            englishTranslation = "SUPERCALIFRAGILISTIC",
            textType = TextType.DIALOGUE
        )

        val plans = planner.planPage(1000, 1000, listOf(dense, narrowToken))
        assertEquals(2, plans.size)
        val densePlan = plans.first { it.regionId == 10 }
        val narrowPlan = plans.first { it.regionId == 11 }
        assertTrue(densePlan.lines.size >= 3)
        assertTrue(narrowPlan.lines.size >= 2)
    }

    @Test
    fun `natural archive page comparator orders page2 before page10`() {
        val unsorted = listOf("ch1/page10.jpg", "ch1/page2.jpg", "ch1/page1.jpg")
        val sorted = unsorted.sortedWith(ComicDocumentManager::compareNaturalNames)
        assertEquals(listOf("ch1/page1.jpg", "ch1/page2.jpg", "ch1/page10.jpg"), sorted)
    }
}
