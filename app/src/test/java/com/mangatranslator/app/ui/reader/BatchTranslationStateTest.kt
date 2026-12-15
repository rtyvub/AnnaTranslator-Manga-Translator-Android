package com.mangatranslator.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchTranslationStateTest {

    @Test
    fun `tracks completed and remaining counts across pause cancel and retry without restarting completed pages`() {
        val initial = BatchTranslationState(
            status = BatchStatus.PROCESSING,
            queuedIds = listOf("img_1", "img_2", "img_3", "img_4")
        )
        assertEquals(0, initial.completedCount)
        assertEquals(4, initial.remainingCount)

        val afterOne = initial.markCompleted("img_1")
        val afterFail = afterOne.markFailed("img_2", "HTTP 429")
        assertEquals(1, afterFail.completedCount)
        assertEquals(1, afterFail.failedCount)
        assertEquals(2, afterFail.remainingCount)

        // Next pending skips both completed and failed pages cleanly
        assertEquals(listOf("img_3", "img_4"), afterFail.nextPendingIds())

        val cancelled = afterFail.copy(status = BatchStatus.CANCELLED)
        assertFalse(cancelled.isRunningOrPaused)
        assertEquals(setOf("img_1"), cancelled.completedIds)

        // Retrying failed runs ONLY img_2 while keeping img_1 completed
        val (retriedState, retryQueue) = cancelled.prepareRetryFailed()
        assertEquals(listOf("img_2"), retryQueue)
        assertEquals(setOf("img_1"), retriedState.completedIds)
        assertEquals(4, retriedState.totalCount)
        assertEquals(1, retriedState.completedCount)
        assertEquals(3, retriedState.remainingCount)
        assertTrue(retriedState.isRunningOrPaused)
    }
}
