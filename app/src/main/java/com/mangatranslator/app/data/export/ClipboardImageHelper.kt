package com.mangatranslator.app.data.export

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Result of reading an image from the Android system clipboard.
 */
sealed interface ClipboardImageResult {
    data class Success(val bitmap: Bitmap, val label: String) : ClipboardImageResult
    data class NoImage(val message: String) : ClipboardImageResult
}

/**
 * Safely reads copied images from Android ClipboardManager across API 26–34+ without
 * accidentally treating copied plain text or URLs as images.
 */
object ClipboardImageHelper {

    internal const val MAX_COMIC_PIXELS = 14_000_000L
    internal const val MAX_COMIC_SHORT_SIDE = 2200

    suspend fun readImageFromClipboard(context: Context): ClipboardImageResult = withContext(Dispatchers.IO) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return@withContext ClipboardImageResult.NoImage("Clipboard service is unavailable on this device.")

        if (!clipboard.hasPrimaryClip()) {
            return@withContext ClipboardImageResult.NoImage("Clipboard is empty. Copy an image first.")
        }

        val clip = try {
            clipboard.primaryClip
        } catch (_: SecurityException) {
            return@withContext ClipboardImageResult.NoImage("Clipboard access denied. Try copying the image again.")
        } ?: return@withContext ClipboardImageResult.NoImage("Clipboard is empty.")

        if (clip.itemCount == 0) {
            return@withContext ClipboardImageResult.NoImage("Clipboard is empty.")
        }

        val desc = clip.description
        val resolver = context.contentResolver

        // Scan clip items for image content URIs (do not blindly resolve copied plain text/HTML)
        for (i in 0 until clip.itemCount) {
            val item = clip.getItemAt(i)
            val uri = item.uri
            if (uri != null) {
                val uriMime = runCatching { resolver.getType(uri) }.getOrNull().orEmpty()
                val descHasImage = desc.hasMimeType("image/*") ||
                    desc.hasMimeType("image/png") ||
                    desc.hasMimeType("image/jpeg") ||
                    desc.hasMimeType("image/webp") ||
                    desc.hasMimeType("image/gif")

                val isImageUri = uriMime.startsWith("image/") ||
                    ((uriMime.isBlank() || uriMime == "application/octet-stream") && descHasImage)

                if (isImageUri) {
                    val bmp = try {
                        decodeUriSafely(context, uri)
                    } catch (_: SecurityException) {
                        return@withContext ClipboardImageResult.NoImage(
                            "Clipboard image permission expired. Re-copy the image and tap Paste immediately."
                        )
                    } catch (_: Exception) {
                        null
                    }

                    if (bmp != null) {
                        return@withContext ClipboardImageResult.Success(bmp, "Pasted Comic Image")
                    }
                }
            }
        }

        val hasTextOnly = desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
            desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML) ||
            (0 until clip.itemCount).any { !clip.getItemAt(it).text.isNullOrBlank() }

        return@withContext if (hasTextOnly) {
            ClipboardImageResult.NoImage(
                "Clipboard contains text, not an image. Copy the actual image from your browser or gallery."
            )
        } else {
            ClipboardImageResult.NoImage(
                "No image found in clipboard. Long-press an image and choose 'Copy image'."
            )
        }
    }

    internal fun computeSafeTargetDimensions(
        width: Int,
        height: Int,
        maxPixels: Long = MAX_COMIC_PIXELS,
        maxShortSide: Int = MAX_COMIC_SHORT_SIDE
    ): Pair<Int, Int>? {
        if (width <= 0 || height <= 0) return null
        val shortSide = min(width, height)
        val totalPixels = width.toLong() * height.toLong()
        var scale = 1.0f
        if (totalPixels > maxPixels) {
            scale = min(scale, sqrt(maxPixels.toDouble() / totalPixels.toDouble()).toFloat())
        }
        if (shortSide > maxShortSide) {
            scale = min(scale, maxShortSide.toFloat() / shortSide.toFloat())
        }
        if (scale >= 0.999f) return null
        return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
    }

    internal fun computeSafeInSampleSize(
        width: Int,
        height: Int,
        maxPixels: Long = MAX_COMIC_PIXELS,
        maxShortSide: Int = MAX_COMIC_SHORT_SIDE
    ): Int {
        if (width <= 0 || height <= 0) return 1
        var sample = 1
        while (true) {
            val next = sample * 2
            val nw = width / next
            val nh = height / next
            if (nw < 32 || nh < 32) break
            val curTooManyPixels = (width.toLong() / sample) * (height.toLong() / sample) > maxPixels
            val curTooWide = min(width / sample, height / sample) > maxShortSide
            if (!curTooManyPixels && !curTooWide) break
            sample = next
        }
        return sample
    }

    internal fun decodeFileSafely(path: String, mutable: Boolean = false): Bitmap? {
        if (path.isBlank()) return null
        val file = java.io.File(path)
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeSafeInSampleSize(bounds.outWidth, bounds.outHeight)
            inMutable = mutable
        }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    internal fun decodeUriSafely(context: Context, uri: Uri): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.isMutableRequired = true
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                computeSafeTargetDimensions(info.size.width, info.size.height)?.let { (tw, th) ->
                    decoder.setTargetSize(tw, th)
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            val sample = computeSafeInSampleSize(bounds.outWidth, bounds.outHeight)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inMutable = true
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            }
        }
    }

    internal fun readImageBytes(stream: java.io.InputStream): ByteArray? {
        val buffer = ByteArray(32 * 1024)
        val output = java.io.ByteArrayOutputStream()
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) return output.toByteArray()
            if (output.size() + count > 24 * 1024 * 1024) return null
            output.write(buffer, 0, count)
        }
    }

    fun decodeBytesCompat(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decoded = runCatching {
                val source = ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.isMutableRequired = true
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    computeSafeTargetDimensions(info.size.width, info.size.height)?.let { (tw, th) ->
                        decoder.setTargetSize(tw, th)
                    }
                }
            }.getOrNull()
            if (decoded != null) return decoded
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeSafeInSampleSize(bounds.outWidth, bounds.outHeight)
            inMutable = true
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }
}
