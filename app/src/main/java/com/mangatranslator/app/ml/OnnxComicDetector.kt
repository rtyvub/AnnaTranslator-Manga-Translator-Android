package com.mangatranslator.app.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.mangatranslator.app.core.AppConstants
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * On-device Apache-2.0 Comic Text & Speech Bubble Detector backed by ONNX Runtime Mobile
 * and quantized INT8 RT-DETR weights (`assets/models/detector-v4-s_int8.onnx`).
 *
 * Verified model I/O contract:
 * - Inputs: `images` FLOAT [1, 3, 640, 640] (RGB scaled 0..1), `orig_target_sizes` INT64 [1, 2] ([width, height])
 * - Outputs: `labels` INT64 [1, 300] (0=bubble, 1=text_bubble, 2=text_free),
 *            `boxes` FLOAT [1, 300, 4] ([x1, y1, x2, y2] pixels),
 *            `scores` FLOAT [1, 300]
 */
class OnnxComicDetector(
    private val context: Context
) : ComicDetector {

    private val env: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private var cachedSession: OrtSession? = null
    private var sessionBuiltWithXnnpack: Boolean = false
    private var cachedRequestedAccel: Boolean? = null
    private var activeAcceleratorLabel: String = "CPU"

    private val inferLock = Any()
    private val inv255 = FloatArray(256) { it / 255.0f }
    private var reusableInputBitmap: Bitmap? = null
    private var reusableInputCanvas: Canvas? = null
    private val resizePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val srcRect = Rect()
    private val dstRect = Rect(0, 0, INPUT_SIZE, INPUT_SIZE)
    private val reusablePixels = IntArray(INPUT_SIZE * INPUT_SIZE)
    private val reusableChwData = FloatArray(3 * INPUT_SIZE * INPUT_SIZE)
    private val reusableChwBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(3 * INPUT_SIZE * INPUT_SIZE * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private val reusableSizeArray = longArrayOf(0L, 0L)
    private val reusableSizeBuffer: LongBuffer = LongBuffer.wrap(reusableSizeArray)

    @Synchronized
    private fun getOrCreateSession(useHardwareAccel: Boolean): Pair<OrtSession, String> {
        cachedSession?.let { existing ->
            val canReuse = if (useHardwareAccel) {
                cachedRequestedAccel == true || sessionBuiltWithXnnpack
            } else {
                !sessionBuiltWithXnnpack
            }
            if (canReuse) {
                cachedRequestedAccel = useHardwareAccel
                return existing to activeAcceleratorLabel
            }
            runCatching { existing.close() }
            cachedSession = null
        }

        val modelBytes = context.assets.open(AppConstants.ONNX_DETECTOR_ASSET_PATH).use { it.readBytes() }
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

        if (useHardwareAccel) {
            val xnnpackAttempt = runCatching {
                val opts = OrtSession.SessionOptions().apply {
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    setIntraOpNumThreads(threads)
                    addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
                }
                env.createSession(modelBytes, opts)
            }.getOrNull()

            if (xnnpackAttempt != null) {
                cachedSession = xnnpackAttempt
                sessionBuiltWithXnnpack = true
                cachedRequestedAccel = true
                activeAcceleratorLabel = "ONNX XNNPACK+INT8 (${threads}T)"
                return xnnpackAttempt to activeAcceleratorLabel
            }
        }

        val cpuOpts = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(threads)
            addConfigEntry("session.intra_op.allow_spinning", "1")
        }
        val cpuSession = env.createSession(modelBytes, cpuOpts)
        cachedSession = cpuSession
        sessionBuiltWithXnnpack = false
        cachedRequestedAccel = useHardwareAccel
        activeAcceleratorLabel = "ONNX CPU-INT8 (${threads}T)"
        return cpuSession to activeAcceleratorLabel
    }

    override fun detectRegions(
        bitmap: Bitmap,
        confidenceThreshold: Float,
        useHardwareAccel: Boolean
    ): DetectorBatchOutput {
        val startNs = System.nanoTime()
        val (session, accelLabel) = getOrCreateSession(useHardwareAccel)

        val windows = VerticalStripSplitter.computeWindows(bitmap.width, bitmap.height)
        val allDetections = mutableListOf<RawDetectorBox>()
        // Capture lower-confidence free text, subtext, and stylized SFX (CLASS_TEXT_FREE) cleanly
        val freeTextFloorThreshold = min(confidenceThreshold, 0.20f)

        for (window in windows) {
            val sliceBitmap = VerticalStripSplitter.cropWindow(bitmap, window)
            val sliceDetections = runSingleInference(session, sliceBitmap, confidenceThreshold, freeTextFloorThreshold)
            if (sliceBitmap !== bitmap) {
                sliceBitmap.recycle()
            }
            for (localBox in sliceDetections) {
                allDetections.add(VerticalStripSplitter.toGlobalBox(localBox, window))
            }
        }

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        return DetectorBatchOutput(
            detections = allDetections,
            elapsedMs = elapsedMs,
            acceleratorUsed = accelLabel,
            sliceCount = windows.size
        )
    }

    private fun runSingleInference(
        session: OrtSession,
        slice: Bitmap,
        confidenceThreshold: Float,
        sfxThreshold: Float
    ): List<RawDetectorBox> = synchronized(inferLock) {
        val w = slice.width.coerceAtLeast(1)
        val h = slice.height.coerceAtLeast(1)

        val planeSize = INPUT_SIZE * INPUT_SIZE
        val pixels = reusablePixels
        if (w == INPUT_SIZE && h == INPUT_SIZE) {
            slice.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        } else {
            val targetBmp = reusableInputBitmap?.takeIf { !it.isRecycled }
                ?: Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888).also {
                    reusableInputBitmap = it
                    reusableInputCanvas = Canvas(it)
                }
            val canvas = reusableInputCanvas ?: Canvas(targetBmp).also { reusableInputCanvas = it }
            srcRect.set(0, 0, w, h)
            canvas.drawBitmap(slice, srcRect, dstRect, resizePaint)
            targetBmp.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        }

        val chwData = reusableChwData
        val lut = inv255
        for (i in 0 until planeSize) {
            val px = pixels[i]
            chwData[i] = lut[(px ushr 16) and 0xFF]
            chwData[planeSize + i] = lut[(px ushr 8) and 0xFF]
            chwData[2 * planeSize + i] = lut[px and 0xFF]
        }

        reusableChwBuffer.clear()
        reusableChwBuffer.put(chwData)
        reusableChwBuffer.rewind()

        reusableSizeArray[0] = w.toLong()
        reusableSizeArray[1] = h.toLong()
        reusableSizeBuffer.rewind()

        val imageTensor = OnnxTensor.createTensor(
            env,
            reusableChwBuffer,
            longArrayOf(1L, 3L, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())
        )
        val sizeTensor = OnnxTensor.createTensor(
            env,
            reusableSizeBuffer,
            longArrayOf(1L, 2L)
        )

        val inputs = mapOf(
            "images" to imageTensor,
            "orig_target_sizes" to sizeTensor
        )

        val detections = mutableListOf<RawDetectorBox>()
        try {
            session.run(inputs).use { results ->
                val labelsRaw = results.get("labels").get().value as? Array<*> ?: return@synchronized emptyList()
                val boxesRaw = results.get("boxes").get().value as? Array<*> ?: return@synchronized emptyList()
                val scoresRaw = results.get("scores").get().value as? Array<*> ?: return@synchronized emptyList()

                val labels = labelsRaw.firstOrNull() as? LongArray ?: return@synchronized emptyList()
                val boxes = boxesRaw.firstOrNull() as? Array<*> ?: return@synchronized emptyList()
                val scores = scoresRaw.firstOrNull() as? FloatArray ?: return@synchronized emptyList()

                val count = min(labels.size, min(boxes.size, scores.size))
                for (i in 0 until count) {
                    val classId = labels[i].toInt()
                    val score = scores[i]
                    val minRequired = if (classId == ReadingOrderSorter.CLASS_TEXT_FREE) sfxThreshold else confidenceThreshold
                    if (score < minRequired) continue
                    val coords = boxes[i] as? FloatArray ?: continue
                    if (coords.size < 4) continue

                    val xmin = ((coords[0] / w) * 1000f).roundToInt().coerceIn(0, 998)
                    val ymin = ((coords[1] / h) * 1000f).roundToInt().coerceIn(0, 998)
                    val xmax = ((coords[2] / w) * 1000f).roundToInt().coerceIn(xmin + 1, 1000)
                    val ymax = ((coords[3] / h) * 1000f).roundToInt().coerceIn(ymin + 1, 1000)

                    // Filter tiny degenerate detections < 0.6% image width/height while preserving small handwritten/boundary text
                    if (xmax - xmin < 6 || ymax - ymin < 6) continue

                    detections.add(
                        RawDetectorBox(
                            classId = classId,
                            confidence = score,
                            ymin = ymin,
                            xmin = xmin,
                            ymax = ymax,
                            xmax = xmax
                        )
                    )
                }
            }
        } finally {
            imageTensor.close()
            sizeTensor.close()
        }
        detections
    }

    @Synchronized
    override fun close() {
        runCatching { cachedSession?.close() }
        cachedSession = null
        sessionBuiltWithXnnpack = false
        cachedRequestedAccel = null
        synchronized(inferLock) {
            reusableInputCanvas = null
            reusableInputBitmap?.takeIf { !it.isRecycled }?.recycle()
            reusableInputBitmap = null
        }
    }

    companion object {
        const val INPUT_SIZE = 640
    }
}
