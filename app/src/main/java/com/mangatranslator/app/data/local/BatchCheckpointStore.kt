package com.mangatranslator.app.data.local

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SavedBatchCheckpoint(
    val kind: String, // "WEB" or "DOC"
    val sourceIdentifier: String,
    val displayTitle: String,
    val queuedKeys: List<String>,
    val completedKeys: List<String>,
    val failedKeys: List<String>,
    val docSessionJson: String = "",
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val remainingCount: Int
        get() = (queuedKeys - completedKeys.toSet() - failedKeys.toSet()).size.coerceAtLeast(0)

    val hasRecoverableWork: Boolean
        get() = queuedKeys.isNotEmpty() && (remainingCount > 0 || failedKeys.isNotEmpty())
}

/**
 * Lightweight crash/restart recovery store for active multi-page Webpage or PDF/CBZ batches.
 */
class BatchCheckpointStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun saveCheckpoint(checkpoint: SavedBatchCheckpoint) {
        val raw = runCatching { json.encodeToString(checkpoint) }.getOrNull() ?: return
        prefs.edit().putString(KEY_ACTIVE_CHECKPOINT, raw).apply()
    }

    fun loadCheckpoint(): SavedBatchCheckpoint? {
        val raw = prefs.getString(KEY_ACTIVE_CHECKPOINT, null) ?: return null
        val parsed = runCatching { json.decodeFromString<SavedBatchCheckpoint>(raw) }.getOrNull() ?: return null
        val ageMs = System.currentTimeMillis() - parsed.updatedAtMs
        if (ageMs > MAX_CHECKPOINT_AGE_MS || !parsed.hasRecoverableWork) {
            clearCheckpoint()
            return null
        }
        return parsed
    }

    fun clearCheckpoint() {
        prefs.edit().remove(KEY_ACTIVE_CHECKPOINT).apply()
    }

    companion object {
        private const val PREFS_NAME = "batch_checkpoint_store"
        private const val KEY_ACTIVE_CHECKPOINT = "active_batch_checkpoint_json"
        private const val MAX_CHECKPOINT_AGE_MS = 7L * 24L * 60L * 60L * 1000L
    }
}
