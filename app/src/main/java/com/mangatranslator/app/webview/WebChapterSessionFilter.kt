package com.mangatranslator.app.webview

import com.mangatranslator.app.domain.model.ComicImageTarget
import com.mangatranslator.app.domain.model.SourceImageState
import java.net.URI

/**
 * Pure chapter isolation, reading-order preservation, and snapshot reconciliation helper
 * ensuring comic pages from different chapters, comics, or homepage previews never mix.
 */
object WebChapterSessionFilter {

    private val TRACKING_QUERY_PARAMS = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
        "fbclid", "gclid", "mc_cid", "mc_eid"
    )

    private val CHAPTER_TAIL_PATTERNS = listOf(
        Regex("^viewer$", RegexOption.IGNORE_CASE),
        Regex("^read$", RegexOption.IGNORE_CASE),
        Regex("^index(\\.html?)?$", RegexOption.IGNORE_CASE),
        Regex("^(ch|chap|chapter|ep|episode)[-_.]?\\d+([-_.].*)?$", RegexOption.IGNORE_CASE),
        Regex("^(vol|volume|part|pt)[-_.]?\\d+([._-]\\d+)*$", RegexOption.IGNORE_CASE),
        Regex("^\\d+([._-]\\d+)*$")
    )

    private val GENERIC_NAMESPACE_SEGMENTS = setOf(
        "en", "ja", "jp", "ko", "kr", "zh", "cn", "es", "fr", "de", "id",
        "manga", "manhwa", "manhua", "comic", "comics", "webtoon", "webtoons",
        "series", "title", "titles", "work", "works", "book", "books",
        "chapter", "chapters", "ch", "ep", "episode", "episodes",
        "read", "reader", "view", "viewer", "watch", "g", "v", "page", "pages"
    )

    private val CHAPTER_ONLY_PREFIX_SEGMENTS = setOf(
        "chapter", "chapters", "ch", "ep", "episode", "episodes",
        "read", "reader", "view", "viewer"
    )

    private val LANGUAGE_PREFIX_SEGMENTS = setOf("en", "ja", "jp", "ko", "kr", "zh", "cn", "es", "fr", "de", "id")

    private val NON_COMIC_URL_HINT = Regex(
        "(/thumbs?/|/thumbnail/|_thumb|-thumb|thumbnail|/small/|/mini/|/covers?/|avatar|favicon|logo\\.)",
        RegexOption.IGNORE_CASE
    )

    fun canonicalChapterUrl(rawUrl: String?): String {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isBlank()) return ""
        return try {
            val uri = URI(trimmed)
            val scheme = (uri.scheme ?: "https").lowercase()
            val host = uri.host?.lowercase()?.removePrefix("www.") ?: ""
            val portPart = if (uri.port > 0 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
            val path = (uri.rawPath ?: "").trimEnd('/')
            val filteredQuery = uri.rawQuery
                ?.split('&')
                ?.filter { param ->
                    val key = param.substringBefore('=').lowercase()
                    key.isNotBlank() && key !in TRACKING_QUERY_PARAMS
                }
                ?.joinToString("&")
                ?.takeIf { it.isNotBlank() }
            val frag = uri.rawFragment?.takeIf { it.startsWith("/") }
            buildString {
                append(scheme).append("://").append(host).append(portPart).append(path)
                if (filteredQuery != null) append('?').append(filteredQuery)
                if (frag != null) append('#').append(frag)
            }
        } catch (_: Exception) {
            trimmed.substringBefore('#').trimEnd('/').lowercase()
        }
    }

    fun isSameChapterUrl(urlA: String?, urlB: String?): Boolean {
        val normA = canonicalChapterUrl(urlA)
        val normB = canonicalChapterUrl(urlB)
        return normA.isNotBlank() && normB.isNotBlank() && normA == normB
    }

    /**
     * Derives a stable series-level key so auto-extracted Cast & Gender memory follows
     * a reader across chapters/episodes of the same series, while never collapsing flat
     * chapter-ID routes (e.g. `/chapter/<uuid>`) down to a shared domain or `/chapter`.
     */
    fun deriveSeriesKey(rawUrl: String?): String {
        val canon = canonicalChapterUrl(rawUrl)
        if (canon.isBlank()) return ""
        return try {
            val uri = URI(canon)
            val rawHost = uri.host?.lowercase()?.removePrefix("www.").orEmpty()
            if (rawHost.isBlank()) return "webchapter:$canon"

            val queryMap = uri.rawQuery
                ?.split('&')
                ?.mapNotNull { param ->
                    val idx = param.indexOf('=')
                    if (idx <= 0) null
                    else param.substring(0, idx).lowercase() to param.substring(idx + 1)
                }?.toMap().orEmpty()

            // Webtoons: key cleanly by host + title_no (ignore episode_no and /ep-slug/viewer tail)
            if (rawHost == "webtoons.com" || rawHost.endsWith(".webtoons.com")) {
                val canonicalHost = if (rawHost.startsWith("m.")) "webtoons.com" else rawHost
                val titleNo = queryMap["title_no"]?.trim().orEmpty()
                if (titleNo.isNotBlank()) {
                    return "webseries:$canonicalHost:title_no=$titleNo"
                }
            }

            // Explicit series-level query params on other readers
            val explicitSeriesParam = listOf("title_no", "series_id", "manga_id", "comic_id", "work_id")
                .firstNotNullOfOrNull { k -> queryMap[k]?.trim()?.takeIf { it.isNotBlank() }?.let { k to it } }
            if (explicitSeriesParam != null) {
                return "webseries:$rawHost:${explicitSeriesParam.first}=${explicitSeriesParam.second}"
            }

            val segments = (uri.rawPath ?: "").split('/').filter { it.isNotBlank() }
            if (segments.isEmpty()) return "webchapter:$canon"

            val trimmed = segments.toMutableList()
            while (trimmed.size > 1 && CHAPTER_TAIL_PATTERNS.any { it.matches(trimmed.last()) }) {
                trimmed.removeAt(trimmed.lastIndex)
            }

            val lastIsGenericChapterContainer = trimmed.last().lowercase() in CHAPTER_ONLY_PREFIX_SEGMENTS
            val isFlatChapterRoute = trimmed.size == 2 &&
                trimmed[0].lowercase() in CHAPTER_ONLY_PREFIX_SEGMENTS
            val isLocalizedFlatChapterRoute = trimmed.size == 3 &&
                trimmed[0].lowercase() in LANGUAGE_PREFIX_SEGMENTS &&
                trimmed[1].lowercase() in CHAPTER_ONLY_PREFIX_SEGMENTS
            val hasRealSeriesSlug = trimmed.any { it.lowercase() !in GENERIC_NAMESPACE_SEGMENTS }

            if (!hasRealSeriesSlug || lastIsGenericChapterContainer || isFlatChapterRoute || isLocalizedFlatChapterRoute) {
                val chapterBase = if (isFlatChapterRoute || isLocalizedFlatChapterRoute) {
                    "/${trimmed.joinToString("/") { it.lowercase() }}"
                } else {
                    (uri.rawPath ?: "").trimEnd('/').ifBlank { "/" }
                }
                val q = uri.rawQuery?.takeIf { it.isNotBlank() }?.let { "?$it" }.orEmpty()
                return "webchapter:$rawHost$chapterBase$q"
            }

            "webseries:$rawHost:/${trimmed.joinToString("/") { it.lowercase() }}"
        } catch (_: Exception) {
            "webchapter:$canon"
        }
    }

    fun isValidChapterComicCandidate(img: DetectedWebImage): Boolean {
        if (img.src.isBlank()) return false
        val w = img.width
        val h = img.height
        if (w > 0 && h > 0) {
            if (w < 260 || h < 220) return false
            if (w.toFloat() / h.toFloat() > 3.2f && h < 300) return false
        }
        if (img.src.startsWith("data:image/")) return true
        val bestLooksThumb = NON_COMIC_URL_HINT.containsMatchIn(img.src) || img.isLikelyThumbnail
        val hasHighResAlt = img.candidates.any { cand -> !NON_COMIC_URL_HINT.containsMatchIn(cand) }
        if (bestLooksThumb && !hasHighResAlt && w > 0 && w < 460) {
            return false
        }
        return true
    }

    data class SnapshotMergeResult(
        val targets: List<ComicImageTarget>,
        val prunedSelectionIds: Set<String>,
        val accepted: Boolean
    )

    /**
     * Reconciles an incoming chapter snapshot strictly against the active chapter URL and epoch.
     * Drops snapshots from prior comics/chapters, deduplicates by image ID / source URL, preserves
     * completed translations only when the source image and version match, and enforces reading order.
     */
    fun reconcileChapterSnapshot(
        snapshot: WebChapterSnapshot,
        activeChapterUrl: String?,
        highestEpochSeen: Int,
        existingTargets: List<ComicImageTarget>,
        currentSelectedIds: Set<String>
    ): SnapshotMergeResult {
        val activeCanon = canonicalChapterUrl(activeChapterUrl)
        val incomingCanon = canonicalChapterUrl(snapshot.pageUrl)
        if (activeCanon.isNotBlank() && incomingCanon.isNotBlank() && activeCanon != incomingCanon) {
            return SnapshotMergeResult(existingTargets, currentSelectedIds, accepted = false)
        }
        if (snapshot.epoch < highestEpochSeen) {
            return SnapshotMergeResult(existingTargets, currentSelectedIds, accepted = false)
        }
        if (snapshot.reset) {
            return SnapshotMergeResult(emptyList(), emptySet(), accepted = true)
        }

        val existingById = existingTargets.associateBy { it.id }
        val existingBySrc = existingTargets.associateBy { it.originalSrc }
        val seenSrcs = HashSet<String>()
        val reconciled = mutableListOf<ComicImageTarget>()

        val validSorted = snapshot.images
            .asSequence()
            .filter { item ->
                val itemCanon = canonicalChapterUrl(item.pageUrl.ifBlank { snapshot.pageUrl })
                (activeCanon.isBlank() || itemCanon.isBlank() || itemCanon == activeCanon) &&
                    isValidChapterComicCandidate(item)
            }
            .sortedWith(compareBy<DetectedWebImage> { it.orderIndex }.thenBy { it.pageY })
            .toList()

        for (incoming in validSorted) {
            if (!seenSrcs.add(incoming.src)) continue
            val prev = existingById[incoming.id] ?: existingBySrc[incoming.src]
            val cands = incoming.candidates.ifEmpty { listOf(incoming.src) }
            if (prev == null) {
                reconciled.add(
                    ComicImageTarget(
                        id = incoming.id,
                        sourceState = SourceImageState(
                            url = incoming.src,
                            candidateUrls = cands,
                            pageUrl = incoming.pageUrl.ifBlank { snapshot.pageUrl },
                            width = incoming.width,
                            height = incoming.height,
                            orderIndex = incoming.orderIndex,
                            pageEpoch = incoming.pageEpoch,
                            isLikelyThumbnail = incoming.isLikelyThumbnail,
                            version = 1
                        )
                    )
                )
            } else {
                val pSrc = prev.sourceState
                val prevArea = pSrc.width.toLong() * pSrc.height.toLong()
                val newArea = incoming.width.toLong() * incoming.height.toLong()
                val srcChanged = incoming.src != pSrc.url
                val resolutionUpgraded = newArea > prevArea * 1.25 && incoming.width >= 400
                val nextVersion = if (srcChanged || resolutionUpgraded) pSrc.version + 1 else pSrc.version

                reconciled.add(
                    prev.copy(
                        id = incoming.id,
                        sourceState = pSrc.copy(
                            url = incoming.src,
                            candidateUrls = cands,
                            pageUrl = incoming.pageUrl.ifBlank { pSrc.pageUrl },
                            width = maxOf(incoming.width, pSrc.width),
                            height = maxOf(incoming.height, pSrc.height),
                            orderIndex = incoming.orderIndex,
                            pageEpoch = incoming.pageEpoch,
                            isLikelyThumbnail = incoming.isLikelyThumbnail,
                            version = nextVersion
                        )
                    )
                )
            }
        }

        val validUntranslatedIds = reconciled.filter { !it.isTranslated }.map { it.id }.toSet()
        val prunedSelection = currentSelectedIds.intersect(validUntranslatedIds)
        return SnapshotMergeResult(
            targets = reconciled,
            prunedSelectionIds = prunedSelection,
            accepted = true
        )
    }

    fun validUntranslatedChapterIds(targets: List<ComicImageTarget>): List<String> {
        return targets
            .asSequence()
            .filter { !it.isTranslated && (!it.sourceState.isLikelyThumbnail || it.sourceState.width >= 460) }
            .sortedWith(compareBy<ComicImageTarget> { it.sourceState.orderIndex }.thenBy { it.id })
            .map { it.id }
            .toList()
    }

    fun toggleSelectAllChapterIds(
        targets: List<ComicImageTarget>,
        currentSelectedIds: Set<String>
    ): Set<String> {
        val allIds = validUntranslatedChapterIds(targets).toSet()
        if (allIds.isEmpty()) return emptySet()
        return if (currentSelectedIds.containsAll(allIds) && currentSelectedIds.intersect(allIds).size == allIds.size) {
            emptySet()
        } else {
            allIds
        }
    }
}
