package com.mangatranslator.app.ui.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mangatranslator.app.data.document.ComicDocumentManager
import com.mangatranslator.app.data.document.ComicDocumentSession
import com.mangatranslator.app.data.document.DocumentKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Interactive PDF / CBZ / ZIP page gallery modal.
 * Renders page thumbnails lazily so multi-hundred page comic files stay responsive,
 * supports selecting single/multiple pages or translating the full document with
 * live Pause / Resume / Stop / Retry controls, and exports translated pages into a new PDF.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentGalleryModal(
    session: ComicDocumentSession,
    selectedIndices: Set<Int>,
    batchState: BatchTranslationState,
    isDocumentBatchRunning: Boolean,
    onToggleSelect: (Int) -> Unit,
    onSelectAllPending: () -> Unit,
    onClearSelection: () -> Unit,
    onTranslateSelectedOrAll: () -> Unit,
    onTranslateSinglePage: (Int) -> Unit,
    onViewTranslatedPage: (Int) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onRetryFailed: () -> Unit,
    onRequestExportPdf: () -> Unit,
    onDismiss: () -> Unit
) {
    val kindBadge = if (session.kind == DocumentKind.PDF) "PDF" else "CBZ"
    val pendingCount = session.totalPages - session.translatedCount

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Scaffold(
            topBar = {
                Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = session.title,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$kindBadge · ${session.translatedCount}/${session.totalPages} translated",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.Default.Close, contentDescription = "Close")
                            }
                        },
                        actions = {
                            if (session.translatedCount > 0) {
                                TextButton(onClick = onRequestExportPdf) {
                                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Export PDF", fontSize = 12.sp)
                                }
                            }
                            if (selectedIndices.isNotEmpty()) {
                                TextButton(onClick = onClearSelection) {
                                    Text("Clear", fontSize = 12.sp)
                                }
                            } else if (pendingCount > 0) {
                                TextButton(onClick = onSelectAllPending) {
                                    Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Pending", fontSize = 12.sp)
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                    )

                    if (isDocumentBatchRunning || batchState.failedCount > 0 || (batchState.status == BatchStatus.PAUSED) || (batchState.status == BatchStatus.CANCELLED && batchState.remainingCount > 0)) {
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${batchState.status.name.lowercase().replaceFirstChar { it.uppercase() }} · ${batchState.completedCount} done · ${batchState.remainingCount} left" +
                                    if (batchState.failedCount > 0) " · ${batchState.failedCount} failed" else "",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (batchState.status == BatchStatus.PROCESSING) {
                                    IconButton(onClick = onPause, modifier = Modifier.size(30.dp)) {
                                        Icon(Icons.Default.Pause, contentDescription = "Pause", modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = onStop, modifier = Modifier.size(30.dp)) {
                                        Icon(Icons.Default.Stop, contentDescription = "Stop", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                                    }
                                } else if (batchState.status == BatchStatus.PAUSED || (batchState.status == BatchStatus.CANCELLED && batchState.remainingCount > 0)) {
                                    TextButton(onClick = onResume, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Text("Resume", fontSize = 11.sp)
                                    }
                                    IconButton(onClick = onStop, modifier = Modifier.size(30.dp)) {
                                        Icon(Icons.Default.Stop, contentDescription = "Stop", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                                    }
                                } else if (batchState.failedCount > 0) {
                                    OutlinedButton(
                                        onClick = onRetryFailed,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Text("Retry Failed (${batchState.failedCount})", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }
            },
            bottomBar = {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onTranslateSelectedOrAll,
                            enabled = !isDocumentBatchRunning && (selectedIndices.isNotEmpty() || pendingCount > 0),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                        ) {
                            val label = when {
                                isDocumentBatchRunning -> "Translating ${batchState.completedCount}/${batchState.totalCount}…"
                                selectedIndices.size == 1 -> "Translate Selected Page"
                                selectedIndices.size > 1 -> "Translate Selected (${selectedIndices.size})"
                                pendingCount > 0 -> "Translate Entire $kindBadge ($pendingCount)"
                                else -> "All Pages Translated"
                            }
                            Text(label, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        ) { innerPadding ->
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 152.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(MaterialTheme.colorScheme.background)
            ) {
                items(session.pages, key = { "${session.sessionId}_${it.pageIndex}" }) { page ->
                    val isSelected = page.pageIndex in selectedIndices
                    val thumbState by produceState<Pair<Bitmap?, Boolean>>(
                        initialValue = null to true,
                        key1 = page.pageIndex,
                        key2 = page.renderedImagePath
                    ) {
                        val rendered = page.renderedImagePath
                        val decoded = withContext(Dispatchers.IO) {
                            if (rendered != null && File(rendered).exists()) {
                                val opts = BitmapFactory.Options().apply { inSampleSize = 3 }
                                BitmapFactory.decodeFile(rendered, opts)
                            } else {
                                ComicDocumentManager.renderThumbnail(session, page.pageIndex)
                            }
                        }
                        value = decoded to false
                    }

                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (page.isTranslated && selectedIndices.isEmpty()) {
                                    onViewTranslatedPage(page.pageIndex)
                                } else {
                                    onToggleSelect(page.pageIndex)
                                }
                            }
                    ) {
                        Column {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(0.70f)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                val (bmp, isThumbLoading) = thumbState
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = page.label,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else if (isThumbLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                } else {
                                    Text(
                                        "No preview",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(6.dp)
                                ) {
                                    Text(
                                        text = "#${page.pageIndex + 1}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isSelected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                                        )
                                        .border(
                                            1.dp,
                                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                            CircleShape
                                        )
                                        .clickable { onToggleSelect(page.pageIndex) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(Icons.Default.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
                                    }
                                }

                                if (page.isTranslated || !page.errorReason.isNullOrBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = if (!page.errorReason.isNullOrBlank()) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(6.dp)
                                    ) {
                                        Text(
                                            text = if (!page.errorReason.isNullOrBlank()) "Failed" else "Translated",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = page.label,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        if (page.isTranslated) onViewTranslatedPage(page.pageIndex)
                                        else onTranslateSinglePage(page.pageIndex)
                                    },
                                    enabled = !isDocumentBatchRunning || page.isTranslated,
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.height(26.dp)
                                ) {
                                    Text(if (page.isTranslated) "View" else "Translate", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
