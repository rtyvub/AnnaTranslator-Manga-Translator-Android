package com.mangatranslator.app.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.TextType
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Interactive image region editor: displays original or live re-rendered page preview
 * alongside editable cards for every detected speech bubble/SFX, including per-bubble AI re-translation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegionEditorScreen(
    title: String,
    originalBitmap: Bitmap? = null,
    previewBitmap: Bitmap?,
    regions: List<DetectedRegion>,
    reTranslatingRegionId: Int? = null,
    onBack: () -> Unit,
    onReTranslateRegion: (regionId: Int, currentRegions: List<DetectedRegion>) -> Unit = { _, _ -> },
    onRunOcrForBox: suspend (box2d: List<Int>) -> String = { "" },
    onRegionsUpdated: (List<DetectedRegion>) -> Unit,
    onExportPng: () -> Unit,
    onSharePng: () -> Unit
) {
    var editableList by remember(title, originalBitmap) { mutableStateOf(regions) }
    var pendingReTranslatedId by remember(title, originalBitmap) { mutableStateOf<Int?>(null) }
    val hasPendingEdits = editableList != regions
    var showOriginal by remember { mutableStateOf(false) }
    var isDrawMode by remember { mutableStateOf(false) }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragEnd by remember { mutableStateOf<Offset?>(null) }
    var previewContainerSize by remember { mutableStateOf(IntSize.Zero) }
    var runningOcrRegionId by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(reTranslatingRegionId) {
        if (reTranslatingRegionId != null) {
            pendingReTranslatedId = reTranslatingRegionId
        }
    }
    LaunchedEffect(regions, reTranslatingRegionId) {
        val targetId = pendingReTranslatedId
        if (reTranslatingRegionId == null && targetId != null) {
            val fresh = regions.firstOrNull { it.id == targetId }
            if (fresh != null) {
                editableList = editableList.map { r ->
                    if (r.id == targetId) r.copy(englishTranslation = fresh.englishTranslation) else r
                }
            }
            pendingReTranslatedId = null
        }
    }

    Scaffold(
        topBar = {
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                TopAppBar(
                    title = {
                        Column {
                            Text("Edit & Export Page", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                title,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        if (originalBitmap != null) {
                            TextButton(onClick = { showOriginal = !showOriginal }) {
                                Text(if (showOriginal) "Translated" else "Original", fontSize = 11.sp)
                            }
                        }
                        IconButton(onClick = onExportPng) {
                            Icon(Icons.Default.SaveAlt, contentDescription = "Save to Pictures")
                        }
                        IconButton(onClick = onSharePng) {
                            Icon(Icons.Default.Share, contentDescription = "Share PNG")
                        }
                        if (hasPendingEdits) {
                            Button(
                                onClick = { onRegionsUpdated(editableList) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Apply*", fontSize = 12.sp)
                            }
                        } else {
                            FilledTonalButton(
                        enabled = false,
                        onClick = {},
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Apply", fontSize = 12.sp)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                )
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .background(MaterialTheme.colorScheme.background)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.45f)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                val activeBitmap = if ((showOriginal || isDrawMode) && originalBitmap != null) originalBitmap else previewBitmap
                if (activeBitmap != null) {
                    val imageAspect = activeBitmap.width.toFloat() / max(1, activeBitmap.height)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { previewContainerSize = it }
                            .then(
                                if (isDrawMode) {
                                    Modifier.pointerInput(activeBitmap, previewContainerSize) {
                                        detectDragGestures(
                                            onDragStart = { offset ->
                                                dragStart = offset
                                                dragEnd = offset
                                            },
                                            onDrag = { change, _ ->
                                                change.consume()
                                                dragEnd = change.position
                                            },
                                            onDragEnd = {
                                                val s = dragStart
                                                val e = dragEnd
                                                val cw = previewContainerSize.width.toFloat()
                                                val ch = previewContainerSize.height.toFloat()
                                                dragStart = null
                                                dragEnd = null
                                                if (s != null && e != null && cw > 0f && ch > 0f) {
                                                    val containerAspect = cw / ch
                                                    val (dispW, dispH) = if (imageAspect > containerAspect) {
                                                        cw to (cw / imageAspect)
                                                    } else {
                                                        (ch * imageAspect) to ch
                                                    }
                                                    val offX = (cw - dispW) / 2f
                                                    val offY = (ch - dispH) / 2f
                                                    val x1 = ((min(s.x, e.x) - offX) / dispW).coerceIn(0f, 1f)
                                                    val y1 = ((min(s.y, e.y) - offY) / dispH).coerceIn(0f, 1f)
                                                    val x2 = ((max(s.x, e.x) - offX) / dispW).coerceIn(0f, 1f)
                                                    val y2 = ((max(s.y, e.y) - offY) / dispH).coerceIn(0f, 1f)
                                                    if (x2 - x1 >= 0.02f && y2 - y1 >= 0.02f) {
                                                        val newId = (editableList.maxOfOrNull { it.id } ?: 0) + 1
                                                        val newBox = listOf(
                                                            (y1 * 1000f).roundToInt().coerceIn(0, 998),
                                                            (x1 * 1000f).roundToInt().coerceIn(0, 998),
                                                            (y2 * 1000f).roundToInt().coerceIn(1, 1000),
                                                            (x2 * 1000f).roundToInt().coerceIn(1, 1000)
                                                        )
                                                        isDrawMode = false
                                                        scope.launch {
                                                            runningOcrRegionId = newId
                                                            val ocrText = onRunOcrForBox(newBox)
                                                            runningOcrRegionId = null
                                                            val added = DetectedRegion(
                                                                id = newId,
                                                                box2d = newBox,
                                                                originalText = ocrText,
                                                                englishTranslation = ocrText.ifBlank { "Edit text" },
                                                                isVertical = (newBox[2] - newBox[0]) > (newBox[3] - newBox[1]) * 1.15f,
                                                                ocrConfidence = if (ocrText.isBlank()) 0.25f else 0.75f
                                                            )
                                                            editableList = editableList + added
                                                        }
                                                    }
                                                }
                                            }
                                        )
                                    }
                                } else Modifier
                            )
                    ) {
                        Image(
                            bitmap = activeBitmap.asImageBitmap(),
                            contentDescription = if (showOriginal) "Original comic page" else "Edited translated preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (isDrawMode && dragStart != null && dragEnd != null) {
                            val s = dragStart!!
                            val e = dragEnd!!
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawRect(
                                    color = Color(0x332B4C7E),
                                    topLeft = Offset(min(s.x, e.x), min(s.y, e.y)),
                                    size = Size(kotlin.math.abs(e.x - s.x), kotlin.math.abs(e.y - s.y))
                                )
                                drawRect(
                                    color = Color(0xFF2B4C7E),
                                    topLeft = Offset(min(s.x, e.x), min(s.y, e.y)),
                                    size = Size(kotlin.math.abs(e.x - s.x), kotlin.math.abs(e.y - s.y)),
                                    style = Stroke(width = 3f)
                                )
                            }
                        }
                    }
                } else {
                    Text("Preview unavailable", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Detected Regions (${editableList.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = isDrawMode,
                        onClick = { isDrawMode = !isDrawMode },
                        leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp)) },
                        label = { Text(if (isDrawMode) "Drag on Image…" else "Add Region", fontSize = 11.sp) }
                    )
                    Text(
                        text = "Tap Apply",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.55f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(editableList, key = { idx, r -> "${r.id}_$idx" }) { index, region ->
                    val isReTranslating = reTranslatingRegionId == region.id
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        colors = CardDefaults.cardColors(
                            containerColor = if (region.isHidden) {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                        )
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "#${index + 1} · ${region.textType.name}" +
                                        if (region.ocrConfidence < 0.6f || region.confidence < 0.45f) " · Uncertain" else "",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (region.ocrConfidence < 0.6f || region.confidence < 0.45f) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            runningOcrRegionId = region.id
                                            val freshOcr = onRunOcrForBox(region.box2d)
                                            runningOcrRegionId = null
                                            if (freshOcr.isNotBlank()) {
                                                editableList = editableList.map { r ->
                                                    if (r.id == region.id) r.copy(originalText = freshOcr, ocrConfidence = 0.85f) else r
                                                }
                                            }
                                        }
                                    },
                                    enabled = runningOcrRegionId == null,
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(13.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text(if (runningOcrRegionId == region.id) "OCR…" else "Re-OCR", fontSize = 11.sp)
                                }
                                if (region.originalText.isNotBlank()) {
                                    TextButton(
                                        onClick = { onReTranslateRegion(region.id, editableList) },
                                        enabled = reTranslatingRegionId == null,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        if (isReTranslating) {
                                            CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Retrying…", fontSize = 11.sp)
                                        } else {
                                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Re-translate", fontSize = 11.sp)
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        editableList = editableList.toMutableList().also {
                                            it[index] = region.copy(isHidden = !region.isHidden)
                                        }
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        if (region.isHidden) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "Toggle Region Visibility",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = region.originalText,
                                onValueChange = { updatedOrig ->
                                    editableList = editableList.toMutableList().also {
                                        it[index] = region.copy(originalText = updatedOrig)
                                    }
                                },
                                label = { Text("Source OCR Text") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                maxLines = 2
                            )

                            OutlinedTextField(
                                value = region.englishTranslation,
                                onValueChange = { updated ->
                                    editableList = editableList.toMutableList().also {
                                        it[index] = region.copy(englishTranslation = updated)
                                    }
                                },
                                label = { Text("Translated Text") },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                maxLines = 3
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 6.dp)
                            ) {
                                Text("Scale: ${"%.1f".format(region.fontScale)}x", fontSize = 12.sp)
                                Slider(
                                    value = region.fontScale,
                                    onValueChange = { scale ->
                                        editableList = editableList.toMutableList().also {
                                            it[index] = region.copy(fontScale = scale)
                                        }
                                    },
                                    valueRange = 0.6f..1.8f,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 8.dp)
                                )
                                FilterChip(
                                    selected = region.textType == TextType.SFX,
                                    onClick = {
                                        val nextType = if (region.textType == TextType.SFX) TextType.DIALOGUE else TextType.SFX
                                        editableList = editableList.toMutableList().also {
                                            it[index] = region.copy(textType = nextType)
                                        }
                                    },
                                    label = { Text("SFX", fontSize = 11.sp) }
                                )
                            }

                            // Reposition controls & non-destructive original-art preservation toggle
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Move:", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    IconButton(
                                        onClick = {
                                            editableList = editableList.toMutableList().also {
                                                it[index] = region.copy(offsetXNorm = (region.offsetXNorm - 0.015f).coerceIn(-0.25f, 0.25f))
                                            }
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Move Left", modifier = Modifier.size(14.dp))
                                    }
                                    IconButton(
                                        onClick = {
                                            editableList = editableList.toMutableList().also {
                                                it[index] = region.copy(offsetYNorm = (region.offsetYNorm - 0.015f).coerceIn(-0.25f, 0.25f))
                                            }
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.ArrowUpward, contentDescription = "Move Up", modifier = Modifier.size(14.dp))
                                    }
                                    IconButton(
                                        onClick = {
                                            editableList = editableList.toMutableList().also {
                                                it[index] = region.copy(offsetYNorm = (region.offsetYNorm + 0.015f).coerceIn(-0.25f, 0.25f))
                                            }
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.ArrowDownward, contentDescription = "Move Down", modifier = Modifier.size(14.dp))
                                    }
                                    IconButton(
                                        onClick = {
                                            editableList = editableList.toMutableList().also {
                                                it[index] = region.copy(offsetXNorm = (region.offsetXNorm + 0.015f).coerceIn(-0.25f, 0.25f))
                                            }
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Move Right", modifier = Modifier.size(14.dp))
                                    }
                                }

                                FilterChip(
                                    selected = region.preserveOriginalArtwork,
                                    onClick = {
                                        editableList = editableList.toMutableList().also {
                                            it[index] = region.copy(preserveOriginalArtwork = !region.preserveOriginalArtwork)
                                        }
                                    },
                                    label = { Text("Keep Orig Art", fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
