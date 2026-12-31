package com.mangatranslator.app.ui.history

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mangatranslator.app.data.export.ClipboardImageHelper
import com.mangatranslator.app.data.local.LibraryGrouper
import com.mangatranslator.app.data.local.LibrarySeriesGroup
import com.mangatranslator.app.data.local.TranslationHistoryEntity
import com.mangatranslator.app.domain.model.TranslationConfig
import com.mangatranslator.app.ui.reader.LibraryReaderSession
import com.mangatranslator.app.ui.theme.AnnaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class LibraryBrowseMode {
    CHAPTERS,
    ALL_PAGES
}

/**
 * Manga Library Gallery replacing flat history list:
 * - Groups saved sessions/chapters while preserving all existing history rows cleanly
 * - Displays full un-cropped manga page thumbnails (ContentScale.Fit)
 * - Supports opening a full-screen manga reader with Horizontal Swipe OR Vertical Scroll,
 *   Original/Translated live comparison, Continue Reading, Region Edit, Save, and Share.
 */
@Composable
fun HistoryScreen(
    items: List<TranslationHistoryEntity>,
    groups: List<LibrarySeriesGroup>,
    activeReaderSession: LibraryReaderSession?,
    renderVersion: Int,
    onOpenGroupReader: (LibrarySeriesGroup, Int) -> Unit,
    onCloseReaderSession: () -> Unit,
    onToggleReaderScrollMode: () -> Unit,
    onToggleReaderOriginal: () -> Unit,
    onContinueWebChapter: (String) -> Unit,
    onExportGroupPdf: (LibrarySeriesGroup, Uri) -> Unit = { _, _ -> },
    onOpenEditor: (TranslationHistoryEntity) -> Unit,
    onExport: (TranslationHistoryEntity) -> Unit,
    onShare: (TranslationHistoryEntity) -> Unit,
    onDelete: (TranslationHistoryEntity) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    var browseMode by remember { mutableStateOf(LibraryBrowseMode.CHAPTERS) }
    var openedChapterKey by remember { mutableStateOf<String?>(null) }
    var showOriginalThumbs by remember { mutableStateOf(false) }
    var showClearAllConfirm by remember { mutableStateOf(false) }

    val selectedGroup = remember(groups, openedChapterKey) {
        openedChapterKey?.let { key -> groups.firstOrNull { it.groupKey == key } }
    }

    var pendingPdfGroup by remember { mutableStateOf<LibrarySeriesGroup?>(null) }
    val createPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { destUri ->
        val grp = pendingPdfGroup
        pendingPdfGroup = null
        if (destUri != null && grp != null) {
            onExportGroupPdf(grp, destUri)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selectedGroup != null) {
                    IconButton(
                        onClick = { openedChapterKey = null },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "All Series")
                    }
                    Spacer(Modifier.width(6.dp))
                }
                Column {
                    Text(
                        text = selectedGroup?.title ?: "Library",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (selectedGroup != null) {
                            "${selectedGroup.pages.size} pages in collection"
                        } else {
                            "${groups.size} collections · ${items.size} pages"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                if (items.isNotEmpty()) {
                    IconButton(
                        onClick = { showOriginalThumbs = !showOriginalThumbs },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Default.Compare,
                            contentDescription = "Toggle Original Previews",
                            tint = if (showOriginalThumbs) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    if (selectedGroup == null) {
                        IconButton(
                            onClick = {
                                browseMode = if (browseMode == LibraryBrowseMode.CHAPTERS) {
                                    LibraryBrowseMode.ALL_PAGES
                                } else {
                                    LibraryBrowseMode.CHAPTERS
                                }
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                if (browseMode == LibraryBrowseMode.CHAPTERS) Icons.Default.GridView else Icons.Default.FolderCopy,
                                contentDescription = "Switch View",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    } else {
                        IconButton(
                            onClick = {
                                pendingPdfGroup = selectedGroup
                                val safeName = selectedGroup.title.replace(Regex("[^A-Za-z0-9._-]"), "_").take(36)
                                createPdfLauncher.launch("${safeName}_translated.pdf")
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = "Export Chapter PDF", modifier = Modifier.size(19.dp))
                        }
                        Button(
                            onClick = { onOpenGroupReader(selectedGroup, 0) },
                            shape = RoundedCornerShape(6.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Read", fontSize = 12.sp)
                        }
                    }
                    TextButton(onClick = { showClearAllConfirm = true }) {
                        Text("Clear", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

        if (items.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                    Text("Your Library is empty", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Translated manga pages and chapters appear here in full aspect ratio for offline reading.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else if (selectedGroup != null) {
            // Chapter Pages Gallery Grid
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 156.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(selectedGroup.pages, key = { _, p -> p.id }) { pageIdx, entity ->
                    LibraryPageTile(
                        entity = entity,
                        pageLabel = "Page ${pageIdx + 1}",
                        showOriginal = showOriginalThumbs,
                        renderVersion = renderVersion,
                        onOpenReader = { onOpenGroupReader(selectedGroup, pageIdx) },
                        onOpenWebSource = entity.sourceUrl.takeIf { it.startsWith("http") }?.let { url ->
                            { onContinueWebChapter(url) }
                        },
                        onOpenEditor = { onOpenEditor(entity) },
                        onExport = { onExport(entity) },
                        onShare = { onShare(entity) },
                        onDelete = { onDelete(entity) }
                    )
                }
            }
        } else if (browseMode == LibraryBrowseMode.CHAPTERS) {
            // Grouped Chapters / Manga Gallery Grid
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 156.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(groups, key = { _, g -> g.groupKey }) { _, group ->
                    LibraryChapterTile(
                        group = group,
                        showOriginal = showOriginalThumbs,
                        renderVersion = renderVersion,
                        onOpenFolderOrRead = {
                            if (group.pages.size > 1) {
                                openedChapterKey = group.groupKey
                            } else {
                                onOpenGroupReader(group, 0)
                            }
                        },
                        onContinueReading = { onOpenGroupReader(group, 0) },
                        onOpenWebSource = group.webUrl?.let { url -> { onContinueWebChapter(url) } }
                    )
                }
            }
        } else {
            // All Pages Full-Aspect Grid
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 156.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(items, key = { _, e -> e.id }) { _, entity ->
                    val parentGroup = remember(entity, groups) {
                        groups.firstOrNull { g -> g.pages.any { it.id == entity.id } }
                            ?: LibrarySeriesGroup(
                                groupKey = entity.id.toString(),
                                title = entity.pageTitle,
                                webUrl = entity.sourceUrl.takeIf { it.startsWith("http") },
                                isWebChapter = entity.sourceUrl.startsWith("http"),
                                pages = listOf(entity),
                                latestTimestamp = entity.timestamp
                            )
                    }
                    val pageIdx = parentGroup.pages.indexOfFirst { it.id == entity.id }.coerceAtLeast(0)
                    LibraryPageTile(
                        entity = entity,
                        pageLabel = entity.pageTitle.ifBlank { "Page #${entity.id}" },
                        showOriginal = showOriginalThumbs,
                        renderVersion = renderVersion,
                        onOpenReader = { onOpenGroupReader(parentGroup, pageIdx) },
                        onOpenWebSource = entity.sourceUrl.takeIf { it.startsWith("http") }?.let { url ->
                            { onContinueWebChapter(url) }
                        },
                        onOpenEditor = { onOpenEditor(entity) },
                        onExport = { onExport(entity) },
                        onShare = { onShare(entity) },
                        onDelete = { onDelete(entity) }
                    )
                }
            }
        }
    }

    activeReaderSession?.let { session ->
        FullScreenLibraryReaderModal(
            session = session,
            renderVersion = renderVersion,
            onClose = onCloseReaderSession,
            onToggleScrollMode = onToggleReaderScrollMode,
            onToggleOriginal = onToggleReaderOriginal,
            onContinueWebChapter = onContinueWebChapter,
            onEditPage = onOpenEditor,
            onExportPage = onExport,
            onSharePage = onShare
        )
    }

    if (showClearAllConfirm) {
        AlertDialog(
            onDismissRequest = { showClearAllConfirm = false },
            title = { Text("Clear Entire Library?") },
            text = {
                Text(
                    "This permanently deletes all ${items.size} saved page(s) across ${groups.size} collection(s) from device storage."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearAllConfirm = false
                        onClearAll()
                    }
                ) {
                    Text("Delete All", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryChapterTile(
    group: LibrarySeriesGroup,
    showOriginal: Boolean,
    renderVersion: Int,
    onOpenFolderOrRead: () -> Unit,
    onContinueReading: () -> Unit,
    onOpenWebSource: (() -> Unit)?
) {
    val coverEntity = group.pages.first()
    val coverBmp = rememberGalleryBitmap(
        path = if (showOriginal) coverEntity.originalImagePath else coverEntity.renderedImagePath,
        versionKey = "${coverEntity.timestamp}_$renderVersion"
    )
    val dateStr = remember(group.latestTimestamp) {
        SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(group.latestTimestamp))
    }
    val availableLanguages = remember(group) { LibraryGrouper.availableLanguages(group) }

    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenFolderOrRead() }
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.70f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (coverBmp != null) {
                    Image(
                        bitmap = coverBmp.asImageBitmap(),
                        contentDescription = group.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text("No preview", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                ) {
                    Text(
                        text = "${group.pages.size}p",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = group.title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${group.pages.sumOf { it.regionCount }} regions · $dateStr",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (availableLanguages.isNotEmpty()) {
                    Spacer(Modifier.height(5.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        availableLanguages.forEach { lang ->
                            LibraryLanguagePill(language = lang)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onContinueReading,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (group.pages.size > 1) "Read" else "Open", fontSize = 11.sp)
                    }
                    if (onOpenWebSource != null) {
                        IconButton(onClick = onOpenWebSource, modifier = Modifier.size(28.dp)) {
                            Icon(
                                Icons.Default.OpenInBrowser,
                                contentDescription = "Continue Web Chapter",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryPageTile(
    entity: TranslationHistoryEntity,
    pageLabel: String,
    showOriginal: Boolean,
    renderVersion: Int,
    onOpenReader: () -> Unit,
    onOpenWebSource: (() -> Unit)? = null,
    onOpenEditor: () -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val thumbBmp = rememberGalleryBitmap(
        path = if (showOriginal) entity.originalImagePath else entity.renderedImagePath,
        versionKey = "${entity.timestamp}_$renderVersion"
    )

    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenReader() }
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.70f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (thumbBmp != null) {
                    Image(
                        bitmap = thumbBmp.asImageBitmap(),
                        contentDescription = pageLabel,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text("No img", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                LibraryLanguagePill(
                    language = entity.targetLanguage,
                    overImage = true,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                )

                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = if (showOriginal) "Original" else "${entity.regionCount}r",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }

            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                Text(
                    text = pageLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = TranslationConfig.targetLabel(entity.targetLanguage),
                    fontSize = 10.5.sp,
                    color = if (isLegacyLanguage(entity.targetLanguage)) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (onOpenWebSource != null) {
                        IconButton(onClick = onOpenWebSource, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Default.OpenInBrowser, contentDescription = "Open Source Page", modifier = Modifier.size(15.dp))
                        }
                    }
                    IconButton(onClick = onOpenEditor, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit Bubbles", modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onExport, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.SaveAlt, contentDescription = "Save PNG", modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onShare, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Share, contentDescription = "Share PNG", modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FullScreenLibraryReaderModal(
    session: LibraryReaderSession,
    renderVersion: Int,
    onClose: () -> Unit,
    onToggleScrollMode: () -> Unit,
    onToggleOriginal: () -> Unit,
    onContinueWebChapter: (String) -> Unit,
    onEditPage: (TranslationHistoryEntity) -> Unit,
    onExportPage: (TranslationHistoryEntity) -> Unit,
    onSharePage: (TranslationHistoryEntity) -> Unit
) {
    val pages = session.pages
    if (pages.isEmpty()) return

    val distinctLanguages = remember(pages) {
        pages.map { it.targetLanguage }.distinct()
    }
    var selectedLanguageFilter by remember(session.groupKey) {
        mutableStateOf<String?>(null)
    }
    val effectiveLanguageFilter = selectedLanguageFilter?.takeIf { it in distinctLanguages }
    val displayedPages = remember(pages, effectiveLanguageFilter) {
        if (effectiveLanguageFilter == null) pages
        else pages.filter { it.targetLanguage == effectiveLanguageFilter }
    }
    if (displayedPages.isEmpty()) return

    var currentPageIdx by remember(session.groupKey) {
        mutableIntStateOf(session.initialPageIndex.coerceIn(0, displayedPages.lastIndex))
    }
    var activePageId by remember(session.groupKey) {
        mutableStateOf(displayedPages.getOrNull(currentPageIdx.coerceIn(0, displayedPages.lastIndex))?.id)
    }
    val pagerState = rememberPagerState(
        initialPage = currentPageIdx.coerceIn(0, displayedPages.lastIndex),
        pageCount = { displayedPages.size }
    )
    val verticalListState = rememberLazyListState(
        initialFirstVisibleItemIndex = currentPageIdx.coerceIn(0, displayedPages.lastIndex)
    )

    LaunchedEffect(effectiveLanguageFilter, session.isVerticalScrollMode, displayedPages.size) {
        val mappedIdx = activePageId?.let { id -> displayedPages.indexOfFirst { it.id == id } } ?: -1
        val target = if (mappedIdx >= 0) mappedIdx else 0
        currentPageIdx = target
        activePageId = displayedPages.getOrNull(target)?.id
        if (session.isVerticalScrollMode) {
            verticalListState.scrollToItem(target)
        } else {
            pagerState.scrollToPage(target)
        }
    }
    LaunchedEffect(pagerState, session.isVerticalScrollMode, displayedPages) {
        if (!session.isVerticalScrollMode) {
            snapshotFlow { pagerState.currentPage }.collect { idx ->
                if (idx in displayedPages.indices) {
                    currentPageIdx = idx
                    activePageId = displayedPages[idx].id
                }
            }
        }
    }
    LaunchedEffect(verticalListState, session.isVerticalScrollMode, displayedPages) {
        if (session.isVerticalScrollMode) {
            snapshotFlow { verticalListState.firstVisibleItemIndex }.collect { idx ->
                if (idx in displayedPages.indices) {
                    currentPageIdx = idx
                    activePageId = displayedPages[idx].id
                }
            }
        }
    }

    var hudVisible by remember { mutableStateOf(true) }
    val safePageIdx = currentPageIdx.coerceIn(0, displayedPages.lastIndex)
    val activePage = displayedPages[safePageIdx]
    val activeLanguageLabel = TranslationConfig.targetLabel(activePage.targetLanguage)

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AnnaTheme.colors.readerCanvas)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { hudVisible = !hudVisible }
            ) {
                if (session.isVerticalScrollMode) {
                    LazyColumn(
                        state = verticalListState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        itemsIndexed(displayedPages, key = { _, p -> p.id }) { _, page ->
                            val path = if (session.showOriginal) page.originalImagePath else page.renderedImagePath
                            val bmp = rememberFullPageBitmap(path, "${page.timestamp}_$renderVersion")
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "${page.pageTitle} (${TranslationConfig.targetLabel(page.targetLanguage)})",
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(220.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                }
                            }
                        }
                    }
                } else {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize()
                    ) { index ->
                        val page = displayedPages.getOrNull(index) ?: return@HorizontalPager
                        val path = if (session.showOriginal) page.originalImagePath else page.renderedImagePath
                        val bmp = rememberFullPageBitmap(path, "${page.timestamp}_$renderVersion")
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            contentAlignment = Alignment.Center
                        ) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "${page.pageTitle} (${TranslationConfig.targetLabel(page.targetLanguage)})",
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                CircularProgressIndicator(color = Color.White)
                            }
                        }
                    }
                }
            }

            if (hudVisible) {
                val pageSourceUrl = activePage.sourceUrl.takeIf { it.startsWith("http") } ?: session.webUrl
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                ) {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = session.title,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (session.isVerticalScrollMode) {
                                        "$activeLanguageLabel · Webtoon Scroll · ${safePageIdx + 1} / ${displayedPages.size}"
                                    } else {
                                        "$activeLanguageLabel · Page ${safePageIdx + 1} / ${displayedPages.size}"
                                    },
                                    fontSize = 11.sp,
                                    color = Color(0xFFB4BAC4),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onClose) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close Reader", tint = Color.White)
                            }
                        },
                        actions = {
                            IconButton(onClick = onToggleScrollMode) {
                                Icon(
                                    if (session.isVerticalScrollMode) Icons.Default.ViewCarousel else Icons.Default.SwapVert,
                                    contentDescription = "Switch Swipe / Scroll",
                                    tint = Color.White
                                )
                            }
                            pageSourceUrl?.let { url ->
                                IconButton(onClick = { onContinueWebChapter(url) }) {
                                    Icon(Icons.Default.OpenInBrowser, contentDescription = "Open Source Page", tint = Color.White)
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color(0xE614171D)
                        )
                    )
                    if (distinctLanguages.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xE614171D))
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ReaderLanguageFilterChip(
                                label = "All (${pages.size})",
                                selected = effectiveLanguageFilter == null,
                                onClick = { selectedLanguageFilter = null }
                            )
                            distinctLanguages.forEach { lang ->
                                val count = pages.count { it.targetLanguage == lang }
                                ReaderLanguageFilterChip(
                                    label = "${TranslationConfig.targetLabel(lang)} ($count)",
                                    selected = effectiveLanguageFilter == lang,
                                    onClick = { selectedLanguageFilter = lang }
                                )
                            }
                        }
                    }
                }

                Surface(
                    color = Color(0xE614171D),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            TextButton(onClick = onToggleOriginal) {
                                Icon(
                                    Icons.Default.Compare,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (session.showOriginal) "Translated" else "Original",
                                    color = Color.White,
                                    fontSize = 12.sp
                                )
                            }
                            pageSourceUrl?.let { url ->
                                TextButton(onClick = { onContinueWebChapter(url) }) {
                                    Icon(
                                        Icons.Default.OpenInBrowser,
                                        contentDescription = null,
                                        tint = Color(0xFF93C5FD),
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "Open Source",
                                        color = Color(0xFF93C5FD),
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }

                        Row {
                            IconButton(onClick = { onEditPage(activePage) }) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit Bubbles", tint = Color.White)
                            }
                            IconButton(onClick = { onExportPage(activePage) }) {
                                Icon(Icons.Default.SaveAlt, contentDescription = "Save PNG", tint = Color.White)
                            }
                            IconButton(onClick = { onSharePage(activePage) }) {
                                Icon(Icons.Default.Share, contentDescription = "Share PNG", tint = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun isLegacyLanguage(language: String): Boolean =
    language.isBlank() || TranslationConfig.isLegacyTargetLanguage(language)

private fun languageBadgeText(language: String): String = when {
    language.isBlank() -> "Legacy"
    else -> TranslationConfig.targetShortCode(language).takeIf { it != "?" } ?: language.take(6)
}

@Composable
private fun LibraryLanguagePill(
    language: String,
    overImage: Boolean = false,
    modifier: Modifier = Modifier
) {
    val legacy = isLegacyLanguage(language)
    val bgColor = when {
        overImage && legacy -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.94f)
        overImage -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f)
        legacy -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = when {
        legacy -> MaterialTheme.colorScheme.onTertiaryContainer
        overImage -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    val borderColor = if (legacy) {
        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = bgColor,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = modifier
    ) {
        Text(
            text = languageBadgeText(language),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun ReaderLanguageFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else Color(0xFF232833),
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else Color(0xFF3A4252)
        ),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else Color(0xFFE5E7EB),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun rememberGalleryBitmap(path: String, versionKey: String): Bitmap? {
    val state by produceState<Bitmap?>(initialValue = null, path, versionKey) {
        value = withContext(Dispatchers.IO) {
            val file = File(path)
            if (!file.exists()) return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val sample = ClipboardImageHelper.computeSafeInSampleSize(
                bounds.outWidth.coerceAtLeast(1),
                bounds.outHeight.coerceAtLeast(1),
                maxPixels = 512L * 512L,
                maxShortSide = 420
            )
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }
    }
    return state
}

@Composable
private fun rememberFullPageBitmap(path: String, versionKey: String): Bitmap? {
    val state by produceState<Bitmap?>(initialValue = null, path, versionKey) {
        value = withContext(Dispatchers.IO) {
            val file = File(path)
            if (!file.exists()) return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val sample = ClipboardImageHelper.computeSafeInSampleSize(
                bounds.outWidth.coerceAtLeast(1),
                bounds.outHeight.coerceAtLeast(1)
            )
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }
    }
    return state
}
