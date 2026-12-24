package com.mangatranslator.app.data.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.mangatranslator.app.core.AppConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Handles saving intermediate/final translated pages locally for editing & Room cache,
 * exporting clean PNGs to device Pictures/MangaTranslator via MediaStore,
 * and sharing PNGs through Android's Share Sheet via FileProvider.
 */
object ImageExporter {

    private val fileSequence = AtomicLong(0L)
    private const val SHARE_CACHE_RETENTION_MS = 6L * 60L * 60L * 1000L

    fun computeBitmapSha256(bitmap: Bitmap): String {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return ""
        val readable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return ""
        } else {
            bitmap
        }
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val w = readable.width
            val h = readable.height
            val header = byteArrayOf(
                (w ushr 24).toByte(), (w ushr 16).toByte(), (w ushr 8).toByte(), w.toByte(),
                (h ushr 24).toByte(), (h ushr 16).toByte(), (h ushr 8).toByte(), h.toByte()
            )
            digest.update(header)

            val stripHeight = min(128, h)
            val rowPixels = IntArray(w * stripHeight)
            val rowBytes = ByteArray(w * stripHeight * 4)
            var y = 0
            while (y < h) {
                val rows = min(stripHeight, h - y)
                readable.getPixels(rowPixels, 0, w, 0, y, w, rows)
                val count = rows * w
                var bIdx = 0
                for (i in 0 until count) {
                    val p = rowPixels[i]
                    rowBytes[bIdx++] = (p ushr 24).toByte()
                    rowBytes[bIdx++] = (p ushr 16).toByte()
                    rowBytes[bIdx++] = (p ushr 8).toByte()
                    rowBytes[bIdx++] = p.toByte()
                }
                digest.update(rowBytes, 0, count * 4)
                y += rows
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        } finally {
            if (readable !== bitmap && !readable.isRecycled) {
                readable.recycle()
            }
        }
    }

    suspend fun saveInternalPng(
        context: Context,
        bitmap: Bitmap,
        prefix: String,
        temporary: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        val dir = (if (temporary) File(context.cacheDir, "doc_renders")
            else File(context.filesDir, "translations")).apply { mkdirs() }
        val seq = fileSequence.incrementAndGet()
        val file = File(dir, "${prefix}_${System.currentTimeMillis()}_$seq.png")
        try {
            FileOutputStream(file).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IllegalStateException("Failed to write PNG: ${file.name}")
                }
            }
            file.absolutePath
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    suspend fun exportToGallery(
        context: Context,
        bitmap: Bitmap,
        fileNamePrefix: String = "MangaTranslated"
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val filename = "${fileNamePrefix}_${System.currentTimeMillis()}_${fileSequence.incrementAndGet()}.png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/MangaTranslator")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create MediaStore record")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        throw IllegalStateException("PNG compression failed")
                    }
                } ?: throw IllegalStateException("Could not open MediaStore output stream")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                uri
            } catch (t: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw t
            }
        }
    }

    suspend fun createShareIntent(
        context: Context,
        bitmap: Bitmap,
        title: String = "Translated Comic Page"
    ): Result<Intent> = withContext(Dispatchers.IO) {
        runCatching {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val now = System.currentTimeMillis()
            exportDir.listFiles()?.forEach { old ->
                if (old.isFile && now - old.lastModified() > SHARE_CACHE_RETENTION_MS) {
                    old.delete()
                }
            }
            val file = File(exportDir, "share_${now}_${fileSequence.incrementAndGet()}.png")
            FileOutputStream(file).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IllegalStateException("PNG share compression failed")
                }
            }
            val authority = context.packageName + AppConstants.FILE_PROVIDER_AUTHORITY_SUFFIX
            val contentUri = FileProvider.getUriForFile(context, authority, file)
            Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, contentUri)
                putExtra(Intent.EXTRA_SUBJECT, title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }
}
