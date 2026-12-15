package com.mangatranslator.app.domain.engine

import android.graphics.Bitmap
import com.mangatranslator.app.core.NetworkResult
import com.mangatranslator.app.domain.model.PageTranslationResponse
import com.mangatranslator.app.domain.model.TranslationConfig

interface TranslationEngine {
    suspend fun translateImage(
        bitmap: Bitmap,
        config: TranslationConfig
    ): NetworkResult<PageTranslationResponse>

    suspend fun testConnection(
        apiKey: String,
        modelName: String
    ): NetworkResult<String>
}
