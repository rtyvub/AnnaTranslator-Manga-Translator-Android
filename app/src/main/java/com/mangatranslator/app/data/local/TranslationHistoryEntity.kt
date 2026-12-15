package com.mangatranslator.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "translation_history",
    indices = [
        Index(value = ["sourceHash"], unique = false),
        Index(value = ["timestamp"]),
        Index(value = ["sessionGroup"])
    ]
)
data class TranslationHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceUrl: String,
    val sourceHash: String,
    val pageTitle: String,
    val backendMode: String,
    val modelName: String,
    val readingOrder: String,
    val regionCount: Int,
    val regionsJson: String,
    val originalImagePath: String,
    val inpaintedImagePath: String,
    val renderedImagePath: String,
    val detectMs: Long,
    val ocrMs: Long,
    val translateMs: Long,
    val inpaintMs: Long,
    val renderMs: Long,
    val totalMs: Long,
    val timestamp: Long = System.currentTimeMillis(),
    val sessionGroup: String = "",
    val pageOrder: Int = 0
)
