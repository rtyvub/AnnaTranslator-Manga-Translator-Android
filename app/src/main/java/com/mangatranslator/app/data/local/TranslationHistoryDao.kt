package com.mangatranslator.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TranslationHistoryDao {
    // Keep OCR payloads out of the scrolling Library. Fetch the complete row when editing.
    @Query("""SELECT id, sourceUrl, sourceHash, pageTitle, backendMode, modelName, readingOrder, regionCount,
        '' AS regionsJson, originalImagePath, inpaintedImagePath, renderedImagePath, detectMs, ocrMs,
        translateMs, inpaintMs, renderMs, totalMs, timestamp, sessionGroup, pageOrder
        FROM translation_history ORDER BY timestamp DESC, id DESC""")
    fun observeAll(): Flow<List<TranslationHistoryEntity>>

    @Query("SELECT * FROM translation_history WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TranslationHistoryEntity?

    @Query("SELECT * FROM translation_history WHERE sourceHash = :hash AND backendMode = :backendMode ORDER BY timestamp DESC LIMIT 1")
    suspend fun findCachedByHash(hash: String, backendMode: String): TranslationHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TranslationHistoryEntity): Long

    @Update
    suspend fun update(entity: TranslationHistoryEntity): Int

    @Query("DELETE FROM translation_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM translation_history")
    suspend fun clearAll()
}
