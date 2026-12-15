package com.mangatranslator.app.ui.reader

enum class BatchStatus {
    IDLE,
    PROCESSING,
    PAUSING,
    PAUSED,
    COMPLETED,
    CANCELLED
}

data class BatchTranslationState(
    val status: BatchStatus = BatchStatus.IDLE,
    val queuedIds: List<String> = emptyList(),
    val completedIds: Set<String> = emptySet(),
    val failedIds: List<String> = emptyList(),
    val failedMessages: Map<String, String> = emptyMap(),
    val currentImageId: String? = null
) {
    val totalCount: Int get() = queuedIds.size
    val completedCount: Int get() = queuedIds.count { it in completedIds }
    val failedCount: Int get() = failedIds.size
    val remainingCount: Int
        get() = queuedIds.count { it !in completedIds && it !in failedIds }.coerceAtLeast(0)

    val isRunningOrPaused: Boolean
        get() = status == BatchStatus.PROCESSING ||
            status == BatchStatus.PAUSING ||
            status == BatchStatus.PAUSED

    fun nextPendingIds(): List<String> =
        queuedIds.filter { it !in completedIds && it !in failedIds }

    fun markCompleted(imageId: String): BatchTranslationState =
        copy(
            completedIds = completedIds + imageId,
            failedIds = failedIds.filterNot { it == imageId },
            failedMessages = failedMessages - imageId,
            currentImageId = null
        )

    fun markFailed(imageId: String, reason: String): BatchTranslationState =
        copy(
            failedIds = if (imageId in failedIds) failedIds else failedIds + imageId,
            failedMessages = failedMessages + (imageId to reason),
            currentImageId = null
        )

    fun prepareRetryFailed(): Pair<BatchTranslationState, List<String>> {
        val retryIds = failedIds.toList()
        if (retryIds.isEmpty()) return this to emptyList()
        val updatedQueue = (queuedIds - retryIds.toSet()) + retryIds
        return copy(
            status = BatchStatus.PROCESSING,
            queuedIds = updatedQueue,
            failedIds = emptyList(),
            failedMessages = emptyMap(),
            currentImageId = null
        ) to retryIds
    }
}
