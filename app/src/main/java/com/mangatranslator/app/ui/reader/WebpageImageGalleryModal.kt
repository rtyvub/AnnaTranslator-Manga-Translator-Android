package com.mangatranslator.app.ui.reader

import android.webkit.CookieManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.mangatranslator.app.domain.model.ComicImageTarget
import com.mangatranslator.app.domain.model.DomSyncStatus
import java.io.File

/**
 * Full-screen selectable gallery of comic images detected on the active webpage.
 * Lets users tap individual images or select multiple specific pages before translating,
 * rather than translating the entire webpage automatically.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebpageImageGalleryModal(
    images: List<ComicImageTarget>,
    selectedIds: Set<String>,
    failedIds: List<String>,
    currentRefererUrl: String?,
    webViewUserAgent: String?,
    privateMode: Boolean,
    onToggleSelect: (String) -> Unit,
    onSelectAllRemaining: () -> Unit,
    onClearSelection: () -> Unit,
    onTranslateSelected: () -> Unit,
    onTranslateSingle: (String) -> Unit,
    onOpenTranslated: (String) -> Unit = {},
    onRetryDomSync: () -> Unit = {},
    canManualSaveToLibrary: Boolean = false,
    onSaveImageToLibrary: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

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
                                    text = "Chapter Pages (${images.size})",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (selectedIds.isEmpty()) {
                                        "Full-res pages in reading order · tap to select"
                                    } else {
                                        "${selectedIds.size} of ${images.size} selected"
                                    },
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.Default.Close, contentDescription = "Close Gallery")
                            }
                        },
                        actions = {
                            val untranslatedCount = images.count { !it.isTranslated }
                            if (selectedIds.isNotEmpty()) {
                                TextButton(onClick = onClearSelection) {
                                    Text("Clear", fontSize = 12.sp)
                                }
                            } else if (untranslatedCount > 0) {
                                TextButton(onClick = onSelectAllRemaining) {
                                    Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("All ($untranslatedCount)", fontSize = 12.sp)
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                    )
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
                        if (selectedIds.size == 1) {
                            val singleId = selectedIds.first()
                            Button(
                                onClick = { onTranslateSingle(singleId) },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                Text("Translate Selected Image", fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            Button(
                                onClick = onTranslateSelected,
                                enabled = selectedIds.isNotEmpty(),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                Text(
                                    text = if (selectedIds.isEmpty()) {
                                        "Select Images to Translate"
                                    } else {
                                        "Translate Selected (${selectedIds.size})"
                                    },
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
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
                itemsIndexed(images, key = { _, img -> img.id }) { index, target ->
                    val isSelected = target.id in selectedIds
                    val isFailed = target.id in failedIds

                    val renderedFilePath = target.outputState?.renderedFilePath.orEmpty()
                    val imageReq = remember(
                        target.id,
                        target.isTranslated,
                        target.sourceState.version,
                        renderedFilePath,
                        target.translatedDataUri,
                        target.originalSrc,
                        currentRefererUrl,
                    privateMode,
                        webViewUserAgent
                    ) {
                        val localFile = renderedFilePath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
                        val dataModel: Any = localFile
                            ?: (if (target.isTranslated) target.translatedDataUri else null)
                            ?: target.originalSrc
                        val urlStr = dataModel as? String
                        val cookie = if (!privateMode && urlStr != null && urlStr.startsWith("http")) {
                            runCatching { CookieManager.getInstance().getCookie(urlStr) }.getOrNull()
                        } else {
                            null
                        }
                        ImageRequest.Builder(context)
                            .data(dataModel)
                            .crossfade(true)
                            .apply {
                            if (privateMode) {
                                diskCachePolicy(coil.request.CachePolicy.DISABLED)
                                memoryCachePolicy(coil.request.CachePolicy.DISABLED)
                            }
                                if (!cookie.isNullOrBlank()) addHeader("Cookie", cookie)
                                currentRefererUrl?.takeIf { it.startsWith("http") }?.let { addHeader("Referer", it) }
                                webViewUserAgent?.takeIf { it.isNotBlank() }?.let { addHeader("User-Agent", it) }
                            }
                            .build()
                    }

                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(
                            width = if (isSelected && !target.isTranslated) 2.dp else 1.dp,
                            color = if (isSelected && !target.isTranslated) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (target.isTranslated) {
                                    onOpenTranslated(target.id)
                                } else {
                                    onToggleSelect(target.id)
                                }
                            }
                    ) {
                        Column {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(0.72f)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = imageReq,
                                    contentDescription = "Page ${index + 1}",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )

                                // Page number badge top-left
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(6.dp)
                                ) {
                                    Text(
                                        text = "#${index + 1}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }

                                // Selection check top-right (only shown for untranslated candidate pages)
                                if (!target.isTranslated) {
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
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isSelected) {
                                            Icon(
                                                Icons.Default.Check,
                                                contentDescription = "Selected",
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }

                                if (target.isTranslated || isFailed || target.sourceState.isLikelyThumbnail) {
                                    val domFailed = target.isTranslated && target.outputState?.domSyncStatus == DomSyncStatus.FAILED
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = when {
                                            isFailed || domFailed -> MaterialTheme.colorScheme.errorContainer
                                            target.isTranslated -> MaterialTheme.colorScheme.primaryContainer
                                            else -> MaterialTheme.colorScheme.surfaceVariant
                                        },
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(6.dp)
                                    ) {
                                        Text(
                                            text = when {
                                                isFailed -> "Failed"
                                                domFailed -> "Sync Failed"
                                                target.isTranslated -> "Translated"
                                                else -> "Preview"
                                            },
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = when {
                                                isFailed || domFailed -> MaterialTheme.colorScheme.onErrorContainer
                                                target.isTranslated -> MaterialTheme.colorScheme.onPrimaryContainer
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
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
                                    text = "${target.clientWidth}×${target.clientHeight}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!target.isTranslated) {
                                    TextButton(
                                        onClick = { onTranslateSingle(target.id) },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        modifier = Modifier.height(26.dp)
                                    ) {
                                        Text("Translate", fontSize = 11.sp)
                                    }
                                } else {
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (target.outputState?.domSyncStatus == DomSyncStatus.FAILED) {
                                            TextButton(
                                                onClick = onRetryDomSync,
                                                contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp),
                                                modifier = Modifier.height(26.dp)
                                            ) {
                                                Text("Sync", fontSize = 11.sp)
                                            }
                                        }
                                        if (canManualSaveToLibrary && target.outputState?.historyId == null) {
                                            TextButton(
                                                onClick = { onSaveImageToLibrary(target.id) },
                                                contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp),
                                                modifier = Modifier.height(26.dp)
                                            ) {
                                                Text("Save", fontSize = 11.sp)
                                            }
                                        }
                                        TextButton(
                                            onClick = { onOpenTranslated(target.id) },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                            modifier = Modifier.height(26.dp)
                                        ) {
                                            Text("View", fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
