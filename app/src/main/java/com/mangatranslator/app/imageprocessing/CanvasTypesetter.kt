package com.mangatranslator.app.imageprocessing

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.mangatranslator.app.domain.model.ComicFontStyle
import com.mangatranslator.app.domain.model.DetectedRegion
import com.mangatranslator.app.domain.model.TextType
import com.mangatranslator.app.domain.model.TranslationConfig
import kotlin.math.max

/**
 * Renders translated English text onto the clean inpainted canvas using [TypesettingLayoutPlanner]
 * so words never break awkwardly mid-word, ordinary dialogue maintains cohesive sizing,
 * and expressive manga lettering / SFX retain visual impact.
 */
class CanvasTypesetter {

    private val comicBoldRegularTypeface: Typeface by lazy { Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
    private val comicBoldItalicTypeface: Typeface by lazy { Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC) }
    private val cleanSansRegularTypeface: Typeface by lazy { Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL) }
    private val cleanSansItalicTypeface: Typeface by lazy { Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC) }
    private val dramaticSerifRegularTypeface: Typeface by lazy { Typeface.create(Typeface.SERIF, Typeface.BOLD) }
    private val dramaticSerifItalicTypeface: Typeface by lazy { Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC) }
    private val monoTechRegularTypeface: Typeface by lazy { Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }
    private val monoTechItalicTypeface: Typeface by lazy { Typeface.create(Typeface.MONOSPACE, Typeface.BOLD_ITALIC) }
    private val devanagariRegularTypeface: Typeface by lazy {
        runCatching { Typeface.create("Noto Sans Devanagari", Typeface.BOLD) }.getOrDefault(Typeface.DEFAULT_BOLD)
    }
    private val devanagariItalicTypeface: Typeface by lazy {
        runCatching { Typeface.create("Noto Sans Devanagari", Typeface.BOLD_ITALIC) }.getOrDefault(Typeface.DEFAULT_BOLD)
    }

    private fun resolveTypefacePair(style: ComicFontStyle): Pair<Typeface, Typeface> = when (style) {
        ComicFontStyle.COMIC_BOLD -> comicBoldRegularTypeface to comicBoldItalicTypeface
        ComicFontStyle.CLEAN_SANS -> cleanSansRegularTypeface to cleanSansItalicTypeface
        ComicFontStyle.DRAMATIC_SERIF -> dramaticSerifRegularTypeface to dramaticSerifItalicTypeface
        ComicFontStyle.MONO_TECH -> monoTechRegularTypeface to monoTechItalicTypeface
    }

    private val captionPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(228, 255, 255, 255)
    }

    private val captionBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        color = Color.argb(180, 30, 34, 42)
    }

    fun renderTypesetText(
        canvasBitmap: Bitmap,
        regions: List<DetectedRegion>,
        config: TranslationConfig? = null
    ): Bitmap {
        val outputBitmap = canvasBitmap.copy(Bitmap.Config.ARGB_8888, true)
        if (regions.none { !it.isHidden && it.englishTranslation.isNotBlank() }) {
            return outputBitmap
        }
        val imageDpi = if (outputBitmap.density > 0) outputBitmap.density.toFloat() else 160f
        val displayDensity = imageDpi / 160f
        val minFontSizePx = 10f * displayDensity

        val fontStyle = config?.comicFontStyle ?: ComicFontStyle.COMIC_BOLD
        val (selectedRegularTypeface, selectedItalicTypeface) = resolveTypefacePair(fontStyle)
        val isHindiTarget = config?.targetLanguage?.equals("Hindi", ignoreCase = true) == true

        val measurePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = selectedRegularTypeface
            style = Paint.Style.FILL
        }
        val pageMeasurer = object : WordTextMeasurer {
            private fun pickTypeface(text: String, boldItalic: Boolean): Typeface {
                val usesDev = isHindiTarget || text.any { it in '\u0900'..'\u097F' }
                return if (usesDev) {
                    if (boldItalic) devanagariItalicTypeface else devanagariRegularTypeface
                } else {
                    if (boldItalic) selectedItalicTypeface else selectedRegularTypeface
                }
            }

            override fun measureWidth(text: String, textSizePx: Float, boldItalic: Boolean): Float {
                measurePaint.typeface = pickTypeface(text, boldItalic)
                measurePaint.textSize = textSizePx
                return measurePaint.measureText(text)
            }

            override fun measureLineHeight(textSizePx: Float, lineSpacingMult: Float, boldItalic: Boolean): Float {
                measurePaint.typeface = if (isHindiTarget) {
                    if (boldItalic) devanagariItalicTypeface else devanagariRegularTypeface
                } else {
                    if (boldItalic) selectedItalicTypeface else selectedRegularTypeface
                }
                measurePaint.textSize = textSizePx
                val fm = measurePaint.fontMetrics
                return (fm.descent - fm.ascent) * lineSpacingMult
            }
        }

        val plans = TypesettingLayoutPlanner(pageMeasurer, imageDpi).planPage(
            pageWidth = outputBitmap.width,
            pageHeight = outputBitmap.height,
            regions = regions,
            allCapsEnglish = config?.allCapsEnglish ?: true,
            targetLanguage = config?.targetLanguage ?: "English"
        )
        if (plans.isEmpty()) return outputBitmap

        val canvas = Canvas(outputBitmap)
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = selectedRegularTypeface
            style = Paint.Style.FILL
        }
        val strokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = selectedRegularTypeface
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        val hasDevanagariAny = isHindiTarget || regions.any { r -> r.englishTranslation.any { it in '\u0900'..'\u097F' } }
        val regionsById = regions.associateBy { it.id }

        for (plan in plans) {
            val region = regionsById[plan.regionId] ?: continue
            val wrappedText = plan.lines.joinToString("\n")
            if (wrappedText.isBlank()) continue

            val isDarkBackground = region.backgroundColorHint.equals("black", ignoreCase = true)
            val textColor = when {
                plan.isAdjacentCaption -> Color.rgb(20, 22, 28)
                region.textType == TextType.SFX && !isDarkBackground -> Color.rgb(24, 24, 40)
                isDarkBackground -> Color.WHITE
                else -> Color.BLACK
            }
            val strokeColor = if (isDarkBackground && !plan.isAdjacentCaption) Color.BLACK else Color.WHITE

            val usesDevanagari = hasDevanagariAny && (isHindiTarget || wrappedText.any { it in '\u0900'..'\u097F' })
            val tf = if (usesDevanagari) {
                if (plan.boldItalic) devanagariItalicTypeface else devanagariRegularTypeface
            } else {
                if (plan.boldItalic) selectedItalicTypeface else selectedRegularTypeface
            }
            val effectiveFontSize = plan.fontSizePx.coerceAtLeast(minFontSizePx)
            textPaint.typeface = tf
            textPaint.textSize = effectiveFontSize
            textPaint.color = textColor

            strokePaint.typeface = tf
            strokePaint.textSize = effectiveFontSize
            strokePaint.color = strokeColor
            val strokeRatio = if (region.textType == TextType.SFX || region.textType == TextType.NARRATION || plan.isExpressive) 0.22f else 0.16f
            strokePaint.strokeWidth = max(2.2f, effectiveFontSize * strokeRatio)

            // Add 2px horizontal slack so StaticLayout never re-wraps already validated whole-word lines
            val drawWidth = plan.targetWidth + 2
            val fillLayout = buildCenteredStaticLayout(
                wrappedText = wrappedText,
                paint = textPaint,
                drawWidth = drawWidth,
                lineSpacingMult = plan.lineSpacingMult
            )
            val strokeLayout = buildCenteredStaticLayout(
                wrappedText = wrappedText,
                paint = strokePaint,
                drawWidth = drawWidth,
                lineSpacingMult = plan.lineSpacingMult
            )

            val offsetX = plan.targetLeft - 1f
            // Bias normal dialogue slightly upward inside oval/tail bubbles to clear lower speech tails
            val verticalRatio = if (!plan.isExpressive && !plan.isAdjacentCaption && region.isVertical) 0.40f else 0.50f
            val offsetY = plan.targetTop + max(0f, (plan.targetHeight - fillLayout.height) * verticalRatio)

            if (plan.isAdjacentCaption) {
                var maxLW = 0f
                for (i in 0 until fillLayout.lineCount) {
                    maxLW = max(maxLW, fillLayout.getLineWidth(i))
                }
                val cx = offsetX + drawWidth / 2f
                val padX = 8f
                val padY = 4f
                val pillRect = RectF(
                    (cx - maxLW / 2f - padX).coerceAtLeast(2f),
                    (offsetY - padY).coerceAtLeast(2f),
                    (cx + maxLW / 2f + padX).coerceAtMost(outputBitmap.width - 2f),
                    (offsetY + fillLayout.height + padY).coerceAtMost(outputBitmap.height - 2f)
                )
                canvas.drawRoundRect(pillRect, 8f, 8f, captionPillPaint)
                canvas.drawRoundRect(pillRect, 8f, 8f, captionBorderPaint)
            }

            canvas.save()
            canvas.translate(offsetX, offsetY)
            strokeLayout.draw(canvas)
            fillLayout.draw(canvas)
            canvas.restore()
        }

        return outputBitmap
    }

    @SuppressLint("WrongConstant")
    private fun buildCenteredStaticLayout(
        wrappedText: String,
        paint: TextPaint,
        drawWidth: Int,
        lineSpacingMult: Float
    ): StaticLayout {
        val breakStrategy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            LineBreaker.BREAK_STRATEGY_SIMPLE
        } else {
            Layout.BREAK_STRATEGY_SIMPLE
        }
        return StaticLayout.Builder.obtain(wrappedText, 0, wrappedText.length, paint, drawWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setLineSpacing(0f, lineSpacingMult)
            .setBreakStrategy(breakStrategy)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .setIncludePad(false)
            .build()
    }
}
