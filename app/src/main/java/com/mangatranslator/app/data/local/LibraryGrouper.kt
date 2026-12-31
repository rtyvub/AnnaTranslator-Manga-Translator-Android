package com.mangatranslator.app.data.local

/**
 * Represents a logical chapter or translation session folder inside the Library gallery.
 */
data class LibrarySeriesGroup(
    val groupKey: String,
    val title: String,
    val webUrl: String?,
    val isWebChapter: Boolean,
    val pages: List<TranslationHistoryEntity>,
    val latestTimestamp: Long
)

/**
 * Organizes existing legacy translation history rows AND explicitly tagged session rows
 * into coherent manga chapters/collections without dropping or altering older data.
 */
object LibraryGrouper {

    fun groupEntries(items: List<TranslationHistoryEntity>): List<LibrarySeriesGroup> {
        if (items.isEmpty()) return emptyList()

        // Keep all language versions of the same page intact inside pages; never deduplicate by page key or hash.
        val grouped = items.groupBy { resolveGroupKey(it) }
        return grouped.map { (key, entries) ->
            val orderedPages = entries.sortedWith(
                compareBy<TranslationHistoryEntity> { if (it.pageOrder > 0) it.pageOrder else Int.MAX_VALUE }
                    .thenBy { extractNumericSuffix(it.pageTitle) ?: Int.MAX_VALUE }
                    .thenBy { it.timestamp }
                    .thenBy { it.id }
            )
            val representative = orderedPages.lastOrNull() ?: entries.first()
            val isWeb = representative.sourceUrl.startsWith("http")
            val displayTitle = deriveGroupDisplayTitle(entries, representative)
            LibrarySeriesGroup(
                groupKey = key,
                title = displayTitle,
                webUrl = representative.sourceUrl.takeIf { it.startsWith("http") },
                isWebChapter = isWeb,
                pages = orderedPages,
                latestTimestamp = entries.maxOf { it.timestamp }
            )
        }.sortedByDescending { it.latestTimestamp }
    }

    /**
     * Returns distinct targetLanguage values present in the group, preserving "" for legacy unknown rows.
     */
    fun availableLanguages(group: LibrarySeriesGroup): List<String> =
        group.pages.map { it.targetLanguage }.distinct()

    internal fun resolveGroupKey(entity: TranslationHistoryEntity): String {
        if (entity.sessionGroup.isNotBlank()) return "session:${entity.sessionGroup}"
        val url = entity.sourceUrl.trim()
        return when {
            url.startsWith("http") -> "web:${normalizeWebChapterUrl(url)}"
            url.startsWith("local://") -> {
                val baseTitle = stripTrailingPageNumber(entity.pageTitle)
                if (baseTitle.isNotBlank() && baseTitle != "Local Comic Page" && baseTitle != "Imported Comic Page") {
                    "local:$baseTitle"
                } else {
                    "local:imported"
                }
            }
            else -> "misc:${entity.pageTitle.ifBlank { entity.id.toString() }}"
        }
    }

    private fun deriveGroupDisplayTitle(
        entries: List<TranslationHistoryEntity>,
        representative: TranslationHistoryEntity
    ): String {
        val rawGroup = representative.sessionGroup.trim()
        val cleanPageTitle = stripTrailingPageNumber(representative.pageTitle.trim())
            .takeIf { isCleanReadableTitle(it) }

        if (rawGroup.startsWith("web:")) {
            if (cleanPageTitle != null &&
                !cleanPageTitle.equals("Web Comic", ignoreCase = true) &&
                !cleanPageTitle.equals("Comic Page", ignoreCase = true)
            ) {
                return cleanPageTitle
            }
            val withoutPrefix = rawGroup.removePrefix("web:")
            val host = withoutPrefix.substringBefore(":").removePrefix("www.").trim()
            val urlPart = withoutPrefix.substringAfter(":", "").trim()
            val slugTitle = extractReadableSlugFromUrl(urlPart)
            return when {
                host.isNotBlank() && slugTitle.isNotBlank() -> "$host · $slugTitle"
                slugTitle.isNotBlank() -> slugTitle
                host.isNotBlank() -> host
                else -> "Web Chapter"
            }
        }

        if (rawGroup.startsWith("doc:")) {
            val docTitle = rawGroup.removePrefix("doc:").substringAfter(":", "").trim()
            if (isCleanReadableTitle(docTitle)) return stripTrailingPageNumber(docTitle)
            if (cleanPageTitle != null) return cleanPageTitle
            return "Comic Document"
        }

        if (rawGroup.startsWith("local:")) {
            val localTitle = rawGroup.removePrefix("local:").trim()
            if (entries.size > 1 && cleanPageTitle in listOf("Imported Comic Page", "Pasted Comic Image", "Local Comic Page")) {
                return "Imported Pages"
            }
            if (cleanPageTitle != null) return cleanPageTitle
            if (isCleanReadableTitle(localTitle) && !localTitle.equals("Imported", ignoreCase = true)) {
                return stripTrailingPageNumber(localTitle)
            }
            return "Imported Comic"
        }

        if (rawGroup.isNotBlank()) {
            val clean = rawGroup.substringAfterLast(":", rawGroup).trim()
            if (isCleanReadableTitle(clean)) return stripTrailingPageNumber(clean)
        }
        return cleanPageTitle ?: "Comic Page"
    }

    /**
     * Returns only organized collections with clean readable titles for Home "Continue Reading",
     * excluding unorganized gallery index URLs, raw URL strings, and single loose image captures.
     */
    fun selectContinueReadingGroups(
        groups: List<LibrarySeriesGroup>,
        limit: Int = 2
    ): List<LibrarySeriesGroup> {
        return groups.filter { group ->
            if (!isCleanReadableTitle(group.title)) return@filter false
            val isDoc = group.groupKey.startsWith("session:doc:") || group.groupKey.startsWith("doc:")
            val webUrl = group.webUrl
            if (webUrl != null) {
                if (isUnorganizedGalleryUrl(webUrl) && group.pages.size < 2) return@filter false
                group.pages.size >= 2 || isReadableChapterUrl(webUrl)
            } else {
                isDoc || group.pages.size >= 2
            }
        }.take(limit)
    }

    private fun isCleanReadableTitle(title: String): Boolean {
        if (title.isBlank()) return false
        val lower = title.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) return false
        if ("://" in title || title.startsWith("web:") || title.startsWith("doc:")) return false
        return true
    }

    private fun isUnorganizedGalleryUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("/gallery") ||
            lower.contains("/tag/") ||
            lower.contains("/search") ||
            lower.contains("/artist/") ||
            lower.contains("/parody/") ||
            lower.contains("/character/") ||
            lower.contains("/group/") ||
            Regex("^https?://[^/]+/?$").matches(lower)
    }

    private fun isReadableChapterUrl(url: String): Boolean {
        val lower = url.lowercase()
        return !isUnorganizedGalleryUrl(lower) &&
            (lower.contains("/chapter") ||
                lower.contains("/ch-") ||
                lower.contains("/read") ||
                lower.contains("/viewer") ||
                lower.contains("/episode") ||
                lower.contains("/g/"))
    }

    private fun extractReadableSlugFromUrl(url: String): String {
        if (url.isBlank()) return ""
        val noQuery = url.substringBefore("?").substringBefore("#").trimEnd('/')
        val path = noQuery.substringAfter("://", noQuery).substringAfter("/", "")
        if (path.isBlank()) return ""
        val segments = path.split('/').filter { seg ->
            seg.isNotBlank() &&
                seg.lowercase() !in setOf("g", "read", "reader", "comic", "manga", "webtoon", "title", "series")
        }
        val best = segments.lastOrNull { it.any(Char::isLetter) } ?: segments.lastOrNull().orEmpty()
        return best.replace('-', ' ').replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(40)
            .split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                word.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase() else ch.toString() }
            }
    }

    internal fun normalizeWebChapterUrl(rawUrl: String): String {
        return if (rawUrl.substringAfter('#', "").startsWith('/')) rawUrl
        else rawUrl.substringBefore('#').trimEnd('/')
    }

    internal fun extractNumericSuffix(title: String): Int? {
        val m = Regex("\\((\\d+)\\)\\s*$").find(title.trim())
            ?: Regex("#(\\d+)\\s*$").find(title.trim())
            ?: Regex("\\s+(\\d+)\\s*$").find(title.trim())
        return m?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    internal fun stripTrailingPageNumber(title: String): String {
        return title.trim()
            .replace(Regex("\\s*\\(\\d+\\)\\s*$"), "")
            .replace(Regex("\\s*#\\d+\\s*$"), "")
            .trim()
    }
}
