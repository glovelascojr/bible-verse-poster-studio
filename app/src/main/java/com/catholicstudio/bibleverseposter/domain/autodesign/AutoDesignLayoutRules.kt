package com.catholicstudio.bibleverseposter.domain.autodesign

import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterFontFamily
import com.catholicstudio.bibleverseposter.domain.model.PosterTextBlockTarget
import com.catholicstudio.bibleverseposter.domain.model.TextBlockConfig
import com.catholicstudio.bibleverseposter.ui.components.PosterGeometryCalculator
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure-Kotlin deterministic text block metrics used by [AutoDesignLayoutEngine]
 * so geometry verification runs reliably on JVM tests as well as Android runtime.
 */
interface AutoDesignTextMeasurer {
    fun measureBlockHeightPx(
        text: String,
        config: TextBlockConfig,
        canvasWidthPx: Float
    ): Float
}

/**
 * Calibrated pure-Kotlin deterministic text measurer matching canonical 360dp canvas scaling
 * used by [com.catholicstudio.bibleverseposter.ui.components.PosterCanvasSurface] and
 * [com.catholicstudio.bibleverseposter.data.local.export.PosterExportRenderer].
 */
object DeterministicPosterTextMeasurer : AutoDesignTextMeasurer {

    override fun measureBlockHeightPx(
        text: String,
        config: TextBlockConfig,
        canvasWidthPx: Float
    ): Float {
        if (canvasWidthPx <= 0f || text.isEmpty()) return 0f
        val clamped = config.clamped()
        val scaleFactor = (canvasWidthPx / AutoDesignRequest.DEFAULT_REFERENCE_WIDTH_DP)
            .coerceIn(0.35f, 10.0f)
        val blockWidthPx = (canvasWidthPx * clamped.widthFraction).coerceAtLeast(24f)
        val fontSizePx = clamped.fontSizeSp * scaleFactor
        val lineHeightPx = fontSizePx * clamped.lineSpacingMultiplier * LINE_ASCENT_DESCENT_PADDING

        val visualLines = countWrappedLines(
            text = text,
            fontFamily = clamped.fontFamily,
            fontSizePx = fontSizePx,
            isBold = clamped.isBold,
            isItalic = clamped.isItalic,
            letterSpacingEm = clamped.letterSpacingEm,
            maxWidthPx = blockWidthPx
        )
        return max(fontSizePx * 1.25f, visualLines * lineHeightPx)
    }

    fun countWrappedLines(
        text: String,
        fontFamily: PosterFontFamily,
        fontSizePx: Float,
        isBold: Boolean,
        isItalic: Boolean,
        letterSpacingEm: Float,
        maxWidthPx: Float
    ): Int {
        if (text.isEmpty()) return 1
        val familyAdvanceFactor = when (fontFamily) {
            PosterFontFamily.CINZEL -> 0.62f
            PosterFontFamily.MONTSERRAT -> 0.58f
            PosterFontFamily.PLUS_JAKARTA_SANS -> 0.55f
            PosterFontFamily.LORA -> 0.54f
            PosterFontFamily.PLAYFAIR_DISPLAY -> 0.53f
            PosterFontFamily.CORMORANT_GARAMOND -> 0.48f
        }
        val boldFactor = if (isBold) 1.08f else 1.0f
        val italicFactor = if (isItalic) 1.02f else 1.0f
        val baseCharAdvance = fontSizePx * familyAdvanceFactor * boldFactor * italicFactor
        val letterExtra = (fontSizePx * letterSpacingEm).coerceAtLeast(-fontSizePx * 0.04f)
        val safeMaxWidth = (maxWidthPx * 0.94f).coerceAtLeast(baseCharAdvance)

        fun tokenWidth(segment: String): Float {
            if (segment.isEmpty()) return 0f
            var sum = 0f
            for (ch in segment) {
                val weight = when {
                    ch == '\t' -> 2.0f
                    ch == ' ' -> 0.52f
                    ch in "ilIjtfr.,;:'|!" -> 0.58f
                    ch in "mwMW@#%&—–“”" -> 1.38f
                    ch.code >= 0x3000 -> 1.75f // CJK & full-width glyphs
                    ch.isUpperCase() -> 1.24f
                    else -> 1.0f
                }
                sum += max(fontSizePx * 0.20f, baseCharAdvance * weight + letterExtra)
            }
            return sum
        }

        val spaceWidth = tokenWidth(" ")
        var totalLines = 0
        val explicitLines = text.split('\n')
        for (rawLine in explicitLines) {
            if (rawLine.isEmpty()) {
                totalLines += 1
                continue
            }
            val words = rawLine.split(' ')
            var currentLineWidth = 0f
            var linesInParagraph = 1
            for ((index, word) in words.withIndex()) {
                val wordW = tokenWidth(word)
                val prefixSpace = if (index > 0 && currentLineWidth > 0f) spaceWidth else 0f
                if (currentLineWidth + prefixSpace + wordW <= safeMaxWidth) {
                    currentLineWidth += prefixSpace + wordW
                } else {
                    if (currentLineWidth > 0f) {
                        linesInParagraph += 1
                        currentLineWidth = 0f
                    }
                    if (wordW <= safeMaxWidth) {
                        currentLineWidth = wordW
                    } else {
                        // Long unbroken token wraps deterministically across lines
                        val wrappedChunkLines = ceil((wordW / safeMaxWidth).toDouble()).toInt().coerceAtLeast(1)
                        linesInParagraph += (wrappedChunkLines - 1)
                        val remainder = wordW - (wrappedChunkLines - 1) * safeMaxWidth
                        currentLineWidth = remainder.coerceIn(0f, safeMaxWidth)
                    }
                }
            }
            totalLines += linesInParagraph
        }
        return totalLines.coerceAtLeast(1)
    }

    private const val LINE_ASCENT_DESCENT_PADDING = 1.18f
}

/**
 * Shared safety rules, surface contrast palette resolution, and geometry validation
 * for the offline Automatic Poster Design Engine.
 */
internal object AutoDesignLayoutRules {

    const val MIN_VERSE_READABLE_FONT_SP = 11.0f
    const val MIN_SUPPORTING_READABLE_FONT_SP = 10.0f
    const val DEFAULT_BLOCK_GAP_FRACTION = 0.022f
    const val STOCK_CREDIT_BOTTOM_CLEARANCE_FRACTION = 0.055f
    const val FLORAL_CORNER_ACCENT_RESERVE_FRACTION = 0.135f
    private const val MIN_GEOMETRY_ASPECT = 0.35f
    private const val MAX_GEOMETRY_ASPECT = 2.60f

    data class PaletteProfile(
        val surfaceTone: AutoDesignSurfaceTone,
        val verseColorArgb: Long,
        val referenceColorArgb: Long,
        val reflectionColorArgb: Long,
        val signatureColorArgb: Long,
        val accentColorArgb: Long,
        val panelColorArgb: Long,
        val shadowColorArgb: Long,
        val outlineColorArgb: Long,
        val baseOverlayAlpha: Float
    )

    fun resolveSurfaceTone(backgroundItem: PosterBackgroundItem?): AutoDesignSurfaceTone = when (backgroundItem) {
        is PosterBackgroundItem.BuiltIn -> {
            if (backgroundItem.design.isDarkSurface) {
                AutoDesignSurfaceTone.DARK
            } else {
                AutoDesignSurfaceTone.LIGHT
            }
        }
        is PosterBackgroundItem.Imported,
        is PosterBackgroundItem.Stock -> AutoDesignSurfaceTone.PHOTO_MIXED
        null -> AutoDesignSurfaceTone.DARK
    }

    fun resolvePaletteForVariation(
        variationType: AutoDesignVariationType,
        backgroundItem: PosterBackgroundItem?
    ): PaletteProfile {
        val tone = resolveSurfaceTone(backgroundItem)
        val builtInAccent = (backgroundItem as? PosterBackgroundItem.BuiltIn)?.design?.accentColorHex
        val isLightBuiltIn = tone == AutoDesignSurfaceTone.LIGHT

        return when (variationType) {
            AutoDesignVariationType.CLASSIC_CATHOLIC -> if (isLightBuiltIn) {
                PaletteProfile(
                    surfaceTone = tone,
                    verseColorArgb = 0xFF34141D,
                    referenceColorArgb = 0xFF7D5615,
                    reflectionColorArgb = 0xFF4F343B,
                    signatureColorArgb = 0xFF6B4D52,
                    accentColorArgb = builtInAccent ?: 0xFF8A621C,
                    panelColorArgb = 0xFFF7EEDF,
                    shadowColorArgb = 0x26000000,
                    outlineColorArgb = 0xFFFDF8EC,
                    baseOverlayAlpha = 0.03f
                )
            } else {
                PaletteProfile(
                    surfaceTone = tone,
                    verseColorArgb = 0xFFFFF8EE,
                    referenceColorArgb = 0xFFF2CF77,
                    reflectionColorArgb = 0xFFF3E4D2,
                    signatureColorArgb = 0xFFE6CFA8,
                    accentColorArgb = 0xFFD9AE4C,
                    panelColorArgb = 0xFF1F1418,
                    shadowColorArgb = 0xA6000000,
                    outlineColorArgb = 0xFF1F1418,
                    baseOverlayAlpha = if (tone == AutoDesignSurfaceTone.PHOTO_MIXED) 0.24f else 0.14f
                )
            }

            AutoDesignVariationType.CINEMATIC_HEAVENLY -> {
                // Atmospheric contrast-aware positioning always ensures bright luminous ink against scenic scrim
                val scrim = when (tone) {
                    AutoDesignSurfaceTone.LIGHT -> 0.40f
                    AutoDesignSurfaceTone.PHOTO_MIXED -> 0.34f
                    AutoDesignSurfaceTone.DARK -> 0.26f
                }
                PaletteProfile(
                    surfaceTone = tone,
                    verseColorArgb = 0xFFFFFFFF,
                    referenceColorArgb = 0xFFFCE4A6,
                    reflectionColorArgb = 0xFFF5EFE6,
                    signatureColorArgb = 0xFFEAD9BC,
                    accentColorArgb = 0xFFFCE4A6,
                    panelColorArgb = 0xFF141118,
                    shadowColorArgb = 0xBF000000,
                    outlineColorArgb = 0xFF141118,
                    baseOverlayAlpha = scrim
                )
            }

            AutoDesignVariationType.MINIMALIST -> if (isLightBuiltIn) {
                PaletteProfile(
                    surfaceTone = tone,
                    verseColorArgb = 0xFF211C1A,
                    referenceColorArgb = 0xFF6A5743,
                    reflectionColorArgb = 0xFF4A423C,
                    signatureColorArgb = 0xFF70655B,
                    accentColorArgb = 0xFF8C775F,
                    panelColorArgb = 0xFFF5EFE7,
                    shadowColorArgb = 0x1F000000,
                    outlineColorArgb = 0xFFFFFFFF,
                    baseOverlayAlpha = 0.02f
                )
            } else {
                PaletteProfile(
                    surfaceTone = tone,
                    verseColorArgb = 0xFFFFFBF4,
                    referenceColorArgb = 0xFFF4E4CE,
                    reflectionColorArgb = 0xFFEAE1D5,
                    signatureColorArgb = 0xFFD9CDBD,
                    accentColorArgb = 0xFFD9CDBD,
                    panelColorArgb = 0xFF191716,
                    shadowColorArgb = 0x73000000,
                    outlineColorArgb = 0xFF191716,
                    baseOverlayAlpha = if (tone == AutoDesignSurfaceTone.PHOTO_MIXED) 0.18f else 0.08f
                )
            }

            AutoDesignVariationType.EDITORIAL -> if (isLightBuiltIn) {
                PaletteProfile(
                    surfaceTone = tone,
                    verseColorArgb = 0xFF26161B,
                    referenceColorArgb = 0xFF8B5E12,
                    reflectionColorArgb = 0xFF423136,
                    signatureColorArgb = 0xFF5D484D,
                    accentColorArgb = 0xFF9C6D1E,
                    panelColorArgb = 0xFFF6EFE6,
                    shadowColorArgb = 0x24000000,
                    outlineColorArgb = 0xFFFFFFFF,
                    baseOverlayAlpha = 0.04f
                )
            } else {
                PaletteProfile(
                    surfaceTone = tone,
                    verseColorArgb = 0xFFFFF8EE,
                    referenceColorArgb = 0xFFEBC365,
                    reflectionColorArgb = 0xFFF2E6D8,
                    signatureColorArgb = 0xFFE2D2BC,
                    accentColorArgb = 0xFFEBC365,
                    panelColorArgb = 0xFF1C1517,
                    shadowColorArgb = 0x8F000000,
                    outlineColorArgb = 0xFF1C1517,
                    baseOverlayAlpha = if (tone == AutoDesignSurfaceTone.PHOTO_MIXED) 0.26f else 0.20f
                )
            }

            AutoDesignVariationType.ELEGANT_FLORAL -> if (isLightBuiltIn) {
                PaletteProfile(
                    surfaceTone = tone,
                    verseColorArgb = 0xFF332026,
                    referenceColorArgb = 0xFF7B561B,
                    reflectionColorArgb = 0xFF503940,
                    signatureColorArgb = 0xFF6B5056,
                    accentColorArgb = builtInAccent ?: 0xFF9C7228,
                    panelColorArgb = 0xFFFBF5EA,
                    shadowColorArgb = 0x1F000000,
                    outlineColorArgb = 0xFFFBF5EA,
                    baseOverlayAlpha = 0.03f
                )
            } else {
                PaletteProfile(
                    surfaceTone = tone,
                    verseColorArgb = 0xFFFFFBF2,
                    referenceColorArgb = 0xFFF3D78D,
                    reflectionColorArgb = 0xFFF2E6D6,
                    signatureColorArgb = 0xFFEAD9BF,
                    accentColorArgb = 0xFFF3D78D,
                    panelColorArgb = 0xFF1F1619,
                    shadowColorArgb = 0x73000000,
                    outlineColorArgb = 0xFF1F1619,
                    baseOverlayAlpha = if (tone == AutoDesignSurfaceTone.PHOTO_MIXED) 0.12f else 0.08f
                )
            }
        }
    }

    fun validateRequestInputs(request: AutoDesignRequest): AutoDesignFailureCode? {
        if (request.draft.verseText.isBlank()) {
            return AutoDesignFailureCode.EMPTY_VERSE
        }
        val refW = request.canvasReferenceWidthDp
        if (!refW.isFinite() ||
            refW < AutoDesignRequest.MIN_REFERENCE_WIDTH_DP ||
            refW > AutoDesignRequest.MAX_REFERENCE_WIDTH_DP
        ) {
            return AutoDesignFailureCode.INVALID_CANVAS_GEOMETRY
        }
        val customW = request.baseEditorState.customAspectWidth
        val customH = request.baseEditorState.customAspectHeight
        if (!customW.isFinite() || !customH.isFinite() || customW <= 0f || customH <= 0f) {
            return AutoDesignFailureCode.INVALID_CANVAS_GEOMETRY
        }
        val ratio = request.baseEditorState.resolveAspectRatioValue()
        if (!ratio.isFinite() || ratio < MIN_GEOMETRY_ASPECT || ratio > MAX_GEOMETRY_ASPECT) {
            return AutoDesignFailureCode.INVALID_CANVAS_GEOMETRY
        }
        return null
    }

    fun toNormalizedBounds(
        target: PosterTextBlockTarget,
        config: TextBlockConfig,
        measuredHeightPx: Float,
        canvasWidthPx: Float,
        canvasHeightPx: Float
    ): AutoDesignBlockBounds {
        val rect = PosterGeometryCalculator.computeBlockRect(
            config = config,
            measuredHeightPx = measuredHeightPx,
            canvasWidthPx = canvasWidthPx,
            canvasHeightPx = canvasHeightPx
        )
        return AutoDesignBlockBounds(
            target = target,
            leftFraction = rect.left / canvasWidthPx,
            topFraction = rect.top / canvasHeightPx,
            rightFraction = rect.right / canvasWidthPx,
            bottomFraction = rect.bottom / canvasHeightPx
        )
    }

    fun validateNoOverlapAndWithinSafeBounds(
        boundsMap: Map<PosterTextBlockTarget, AutoDesignBlockBounds>,
        rawHeightsPx: Map<PosterTextBlockTarget, Float>,
        canvasHeightPx: Float,
        minLeftFraction: Float,
        maxRightFraction: Float,
        minTopFraction: Float,
        maxBottomFraction: Float,
        minGapFraction: Float
    ): Pair<AutoDesignFailureCode, String>? {
        val maxRenderableHeightPx = canvasHeightPx * (1f - 0.08f)
        for ((target, rawH) in rawHeightsPx) {
            if (rawH > maxRenderableHeightPx + 1f) {
                return AutoDesignFailureCode.CONTENT_OVERFLOW to
                    "${target.name.lowercase()} text height exceeds renderable canvas height."
            }
        }

        val ordered = boundsMap.values.toList()
        for (bound in ordered) {
            if (!bound.isWithinBounds(minLeftFraction, maxRightFraction, minTopFraction, maxBottomFraction)) {
                return AutoDesignFailureCode.CONTENT_OVERFLOW to
                    "${bound.target.name.lowercase()} block exceeds safe canvas margins."
            }
        }

        for (i in ordered.indices) {
            for (j in (i + 1) until ordered.size) {
                val a = ordered[i]
                val b = ordered[j]
                if (a.overlaps(b, minGapFraction = minGapFraction)) {
                    return AutoDesignFailureCode.TEXT_OVERLAP to
                        "${a.target.name.lowercase()} and ${b.target.name.lowercase()} regions overlap."
                }
            }
        }
        return null
    }

    fun computeStableRoundedFraction(value: Float): Float {
        return (value * 10000f).roundToInt() / 10000f
    }
}
