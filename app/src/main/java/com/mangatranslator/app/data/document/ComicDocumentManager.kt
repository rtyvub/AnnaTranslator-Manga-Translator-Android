package com.mangatranslator.app.data.document

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.mangatranslator.app.data.export.ClipboardImageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class DocumentKind {
    PDF,
    CBZ_ARCHIVE
}

@Serializable
data class DocumentPageLanguageOutput(
    val targetLanguage: String,
    val historyId: Long? = null,
    val renderedImagePath: String? = null
)

@Serializable
data class ComicDocumentPageInfo(
    val pageIndex: Int,
    val label: String,
    val width: Int,
    val height: Int,
    val entryKey: String = "",
    val isTranslated: Boolean = false,
    val historyId: Long? = null,
    val renderedImagePath: String? = null,
    val errorReason: String? = null,
    val translationsByLanguage: Map<String, DocumentPageLanguageOutput> = emptyMap(),
    val legacyHistoryId: Long? = null
) {
    fun outputForLanguage(lang: String): DocumentPageLanguageOutput? {
        if (lang.isBlank()) return null
        return translationsByLanguage[lang]?.takeIf { it.targetLanguage == lang }
    }
}

@Serializable
data class ComicDocumentSession(
    val sessionId: String,
    val title: String,
    val kind: DocumentKind,
    val stagedFilePath: String,
    val pages: List<ComicDocumentPageInfo>
) {
    val totalPages: Int get() = pages.size
    val translatedCount: Int get() = pages.count { it.isTranslated }
}

sealed interface DocumentOpenResult {
    data class Success(val session: ComicDocumentSession) : DocumentOpenResult
    data class Failure(val message: String) : DocumentOpenResult
}

/**
 * Handles incremental, memory-safe PDF (PdfRenderer) and CBZ/ZIP comic archive reading.
 * Never loads every page bitmap into RAM simultaneously; renders thumbnails (~280px)
 * and high-resolution translation canvases (~1800px) one page at a time.
 */
object ComicDocumentManager {

    private val pdfMutex = Mutex()
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif")

    fun clearTemporaryDocuments(context: Context) {
        File(context.cacheDir, "private_docs").listFiles()?.forEach { if (it.isFile) it.delete() }
        clearTemporaryRenders(context)
    }

    fun clearTemporaryRenders(context: Context) {
        File(context.cacheDir, "doc_renders").listFiles()?.forEach { if (it.isFile) it.delete() }
    }

    suspend fun openDocument(context: Context, uri: Uri, privateMode: Boolean = false): DocumentOpenResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val rawName = resolveDisplayName(context, uri) ?: "document"
        val lowerName = rawName.lowercase()

        val stagingDir = (if (privateMode) File(context.cacheDir, "private_docs")
            else File(context.filesDir, "doc_staging")).apply { mkdirs() }
        val now = System.currentTimeMillis()
        stagingDir.listFiles()?.forEach { orphan ->
            val ttl = if (orphan.name.startsWith("pending_")) 3_600_000L else 7 * 86_400_000L
            if (orphan.isFile && now - orphan.lastModified() > ttl) {
                orphan.delete()
            }
        }
        val tempFile = File(stagingDir, "pending_${now}")

        try {
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            } ?: return@withContext DocumentOpenResult.Failure("Unable to open selected document stream.")

            if (!tempFile.exists() || tempFile.length() < 8) {
                tempFile.delete()
                return@withContext DocumentOpenResult.Failure("Selected file is empty or unreadable.")
            }

            val header = ByteArray(8)
            tempFile.inputStream().use { it.read(header) }
            val isPdfMagic = header.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "%PDF"
            val isZipMagic = header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()

            val mime = resolver.getType(uri).orEmpty().lowercase()
            val detectedKind = when {
                isPdfMagic || mime.contains("pdf") || lowerName.endsWith(".pdf") -> DocumentKind.PDF
                isZipMagic || lowerName.endsWith(".cbz") || lowerName.endsWith(".zip") || mime.contains("zip") || mime.contains("cbz") -> DocumentKind.CBZ_ARCHIVE
                else -> {
                    tempFile.delete()
                    return@withContext DocumentOpenResult.Failure(
                        "Unsupported file '$rawName'. Please select a PDF, CBZ, or ZIP comic file."
                    )
                }
            }

            val digest = computeFileSha256(tempFile).take(16)
            val ext = if (detectedKind == DocumentKind.PDF) "pdf" else "cbz"
            val stagedFile = File(stagingDir, "${digest}.$ext")
            if (stagedFile.exists()) {
                stagedFile.setLastModified(now)
                tempFile.delete()
            } else if (!tempFile.renameTo(stagedFile)) {
                tempFile.copyTo(stagedFile, overwrite = true)
                tempFile.delete()
            }

            return@withContext when (detectedKind) {
                DocumentKind.PDF -> inspectPdfFile(stagedFile, digest, rawName)
                DocumentKind.CBZ_ARCHIVE -> inspectArchiveFile(stagedFile, digest, rawName)
            }
        } catch (e: Exception) {
            tempFile.delete()
            DocumentOpenResult.Failure("Could not open document: ${e.localizedMessage ?: "unknown error"}")
        }
    }

    suspend fun inspectPdfFile(stagedFile: File, sessionId: String, title: String): DocumentOpenResult =
        withContext(Dispatchers.IO) {
            pdfMutex.withLock {
                var pfd: ParcelFileDescriptor? = null
                var renderer: PdfRenderer? = null
                try {
                    pfd = ParcelFileDescriptor.open(stagedFile, ParcelFileDescriptor.MODE_READ_ONLY)
                    renderer = PdfRenderer(pfd)
                    val count = renderer.pageCount
                    if (count <= 0) {
                        return@withLock DocumentOpenResult.Failure("PDF contains no pages.")
                    }
                    val pages = ArrayList<ComicDocumentPageInfo>(count)
                    for (idx in 0 until count) {
                        renderer.openPage(idx).use { page ->
                            pages.add(
                                ComicDocumentPageInfo(
                                    pageIndex = idx,
                                    label = "Page ${idx + 1}",
                                    width = page.width.coerceAtLeast(1),
                                    height = page.height.coerceAtLeast(1)
                                )
                            )
                        }
                    }
                    DocumentOpenResult.Success(
                        ComicDocumentSession(
                            sessionId = sessionId,
                            title = title,
                            kind = DocumentKind.PDF,
                            stagedFilePath = stagedFile.absolutePath,
                            pages = pages
                        )
                    )
                } catch (sec: SecurityException) {
                    runCatching { stagedFile.delete() }
                    DocumentOpenResult.Failure(
                        "This PDF is password-protected or encrypted. Remove the password and try again."
                    )
                } catch (e: Exception) {
                    runCatching { stagedFile.delete() }
                    DocumentOpenResult.Failure(
                        "Unable to read PDF (file may be corrupted or truncated): ${e.localizedMessage ?: "invalid PDF"}"
                    )
                } finally {
                    runCatching { renderer?.close() }
                    runCatching { pfd?.close() }
                }
            }
        }

    suspend fun inspectArchiveFile(stagedFile: File, sessionId: String, title: String): DocumentOpenResult =
        withContext(Dispatchers.IO) {
            try {
                ZipFile(stagedFile).use { zip ->
                    val validEntries = zip.entries().asSequence()
                        .filter { entry ->
                            if (entry.isDirectory) return@filter false
                            val path = entry.name
                            if (path.startsWith("__MACOSX/") || path.contains("/.")) return@filter false
                            val ext = path.substringAfterLast('.', "").lowercase()
                            ext in imageExtensions
                        }
                        .toList()
                        .sortedWith { a, b -> compareNaturalNames(a.name, b.name) }

                    if (validEntries.isEmpty()) {
                        runCatching { stagedFile.delete() }
                        return@withContext DocumentOpenResult.Failure("Archive contains no supported comic images.")
                    }

                    val pages = validEntries.mapIndexed { idx, entry ->
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        runCatching {
                            zip.getInputStream(entry).use { stream ->
                                BitmapFactory.decodeStream(stream, null, opts)
                            }
                        }
                        ComicDocumentPageInfo(
                            pageIndex = idx,
                            label = entry.name.substringAfterLast('/'),
                            width = opts.outWidth.coerceAtLeast(1),
                            height = opts.outHeight.coerceAtLeast(1),
                            entryKey = entry.name
                        )
                    }

                    DocumentOpenResult.Success(
                        ComicDocumentSession(
                            sessionId = sessionId,
                            title = title,
                            kind = DocumentKind.CBZ_ARCHIVE,
                            stagedFilePath = stagedFile.absolutePath,
                            pages = pages
                        )
                    )
                }
            } catch (e: Exception) {
                runCatching { stagedFile.delete() }
                DocumentOpenResult.Failure(
                    "Unable to open CBZ/ZIP archive (corrupted or unsupported compression): ${e.localizedMessage ?: "error"}"
                )
            }
        }

    suspend fun renderThumbnail(
        session: ComicDocumentSession,
        pageIndex: Int,
        maxDimPx: Int = 280
    ): Bitmap? = withContext(Dispatchers.IO) {
        val pageInfo = session.pages.getOrNull(pageIndex) ?: return@withContext null
        when (session.kind) {
            DocumentKind.PDF -> renderPdfPageScaled(File(session.stagedFilePath), pageIndex, maxDimPx, minScale = 0.5f, maxScale = 2.0f)
            DocumentKind.CBZ_ARCHIVE -> renderArchiveBitmap(File(session.stagedFilePath), pageInfo.entryKey, maxDimPx)
        }
    }

    suspend fun renderHighResPage(
        session: ComicDocumentSession,
        pageIndex: Int,
        targetMaxDimPx: Int = 1800
    ): Bitmap? = withContext(Dispatchers.IO) {
        val pageInfo = session.pages.getOrNull(pageIndex) ?: return@withContext null
        when (session.kind) {
            DocumentKind.PDF -> renderPdfPageScaled(File(session.stagedFilePath), pageIndex, targetMaxDimPx, minScale = 1.0f, maxScale = 3.0f)
            DocumentKind.CBZ_ARCHIVE -> renderArchiveBitmap(File(session.stagedFilePath), pageInfo.entryKey, maxDimPx = null)
        }
    }

    private suspend fun renderPdfPageScaled(
        pdfFile: File,
        pageIndex: Int,
        targetMaxDimPx: Int,
        minScale: Float,
        maxScale: Float
    ): Bitmap? {
        if (!pdfFile.exists()) return null
        return pdfMutex.withLock {
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                if (pageIndex !in 0 until renderer.pageCount) return@withLock null
                renderer.openPage(pageIndex).use { page ->
                    val ptMax = max(page.width, page.height).coerceAtLeast(1)
                    val scale = (targetMaxDimPx.toFloat() / ptMax).coerceIn(minScale, maxScale)
                    val outW = (page.width * scale).roundToInt().coerceIn(32, 2600)
                    val outH = (page.height * scale).roundToInt().coerceIn(32, 3600)

                    val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                    // PDFs frequently have transparent backgrounds; paint solid white canvas first
                    Canvas(bmp).drawColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            } catch (_: Exception) {
                null
            } finally {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
            }
        }
    }

    private fun renderArchiveBitmap(zipFile: File, entryKey: String, maxDimPx: Int?): Bitmap? {
        if (!zipFile.exists() || entryKey.isBlank()) return null
        return try {
            ZipFile(zipFile).use { zip ->
                val entry = zip.getEntry(entryKey) ?: return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, bounds) }

                val sampleSize = if (maxDimPx != null) {
                    calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimPx)
                } else {
                    ClipboardImageHelper.computeSafeInSampleSize(bounds.outWidth, bounds.outHeight)
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inMutable = maxDimPx == null
                }
                val streamed = zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, decodeOpts) }
                if (streamed != null) {
                    return streamed
                }
                if (maxDimPx == null) {
                    val bytes = zip.getInputStream(entry).use { ClipboardImageHelper.readImageBytes(it) } ?: return null
                    ClipboardImageHelper.decodeBytesCompat(bytes)
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun calculateInSampleSize(width: Int, height: Int, targetMaxDim: Int): Int {
        var inSampleSize = 1
        val largest = max(width, height)
        if (largest > targetMaxDim) {
            while (largest / (inSampleSize * 2) >= targetMaxDim) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    internal fun compareNaturalNames(a: String, b: String): Int {
        val pa = tokenizeAlphanumeric(a.lowercase())
        val pb = tokenizeAlphanumeric(b.lowercase())
        val count = min(pa.size, pb.size)
        for (i in 0 until count) {
            val ta = pa[i]
            val tb = pb[i]
            if (ta == tb) continue
            val na = ta.toLongOrNull()
            val nb = tb.toLongOrNull()
            return if (na != null && nb != null) {
                na.compareTo(nb)
            } else {
                ta.compareTo(tb)
            }
        }
        return pa.size.compareTo(pb.size)
    }

    private fun tokenizeAlphanumeric(input: String): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < input.length) {
            val isDigit = input[i].isDigit()
            val start = i
            while (i < input.length && input[i].isDigit() == isDigit) i++
            out.add(input.substring(start, i))
        }
        return out
    }
}
