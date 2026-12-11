package com.catholicstudio.bibleverseposter.ui.components

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.catholicstudio.bibleverseposter.domain.model.BackgroundAdjustmentsConfig
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.PosterTextBlockTarget
import com.catholicstudio.bibleverseposter.domain.model.TextBlockConfig
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import com.catholicstudio.bibleverseposter.ui.screens.stock.rememberEphemeralStockImageLoader
import kotlin.math.roundToInt

private val GUIDE_DASH_EFFECT = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
private val SELECTION_DASH_EFFECT = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
private val FALLBACK_BG_GRADIENT = Brush.linearGradient(
    colors = listOf(Color(0xFF441320), Color(0xFF231317))
)

@Immutable
internal data class MeasuredTextBlock(
    val target: PosterTextBlockTarget,
    val config: TextBlockConfig,
    val layoutResult: TextLayoutResult,
    val rect: Rect
)

/**
 * Shared high-quality poster renderer used by live editing preview and future Phase 5 PNG export.
 * Preserves exact verse text verbatim including line breaks, whitespace, punctuation, and Unicode.
 */
@Composable
fun PosterCanvasSurface(
    draft: PosterDraft,
    backgroundItem: PosterBackgroundItem?,
    editorState: PosterEditorState,
    selectedBlockTarget: PosterTextBlockTarget?,
    showAlignmentGuides: Boolean,
    snapVerticalCenter: Boolean,
    snapHorizontalCenter: Boolean,
    isInteractive: Boolean,
    modifier: Modifier = Modifier,
    stockReloadTrigger: Int = 0,
    previewBackgroundMaxEdgePx: Int = 1080,
    onTapBlock: (PosterTextBlockTarget) -> Unit = {},
    onDragTransformStart: (PosterTextBlockTarget) -> Unit = {},
    onDragBlock: (deltaXFraction: Float, deltaYFraction: Float) -> Unit = { _, _ -> },
    onResizeBlock: (deltaWidthFraction: Float) -> Unit = {},
    onDragTransformEnd: () -> Unit = {}
) {
    val aspectRatio = editorState.resolveAspectRatioValue()
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()

    val latestState by rememberUpdatedState(editorState)
    val latestSelected by rememberUpdatedState(selectedBlockTarget)
    val latestOnTap by rememberUpdatedState(onTapBlock)
    val latestOnDragStart by rememberUpdatedState(onDragTransformStart)
    val latestOnDrag by rememberUpdatedState(onDragBlock)
    val latestOnResize by rememberUpdatedState(onResizeBlock)
    val latestOnDragEnd by rememberUpdatedState(onDragTransformEnd)

    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(aspectRatio)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF23171B))
            .testTag("poster_canvas_surface")
    ) {
        val canvasWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val canvasHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val referenceBaseWidthPx = with(density) { 360.dp.toPx() }.coerceAtLeast(1f)
        val scaleFactor = (canvasWidthPx / referenceBaseWidthPx).coerceIn(0.20f, 10.0f)
        val backgroundAdjustments = remember(editorState.backgroundAdjustments) {
            editorState.backgroundAdjustments.clamped()
        }

        // 1. Background layer with non-destructive adjustments (scale, pan, brightness, blur, tint)
        PosterAdjustedBackgroundLayer(
            backgroundItem = backgroundItem,
            adjustments = backgroundAdjustments,
            canvasWidthPx = canvasWidthPx,
            canvasHeightPx = canvasHeightPx,
            stockReloadTrigger = stockReloadTrigger,
            maxBitmapEdgePx = previewBackgroundMaxEdgePx,
            modifier = Modifier.fillMaxSize()
        )

        // 2. Measure text blocks cleanly with TextMeasurer so hit-testing and rendering share identical bounds
        val measuredBlocks = remember(
            draft.verseText,
            draft.reference,
            draft.reflection,
            draft.signature,
            editorState.verseBlock,
            editorState.referenceBlock,
            editorState.reflectionBlock,
            editorState.signatureBlock,
            canvasWidthPx,
            canvasHeightPx,
            scaleFactor
        ) {
            measurePosterTextBlocks(
                draft = draft,
                editorState = editorState,
                textMeasurer = textMeasurer,
                canvasWidthPx = canvasWidthPx,
                canvasHeightPx = canvasHeightPx,
                scaleFactor = scaleFactor
            )
        }
        val blockRectMap = remember(measuredBlocks) {
            measuredBlocks.associate { it.target to it.rect }
        }
        val latestBlockRects by rememberUpdatedState(blockRectMap)

        var activeGestureMode by remember { mutableStateOf(GestureMode.NONE) }

        val interactionModifier = if (isInteractive) {
            Modifier
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        PosterGeometryCalculator.findHitBlock(offset, latestBlockRects)?.let { hit ->
                            latestOnTap(hit)
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { startOffset ->
                            val selected = latestSelected
                            val selectedRect = selected?.let { latestBlockRects[it] }
                            if (selected != null && PosterGeometryCalculator.isNearResizeHandle(
                                    pointerOffset = startOffset,
                                    selectedRect = selectedRect
                                )
                            ) {
                                activeGestureMode = GestureMode.RESIZE
                                latestOnDragStart(selected)
                            } else {
                                val hit = PosterGeometryCalculator.findHitBlock(startOffset, latestBlockRects)
                                if (hit != null) {
                                    activeGestureMode = GestureMode.MOVE
                                    latestOnDragStart(hit)
                                } else if (selected != null) {
                                    activeGestureMode = GestureMode.MOVE
                                    latestOnDragStart(selected)
                                } else {
                                    activeGestureMode = GestureMode.NONE
                                }
                            }
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            when (activeGestureMode) {
                                GestureMode.MOVE -> {
                                    val dxFrac = dragAmount.x / canvasWidthPx
                                    val dyFrac = dragAmount.y / canvasHeightPx
                                    latestOnDrag(dxFrac, dyFrac)
                                }
                                GestureMode.RESIZE -> {
                                    val dWidthFrac = (dragAmount.x * 2f) / canvasWidthPx
                                    latestOnResize(dWidthFrac)
                                }
                                GestureMode.NONE -> Unit
                            }
                        },
                        onDragEnd = {
                            if (activeGestureMode != GestureMode.NONE) {
                                latestOnDragEnd()
                            }
                            activeGestureMode = GestureMode.NONE
                        },
                        onDragCancel = {
                            if (activeGestureMode != GestureMode.NONE) {
                                latestOnDragEnd()
                            }
                            activeGestureMode = GestureMode.NONE
                        }
                    )
                }
        } else {
            Modifier
        }

        val creditText = if (backgroundItem is PosterBackgroundItem.Stock &&
            backgroundItem.metadata.shouldRenderVisibleCredit
        ) {
            backgroundItem.metadata.attributionText.trim().takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val creditLayout = remember(creditText, canvasWidthPx, scaleFactor) {
            creditText?.let { text ->
                val maxCreditW = (canvasWidthPx * 0.84f).roundToInt().coerceAtLeast(48)
                textMeasurer.measure(
                    text = text,
                    style = TextStyle(
                        fontSize = (9.5f * scaleFactor).sp,
                        textAlign = TextAlign.Center,
                        color = Color(0xF2FFF8EE)
                    ),
                    constraints = Constraints(maxWidth = maxCreditW)
                )
            }
        }

        // 3. Foreground decorative layer, contrast overlay, text panel, exact text blocks, and selection guides
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .then(interactionModifier)
        ) {
            drawPosterForegroundAndText(
                editorState = latestState,
                measuredBlocks = measuredBlocks,
                blockRects = latestBlockRects,
                scaleFactor = scaleFactor,
                selectedBlockTarget = if (isInteractive) selectedBlockTarget else null,
                showAlignmentGuides = isInteractive && showAlignmentGuides,
                snapVerticalCenter = snapVerticalCenter,
                snapHorizontalCenter = snapHorizontalCenter,
                creditLayout = creditLayout
            )
        }
    }
}

private enum class GestureMode {
    NONE,
    MOVE,
    RESIZE
}

@Composable
private fun PosterAdjustedBackgroundLayer(
    backgroundItem: PosterBackgroundItem?,
    adjustments: BackgroundAdjustmentsConfig,
    canvasWidthPx: Float,
    canvasHeightPx: Float,
    stockReloadTrigger: Int,
    maxBitmapEdgePx: Int = 1080,
    modifier: Modifier = Modifier
) {
    val blurModifier = if (adjustments.blurRadiusDp > 0.25f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(
            radius = adjustments.blurRadiusDp.dp,
            edgeTreatment = BlurredEdgeTreatment.Rectangle
        )
    } else {
        Modifier
    }

    val brightnessMatrix = remember(adjustments.brightness) {
        val shift = adjustments.brightness * 255f
        ColorMatrix(
            floatArrayOf(
                1f, 0f, 0f, 0f, shift,
                0f, 1f, 0f, 0f, shift,
                0f, 0f, 1f, 0f, shift,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(blurModifier)
                .graphicsLayer {
                    scaleX = adjustments.scale
                    scaleY = adjustments.scale
                    translationX = canvasWidthPx * adjustments.offsetXFraction
                    translationY = canvasHeightPx * adjustments.offsetYFraction
                }
        ) {
            when (backgroundItem) {
                is PosterBackgroundItem.BuiltIn -> {
                    BuiltInBackgroundPreview(
                        design = backgroundItem.design,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                is PosterBackgroundItem.Imported -> {
                    val cappedEdge = maxBitmapEdgePx.coerceIn(256, 1080)
                    val bitmapState = produceState<ImageBitmap?>(
                        initialValue = null,
                        backgroundItem.imported.filePath,
                        cappedEdge
                    ) {
                        value = BackgroundBitmapCache.loadSampled(
                            filePath = backgroundItem.imported.filePath,
                            maxEdgePx = cappedEdge
                        )
                    }
                    val loaded = bitmapState.value
                    if (loaded != null) {
                        Image(
                            bitmap = loaded,
                            contentDescription = backgroundItem.displayName,
                            contentScale = ContentScale.Crop,
                            colorFilter = ColorFilter.colorMatrix(brightnessMatrix),
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        )
                    }
                }
                is PosterBackgroundItem.Stock -> {
                    val metadata = backgroundItem.metadata
                    val policy = StockProviderCompliancePolicy.forProvider(metadata.provider)
                    val capabilities = policy.capabilities
                    if (capabilities.requiresHotlinkingForRemoteDisplay && !capabilities.allowsImageByteFetch) {
                        val hotlinkUrl = remember(metadata.stableId, metadata.regularUrl, metadata.downloadUrl, metadata.previewUrl) {
                            metadata.resolveBestImageUrl()?.takeIf { url ->
                                StockUrlValidator.isAllowedHost(url, policy.allowedHostSuffixes)
                            }
                        }
                        if (hotlinkUrl != null) {
                            val context = LocalContext.current
                            val ephemeralLoader = rememberEphemeralStockImageLoader()
                            val targetW = maxBitmapEdgePx.coerceIn(256, 1080)
                            val targetH = ((targetW * 4) / 3).coerceIn(256, 1440)
                            val request = remember(hotlinkUrl, stockReloadTrigger, targetW) {
                                ImageRequest.Builder(context)
                                    .data(hotlinkUrl)
                                    .size(targetW, targetH)
                                    .diskCachePolicy(CachePolicy.DISABLED)
                                    .memoryCachePolicy(CachePolicy.ENABLED)
                                    .setParameter("reloadTrigger", stockReloadTrigger)
                                    .build()
                            }
                            SubcomposeAsyncImage(
                                model = request,
                                imageLoader = ephemeralLoader,
                                contentDescription = backgroundItem.displayName,
                                contentScale = ContentScale.Crop,
                                colorFilter = ColorFilter.colorMatrix(brightnessMatrix),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("poster_stock_hotlinked_image"),
                                loading = {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color(0xFF1E1719))
                                    )
                                },
                                error = {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color(0xFF1E1719))
                                            .testTag("poster_stock_unavailable_overlay")
                                    )
                                }
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color(0xFF1E1719))
                                    .testTag("poster_stock_unavailable_overlay")
                            )
                        }
                    } else if (capabilities.allowsImageByteFetch && capabilities.allowsTemporaryProcessing) {
                        val loaded = remember(metadata.stableId, stockReloadTrigger, maxBitmapEdgePx) {
                            BackgroundBitmapCache.getCachedStockImageBitmap(
                                stableId = metadata.stableId,
                                minPreferredEdgePx = maxBitmapEdgePx.coerceIn(256, 1080)
                            )
                        }
                        if (loaded != null) {
                            Image(
                                bitmap = loaded,
                                contentDescription = backgroundItem.displayName,
                                contentScale = ContentScale.Crop,
                                colorFilter = ColorFilter.colorMatrix(brightnessMatrix),
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color(0xFF1E1719))
                                    .testTag("poster_stock_unavailable_overlay")
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFF1E1719))
                                .testTag("poster_stock_unavailable_overlay")
                        )
                    }
                }
                null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(FALLBACK_BG_GRADIENT)
                    )
                }
            }
        }

        // Brightness adjustment parity for Built-in vector/gradient backgrounds
        if (backgroundItem !is PosterBackgroundItem.Imported &&
            backgroundItem !is PosterBackgroundItem.Stock &&
            adjustments.brightness != 0f
        ) {
            val brightnessColor = if (adjustments.brightness > 0f) {
                Color.White.copy(alpha = adjustments.brightness.coerceIn(0f, 0.55f))
            } else {
                Color.Black.copy(alpha = (-adjustments.brightness).coerceIn(0f, 0.55f))
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(brightnessColor)
            )
        }

        // Safe atmospheric softening veil on Android 8–11 (API 26–30) where RenderEffect blur isn't native
        if (adjustments.blurRadiusDp > 0.25f && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            val mistAlpha = (adjustments.blurRadiusDp / 24f) * 0.28f
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = mistAlpha * 0.45f),
                                Color.Black.copy(alpha = mistAlpha * 0.55f)
                            )
                        )
                    )
            )
        }

        if (adjustments.darkenOverlayAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = adjustments.darkenOverlayAlpha))
            )
        }
        if (adjustments.lightenOverlayAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = adjustments.lightenOverlayAlpha))
            )
        }
    }
}

internal fun measurePosterTextBlocks(
    draft: PosterDraft,
    editorState: PosterEditorState,
    textMeasurer: TextMeasurer,
    canvasWidthPx: Float,
    canvasHeightPx: Float,
    scaleFactor: Float
): List<MeasuredTextBlock> {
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
        val maxBlockWidthPx = (canvasWidthPx * config.widthFraction)
            .roundToInt()
            .coerceAtLeast(24)

        val fontSizePx = config.fontSizeSp * scaleFactor
        val lineHeightPx = fontSizePx * config.lineSpacingMultiplier
        val letterSpacingSp = config.fontSizeSp * scaleFactor * config.letterSpacingEm

        val style = TextStyle(
            fontFamily = PosterFontMapper.toComposeFontFamily(config.fontFamily),
            fontSize = fontSizePx.sp,
            lineHeight = lineHeightPx.sp,
            letterSpacing = letterSpacingSp.sp,
            fontWeight = if (config.isBold) FontWeight.Bold else FontWeight.Normal,
            fontStyle = if (config.isItalic) FontStyle.Italic else FontStyle.Normal,
            textAlign = PosterFontMapper.toComposeTextAlign(config.textAlign)
        )

        val layout = textMeasurer.measure(
            text = text,
            style = style,
            constraints = Constraints(
                minWidth = maxBlockWidthPx,
                maxWidth = maxBlockWidthPx
            )
        )

        val rect = PosterGeometryCalculator.computeBlockRect(
            config = config,
            measuredHeightPx = layout.size.height.toFloat(),
            canvasWidthPx = canvasWidthPx,
            canvasHeightPx = canvasHeightPx
        )

        MeasuredTextBlock(
            target = target,
            config = config,
            layoutResult = layout,
            rect = rect
        )
    }
}

private fun DrawScope.drawPosterForegroundAndText(
    editorState: PosterEditorState,
    measuredBlocks: List<MeasuredTextBlock>,
    blockRects: Map<PosterTextBlockTarget, Rect>,
    scaleFactor: Float,
    selectedBlockTarget: PosterTextBlockTarget?,
    showAlignmentGuides: Boolean,
    snapVerticalCenter: Boolean,
    snapHorizontalCenter: Boolean,
    creditLayout: TextLayoutResult?
) {
    val w = size.width
    val h = size.height
    val m = minOf(w, h)
    val decor = editorState.decorativeElements.clamped()
    val effects = editorState.textEffects.clamped()

    // A. Soft Vignette
    if (decor.vignetteStrength > 0f) {
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.Black.copy(alpha = decor.vignetteStrength)
                ),
                center = Offset(w * 0.5f, h * 0.5f),
                radius = maxOf(w, h) * 0.72f
            )
        )
    }

    // B. Contrast overlay behind text
    if (effects.contrastOverlayAlpha > 0f) {
        drawRect(color = Color.Black.copy(alpha = effects.contrastOverlayAlpha))
    }

    // C. Border frame & corner accents
    val borderColor = Color(decor.borderColorArgb)
    val strokePx = decor.borderThicknessDp * density * scaleFactor
    if (decor.showBorderFrame) {
        val inset = m * 0.045f
        drawRect(
            color = borderColor.copy(alpha = 0.65f),
            topLeft = Offset(inset, inset),
            size = Size(w - inset * 2f, h - inset * 2f),
            style = Stroke(width = strokePx)
        )
        val innerInset = inset + strokePx * 2.2f
        drawRect(
            color = borderColor.copy(alpha = 0.28f),
            topLeft = Offset(innerInset, innerInset),
            size = Size(w - innerInset * 2f, h - innerInset * 2f),
            style = Stroke(width = maxOf(1f, strokePx * 0.55f))
        )
    }

    if (decor.showCornerAccents) {
        drawPosterCornerAccents(
            w = w,
            h = h,
            inset = m * 0.068f,
            armLen = m * 0.055f,
            color = borderColor.copy(alpha = 0.78f),
            strokeWidth = maxOf(1.5f, strokePx * 0.85f)
        )
    }

    // D. Optional translucent text panel behind blocks
    if (effects.panelEnabled) {
        val panelRect = PosterGeometryCalculator.computeCombinedTextPanelRect(
            blockRects = blockRects,
            canvasWidthPx = w,
            canvasHeightPx = h,
            paddingPx = m * 0.045f
        )
        if (panelRect != null) {
            val radiusPx = effects.panelCornerRadiusDp * density * scaleFactor
            drawRoundRect(
                color = Color(effects.panelColorArgb).copy(alpha = effects.panelOpacity),
                topLeft = panelRect.topLeft,
                size = panelRect.size,
                cornerRadius = CornerRadius(radiusPx, radiusPx)
            )
            drawRoundRect(
                color = borderColor.copy(alpha = effects.panelOpacity * 0.45f),
                topLeft = panelRect.topLeft,
                size = panelRect.size,
                cornerRadius = CornerRadius(radiusPx, radiusPx),
                style = Stroke(width = maxOf(1f, 1.dp.toPx() * scaleFactor))
            )
        }
    }

    // E. Gold decorative lines & small Catholic cross divider
    val verseRect = blockRects[PosterTextBlockTarget.VERSE]
    val refRect = blockRects[PosterTextBlockTarget.REFERENCE]
    val dividerY = if (verseRect != null && refRect != null && refRect.top > verseRect.bottom + m * 0.02f) {
        (verseRect.bottom + refRect.top) / 2f
    } else if (verseRect != null) {
        (verseRect.bottom + m * 0.045f).coerceAtMost(h * 0.86f)
    } else {
        h * 0.58f
    }
    val crossColor = Color(decor.crossDividerColorArgb)
    if (decor.showGoldLines) {
        val lineYTop = (verseRect?.top ?: (h * 0.25f)) - m * 0.032f
        if (lineYTop > m * 0.07f) {
            drawLine(
                color = crossColor.copy(alpha = 0.50f),
                start = Offset(w * 0.34f, lineYTop),
                end = Offset(w * 0.66f, lineYTop),
                strokeWidth = maxOf(1.2f, 1.3f * density * scaleFactor),
                cap = StrokeCap.Round
            )
        }
        drawLine(
            color = crossColor.copy(alpha = 0.50f),
            start = Offset(w * 0.22f, dividerY),
            end = Offset(if (decor.showCrossDivider) w * 0.44f else w * 0.78f, dividerY),
            strokeWidth = maxOf(1.2f, 1.3f * density * scaleFactor),
            cap = StrokeCap.Round
        )
        if (decor.showCrossDivider) {
            drawLine(
                color = crossColor.copy(alpha = 0.50f),
                start = Offset(w * 0.56f, dividerY),
                end = Offset(w * 0.78f, dividerY),
                strokeWidth = maxOf(1.2f, 1.3f * density * scaleFactor),
                cap = StrokeCap.Round
            )
        }
    }

    if (decor.showCrossDivider) {
        val crossSize = m * 0.046f
        val cx = w * 0.50f
        val cy = dividerY
        val crossStroke = maxOf(1.6f, 1.8f * density * scaleFactor)
        drawLine(
            color = crossColor.copy(alpha = 0.90f),
            start = Offset(cx, cy - crossSize * 0.45f),
            end = Offset(cx, cy + crossSize * 0.55f),
            strokeWidth = crossStroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = crossColor.copy(alpha = 0.90f),
            start = Offset(cx - crossSize * 0.34f, cy - crossSize * 0.12f),
            end = Offset(cx + crossSize * 0.34f, cy - crossSize * 0.12f),
            strokeWidth = crossStroke,
            cap = StrokeCap.Round
        )
    }

    // F. Draw exact text blocks (with optional outline pass + shadow + primary ink pass)
    val shadow = if (effects.shadowEnabled && effects.shadowRadiusDp > 0f) {
        val radiusPx = effects.shadowRadiusDp * density * scaleFactor
        Shadow(
            color = Color(effects.shadowColorArgb),
            offset = Offset(0f, radiusPx * 0.30f),
            blurRadius = radiusPx
        )
    } else {
        null
    }

    measuredBlocks.forEach { block ->
        val fillColor = Color(block.config.colorArgb).copy(alpha = block.config.opacity)
        if (effects.outlineEnabled) {
            val outlineStroke = Stroke(
                width = effects.outlineWidthDp * density * scaleFactor * 2f,
                join = StrokeJoin.Round
            )
            drawText(
                textLayoutResult = block.layoutResult,
                color = Color(effects.outlineColorArgb).copy(alpha = block.config.opacity),
                topLeft = block.rect.topLeft,
                drawStyle = outlineStroke
            )
        }
        drawText(
            textLayoutResult = block.layoutResult,
            color = fillColor,
            topLeft = block.rect.topLeft,
            shadow = shadow
        )
    }

    if (creditLayout != null) {
        val padH = 8f * density * scaleFactor
        val padV = 3.5f * density * scaleFactor
        val pillW = creditLayout.size.width + padH * 2f
        val pillH = creditLayout.size.height + padV * 2f
        val left = (w - pillW) * 0.5f
        val bottom = h - m * 0.022f
        val top = (bottom - pillH).coerceAtLeast(0f)
        drawRoundRect(
            color = Color(0x84140E10),
            topLeft = Offset(left, top),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(6f * density * scaleFactor, 6f * density * scaleFactor)
        )
        drawText(
            textLayoutResult = creditLayout,
            color = Color(0xF2FFF8EE),
            topLeft = Offset(left + padH, top + padV),
            shadow = Shadow(
                color = Color(0xBE000000),
                offset = Offset(0f, 1f * density * scaleFactor),
                blurRadius = 2f * density * scaleFactor
            )
        )
    }

    // G. Alignment snap guides & active selection box with resize handle
    if (showAlignmentGuides) {
        val guideColor = Color(0xFFF4D37C)
        if (snapVerticalCenter) {
            drawLine(
                color = guideColor.copy(alpha = 0.85f),
                start = Offset(w * 0.5f, 0f),
                end = Offset(w * 0.5f, h),
                strokeWidth = 2f,
                pathEffect = GUIDE_DASH_EFFECT
            )
        }
        if (snapHorizontalCenter) {
            drawLine(
                color = guideColor.copy(alpha = 0.85f),
                start = Offset(0f, h * 0.5f),
                end = Offset(w, h * 0.5f),
                strokeWidth = 2f,
                pathEffect = GUIDE_DASH_EFFECT
            )
        }
    }

    val activeRect = selectedBlockTarget?.let { blockRects[it] }
    if (activeRect != null) {
        val selectionColor = Color(0xFFF4D37C)
        val selectionPadding = 6.dp.toPx()
        val padded = activeRect.inflate(selectionPadding)
        drawRoundRect(
            color = selectionColor.copy(alpha = 0.90f),
            topLeft = padded.topLeft,
            size = padded.size,
            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            style = Stroke(
                width = 1.6.dp.toPx(),
                pathEffect = SELECTION_DASH_EFFECT
            )
        )
        // Bottom-right width resize handle
        val handleCenter = padded.bottomRight
        drawCircle(
            color = Color(0xFF6E1B2E),
            radius = 8.dp.toPx(),
            center = handleCenter
        )
        drawCircle(
            color = selectionColor,
            radius = 8.dp.toPx(),
            center = handleCenter,
            style = Stroke(width = 2.dp.toPx())
        )
    }
}

private fun DrawScope.drawPosterCornerAccents(
    w: Float,
    h: Float,
    inset: Float,
    armLen: Float,
    color: Color,
    strokeWidth: Float
) {
    // Top-left
    drawLine(color, Offset(inset, inset), Offset(inset + armLen, inset), strokeWidth, StrokeCap.Round)
    drawLine(color, Offset(inset, inset), Offset(inset, inset + armLen), strokeWidth, StrokeCap.Round)
    // Top-right
    drawLine(color, Offset(w - inset, inset), Offset(w - inset - armLen, inset), strokeWidth, StrokeCap.Round)
    drawLine(color, Offset(w - inset, inset), Offset(w - inset, inset + armLen), strokeWidth, StrokeCap.Round)
    // Bottom-left
    drawLine(color, Offset(inset, h - inset), Offset(inset + armLen, h - inset), strokeWidth, StrokeCap.Round)
    drawLine(color, Offset(inset, h - inset), Offset(inset, h - inset - armLen), strokeWidth, StrokeCap.Round)
    // Bottom-right
    drawLine(color, Offset(w - inset, h - inset), Offset(w - inset - armLen, h - inset), strokeWidth, StrokeCap.Round)
    drawLine(color, Offset(w - inset, h - inset), Offset(w - inset, h - inset - armLen), strokeWidth, StrokeCap.Round)
}
