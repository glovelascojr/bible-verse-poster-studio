package com.catholicstudio.bibleverseposter.data.local.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.withSave
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import com.catholicstudio.bibleverseposter.data.local.backgrounds.StockTempFileManager
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.PosterTextAlign
import com.catholicstudio.bibleverseposter.domain.model.PosterTextBlockTarget
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.TextBlockConfig
import com.catholicstudio.bibleverseposter.domain.stock.OpenverseCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockBackgroundUnavailableException
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderCompliancePolicy
import com.catholicstudio.bibleverseposter.ui.components.BackgroundBitmapCache
import com.catholicstudio.bibleverseposter.ui.components.PosterFontMapper
import com.catholicstudio.bibleverseposter.ui.components.PosterGeometryCalculator
import kotlin.math.roundToInt

class PosterExportRenderer(
    private val context: Context,
    private val stockTempFileManager: StockTempFileManager? = null
) {

    private data class ExportTextBlock(
        val target: PosterTextBlockTarget,
        val config: TextBlockConfig,
        val layout: StaticLayout,
        val fillPaint: TextPaint,
        val rect: androidx.compose.ui.geometry.Rect
    )

    fun renderPosterBitmap(
        draft: PosterDraft,
        backgroundItem: PosterBackgroundItem?,
        editorState: PosterEditorState,
        targetWidthPx: Int,
        targetHeightPx: Int,
        preResolvedStockBitmap: Bitmap? = null
    ): Bitmap {
        val safeW = targetWidthPx.coerceIn(120, 2560)
        val safeH = targetHeightPx.coerceIn(120, 2560)
        if (backgroundItem is PosterBackgroundItem.Stock) {
            val metadata = backgroundItem.metadata
            val capabilities = StockProviderCompliancePolicy.forProvider(metadata.provider).capabilities
            if (!capabilities.allowsExportEmbedding) {
                throw StockBackgroundUnavailableException(
                    "${metadata.provider.displayName} terms do not permit exporting this image inside a local PNG file."
                )
            }
            if (metadata.provider == StockImageProvider.OPENVERSE) {
                OpenverseCompliancePolicy.validateMeaningfulComposition(draft, editorState, metadata).getOrElse { err ->
                    throw StockBackgroundUnavailableException(
                        err.message ?: "Openverse compliance requires a compatible license, verse composition, and visible attribution."
                    )
                }
            }
        }
        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val w = safeW.toFloat()
            val h = safeH.toFloat()
            val m = minOf(w, h)
            val scaleUnit = w / 360f

            // 1. Render background layer with adjustments (scale, pan, brightness, blur, darken/lighten)
            drawAdjustedBackground(
                canvas = canvas,
                backgroundItem = backgroundItem,
                editorState = editorState,
                w = w,
                h = h,
                preResolvedStockBitmap = preResolvedStockBitmap
            )

            // 2. Measure text blocks using shared PosterGeometryCalculator
            val blocks = measureTextBlocks(
                draft = draft,
                editorState = editorState,
                w = w,
                h = h,
                scaleUnit = scaleUnit
            )
            val blockRects = blocks.associate { it.target to it.rect }

            val decor = editorState.decorativeElements.clamped()
            val effects = editorState.textEffects.clamped()

            // 3. Soft vignette
            if (decor.vignetteStrength > 0f) {
                val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        w * 0.5f,
                        h * 0.5f,
                        maxOf(w, h) * 0.72f,
                        intArrayOf(Color.TRANSPARENT, withAlpha(Color.BLACK, decor.vignetteStrength)),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, w, h, vignettePaint)
            }

            // 4. Text contrast overlay behind decorations and text
            if (effects.contrastOverlayAlpha > 0f) {
                canvas.drawRect(
                    0f,
                    0f,
                    w,
                    h,
                    Paint().apply { color = withAlpha(Color.BLACK, effects.contrastOverlayAlpha) }
                )
            }

            // 5. Border frame & corner accents
            val borderColor = decor.borderColorArgb.toInt()
            val strokePx = decor.borderThicknessDp * scaleUnit
            if (decor.showBorderFrame) {
                val inset = m * 0.045f
                canvas.drawRect(
                    inset,
                    inset,
                    w - inset,
                    h - inset,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = withAlpha(borderColor, 0.65f)
                        style = Paint.Style.STROKE
                        strokeWidth = strokePx
                    }
                )
                val innerInset = inset + strokePx * 2.2f
                canvas.drawRect(
                    innerInset,
                    innerInset,
                    w - innerInset,
                    h - innerInset,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = withAlpha(borderColor, 0.28f)
                        style = Paint.Style.STROKE
                        strokeWidth = maxOf(1f, strokePx * 0.55f)
                    }
                )
            }

            if (decor.showCornerAccents) {
                drawCornerAccents(
                    canvas = canvas,
                    w = w,
                    h = h,
                    inset = m * 0.068f,
                    armLen = m * 0.055f,
                    color = withAlpha(borderColor, 0.78f),
                    strokeWidth = maxOf(1.5f, strokePx * 0.85f)
                )
            }

            // 6. Optional translucent panel behind text blocks
            if (effects.panelEnabled) {
                val panelRect = PosterGeometryCalculator.computeCombinedTextPanelRect(
                    blockRects = blockRects,
                    canvasWidthPx = w,
                    canvasHeightPx = h,
                    paddingPx = m * 0.045f
                )
                if (panelRect != null) {
                    val radiusPx = effects.panelCornerRadiusDp * scaleUnit
                    val rectF = RectF(panelRect.left, panelRect.top, panelRect.right, panelRect.bottom)
                    canvas.drawRoundRect(
                        rectF,
                        radiusPx,
                        radiusPx,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = withAlpha(effects.panelColorArgb.toInt(), effects.panelOpacity)
                            style = Paint.Style.FILL
                        }
                    )
                    canvas.drawRoundRect(
                        rectF,
                        radiusPx,
                        radiusPx,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = withAlpha(borderColor, effects.panelOpacity * 0.45f)
                            style = Paint.Style.STROKE
                            strokeWidth = maxOf(1f, 1f * scaleUnit)
                        }
                    )
                }
            }

            // 7. Gold accent rules & Catholic cross divider
            val verseRect = blockRects[PosterTextBlockTarget.VERSE]
            val refRect = blockRects[PosterTextBlockTarget.REFERENCE]
            val dividerY = if (verseRect != null && refRect != null && refRect.top > verseRect.bottom + m * 0.02f) {
                (verseRect.bottom + refRect.top) / 2f
            } else if (verseRect != null) {
                (verseRect.bottom + m * 0.045f).coerceAtMost(h * 0.86f)
            } else {
                h * 0.58f
            }
            val crossColor = decor.crossDividerColorArgb.toInt()
            if (decor.showGoldLines) {
                val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(crossColor, 0.50f)
                    style = Paint.Style.STROKE
                    strokeWidth = maxOf(1.2f, 1.3f * scaleUnit)
                    strokeCap = Paint.Cap.ROUND
                }
                val lineYTop = (verseRect?.top ?: (h * 0.25f)) - m * 0.032f
                if (lineYTop > m * 0.07f) {
                    canvas.drawLine(w * 0.34f, lineYTop, w * 0.66f, lineYTop, linePaint)
                }
                canvas.drawLine(
                    w * 0.22f,
                    dividerY,
                    if (decor.showCrossDivider) w * 0.44f else w * 0.78f,
                    dividerY,
                    linePaint
                )
                if (decor.showCrossDivider) {
                    canvas.drawLine(w * 0.56f, dividerY, w * 0.78f, dividerY, linePaint)
                }
            }

            if (decor.showCrossDivider) {
                val crossSize = m * 0.046f
                val cx = w * 0.50f
                val cy = dividerY
                val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(crossColor, 0.90f)
                    style = Paint.Style.STROKE
                    strokeWidth = maxOf(1.6f, 1.8f * scaleUnit)
                    strokeCap = Paint.Cap.ROUND
                }
                canvas.drawLine(cx, cy - crossSize * 0.45f, cx, cy + crossSize * 0.55f, crossPaint)
                canvas.drawLine(cx - crossSize * 0.34f, cy - crossSize * 0.12f, cx + crossSize * 0.34f, cy - crossSize * 0.12f, crossPaint)
            }

            // 8. Draw exact text blocks with optional outline pass + shadow + primary fill pass
            blocks.forEach { block ->
                canvas.withSave {
                    translate(block.rect.left, block.rect.top)
                    if (effects.outlineEnabled) {
                        val outlinePaint = TextPaint(block.fillPaint).apply {
                            clearShadowLayer()
                            style = Paint.Style.STROKE
                            strokeWidth = effects.outlineWidthDp * scaleUnit * 2f
                            strokeJoin = Paint.Join.ROUND
                            color = withAlpha(effects.outlineColorArgb.toInt(), block.config.opacity)
                        }
                        val strokeLayout = buildStaticLayout(
                            text = block.layout.text,
                            paint = outlinePaint,
                            widthPx = block.layout.width,
                            config = block.config
                        )
                        strokeLayout.draw(this)
                    }
                    if (effects.shadowEnabled && effects.shadowRadiusDp > 0f) {
                        val shadowRadiusPx = effects.shadowRadiusDp * scaleUnit
                        block.fillPaint.setShadowLayer(
                            shadowRadiusPx,
                            0f,
                            shadowRadiusPx * 0.30f,
                            withAlpha(
                                effects.shadowColorArgb.toInt(),
                                ((effects.shadowColorArgb ushr 24) / 255f) * block.config.opacity
                            )
                        )
                    } else {
                        block.fillPaint.clearShadowLayer()
                    }
                    block.layout.draw(this)
                }
            }

            // 9. Visible stock attribution credit line when required or enabled
            if (backgroundItem is PosterBackgroundItem.Stock &&
                backgroundItem.metadata.shouldRenderVisibleCredit
            ) {
                drawStockAttributionCredit(
                    canvas = canvas,
                    attributionText = backgroundItem.metadata.attributionText,
                    w = w,
                    h = h,
                    m = m,
                    scaleUnit = scaleUnit
                )
            }

            return bitmap
        } catch (t: Throwable) {
            bitmap.recycle()
            throw t
        }
    }

    private fun drawAdjustedBackground(
        canvas: Canvas,
        backgroundItem: PosterBackgroundItem?,
        editorState: PosterEditorState,
        w: Float,
        h: Float,
        preResolvedStockBitmap: Bitmap?
    ) {
        val adj = editorState.backgroundAdjustments.clamped()
        val needsBlur = adj.blurRadiusDp > 0.25f

        val targetCanvas: Canvas
        val blurScratchBitmap: Bitmap?
        if (needsBlur) {
            val downW = maxOf(64, (w * 0.25f).roundToInt())
            val downH = maxOf(64, (h * 0.25f).roundToInt())
            blurScratchBitmap = Bitmap.createBitmap(downW, downH, Bitmap.Config.ARGB_8888)
            targetCanvas = Canvas(blurScratchBitmap)
            targetCanvas.scale(downW / w, downH / h)
        } else {
            blurScratchBitmap = null
            targetCanvas = canvas
        }

        try {
            targetCanvas.withSave {
                translate(w * 0.5f + w * adj.offsetXFraction, h * 0.5f + h * adj.offsetYFraction)
                scale(adj.scale, adj.scale)
                translate(-w * 0.5f, -h * 0.5f)

                when (backgroundItem) {
                    is PosterBackgroundItem.BuiltIn -> {
                        BuiltInBackgroundBitmapDrawer.draw(
                            canvas = this,
                            design = backgroundItem.design,
                            width = w,
                            height = h
                        )
                    }
                    is PosterBackgroundItem.Imported -> {
                        val sampled = ImportedBackgroundStorageManager.decodeSampledBitmap(
                            filePath = backgroundItem.imported.filePath,
                            maxEdgePx = maxOf(w, h).roundToInt()
                        )
                        if (sampled != null) {
                            try {
                                drawBitmapCenterCroppedWithBrightness(
                                    canvas = this,
                                    bitmap = sampled,
                                    w = w,
                                    h = h,
                                    brightness = adj.brightness
                                )
                            } finally {
                                sampled.recycle()
                            }
                        } else {
                            drawFallbackGradient(this, w, h)
                        }
                    }
                    is PosterBackgroundItem.Stock -> {
                        val metadata = backgroundItem.metadata
                        val capabilities = StockProviderCompliancePolicy.forProvider(metadata.provider).capabilities
                        if (!capabilities.allowsImageByteFetch || !capabilities.allowsExportEmbedding) {
                            throw StockBackgroundUnavailableException(
                                "${metadata.provider.displayName} background cannot be embedded in a static PNG export."
                            )
                        }
                        var ownedTempBitmap: Bitmap? = null
                        val stockBitmap = preResolvedStockBitmap
                            ?: BackgroundBitmapCache.getCachedStockAndroidBitmapCopy(
                                stableId = metadata.stableId,
                                minPreferredEdgePx = maxOf(w, h).roundToInt()
                            )?.also { ownedTempBitmap = it }
                            ?: run {
                                if (capabilities.allowsTemporaryDiskStorage && capabilities.maxTempRetentionMs > 0L) {
                                    val tempFile = stockTempFileManager?.getTempFileIfFresh(metadata.stableId)
                                    if (tempFile != null) {
                                        ImportedBackgroundStorageManager.decodeSampledBitmap(
                                            filePath = tempFile.absolutePath,
                                            maxEdgePx = maxOf(w, h).roundToInt()
                                        )?.also { ownedTempBitmap = it }
                                    } else {
                                        null
                                    }
                                } else {
                                    null
                                }
                            }
                            ?: throw StockBackgroundUnavailableException(
                                "${metadata.provider.displayName} background is unavailable for export."
                            )
                        try {
                            drawBitmapCenterCroppedWithBrightness(
                                canvas = this,
                                bitmap = stockBitmap,
                                w = w,
                                h = h,
                                brightness = adj.brightness
                            )
                        } finally {
                            ownedTempBitmap?.recycle()
                        }
                    }
                    null -> drawFallbackGradient(this, w, h)
                }
            }

            if (blurScratchBitmap != null) {
                val radius = maxOf(1, (adj.blurRadiusDp * 0.45f).roundToInt()).coerceAtMost(12)
                applyBoxBlurInPlace(blurScratchBitmap, radius)
                canvas.drawBitmap(
                    blurScratchBitmap,
                    null,
                    RectF(0f, 0f, w, h),
                    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                )
            }
        } finally {
            blurScratchBitmap?.recycle()
        }

        // Brightness adjustment parity for Built-in/fallback backgrounds
        if (backgroundItem !is PosterBackgroundItem.Imported &&
            backgroundItem !is PosterBackgroundItem.Stock &&
            adj.brightness != 0f
        ) {
            val brightnessColor = if (adj.brightness > 0f) {
                withAlpha(Color.WHITE, adj.brightness.coerceIn(0f, 0.55f))
            } else {
                withAlpha(Color.BLACK, (-adj.brightness).coerceIn(0f, 0.55f))
            }
            canvas.drawRect(0f, 0f, w, h, Paint().apply { color = brightnessColor })
        }

        if (adj.darkenOverlayAlpha > 0f) {
            canvas.drawRect(0f, 0f, w, h, Paint().apply { color = withAlpha(Color.BLACK, adj.darkenOverlayAlpha) })
        }
        if (adj.lightenOverlayAlpha > 0f) {
            canvas.drawRect(0f, 0f, w, h, Paint().apply { color = withAlpha(Color.WHITE, adj.lightenOverlayAlpha) })
        }
    }

    private fun drawBitmapCenterCroppedWithBrightness(
        canvas: Canvas,
        bitmap: Bitmap,
        w: Float,
        h: Float,
        brightness: Float
    ) {
        val srcW = bitmap.width.toFloat().coerceAtLeast(1f)
        val srcH = bitmap.height.toFloat().coerceAtLeast(1f)
        val scale = maxOf(w / srcW, h / srcH)
        val destW = srcW * scale
        val destH = srcH * scale
        val left = (w - destW) / 2f
        val top = (h - destH) / 2f
        val shift = brightness * 255f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            if (brightness != 0f) {
                colorFilter = ColorMatrixColorFilter(
                    ColorMatrix(
                        floatArrayOf(
                            1f, 0f, 0f, 0f, shift,
                            0f, 1f, 0f, 0f, shift,
                            0f, 0f, 1f, 0f, shift,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
        }
        canvas.drawBitmap(
            bitmap,
            null,
            RectF(left, top, left + destW, top + destH),
            paint
        )
    }

    private fun drawStockAttributionCredit(
        canvas: Canvas,
        attributionText: String,
        w: Float,
        h: Float,
        m: Float,
        scaleUnit: Float
    ) {
        val cleanText = attributionText.trim()
        if (cleanText.isEmpty()) return

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textSize = 9.5f * scaleUnit
            color = Color.argb(242, 255, 248, 238)
            setShadowLayer(2f * scaleUnit, 0f, 1f * scaleUnit, Color.argb(190, 0, 0, 0))
        }
        val maxTextWidth = (w * 0.84f).roundToInt().coerceAtLeast(48)
        val textWidth = textPaint.measureText(cleanText).coerceAtMost(maxTextWidth.toFloat())
        val layout = StaticLayout.Builder.obtain(
            cleanText,
            0,
            cleanText.length,
            textPaint,
            textWidth.roundToInt().coerceAtLeast(24)
        )
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()

        val padH = 8f * scaleUnit
        val padV = 3.5f * scaleUnit
        val pillWidth = layout.width + padH * 2f
        val pillHeight = layout.height + padV * 2f
        val left = (w - pillWidth) * 0.5f
        val bottom = h - m * 0.022f
        val top = (bottom - pillHeight).coerceAtLeast(0f)

        val backdropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(132, 20, 14, 16)
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(
            RectF(left, top, left + pillWidth, top + pillHeight),
            6f * scaleUnit,
            6f * scaleUnit,
            backdropPaint
        )
        canvas.withSave {
            translate(left + padH, top + padV)
            layout.draw(this)
        }
    }

    private fun drawFallbackGradient(canvas: Canvas, w: Float, h: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                w,
                h,
                0xFF441320.toInt(),
                0xFF231317.toInt(),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, paint)
    }

    private fun measureTextBlocks(
        draft: PosterDraft,
        editorState: PosterEditorState,
        w: Float,
        h: Float,
        scaleUnit: Float
    ): List<ExportTextBlock> {
        val entries = buildList {
            add(PosterTextBlockTarget.VERSE to draft.verseText)
            if (draft.reference.isNotEmpty()) {
                add(PosterTextBlockTarget.REFERENCE to draft.reference)
            }
            if (draft.reflection.isNotBlank()) {
                add(PosterTextBlockTarget.REFLECTION to draft.reflection)
            }
            if (draft.signature.isNotBlank()) {
                add(PosterTextBlockTarget.SIGNATURE to draft.signature)
            }
        }

        return entries.map { (target, text) ->
            val config = editorState.blockFor(target).clamped()
            val blockWidthPx = (w * config.widthFraction).roundToInt().coerceAtLeast(24)
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                typeface = PosterFontMapper.toAndroidTypeface(
                    context = context,
                    fontFamily = config.fontFamily,
                    isBold = config.isBold,
                    isItalic = config.isItalic
                )
                textSize = config.fontSizeSp * scaleUnit
                letterSpacing = config.letterSpacingEm
                color = withAlpha(config.colorArgb.toInt(), config.opacity)
            }
            val layout = buildStaticLayout(
                text = text,
                paint = paint,
                widthPx = blockWidthPx,
                config = config
            )
            val rect = PosterGeometryCalculator.computeBlockRect(
                config = config,
                measuredHeightPx = layout.height.toFloat(),
                canvasWidthPx = w,
                canvasHeightPx = h
            )
            ExportTextBlock(
                target = target,
                config = config,
                layout = layout,
                fillPaint = paint,
                rect = rect
            )
        }
    }

    private fun buildStaticLayout(
        text: CharSequence,
        paint: TextPaint,
        widthPx: Int,
        config: TextBlockConfig
    ): StaticLayout {
        val alignment = when (config.textAlign) {
            PosterTextAlign.LEFT -> Layout.Alignment.ALIGN_NORMAL
            PosterTextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
            PosterTextAlign.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx)
            .setAlignment(alignment)
            .setLineSpacing(0f, config.lineSpacingMultiplier)
            .setIncludePad(false)
            .build()
    }

    private fun drawCornerAccents(
        canvas: Canvas,
        w: Float,
        h: Float,
        inset: Float,
        armLen: Float,
        color: Int,
        strokeWidth: Float
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(inset, inset, inset + armLen, inset, p)
        canvas.drawLine(inset, inset, inset, inset + armLen, p)
        canvas.drawLine(w - inset, inset, w - inset - armLen, inset, p)
        canvas.drawLine(w - inset, inset, w - inset, inset + armLen, p)
        canvas.drawLine(inset, h - inset, inset + armLen, h - inset, p)
        canvas.drawLine(inset, h - inset, inset, h - inset - armLen, p)
        canvas.drawLine(w - inset, h - inset, w - inset - armLen, h - inset, p)
        canvas.drawLine(w - inset, h - inset, w - inset, h - inset - armLen, p)
    }

    private fun withAlpha(argb: Int, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
        return (argb and 0x00FFFFFF) or (a shl 24)
    }

    /**
     * Lightweight separable box blur operating on a 0.25x downscaled bitmap to stay well within 4GB RAM limits.
     */
    private fun applyBoxBlurInPlace(bitmap: Bitmap, radius: Int) {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 1 || h <= 1 || radius <= 0) return

        val pixels = IntArray(w * h)
        val temp = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val window = radius * 2 + 1

        // Horizontal pass
        for (y in 0 until h) {
            val rowOffset = y * w
            var rSum = 0
            var gSum = 0
            var bSum = 0
            var aSum = 0
            for (k in -radius..radius) {
                val px = pixels[rowOffset + k.coerceIn(0, w - 1)]
                aSum += (px ushr 24) and 0xFF
                rSum += (px ushr 16) and 0xFF
                gSum += (px ushr 8) and 0xFF
                bSum += px and 0xFF
            }
            for (x in 0 until w) {
                temp[rowOffset + x] =
                    ((aSum / window) shl 24) or
                    ((rSum / window) shl 16) or
                    ((gSum / window) shl 8) or
                    (bSum / window)
                val outIdx = rowOffset + (x - radius).coerceIn(0, w - 1)
                val inIdx = rowOffset + (x + radius + 1).coerceIn(0, w - 1)
                val outPx = pixels[outIdx]
                val inPx = pixels[inIdx]
                aSum += ((inPx ushr 24) and 0xFF) - ((outPx ushr 24) and 0xFF)
                rSum += ((inPx ushr 16) and 0xFF) - ((outPx ushr 16) and 0xFF)
                gSum += ((inPx ushr 8) and 0xFF) - ((outPx ushr 8) and 0xFF)
                bSum += (inPx and 0xFF) - (outPx and 0xFF)
            }
        }

        // Vertical pass
        for (x in 0 until w) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            var aSum = 0
            for (k in -radius..radius) {
                val px = temp[k.coerceIn(0, h - 1) * w + x]
                aSum += (px ushr 24) and 0xFF
                rSum += (px ushr 16) and 0xFF
                gSum += (px ushr 8) and 0xFF
                bSum += px and 0xFF
            }
            for (y in 0 until h) {
                pixels[y * w + x] =
                    ((aSum / window) shl 24) or
                    ((rSum / window) shl 16) or
                    ((gSum / window) shl 8) or
                    (bSum / window)
                val outIdx = (y - radius).coerceIn(0, h - 1) * w + x
                val inIdx = (y + radius + 1).coerceIn(0, h - 1) * w + x
                val outPx = temp[outIdx]
                val inPx = temp[inIdx]
                aSum += ((inPx ushr 24) and 0xFF) - ((outPx ushr 24) and 0xFF)
                rSum += ((inPx ushr 16) and 0xFF) - ((outPx ushr 16) and 0xFF)
                gSum += ((inPx ushr 8) and 0xFF) - ((outPx ushr 8) and 0xFF)
                bSum += (inPx and 0xFF) - (outPx and 0xFF)
            }
        }

        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }
}
