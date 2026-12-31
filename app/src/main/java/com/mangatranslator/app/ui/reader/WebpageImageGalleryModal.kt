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
import com.mangatranslator.app.domain.model.TranslationConfig
import java.io.File

/**
 * Full-screen selectable gallery of comic images detected on the active webpage.
 * Lets users tap individual images or select multiple specific pages before translating,
 * shows per-language saved badges, and keeps actions aligned with the active target language.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WebpageImageGalleryModal(
    images: List<ComicImageTarget>,
    selectedIds: Set<String>,
    failedIds: List<String>,
    currentRefererUrl: String?,
    webViewUserAgent: String?,
    privateMode: Boolean,
    activeTargetLanguage: String = "English",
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
    val targetSupported = !TranslationConfig.isLegacyTargetLanguage(activeTargetLanguage) &&
        activeTargetLanguage in TranslationConfig.translationTargets
    val targetShortCode = if (targetSupported) TranslationConfig.targetShortCode(activeTargetLanguage) else ""

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Scaffold(
            topBar = {
                Column(
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.surface)
                        .statusBarsPadding()
                ) {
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
                                        if (targetSupported && targetShortCode != "?") {
                                            "Full-res pages · target $targetShortCode · tap to select"
                                        } else {
                                            "Full-res pages in reading order · tap to select"
                                        }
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
                            val untranslatedCount = images.count { it.outputForLanguage(activeTargetLanguage) == null }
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
                            .navigationBarsPadding()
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
                    val currentTargetOutput = target.outputForLanguage(activeTargetLanguage)
                    val hasCurrentTarget = currentTargetOutput != null
                    val langBadges = remember(target.translationsByLanguage, target.outputState, target.sourceState.version) {
                        buildList {
                            target.translationsByLanguage.keys.forEach { lang ->
                                if (lang.isNotBlank()) {
                                    val code = TranslationConfig.targetShortCode(lang)
                                    add(if (code == "?") "Legacy" else code)
                                }
                            }
                            target.outputState?.targetLanguage?.takeIf { it.isNotBlank() }?.let { lang ->
                                val code = TranslationConfig.targetShortCode(lang)
                                add(if (code == "?") "Legacy" else code)
                            }
                            if (target.legacyOutput() != null) {
                                add("Legacy")
                            }
                        }.distinct()
                    }

                    val renderedFilePath = currentTargetOutput?.renderedFilePath.orEmpty()
                    val renderedDataUri = currentTargetOutput?.renderedDataUri
                    val imageReq = remember(
                        target.id,
                        hasCurrentTarget,
                        target.sourceState.version,
                        renderedFilePath,
                        renderedDataUri,
                        target.originalSrc,
                        currentRefererUrl,
                        privateMode,
                        webViewUserAgent
                    ) {
                        val localFile = renderedFilePath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
                        val dataModel: Any = localFile
                            ?: (if (hasCurrentTarget) renderedDataUri?.takeIf { it.isNotBlank() } else null)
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
                            width = if (isSelected && !hasCurrentTarget) 2.dp else 1.dp,
                            color = if (isSelected && !hasCurrentTarget) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (hasCurrentTarget) {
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

                                // Selection check top-right (shown when untranslated in active target language)
                                if (!hasCurrentTarget) {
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

                                val domFailed = hasCurrentTarget && currentTargetOutput?.domSyncStatus == DomSyncStatus.FAILED
                                if (langBadges.isNotEmpty() || isFailed || domFailed || target.sourceState.isLikelyThumbnail) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(6.dp)
                                    ) {
                                        if (isFailed || domFailed) {
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = MaterialTheme.colorScheme.errorContainer
                                            ) {
                                                Text(
                                                    text = if (isFailed) "Failed" else "Sync Failed",
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                                                )
                                            }
                                        }
                                        langBadges.forEach { badge ->
                                            val isActiveLangBadge = targetSupported && badge == targetShortCode
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = if (isActiveLangBadge) {
                                                    MaterialTheme.colorScheme.primaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                                                },
                                                border = BorderStroke(
                                                    0.75.dp,
                                                    if (isActiveLangBadge) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                                )
                                            ) {
                                                Text(
                                                    text = badge,
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (isActiveLangBadge) {
                                                        MaterialTheme.colorScheme.onPrimaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    },
                                                    maxLines = 1,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                                                )
                                            }
                                        }
                                        if (langBadges.isEmpty() && !isFailed && !domFailed && target.sourceState.isLikelyThumbnail) {
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = MaterialTheme.colorScheme.surfaceVariant
                                            ) {
                                                Text(
                                                    text = "Preview",
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                                                )
                                            }
                                        }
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
                                if (!hasCurrentTarget) {
                                    TextButton(
                                        onClick = { onTranslateSingle(target.id) },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        modifier = Modifier.height(26.dp)
                                    ) {
                                        Text("Translate", fontSize = 11.sp)
                                    }
                                } else {
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (currentTargetOutput?.domSyncStatus == DomSyncStatus.FAILED) {
                                            TextButton(
                                                onClick = onRetryDomSync,
                                                contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp),
                                                modifier = Modifier.height(26.dp)
                                            ) {
                                                Text("Sync", fontSize = 11.sp)
                                            }
                                        }
                                        if (canManualSaveToLibrary && currentTargetOutput?.historyId == null) {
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
