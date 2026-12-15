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
        if (representative.sessionGroup.isNotBlank()) {
            val clean = representative.sessionGroup.substringAfter(":", representative.sessionGroup)
            if (clean.isNotBlank()) return stripTrailingPageNumber(clean)
        }
        val baseTitle = stripTrailingPageNumber(representative.pageTitle)
        if (representative.sourceUrl.startsWith("http")) {
            val hostOrPath = baseTitle.ifBlank { representative.sourceUrl }
            return hostOrPath
        }
        return if (entries.size > 1 && baseTitle in listOf("Imported Comic Page", "Pasted Comic Image", "Local Comic Page")) {
            "Imported Pages"
        } else {
            baseTitle.ifBlank { "Manga Collection" }
        }
    }

    internal fun normalizeWebChapterUrl(rawUrl: String): String {
        return rawUrl.substringBefore('#').trimEnd('/')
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
