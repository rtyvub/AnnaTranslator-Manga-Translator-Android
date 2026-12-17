package com.mangatranslator.app.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.webkit.CookieManager
import com.mangatranslator.app.core.LanSecurityInterceptor
import com.mangatranslator.app.core.NetworkResult
import com.mangatranslator.app.core.executeCancellable
import com.mangatranslator.app.data.export.ClipboardImageHelper
import com.mangatranslator.app.data.export.ImageExporter
import com.mangatranslator.app.data.local.AppDatabase
import com.mangatranslator.app.data.local.TranslationHistoryEntity
import com.mangatranslator.app.domain.engine.GeminiTranslationEngine
import com.mangatranslator.app.domain.engine.OpenAITranslationEngine
import com.mangatranslator.app.domain.engine.ProviderRegistry
import com.mangatranslator.app.domain.engine.SelfHostedMangaTranslatorEngine
import com.mangatranslator.app.domain.engine.TextBatchTranslator
import com.mangatranslator.app.domain.engine.TranslationEngine
import com.mangatranslator.app.domain.model.ApiProvider
import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.PipelineMetrics
import com.mangatranslator.app.domain.model.ProcessingMode
import com.mangatranslator.app.domain.model.ReadingOrder
import com.mangatranslator.app.domain.model.TranslationConfig
import kotlinx.coroutines.CancellationException
import com.mangatranslator.app.imageprocessing.BubbleInpainter
import com.mangatranslator.app.imageprocessing.CanvasTypesetter
import com.mangatranslator.app.imageprocessing.SplitMobilePipeline
import com.mangatranslator.app.ml.ComicDetector
import com.mangatranslator.app.ml.MlKitCjkOcrEngine
import com.mangatranslator.app.ml.OnnxComicDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit

class TranslationRepository(
    private val context: Context,
    private val geminiEngine: GeminiTranslationEngine = GeminiTranslationEngine(),
    private val openAIEngine: OpenAITranslationEngine = OpenAITranslationEngine(),
    private val textTranslator: TextBatchTranslator = TextBatchTranslator(),
    private val selfHostedEngine: SelfHostedMangaTranslatorEngine = SelfHostedMangaTranslatorEngine(),
    private val inpainter: BubbleInpainter = BubbleInpainter(),
    private val typesetter: CanvasTypesetter = CanvasTypesetter(),
    private val detector: ComicDetector = OnnxComicDetector(context),
    private val ocrEngine: MlKitCjkOcrEngine = MlKitCjkOcrEngine(),
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(LanSecurityInterceptor())
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()
) {
    private val historyDao = AppDatabase.getInstance(context).historyDao()
    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val splitPipeline by lazy {
        SplitMobilePipeline(
            detector = detector,
            ocrEngine = ocrEngine,
            textTranslator = textTranslator,
            inpainter = inpainter,
            typesetter = typesetter
        )
    }

    fun observeHistory(): Flow<List<TranslationHistoryEntity>> = historyDao.observeAll()

    suspend fun getHistoryItem(id: Long): TranslationHistoryEntity? = historyDao.getById(id)

    fun decodeRegionsJson(regionsJson: String): List<DetectedRegion> {
        if (regionsJson.isBlank()) return emptyList()
        return runCatching {
            jsonCodec.decodeFromString<List<DetectedRegion>>(regionsJson)
        }.getOrDefault(emptyList())
    }

    suspend fun translateImage(
        originalBitmap: Bitmap,
        config: TranslationConfig,
        sourceUrl: String = "",
        pageTitle: String = "Comic Page",
        sessionGroup: String = "",
        pageOrder: Int = 0,
        previousPageContext: List<String> = emptyList(),
        seriesCastContext: String = "",
        onBeforeRemoteCall: suspend () -> Unit = {},
        onStageProgress: (String) -> Unit = {}
    ): NetworkResult<TranslatedPageResult> = withContext(Dispatchers.Default) {
        val totalStartNs = System.nanoTime()
        val backendKey = buildBackendSignature(config)
        val sourceHash = ImageExporter.computeBitmapSha256(originalBitmap)

        // Check persistent Room cache first (skipped in RAM-only Incognito Mode)
        if (config.enableTranslationCache && !config.incognitoMode) {
            val cached = historyDao.findCachedByHash(sourceHash, backendKey)
            if (cached != null) {
                val renderedFile = File(cached.renderedImagePath)
                val cachedBmp = if (renderedFile.exists()) BitmapFactory.decodeFile(renderedFile.absolutePath) else null
                if (cachedBmp != null) {
                    val regions = decodeRegionsJson(cached.regionsJson)
                    return@withContext NetworkResult.Success(
                        TranslatedPageResult(
                            historyId = cached.id,
                            translatedBitmap = cachedBmp,
                            dataUri = if (sourceUrl.startsWith("http")) bitmapToDataUri(cachedBmp) else "",
                            renderedFilePath = cached.renderedImagePath,
                            sourceHash = sourceHash,
                            configSignature = backendKey,
                            regionCount = regions.size,
                            readingOrder = cached.readingOrder,
                            regions = regions,
                            metrics = PipelineMetrics(
                                detectMs = cached.detectMs,
                                ocrMs = cached.ocrMs,
                                translateMs = cached.translateMs,
                                inpaintMs = cached.inpaintMs,
                                renderMs = cached.renderMs,
                                totalMs = 5L,
                                backendLabel = "${cached.backendMode} (Cached)",
                                acceleratorLabel = "Room SQLite Hit",
                                modelUsed = cached.modelName,
                                imageWidth = cachedBmp.width,
                                imageHeight = cachedBmp.height,
                                regionCount = regions.size
                            ),
                            fromCache = true,
                            extractedLinesForContext = SplitMobilePipeline.formatCarryoverDialogueLines(regions)
                        )
                    )
                }
            }
        }

        if (config.processingMode == ProcessingMode.SELF_HOSTED_GPU) {
            onBeforeRemoteCall()
            return@withContext runSelfHostedPipeline(
                originalBitmap = originalBitmap,
                config = config,
                sourceUrl = sourceUrl,
                sourceHash = sourceHash,
                backendKey = backendKey,
                pageTitle = pageTitle,
                sessionGroup = sessionGroup,
                pageOrder = pageOrder,
                totalStartNs = totalStartNs,
                onStageProgress = onStageProgress
            )
        }

        if (config.apiKey.isBlank()) {
            return@withContext NetworkResult.Error("API Key is missing. Configure an AI provider in Settings.")
        }

        // Run Split Mobile Pipeline: ONNX INT8 Detector -> ML Kit CJK OCR -> Text-Only AI -> Inpaint -> Typeset
        val splitResult = splitPipeline.processPage(
            originalBitmap = originalBitmap,
            config = config,
            previousPageContext = previousPageContext,
            seriesCastContext = seriesCastContext,
            onBeforeRemoteCall = onBeforeRemoteCall,
            onStageProgress = onStageProgress
        )

        when (splitResult) {
            is NetworkResult.Success -> {
                val data = splitResult.data
                return@withContext persistAndReturnResult(
                    originalBitmap = originalBitmap,
                    inpaintedBitmap = data.inpaintedBaseBitmap,
                    finalBitmap = data.finalRenderedBitmap,
                    regions = data.response.blocks,
                    readingOrder = data.response.readingOrder.name,
                    metrics = data.metrics,
                    sourceUrl = sourceUrl,
                    sourceHash = sourceHash,
                    backendKey = backendKey,
                    pageTitle = pageTitle,
                    sessionGroup = sessionGroup,
                    pageOrder = pageOrder,
                    modelName = config.modelName,
                    isIncognito = config.incognitoMode || !config.autoSaveToGallery,
                    glossaryUpdates = data.glossaryUpdates
                )
            }
            is NetworkResult.Error -> {
                val recoverableEmpty = splitResult.message == "NO_LOCAL_DETECTIONS" ||
                    splitResult.message == "NO_LOCAL_OCR_TEXT"

                if (recoverableEmpty && config.multimodalFallbackWhenEmpty) {
                    val modelSpec = ProviderRegistry.resolveModelSpec(config.provider, config.modelName)
                    if (modelSpec.supportsVision) {
                        onBeforeRemoteCall()
                        return@withContext runMultimodalFallback(
                            originalBitmap = originalBitmap,
                            config = config,
                            sourceUrl = sourceUrl,
                            sourceHash = sourceHash,
                            backendKey = backendKey,
                            pageTitle = pageTitle,
                            sessionGroup = sessionGroup,
                            pageOrder = pageOrder,
                            totalStartNs = totalStartNs,
                            onStageProgress = onStageProgress
                        )
                    } else {
                        return@withContext NetworkResult.Error(
                            "On-device detector found 0 regions and ${config.provider.displayName} (${config.modelName}) is text-only. Lower detection confidence or switch to Google Gemini for raw image fallback."
                        )
                    }
                }

                val readableErr = when (splitResult.message) {
                    "NO_LOCAL_DETECTIONS" -> "No speech bubbles or text regions detected (try lowering confidence threshold or enabling Vision Fallback)."
                    "NO_LOCAL_OCR_TEXT" -> "Detected bubbles but offline OCR found no readable text."
                    else -> splitResult.message
                }
                return@withContext NetworkResult.Error(readableErr, splitResult.cause)
            }
            is NetworkResult.Loading -> NetworkResult.Loading
        }
    }

    private suspend fun runSelfHostedPipeline(
        originalBitmap: Bitmap,
        config: TranslationConfig,
        sourceUrl: String,
        sourceHash: String,
        backendKey: String,
        pageTitle: String,
        sessionGroup: String,
        pageOrder: Int,
        totalStartNs: Long,
        onStageProgress: (String) -> Unit
    ): NetworkResult<TranslatedPageResult> {
        onStageProgress("Uploading page to PC GPU (${config.selfHostedDetector} + LaMa)…")
        return when (val res = selfHostedEngine.translatePage(originalBitmap, config)) {
            is NetworkResult.Error -> res
            is NetworkResult.Loading -> NetworkResult.Loading
            is NetworkResult.Success -> {
                val data = res.data
                if (data.isDirectRenderedImage && data.preRenderedBitmap != null) {
                    val totalMs = (System.nanoTime() - totalStartNs) / 1_000_000L
                    persistAndReturnResult(
                        originalBitmap = originalBitmap,
                        inpaintedBitmap = originalBitmap,
                        finalBitmap = data.preRenderedBitmap,
                        regions = emptyList(),
                        readingOrder = ReadingOrder.RTL.name,
                        metrics = PipelineMetrics(
                            translateMs = data.serverMs,
                            totalMs = totalMs,
                            backendLabel = "PC GPU Direct PNG",
                            acceleratorLabel = config.selfHostedDetector,
                            modelUsed = "${config.selfHostedDetector}/${config.selfHostedTranslator}",
                            imageWidth = originalBitmap.width,
                            imageHeight = originalBitmap.height,
                            regionCount = 0
                        ),
                        sourceUrl = sourceUrl,
                        sourceHash = sourceHash,
                        backendKey = backendKey,
                        pageTitle = pageTitle,
                        sessionGroup = sessionGroup,
                        pageOrder = pageOrder,
                        modelName = "${config.selfHostedDetector}/${config.selfHostedTranslator}",
                        isIncognito = config.incognitoMode || !config.autoSaveToGallery
                    )
                } else {
                    onStageProgress("Applying PC LaMa patches & rendering text…")
                    val inpaintStart = System.nanoTime()
                    val (inpaintedBmp, updatedRegions) = inpainter.inpaintRegions(originalBitmap, data.response.blocks)
                    val inpaintMs = (System.nanoTime() - inpaintStart) / 1_000_000L

                    val renderStart = System.nanoTime()
                    val finalBmp = typesetter.renderTypesetText(inpaintedBmp, updatedRegions, config)
                    val renderMs = (System.nanoTime() - renderStart) / 1_000_000L
                    val totalMs = (System.nanoTime() - totalStartNs) / 1_000_000L

                    persistAndReturnResult(
                        originalBitmap = originalBitmap,
                        inpaintedBitmap = inpaintedBmp,
                        finalBitmap = finalBmp,
                        regions = updatedRegions,
                        readingOrder = data.response.readingOrder.name,
                        metrics = PipelineMetrics(
                            translateMs = data.serverMs,
                            inpaintMs = inpaintMs,
                            renderMs = renderMs,
                            totalMs = totalMs,
                            backendLabel = "PC GPU LaMa + Editable",
                            acceleratorLabel = config.selfHostedDetector,
                            modelUsed = "${config.selfHostedDetector}/${config.selfHostedTranslator}",
                            imageWidth = originalBitmap.width,
                            imageHeight = originalBitmap.height,
                            regionCount = updatedRegions.size
                        ),
                        sourceUrl = sourceUrl,
                        sourceHash = sourceHash,
                        backendKey = backendKey,
                        pageTitle = pageTitle,
                        sessionGroup = sessionGroup,
                        pageOrder = pageOrder,
                        modelName = "${config.selfHostedDetector}/${config.selfHostedTranslator}",
                        isIncognito = config.incognitoMode || !config.autoSaveToGallery
                    )
                }
            }
        }
    }

    private suspend fun runMultimodalFallback(
        originalBitmap: Bitmap,
        config: TranslationConfig,
        sourceUrl: String,
        sourceHash: String,
        backendKey: String,
        pageTitle: String,
        sessionGroup: String,
        pageOrder: Int,
        totalStartNs: Long,
        onStageProgress: (String) -> Unit
    ): NetworkResult<TranslatedPageResult> {
        onStageProgress("Switching to Vision API fallback (${config.modelName})…")
        val aiStartNs = System.nanoTime()
        val engine: TranslationEngine = when (config.provider) {
            ApiProvider.GEMINI -> geminiEngine
            ApiProvider.DEEPSEEK -> OpenAITranslationEngine(ApiProvider.DEEPSEEK, httpClient)
            else -> return NetworkResult.Error("${config.provider.displayName} is text-only; Vision fallback requires Google Gemini.")
        }

        return when (val resp = engine.translateImage(originalBitmap, config)) {
            is NetworkResult.Error -> resp
            is NetworkResult.Loading -> NetworkResult.Loading
            is NetworkResult.Success -> {
                val aiMs = (System.nanoTime() - aiStartNs) / 1_000_000L
                val blocks = resp.data.blocks
                if (blocks.isEmpty()) {
                    return NetworkResult.Error("No dialogue or text detected on this page.")
                }

                val inpaintStart = System.nanoTime()
                val (inpaintedBmp, updatedRegions) = inpainter.inpaintRegions(originalBitmap, blocks)
                val inpaintMs = (System.nanoTime() - inpaintStart) / 1_000_000L

                val renderStart = System.nanoTime()
                val finalBmp = typesetter.renderTypesetText(inpaintedBmp, updatedRegions, config)
                val renderMs = (System.nanoTime() - renderStart) / 1_000_000L
                val totalMs = (System.nanoTime() - totalStartNs) / 1_000_000L

                persistAndReturnResult(
                    originalBitmap = originalBitmap,
                    inpaintedBitmap = inpaintedBmp,
                    finalBitmap = finalBmp,
                    regions = updatedRegions,
                    readingOrder = resp.data.readingOrder.name,
                    metrics = PipelineMetrics(
                        translateMs = aiMs,
                        inpaintMs = inpaintMs,
                        renderMs = renderMs,
                        totalMs = totalMs,
                        backendLabel = "Vision Fallback",
                        acceleratorLabel = config.provider.name,
                        modelUsed = config.modelName,
                        imageWidth = originalBitmap.width,
                        imageHeight = originalBitmap.height,
                        regionCount = updatedRegions.size
                    ),
                    sourceUrl = sourceUrl,
                    sourceHash = sourceHash,
                    backendKey = backendKey,
                    pageTitle = pageTitle,
                    sessionGroup = sessionGroup,
                    pageOrder = pageOrder,
                    modelName = config.modelName,
                    isIncognito = config.incognitoMode || !config.autoSaveToGallery
                )
            }
        }
    }

    private suspend fun persistAndReturnResult(
        originalBitmap: Bitmap,
        inpaintedBitmap: Bitmap,
        finalBitmap: Bitmap,
        regions: List<DetectedRegion>,
        readingOrder: String,
        metrics: PipelineMetrics,
        sourceUrl: String,
        sourceHash: String,
        backendKey: String,
        pageTitle: String,
        sessionGroup: String,
        pageOrder: Int,
        modelName: String,
        isIncognito: Boolean = false,
        glossaryUpdates: List<TextBatchTranslator.SeriesGlossaryEntry> = emptyList()
    ): NetworkResult<TranslatedPageResult> {
        val dialogueLines = SplitMobilePipeline.formatCarryoverDialogueLines(regions)
        if (isIncognito) {
            // RAM-Only Incognito Mode: do not save PNGs or history rows to persistent disk storage
            return NetworkResult.Success(
                TranslatedPageResult(
                    historyId = -1L,
                    translatedBitmap = finalBitmap,
                    dataUri = if (sourceUrl.startsWith("http")) bitmapToDataUri(finalBitmap) else "",
                    renderedFilePath = "",
                    sourceHash = sourceHash,
                    configSignature = backendKey,
                    regionCount = regions.size,
                    readingOrder = readingOrder,
                    regions = regions,
                    metrics = metrics,
                    fromCache = false,
                    extractedLinesForContext = dialogueLines,
                    glossaryUpdates = glossaryUpdates
                )
            )
        }

        val origPath = ImageExporter.saveInternalPng(context, originalBitmap, "orig")
        val inpaintPath = ImageExporter.saveInternalPng(context, inpaintedBitmap, "inpaint")
        val renderedPath = ImageExporter.saveInternalPng(context, finalBitmap, "rendered")

        val entity = TranslationHistoryEntity(
            sourceUrl = sourceUrl,
            sourceHash = sourceHash,
            pageTitle = pageTitle,
            backendMode = backendKey,
            modelName = modelName,
            readingOrder = readingOrder,
            regionCount = regions.size,
            regionsJson = jsonCodec.encodeToString(regions),
            originalImagePath = origPath,
            inpaintedImagePath = inpaintPath,
            renderedImagePath = renderedPath,
            detectMs = metrics.detectMs,
            ocrMs = metrics.ocrMs,
            translateMs = metrics.translateMs,
            inpaintMs = metrics.inpaintMs,
            renderMs = metrics.renderMs,
            totalMs = metrics.totalMs,
            sessionGroup = sessionGroup,
            pageOrder = pageOrder
        )
        val insertedId = historyDao.insert(entity)

        return NetworkResult.Success(
            TranslatedPageResult(
                historyId = insertedId,
                translatedBitmap = finalBitmap,
                dataUri = if (sourceUrl.startsWith("http")) bitmapToDataUri(finalBitmap) else "",
                renderedFilePath = renderedPath,
                sourceHash = sourceHash,
                configSignature = backendKey,
                regionCount = regions.size,
                readingOrder = readingOrder,
                regions = regions,
                metrics = metrics,
                fromCache = false,
                extractedLinesForContext = dialogueLines,
                glossaryUpdates = glossaryUpdates
            )
        )
    }

    suspend fun runOcrOnCrop(
        pageBitmap: Bitmap,
        box2d: List<Int>,
        config: TranslationConfig
    ): String = ocrEngine.recognizeManualCrop(pageBitmap, box2d, config.sourceLanguage)

    suspend fun reTranslateSingleRegion(
        targetRegion: DetectedRegion,
        surroundingRegions: List<DetectedRegion>,
        readingOrder: ReadingOrder,
        config: TranslationConfig
    ): NetworkResult<String> {
        return textTranslator.reTranslateSingleRegion(
            targetRegion = targetRegion,
            surroundingRegions = surroundingRegions,
            readingOrder = readingOrder,
            config = config
        )
    }

    /**
     * Re-renders edited regions instantaneously onto the saved clean inpainted base bitmap (<20ms).
     * When any region opts into `preserveOriginalArtwork`, cleanly restores original source pixels for that patch
     * so original SFX brush lettering stays intact alongside the nearby English caption.
     */
    suspend fun reRenderEditedPage(
        historyId: Long,
        updatedRegions: List<DetectedRegion>,
        config: TranslationConfig? = null,
        includeDataUri: Boolean = true
    ): Result<Pair<Bitmap, String>> = withContext(Dispatchers.Default) {
        runCatching {
            val entity = historyDao.getById(historyId)
                ?: throw IllegalStateException("History entry #$historyId not found")
            val inpaintedBmp = BitmapFactory.decodeFile(entity.inpaintedImagePath)
            val origBmp = BitmapFactory.decodeFile(entity.originalImagePath)
            val workingBase = (inpaintedBmp ?: origBmp)?.copy(Bitmap.Config.ARGB_8888, true)
                ?: throw IllegalStateException("Saved base image missing")

            if (origBmp != null && updatedRegions.any { it.preserveOriginalArtwork }) {
                val canvas = android.graphics.Canvas(workingBase)
                val w = workingBase.width.toFloat()
                val h = workingBase.height.toFloat()
                for (region in updatedRegions) {
                    if (!region.preserveOriginalArtwork) continue
                    val b = region.toNormalizedBox()
                    val r = android.graphics.Rect(
                        (b.xmin * w).toInt().coerceIn(0, workingBase.width - 1),
                        (b.ymin * h).toInt().coerceIn(0, workingBase.height - 1),
                        (b.xmax * w).toInt().coerceIn(1, workingBase.width),
                        (b.ymax * h).toInt().coerceIn(1, workingBase.height)
                    )
                    if (r.width() > 0 && r.height() > 0) {
                        canvas.drawBitmap(origBmp, r, r, null)
                    }
                }
            }

            val reRendered = typesetter.renderTypesetText(workingBase, updatedRegions, config)
            workingBase.recycle()
            inpaintedBmp?.recycle()
            origBmp?.recycle()

            val newRenderedPath = ImageExporter.saveInternalPng(context, reRendered, "rendered_edit")
            val oldFile = File(entity.renderedImagePath)
            if (oldFile.exists() && oldFile.absolutePath != newRenderedPath) {
                oldFile.delete()
            }

            historyDao.update(
                entity.copy(
                    regionCount = updatedRegions.count { !it.isHidden },
                    regionsJson = jsonCodec.encodeToString(updatedRegions),
                    renderedImagePath = newRenderedPath,
                    timestamp = System.currentTimeMillis()
                )
            )
            reRendered to (if (includeDataUri) bitmapToDataUri(reRendered) else "")
        }
    }

    suspend fun reRenderInMemoryPage(
        originalBitmap: Bitmap,
        updatedRegions: List<DetectedRegion>,
        config: TranslationConfig? = null,
        includeDataUri: Boolean = true
    ): Result<Pair<Bitmap, String>> = withContext(Dispatchers.Default) {
        runCatching {
            val (inpaintedBmp, processedRegions) = inpainter.inpaintRegions(originalBitmap, updatedRegions)
            val reRendered = typesetter.renderTypesetText(inpaintedBmp, processedRegions, config)
            inpaintedBmp.recycle()
            reRendered to (if (includeDataUri) bitmapToDataUri(reRendered) else "")
        }
    }

    suspend fun deleteHistoryItem(entity: TranslationHistoryEntity) = withContext(Dispatchers.IO) {
        listOf(entity.originalImagePath, entity.inpaintedImagePath, entity.renderedImagePath).forEach { path ->
            runCatching { File(path).takeIf { it.exists() }?.delete() }
        }
        historyDao.deleteById(entity.id)
    }

    suspend fun clearAllHistory() = withContext(Dispatchers.IO) {
        historyDao.clearAll()
        val dir = File(context.filesDir, "translations")
        if (dir.exists()) dir.listFiles()?.forEach { it.delete() }
    }

    /**
     * Persists an already-translated in-memory page into the local Library database and storage.
     * Used when "Auto-Save Translated Pages to Gallery" is turned OFF and the user manually chooses Save.
     */
    suspend fun saveManualPageToLibrary(
        originalBitmap: Bitmap,
        translatedBitmap: Bitmap,
        regions: List<DetectedRegion>,
        config: TranslationConfig,
        sourceUrl: String = "",
        pageTitle: String = "Comic Page",
        sessionGroup: String = "",
        pageOrder: Int = 0,
        readingOrder: ReadingOrder = ReadingOrder.RTL,
        metrics: PipelineMetrics = PipelineMetrics(),
        modelNameOverride: String? = null
    ): TranslationHistoryEntity = withContext(Dispatchers.IO) {
        val sourceHash = ImageExporter.computeBitmapSha256(originalBitmap)
        val inpaintedBmp = withContext(Dispatchers.Default) {
            inpainter.inpaintRegions(originalBitmap, regions).first
        }
        val origPath = ImageExporter.saveInternalPng(context, originalBitmap, "orig")
        val inpaintPath = try {
            ImageExporter.saveInternalPng(context, inpaintedBmp, "inpaint")
        } finally {
            if (!inpaintedBmp.isRecycled && inpaintedBmp !== originalBitmap) {
                inpaintedBmp.recycle()
            }
        }
        val renderedPath = ImageExporter.saveInternalPng(context, translatedBitmap, "rendered")
        val entity = TranslationHistoryEntity(
            sourceUrl = sourceUrl,
            sourceHash = sourceHash,
            pageTitle = pageTitle.ifBlank { "Comic Page" },
            backendMode = config.processingMode.name,
            modelName = modelNameOverride ?: buildBackendSignature(config),
            readingOrder = readingOrder.name,
            regionCount = regions.count { !it.isHidden },
            regionsJson = jsonCodec.encodeToString(regions),
            originalImagePath = origPath,
            inpaintedImagePath = inpaintPath,
            renderedImagePath = renderedPath,
            detectMs = metrics.detectMs,
            ocrMs = metrics.ocrMs,
            translateMs = metrics.translateMs,
            inpaintMs = metrics.inpaintMs,
            renderMs = metrics.renderMs,
            totalMs = metrics.totalMs,
            sessionGroup = sessionGroup,
            pageOrder = pageOrder
        )
        val insertedId = historyDao.insert(entity)
        entity.copy(id = insertedId)
    }

    data class FetchedBitmapSelection(
        val bitmap: Bitmap,
        val resolvedUrl: String,
        val sha256: String
    )

    suspend fun fetchBestBitmapForTarget(
        primaryUrl: String,
        candidateUrls: List<String>,
        refererUrl: String? = null,
        userAgent: String? = null,
        bypassHttpCache: Boolean = true
    ): FetchedBitmapSelection? = withContext(Dispatchers.IO) {
        val ordered = (listOf(primaryUrl) + candidateUrls).filter { it.isNotBlank() }.distinct()
        var bestBmp: Bitmap? = null
        var bestUrl = primaryUrl

        for (candidate in ordered) {
            val decoded = fetchBitmapFromSource(candidate, refererUrl, userAgent, bypassHttpCache) ?: continue
            val area = decoded.width.toLong() * decoded.height.toLong()
            val prevBest = bestBmp
            if (prevBest == null || area > prevBest.width.toLong() * prevBest.height.toLong()) {
                prevBest?.recycle()
                bestBmp = decoded
                bestUrl = candidate
            } else {
                decoded.recycle()
            }
            // Stop early once we have a genuine full-res comic image (width >= 480px)
            if (bestBmp.width >= 480 && bestBmp.height >= 480) {
                break
            }
        }
        val finalBmp = bestBmp ?: return@withContext null
        val sha = ImageExporter.computeBitmapSha256(finalBmp)
        FetchedBitmapSelection(bitmap = finalBmp, resolvedUrl = bestUrl, sha256 = sha)
    }

    /**
     * Fetches image bitmaps from Data URIs, `file:///android_asset/`, `content://` Share/Gallery URIs,
     * or HTTP/HTTPS URLs while preserving WebView cookies & Referer headers to defeat hotlink protection.
     */
    suspend fun fetchBitmapFromSource(
        imageSource: String,
        refererUrl: String? = null,
        userAgent: String? = null,
        bypassHttpCache: Boolean = false
    ): Bitmap? = withContext(Dispatchers.IO) {
        try {
            when {
                imageSource.startsWith("data:image") -> {
                    val base64Data = imageSource.substringAfter("base64,")
                    val decoded = Base64.decode(base64Data, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(decoded, 0, decoded.size)
                }
                imageSource.startsWith("file:///android_asset/") -> {
                    val assetPath = imageSource.removePrefix("file:///android_asset/")
                    context.assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
                }
                imageSource.startsWith("content://") || imageSource.startsWith("file://") -> {
                    context.contentResolver.openInputStream(Uri.parse(imageSource))?.use {
                        BitmapFactory.decodeStream(it)
                    }
                }
                else -> {
                    val reqBuilder = Request.Builder().url(imageSource)
                    if (bypassHttpCache) {
                        reqBuilder.cacheControl(CacheControl.Builder().noCache().build())
                    }
                    runCatching { CookieManager.getInstance().getCookie(imageSource) }
                        .getOrNull()?.takeIf { it.isNotBlank() }?.let { reqBuilder.addHeader("Cookie", it) }
                    refererUrl?.takeIf { it.startsWith("http") }?.let { reqBuilder.addHeader("Referer", it) }
                    userAgent?.takeIf { it.isNotBlank() }?.let { reqBuilder.addHeader("User-Agent", it) }

                    httpClient.executeCancellable(reqBuilder.build()) { response ->
                        if (!response.isSuccessful) return@executeCancellable null
                        val bytes = response.body?.bytes() ?: return@executeCancellable null
                        ClipboardImageHelper.decodeBytesCompat(bytes)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun testConnection(config: TranslationConfig): NetworkResult<String> {
        if (config.apiKey.isBlank()) {
            return NetworkResult.Error("API Key cannot be blank.")
        }
        return when (config.provider) {
            ApiProvider.GEMINI -> geminiEngine.testConnection(config.apiKey, config.modelName)
            ApiProvider.DEEPSEEK -> openAIEngine.testConnection(config.apiKey, config.modelName)
            ApiProvider.DEEPL -> textTranslator.testDeepLConnection(config.apiKey)
            ApiProvider.SARVAM -> textTranslator.testSarvamConnection(config.apiKey, config.modelName)
        }
    }

    suspend fun testSelfHostedServer(serverUrl: String): NetworkResult<String> =
        selfHostedEngine.testServerConnection(serverUrl)

    suspend fun exportHistoryToGallery(entity: TranslationHistoryEntity): Result<Uri> {
        val bmp = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(entity.renderedImagePath) }
            ?: return Result.failure(IllegalStateException("Rendered image file not found"))
        return ImageExporter.exportToGallery(context, bmp)
    }

    suspend fun createShareIntentForHistory(entity: TranslationHistoryEntity) = withContext(Dispatchers.IO) {
        val bmp = BitmapFactory.decodeFile(entity.renderedImagePath)
            ?: return@withContext Result.failure(IllegalStateException("Rendered image file not found"))
        ImageExporter.createShareIntent(context, bmp, entity.pageTitle)
    }

    fun close() {
        detector.close()
        ocrEngine.close()
    }

    private fun buildBackendSignature(config: TranslationConfig): String {
        return listOf(
            "pipe_v3",
            config.processingMode.name,
            config.provider.name,
            config.sourceLanguage.name,
            config.targetLanguage,
            config.hindiStyle,
            config.sfxTranslationMode.name,
            config.qualityMode.name,
            config.selfHostedRenderMode,
            config.modelName,
            config.comicFontStyle.name,
            config.allCapsEnglish.toString(),
            config.genreTone,
            config.isMatureUncensored.toString(),
            config.preserveHonorifics.toString(),
            config.glossaryEntries.trim().hashCode().toString()
        ).joinToString(":")
    }

    private fun bitmapToDataUri(bitmap: Bitmap): String {
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        val base64 = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
        return "data:image/png;base64,$base64"
    }
}

data class TranslatedPageResult(
    val historyId: Long,
    val translatedBitmap: Bitmap,
    val dataUri: String,
    val renderedFilePath: String = "",
    val sourceHash: String = "",
    val configSignature: String = "",
    val regionCount: Int,
    val readingOrder: String,
    val regions: List<DetectedRegion>,
    val metrics: PipelineMetrics,
    val fromCache: Boolean = false,
    val extractedLinesForContext: List<String> = emptyList(),
    val glossaryUpdates: List<TextBatchTranslator.SeriesGlossaryEntry> = emptyList()
)
