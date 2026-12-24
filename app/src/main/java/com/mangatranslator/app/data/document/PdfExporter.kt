package com.mangatranslator.app.data.document

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Exports translated manga/comic image pages incrementally into a new PDF file
 * preserving aspect ratios and exact reading order without ever overwriting source PDFs.
 */
object PdfExporter {

    suspend fun exportImagePathsToPdf(
        context: Context,
        imagePaths: List<String>,
        destinationUri: Uri,
        onPageProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val validFiles = imagePaths.map { path ->
                File(path).also { check(it.isFile && it.length() > 0) { "Page unavailable. Translate the missing page again." } }
            }
            if (validFiles.isEmpty()) {
                throw IllegalStateException("No translated page images found to export.")
            }

            val pdfDoc = PdfDocument()
            val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            try {
                val maxPageDim = 1400f
                validFiles.forEachIndexed { index, file ->
                    onPageProgress(index + 1, validFiles.size)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, bounds)
                    val sample = ComicDocumentManager.calculateInSampleSize(
                        bounds.outWidth.coerceAtLeast(1),
                        bounds.outHeight.coerceAtLeast(1),
                        maxPageDim.toInt()
                    )
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                    val bmp = BitmapFactory.decodeFile(file.absolutePath, opts)
                        ?: throw IllegalStateException("Failed to read page image: ${file.name}")

                    try {
                        // Scale page dimensions cleanly while keeping exact aspect ratio
                        val origW = bounds.outWidth.takeIf { it > 0 } ?: bmp.width
                        val origH = bounds.outHeight.takeIf { it > 0 } ?: bmp.height
                        val origMax = max(origW, origH).coerceAtLeast(1)
                        val scale = if (origMax > maxPageDim) maxPageDim / origMax else 1f
                        val pageW = (origW * scale).roundToInt().coerceAtLeast(1)
                        val pageH = (origH * scale).roundToInt().coerceAtLeast(1)

                        val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, index + 1).create()
                        val page = pdfDoc.startPage(pageInfo)
                        page.canvas.drawBitmap(bmp, null, Rect(0, 0, pageW, pageH), drawPaint)
                        pdfDoc.finishPage(page)
                    } finally {
                        bmp.recycle()
                    }
                }

                context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                    pdfDoc.writeTo(out)
                } ?: throw IllegalStateException("Could not open destination PDF stream for writing.")

                validFiles.size
            } finally {
                pdfDoc.close()
            }
        }
    }
}
