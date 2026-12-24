package com.mangatranslator.app

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mangatranslator.app.data.security.SecureStorageManager
import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.ReadingDirectionMode
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.imageprocessing.CanvasTypesetter
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReleaseSmokeTest {
    @Test fun turkishTextRendersInBothBubblesOnAndroid() {
        val source = Bitmap.createBitmap(960, 600, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.WHITE)
        val regions = listOf(
            DetectedRegion(1, listOf(200, 550, 800, 930), "一", "İyi misin?"),
            DetectedRegion(2, listOf(200, 70, 800, 450), "二", "Çok şükür!")
        )
        val config = TranslationConfig(targetLanguage = "Turkish", readingDirectionMode = ReadingDirectionMode.MANGA_RTL)
        val result = CanvasTypesetter().renderTypesetText(source, regions, config)
        fun hasInk(left: Int, right: Int) = (left until right step 2).any { x ->
            (100 until 500 step 2).any { y -> result.getPixel(x, y) != Color.WHITE }
        }
        assertTrue(hasInk(30, 460))
        assertTrue(hasInk(500, 930))
        result.recycle()
        source.recycle()
    }

    @Test fun targetSurvivesEncryptedStorageReopen() {
        // Use the instrumentation package's storage, independent of the installed reader's preferences.
        val context = InstrumentationRegistry.getInstrumentation().context
        val settings = SecureStorageManager(context)
        val before = settings.loadConfig()
        try {
            settings.saveConfig(before.copy(targetLanguage = "Turkish"))
            assertEquals("Turkish", SecureStorageManager(context).loadConfig().targetLanguage)
        } finally {
            settings.saveConfig(before)
        }
    }
}
