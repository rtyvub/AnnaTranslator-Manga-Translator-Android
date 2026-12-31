package com.mangatranslator.app.ui.reader

/**
 * Stamps an active Translate Ahead session so stale late results are always ignored
 * after toggling Ahead off, switching chapters/documents, or changing target language.
 */
data class AheadSessionStamp(
    val token: Long,
    val scopeKey: String,
    val targetLanguage: String
) {
    fun isStillValid(current: AheadSessionStamp): Boolean {
        return token == current.token &&
            scopeKey == current.scopeKey &&
            targetLanguage == current.targetLanguage
    }
}

/**
 * Pure Kotlin planner for the 2-page Translate Ahead buffer across both
 * PDF/CBZ documents and lazy-loading web comic chapters.
 * Zero Android dependencies so it can be unit tested directly on the JVM.
 */
object TranslateAheadQueue {
    const val MAX_BUFFER_AHEAD = 2

    /**
     * Plans up to [MAX_BUFFER_AHEAD] upcoming page indices strictly after [currentPageIndex].
     * Never queues any index at or before [currentPageIndex], and skips pages already
     * translated in the active target language or marked failed/skipped.
     */
    fun planDocumentAhead(
        currentPageIndex: Int,
        totalPages: Int,
        isTranslatedForTarget: (Int) -> Boolean,
        failedOrSkipped: Set<Int> = emptySet()
    ): List<Int> {
        if (totalPages <= 0 || currentPageIndex < 0 || currentPageIndex >= totalPages - 1) {
            return emptyList()
        }
        val planned = ArrayList<Int>(MAX_BUFFER_AHEAD)
        for (idx in (currentPageIndex + 1) until totalPages) {
            if (idx in failedOrSkipped) continue
            if (isTranslatedForTarget(idx)) continue
            planned.add(idx)
            if (planned.size >= MAX_BUFFER_AHEAD) break
        }
        return planned
    }

    /**
     * Plans up to [MAX_BUFFER_AHEAD] upcoming web image IDs strictly after [currentImageId]
     * in [orderedIds]. Returns emptyList() safely until [currentImageId] is known in order.
     */
    fun planWebAhead(
        currentImageId: String?,
        orderedIds: List<String>,
        isTranslatedForTarget: (String) -> Boolean,
        failedOrSkipped: Set<String> = emptySet()
    ): List<String> {
        if (currentImageId.isNullOrBlank() || orderedIds.isEmpty()) {
            return emptyList()
        }
        val curIdx = orderedIds.indexOf(currentImageId)
        if (curIdx < 0 || curIdx >= orderedIds.lastIndex) {
            return emptyList()
        }
        val planned = ArrayList<String>(MAX_BUFFER_AHEAD)
        for (idx in (curIdx + 1)..orderedIds.lastIndex) {
            val candidateId = orderedIds[idx]
            if (candidateId.isBlank()) continue
            if (candidateId in failedOrSkipped) continue
            if (isTranslatedForTarget(candidateId)) continue
            if (candidateId in planned) continue
            planned.add(candidateId)
            if (planned.size >= MAX_BUFFER_AHEAD) break
        }
        return planned
    }
}
