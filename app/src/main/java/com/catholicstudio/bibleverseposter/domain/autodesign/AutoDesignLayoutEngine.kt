package com.catholicstudio.bibleverseposter.domain.autodesign

import com.catholicstudio.bibleverseposter.domain.model.DecorativeElementsConfig
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.PosterFontFamily
import com.catholicstudio.bibleverseposter.domain.model.PosterTextAlign
import com.catholicstudio.bibleverseposter.domain.model.PosterTextBlockTarget
import com.catholicstudio.bibleverseposter.domain.model.TextBlockConfig
import com.catholicstudio.bibleverseposter.domain.model.TextEffectsConfig
import kotlin.math.max
import kotlin.math.min

/**
 * Generates five deterministic, locally computed poster design variations from a draft
 * and current editor state without touching Room, network services, or the active draft.
 */
interface AutoDesignLayoutEngine {
    fun generateVariations(request: AutoDesignRequest): AutoDesignGenerationResult

    fun generateVariation(
        request: AutoDesignRequest,
        variationType: AutoDesignVariationType
    ): AutoDesignCandidateOutcome
}

class LocalAutoDesignLayoutEngine(
    private val textMeasurer: AutoDesignTextMeasurer = DeterministicPosterTextMeasurer
) : AutoDesignLayoutEngine {

    private data class MeasuredCandidate(
        val config: TextBlockConfig,
        val heightPx: Float,
        val heightFraction: Float
    )

    private data class CandidateAttempt(
        val scaleFactor: Float,
        val widthExpansion: Float,
        val lineSpacingDelta: Float
    )

    private data class ActiveBlockContent(
        val hasReference: Boolean,
        val hasReflection: Boolean,
        val hasSignature: Boolean
    )

    override fun generateVariations(request: AutoDesignRequest): AutoDesignGenerationResult {
        val inputFailure = AutoDesignLayoutRules.validateRequestInputs(request)
        if (inputFailure != null) {
            val reason = when (inputFailure) {
                AutoDesignFailureCode.EMPTY_VERSE ->
                    "Verse text cannot be blank when generating automatic poster layouts."
                AutoDesignFailureCode.INVALID_CANVAS_GEOMETRY ->
                    "Canvas dimensions and aspect ratio must be positive finite values."
                else -> "Invalid automatic layout request."
            }
            return AutoDesignGenerationResult.Failure(
                reason = reason,
                failureCode = inputFailure
            )
        }

        val outcomes = AutoDesignVariationType.ALL_ORDERED.map { variationType ->
            generateVariation(request, variationType)
        }
        val valid = outcomes.filterIsInstance<AutoDesignCandidateOutcome.Valid>().map { it.variation }
        val failed = outcomes.filterIsInstance<AutoDesignCandidateOutcome.Failed>()

        return when {
            failed.isEmpty() -> AutoDesignGenerationResult.Success(valid)
            valid.isNotEmpty() -> AutoDesignGenerationResult.PartialSuccess(valid, failed)
            else -> AutoDesignGenerationResult.Failure(
                reason = failed.firstOrNull()?.reason
                    ?: "Content could not fit safely inside any layout variation.",
                failureCode = failed.firstOrNull()?.failureCode ?: AutoDesignFailureCode.CONTENT_OVERFLOW,
                failures = failed
            )
        }
    }

    override fun generateVariation(
        request: AutoDesignRequest,
        variationType: AutoDesignVariationType
    ): AutoDesignCandidateOutcome {
        val inputFailure = AutoDesignLayoutRules.validateRequestInputs(request)
        if (inputFailure != null) {
            val reason = when (inputFailure) {
                AutoDesignFailureCode.EMPTY_VERSE ->
                    "Verse text cannot be blank when generating automatic poster layouts."
                AutoDesignFailureCode.INVALID_CANVAS_GEOMETRY ->
                    "Canvas dimensions and aspect ratio must be positive finite values."
                else -> "Invalid automatic layout request."
            }
            return AutoDesignCandidateOutcome.Failed(
                variationType = variationType,
                reason = reason,
                failureCode = inputFailure
            )
        }

        val draft = request.draft
        val baseState = request.baseEditorState
        val aspectRatio = baseState.resolveAspectRatioValue()
        val canvasWidthPx = request.canvasReferenceWidthDp
        val canvasHeightPx = canvasWidthPx / aspectRatio
        val hasStockCredit = baseState.stockBackground?.shouldRenderVisibleCredit == true
        val bottomCreditReserve = if (hasStockCredit) {
            AutoDesignLayoutRules.STOCK_CREDIT_BOTTOM_CLEARANCE_FRACTION
        } else {
            0f
        }
        val palette = AutoDesignLayoutRules.resolvePaletteForVariation(
            variationType = variationType,
            backgroundItem = request.backgroundItem
        )
        val contentPresence = ActiveBlockContent(
            hasReference = draft.reference.isNotEmpty(),
            hasReflection = draft.reflection.isNotBlank(),
            hasSignature = draft.signature.isNotBlank()
        )

        var lastFailureCode = AutoDesignFailureCode.CONTENT_OVERFLOW
        var lastFailureReason = "Content exceeds safe bounds for ${variationType.displayName}."

        for (attempt in CANDIDATE_ATTEMPTS) {
            val planned = buildAttemptVariation(
                draft = draft,
                baseState = baseState,
                variationType = variationType,
                palette = palette,
                contentPresence = contentPresence,
                aspectRatio = aspectRatio,
                canvasWidthPx = canvasWidthPx,
                canvasHeightPx = canvasHeightPx,
                bottomCreditReserve = bottomCreditReserve,
                attempt = attempt
            )

            when (planned) {
                is AttemptBuildResult.Valid -> return AutoDesignCandidateOutcome.Valid(planned.variation)
                is AttemptBuildResult.Rejected -> {
                    lastFailureCode = planned.code
                    lastFailureReason = planned.reason
                }
            }
        }

        return AutoDesignCandidateOutcome.Failed(
            variationType = variationType,
            reason = lastFailureReason,
            failureCode = lastFailureCode
        )
    }

    private sealed interface AttemptBuildResult {
        data class Valid(val variation: AutoDesignVariation) : AttemptBuildResult
        data class Rejected(
            val code: AutoDesignFailureCode,
            val reason: String
        ) : AttemptBuildResult
    }

    private fun buildAttemptVariation(
        draft: PosterDraft,
        baseState: PosterEditorState,
        variationType: AutoDesignVariationType,
        palette: AutoDesignLayoutRules.PaletteProfile,
        contentPresence: ActiveBlockContent,
        aspectRatio: Float,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
        bottomCreditReserve: Float,
        attempt: CandidateAttempt
    ): AttemptBuildResult {
        val isWideLandscape = aspectRatio >= WIDE_LANDSCAPE_THRESHOLD
        val heightFactor = (1f / aspectRatio).coerceIn(0.68f, 1.15f)
        val effectiveScale = attempt.scaleFactor * heightFactor
        val totalScaleFactor = attempt.scaleFactor

        // Distinct per-variation safe margins
        val marginX: Float
        val marginTop: Float
        val marginBottom: Float
        val minBlockGap: Float
        val dividerGap: Float

        when (variationType) {
            AutoDesignVariationType.CLASSIC_CATHOLIC -> {
                marginX = 0.095f
                marginTop = if (isWideLandscape) 0.090f else 0.105f
                marginBottom = max(if (isWideLandscape) 0.090f else 0.105f, 0.06f + bottomCreditReserve)
                minBlockGap = if (isWideLandscape) 0.024f else 0.028f
                dividerGap = if (isWideLandscape) 0.044f else 0.060f
            }
            AutoDesignVariationType.CINEMATIC_HEAVENLY -> {
                marginX = 0.065f
                marginTop = if (isWideLandscape) 0.080f else 0.085f
                marginBottom = max(0.080f, 0.055f + bottomCreditReserve)
                minBlockGap = if (isWideLandscape) 0.020f else 0.026f
                dividerGap = if (isWideLandscape) 0.036f else 0.048f
            }
            AutoDesignVariationType.MINIMALIST -> {
                marginX = if (isWideLandscape) 0.105f else 0.135f
                marginTop = if (isWideLandscape) 0.095f else 0.135f
                marginBottom = max(if (isWideLandscape) 0.095f else 0.135f, 0.065f + bottomCreditReserve)
                minBlockGap = if (isWideLandscape) 0.024f else 0.036f
                dividerGap = if (isWideLandscape) 0.044f else 0.072f
            }
            AutoDesignVariationType.EDITORIAL -> {
                marginX = if (isWideLandscape) 0.075f else 0.090f
                marginTop = 0.095f
                marginBottom = max(0.090f, 0.06f + bottomCreditReserve)
                minBlockGap = 0.028f
                dividerGap = if (isWideLandscape) 0.038f else 0.050f
            }
            AutoDesignVariationType.ELEGANT_FLORAL -> {
                // Corner accent arm = 0.123 * min(w, h): full 13.5% on portrait/square, scaled horizontally on wide landscape
                marginX = if (isWideLandscape) 0.095f else AutoDesignLayoutRules.FLORAL_CORNER_ACCENT_RESERVE_FRACTION
                marginTop = AutoDesignLayoutRules.FLORAL_CORNER_ACCENT_RESERVE_FRACTION
                marginBottom = max(
                    AutoDesignLayoutRules.FLORAL_CORNER_ACCENT_RESERVE_FRACTION,
                    0.07f + bottomCreditReserve
                )
                minBlockGap = if (isWideLandscape) 0.020f else 0.026f
                dividerGap = if (isWideLandscape) 0.036f else 0.054f
            }
        }

        val safeWidthCap = (1f - marginX * 2f).coerceIn(TextBlockConfig.MIN_WIDTH_FRACTION, TextBlockConfig.MAX_WIDTH_FRACTION)

        val baseVerseFontSp = when (variationType) {
            AutoDesignVariationType.CLASSIC_CATHOLIC -> 22.5f
            AutoDesignVariationType.CINEMATIC_HEAVENLY -> 26.0f
            AutoDesignVariationType.MINIMALIST -> 18.5f
            AutoDesignVariationType.EDITORIAL -> 21.5f
            AutoDesignVariationType.ELEGANT_FLORAL -> 22.0f
        }
        val rawVerseFont = baseVerseFontSp * effectiveScale
        if (rawVerseFont < 6.5f) {
            return AttemptBuildResult.Rejected(
                AutoDesignFailureCode.READABILITY_BELOW_MINIMUM,
                "Verse font size fell below readable minimum."
            )
        }
        val verseFontSp = rawVerseFont.coerceIn(
            AutoDesignLayoutRules.MIN_VERSE_READABLE_FONT_SP,
            TextBlockConfig.MAX_FONT_SIZE_SP
        )
        val refFontSp = (verseFontSp * when (variationType) {
            AutoDesignVariationType.CINEMATIC_HEAVENLY -> 0.56f
            AutoDesignVariationType.MINIMALIST -> 0.66f
            AutoDesignVariationType.EDITORIAL -> 0.64f
            else -> 0.64f
        }).coerceIn(AutoDesignLayoutRules.MIN_SUPPORTING_READABLE_FONT_SP, 24f)
        val reflFontSp = (verseFontSp * 0.57f)
            .coerceIn(AutoDesignLayoutRules.MIN_SUPPORTING_READABLE_FONT_SP, 20f)
        val sigFontSp = (verseFontSp * 0.48f)
            .coerceIn(AutoDesignLayoutRules.MIN_SUPPORTING_READABLE_FONT_SP, 16f)

        val verseLineSpacing = when (variationType) {
            AutoDesignVariationType.MINIMALIST -> {
                val baseMinimalSpacing = if (isWideLandscape) 1.38f else 1.46f
                (baseMinimalSpacing + attempt.lineSpacingDelta * 1.4f).coerceIn(1.14f, 1.65f)
            }
            AutoDesignVariationType.ELEGANT_FLORAL -> (1.36f + attempt.lineSpacingDelta).coerceIn(1.14f, 1.55f)
            AutoDesignVariationType.EDITORIAL -> (1.35f + attempt.lineSpacingDelta).coerceIn(1.12f, 1.55f)
            AutoDesignVariationType.CLASSIC_CATHOLIC -> (1.32f + attempt.lineSpacingDelta).coerceIn(1.12f, 1.50f)
            AutoDesignVariationType.CINEMATIC_HEAVENLY -> (1.26f + attempt.lineSpacingDelta).coerceIn(1.10f, 1.48f)
        }

        // Compose distinct column widths & alignments
        val verseWidthFraction: Float
        val refWidthFraction: Float
        val reflWidthFraction: Float
        val sigWidthFraction: Float

        val verseAlign: PosterTextAlign
        val refAlign: PosterTextAlign
        val reflAlign: PosterTextAlign
        val sigAlign: PosterTextAlign

        val verseCenterX: Float
        val refCenterX: Float
        val reflCenterX: Float
        val sigCenterX: Float

        when (variationType) {
            AutoDesignVariationType.CLASSIC_CATHOLIC -> {
                verseWidthFraction = min(safeWidthCap, (0.76f + attempt.widthExpansion))
                refWidthFraction = min(safeWidthCap, (0.68f + attempt.widthExpansion * 0.5f))
                reflWidthFraction = min(safeWidthCap, (0.72f + attempt.widthExpansion * 0.6f))
                sigWidthFraction = min(safeWidthCap, 0.58f)
                verseAlign = PosterTextAlign.CENTER
                refAlign = PosterTextAlign.CENTER
                reflAlign = PosterTextAlign.CENTER
                sigAlign = PosterTextAlign.CENTER
                verseCenterX = 0.50f
                refCenterX = 0.50f
                reflCenterX = 0.50f
                sigCenterX = 0.50f
            }
            AutoDesignVariationType.CINEMATIC_HEAVENLY -> {
                verseWidthFraction = min(safeWidthCap, (0.84f + attempt.widthExpansion))
                refWidthFraction = min(safeWidthCap, 0.72f)
                reflWidthFraction = min(safeWidthCap, 0.78f)
                sigWidthFraction = min(safeWidthCap, 0.62f)
                verseAlign = PosterTextAlign.CENTER
                refAlign = PosterTextAlign.CENTER
                reflAlign = PosterTextAlign.CENTER
                sigAlign = PosterTextAlign.CENTER
                verseCenterX = 0.50f
                refCenterX = 0.50f
                reflCenterX = 0.50f
                sigCenterX = 0.50f
            }
            AutoDesignVariationType.MINIMALIST -> {
                verseWidthFraction = min(safeWidthCap, (0.68f + attempt.widthExpansion))
                refWidthFraction = min(safeWidthCap, 0.60f)
                reflWidthFraction = min(safeWidthCap, (0.64f + attempt.widthExpansion * 0.75f))
                sigWidthFraction = min(safeWidthCap, 0.52f)
                verseAlign = PosterTextAlign.CENTER
                refAlign = PosterTextAlign.CENTER
                reflAlign = PosterTextAlign.CENTER
                sigAlign = PosterTextAlign.CENTER
                verseCenterX = 0.50f
                refCenterX = 0.50f
                reflCenterX = 0.50f
                sigCenterX = 0.50f
            }
            AutoDesignVariationType.EDITORIAL -> {
                if (isWideLandscape) {
                    // True two-column asymmetric editorial spread for 16:9 & wide custom ratios
                    verseWidthFraction = (0.50f + attempt.widthExpansion * 0.5f).coerceIn(0.42f, 0.52f)
                    reflWidthFraction = verseWidthFraction
                    val rightColWidth = 0.30f
                    refWidthFraction = rightColWidth
                    sigWidthFraction = rightColWidth
                    verseAlign = PosterTextAlign.LEFT
                    reflAlign = PosterTextAlign.LEFT
                    refAlign = PosterTextAlign.RIGHT
                    sigAlign = PosterTextAlign.RIGHT
                    verseCenterX = marginX + verseWidthFraction * 0.5f
                    reflCenterX = verseCenterX
                    refCenterX = (1f - marginX) - rightColWidth * 0.5f
                    sigCenterX = refCenterX
                } else {
                    // Asymmetric left-anchored column with opposite right-aligned signature callout
                    verseWidthFraction = min(safeWidthCap, (0.72f + attempt.widthExpansion * 0.7f))
                    refWidthFraction = min(safeWidthCap, 0.66f)
                    reflWidthFraction = verseWidthFraction
                    sigWidthFraction = min(safeWidthCap, 0.44f)
                    verseAlign = PosterTextAlign.LEFT
                    refAlign = PosterTextAlign.LEFT
                    reflAlign = PosterTextAlign.LEFT
                    sigAlign = PosterTextAlign.RIGHT
                    verseCenterX = marginX + verseWidthFraction * 0.5f
                    refCenterX = marginX + refWidthFraction * 0.5f
                    reflCenterX = marginX + reflWidthFraction * 0.5f
                    sigCenterX = (1f - marginX) - sigWidthFraction * 0.5f
                }
            }
            AutoDesignVariationType.ELEGANT_FLORAL -> {
                // Narrower poised column buffered away from corner accents
                verseWidthFraction = min(safeWidthCap, (0.68f + attempt.widthExpansion * 0.6f))
                refWidthFraction = min(safeWidthCap, 0.62f)
                reflWidthFraction = min(safeWidthCap, (0.64f + attempt.widthExpansion * 0.5f))
                sigWidthFraction = min(safeWidthCap, 0.54f)
                verseAlign = PosterTextAlign.CENTER
                refAlign = PosterTextAlign.CENTER
                reflAlign = PosterTextAlign.CENTER
                sigAlign = PosterTextAlign.CENTER
                verseCenterX = 0.50f
                refCenterX = 0.50f
                reflCenterX = 0.50f
                sigCenterX = 0.50f
            }
        }

        val longVerseItalicAllowed = draft.verseText.length <= 180
        val verseDraftConfig = TextBlockConfig(
            fontFamily = when (variationType) {
                AutoDesignVariationType.CLASSIC_CATHOLIC -> PosterFontFamily.PLAYFAIR_DISPLAY
                AutoDesignVariationType.CINEMATIC_HEAVENLY -> PosterFontFamily.CORMORANT_GARAMOND
                AutoDesignVariationType.MINIMALIST -> PosterFontFamily.PLUS_JAKARTA_SANS
                AutoDesignVariationType.EDITORIAL -> PosterFontFamily.LORA
                AutoDesignVariationType.ELEGANT_FLORAL -> PosterFontFamily.CORMORANT_GARAMOND
            },
            fontSizeSp = verseFontSp,
            isBold = false,
            isItalic = when (variationType) {
                AutoDesignVariationType.CLASSIC_CATHOLIC,
                AutoDesignVariationType.ELEGANT_FLORAL -> longVerseItalicAllowed
                else -> false
            },
            colorArgb = palette.verseColorArgb,
            textAlign = verseAlign,
            lineSpacingMultiplier = verseLineSpacing,
            letterSpacingEm = when (variationType) {
                AutoDesignVariationType.CINEMATIC_HEAVENLY -> 0.02f
                AutoDesignVariationType.MINIMALIST -> 0.01f
                AutoDesignVariationType.EDITORIAL -> 0.00f
                else -> 0.01f
            },
            opacity = 1.0f,
            centerXFraction = verseCenterX,
            centerYFraction = 0.40f,
            widthFraction = verseWidthFraction
        ).clamped()

        val refDraftConfig = TextBlockConfig(
            fontFamily = when (variationType) {
                AutoDesignVariationType.CLASSIC_CATHOLIC -> PosterFontFamily.CINZEL
                AutoDesignVariationType.CINEMATIC_HEAVENLY,
                AutoDesignVariationType.MINIMALIST,
                AutoDesignVariationType.EDITORIAL -> PosterFontFamily.MONTSERRAT
                AutoDesignVariationType.ELEGANT_FLORAL -> PosterFontFamily.PLAYFAIR_DISPLAY
            },
            fontSizeSp = refFontSp,
            isBold = true,
            isItalic = false,
            colorArgb = palette.referenceColorArgb,
            textAlign = refAlign,
            lineSpacingMultiplier = 1.20f,
            letterSpacingEm = when (variationType) {
                AutoDesignVariationType.CINEMATIC_HEAVENLY -> 0.14f
                AutoDesignVariationType.MINIMALIST -> 0.12f
                AutoDesignVariationType.CLASSIC_CATHOLIC,
                AutoDesignVariationType.EDITORIAL -> 0.10f
                AutoDesignVariationType.ELEGANT_FLORAL -> 0.06f
            },
            opacity = if (variationType == AutoDesignVariationType.MINIMALIST) 0.90f else 1.0f,
            centerXFraction = refCenterX,
            centerYFraction = 0.68f,
            widthFraction = refWidthFraction
        ).clamped()

        val reflDraftConfig = TextBlockConfig(
            fontFamily = when (variationType) {
                AutoDesignVariationType.CLASSIC_CATHOLIC,
                AutoDesignVariationType.ELEGANT_FLORAL -> PosterFontFamily.LORA
                else -> PosterFontFamily.PLUS_JAKARTA_SANS
            },
            fontSizeSp = reflFontSp,
            isBold = false,
            isItalic = variationType != AutoDesignVariationType.MINIMALIST,
            colorArgb = palette.reflectionColorArgb,
            textAlign = reflAlign,
            lineSpacingMultiplier = if (variationType == AutoDesignVariationType.MINIMALIST) 1.34f else 1.26f,
            letterSpacingEm = 0.01f,
            opacity = if (variationType == AutoDesignVariationType.MINIMALIST) 0.85f else 0.92f,
            centerXFraction = reflCenterX,
            centerYFraction = 0.78f,
            widthFraction = reflWidthFraction
        ).clamped()

        val sigDraftConfig = TextBlockConfig(
            fontFamily = when (variationType) {
                AutoDesignVariationType.CINEMATIC_HEAVENLY,
                AutoDesignVariationType.EDITORIAL -> PosterFontFamily.MONTSERRAT
                else -> PosterFontFamily.PLUS_JAKARTA_SANS
            },
            fontSizeSp = sigFontSp,
            isBold = variationType == AutoDesignVariationType.CLASSIC_CATHOLIC ||
                variationType == AutoDesignVariationType.EDITORIAL,
            isItalic = false,
            colorArgb = palette.signatureColorArgb,
            textAlign = sigAlign,
            lineSpacingMultiplier = 1.15f,
            letterSpacingEm = 0.08f,
            opacity = 0.84f,
            centerXFraction = sigCenterX,
            centerYFraction = 0.87f,
            widthFraction = sigWidthFraction
        ).clamped()

        // Measure exact vertical footprints of active blocks
        val verseMeasured = measureCandidate(draft.verseText, verseDraftConfig, canvasWidthPx, canvasHeightPx)
        val refMeasured = if (contentPresence.hasReference) {
            measureCandidate(draft.reference, refDraftConfig, canvasWidthPx, canvasHeightPx)
        } else {
            null
        }
        val reflMeasured = if (contentPresence.hasReflection) {
            measureCandidate(draft.reflection, reflDraftConfig, canvasWidthPx, canvasHeightPx)
        } else {
            null
        }
        val sigMeasured = if (contentPresence.hasSignature) {
            measureCandidate(draft.signature, sigDraftConfig, canvasWidthPx, canvasHeightPx)
        } else {
            null
        }

        val maxSafeHeightFraction = (1f - marginTop - marginBottom).coerceAtLeast(0.1f)
        if (verseMeasured.heightFraction > maxSafeHeightFraction) {
            return AttemptBuildResult.Rejected(
                AutoDesignFailureCode.CONTENT_OVERFLOW,
                "Verse height exceeds available vertical safe area."
            )
        }

        val positionedConfigs = positionBlocksForComposition(
            variationType = variationType,
            isWideLandscape = isWideLandscape,
            marginTop = marginTop,
            marginBottom = marginBottom,
            minBlockGap = minBlockGap,
            dividerGap = dividerGap,
            verse = verseMeasured,
            reference = refMeasured,
            reflection = reflMeasured,
            signature = sigMeasured,
            fallbackVerse = verseDraftConfig,
            fallbackRef = refDraftConfig,
            fallbackRefl = reflDraftConfig,
            fallbackSig = sigDraftConfig
        ) ?: return AttemptBuildResult.Rejected(
            AutoDesignFailureCode.CONTENT_OVERFLOW,
            "Stacked text blocks exceed vertical safe area for ${variationType.displayName}."
        )

        val finalVerse = positionedConfigs.verse.clamped()
        val finalRef = positionedConfigs.reference.clamped()
        val finalRefl = positionedConfigs.reflection.clamped()
        val finalSig = positionedConfigs.signature.clamped()

        val boundsMap = linkedMapOf<PosterTextBlockTarget, AutoDesignBlockBounds>()
        val rawHeightsPx = linkedMapOf<PosterTextBlockTarget, Float>()

        boundsMap[PosterTextBlockTarget.VERSE] = AutoDesignLayoutRules.toNormalizedBounds(
            PosterTextBlockTarget.VERSE,
            finalVerse,
            verseMeasured.heightPx,
            canvasWidthPx,
            canvasHeightPx
        )
        rawHeightsPx[PosterTextBlockTarget.VERSE] = verseMeasured.heightPx

        if (refMeasured != null) {
            boundsMap[PosterTextBlockTarget.REFERENCE] = AutoDesignLayoutRules.toNormalizedBounds(
                PosterTextBlockTarget.REFERENCE,
                finalRef,
                refMeasured.heightPx,
                canvasWidthPx,
                canvasHeightPx
            )
            rawHeightsPx[PosterTextBlockTarget.REFERENCE] = refMeasured.heightPx
        }
        if (reflMeasured != null) {
            boundsMap[PosterTextBlockTarget.REFLECTION] = AutoDesignLayoutRules.toNormalizedBounds(
                PosterTextBlockTarget.REFLECTION,
                finalRefl,
                reflMeasured.heightPx,
                canvasWidthPx,
                canvasHeightPx
            )
            rawHeightsPx[PosterTextBlockTarget.REFLECTION] = reflMeasured.heightPx
        }
        if (sigMeasured != null) {
            boundsMap[PosterTextBlockTarget.SIGNATURE] = AutoDesignLayoutRules.toNormalizedBounds(
                PosterTextBlockTarget.SIGNATURE,
                finalSig,
                sigMeasured.heightPx,
                canvasWidthPx,
                canvasHeightPx
            )
            rawHeightsPx[PosterTextBlockTarget.SIGNATURE] = sigMeasured.heightPx
        }

        val validationError = AutoDesignLayoutRules.validateNoOverlapAndWithinSafeBounds(
            boundsMap = boundsMap,
            rawHeightsPx = rawHeightsPx,
            canvasHeightPx = canvasHeightPx,
            minLeftFraction = marginX,
            maxRightFraction = 1f - marginX,
            minTopFraction = marginTop,
            maxBottomFraction = 1f - marginBottom,
            minGapFraction = 0.008f
        )
        if (validationError != null) {
            return AttemptBuildResult.Rejected(validationError.first, validationError.second)
        }

        val effects = when (variationType) {
            AutoDesignVariationType.CLASSIC_CATHOLIC -> TextEffectsConfig(
                shadowEnabled = true,
                shadowRadiusDp = if (palette.surfaceTone == AutoDesignSurfaceTone.LIGHT) 2.5f else 6f,
                shadowColorArgb = palette.shadowColorArgb,
                outlineEnabled = false,
                panelEnabled = false,
                contrastOverlayAlpha = palette.baseOverlayAlpha
            )
            AutoDesignVariationType.CINEMATIC_HEAVENLY -> TextEffectsConfig(
                shadowEnabled = true,
                shadowRadiusDp = 10.5f,
                shadowColorArgb = palette.shadowColorArgb,
                outlineEnabled = false,
                panelEnabled = false,
                contrastOverlayAlpha = palette.baseOverlayAlpha
            )
            AutoDesignVariationType.MINIMALIST -> TextEffectsConfig(
                shadowEnabled = palette.surfaceTone != AutoDesignSurfaceTone.LIGHT,
                shadowRadiusDp = if (palette.surfaceTone == AutoDesignSurfaceTone.LIGHT) 0f else 3.5f,
                shadowColorArgb = palette.shadowColorArgb,
                outlineEnabled = false,
                panelEnabled = false,
                contrastOverlayAlpha = palette.baseOverlayAlpha
            )
            AutoDesignVariationType.EDITORIAL -> TextEffectsConfig(
                shadowEnabled = true,
                shadowRadiusDp = if (palette.surfaceTone == AutoDesignSurfaceTone.LIGHT) 2.0f else 5.5f,
                shadowColorArgb = palette.shadowColorArgb,
                outlineEnabled = false,
                panelEnabled = false,
                contrastOverlayAlpha = palette.baseOverlayAlpha
            )
            AutoDesignVariationType.ELEGANT_FLORAL -> TextEffectsConfig(
                shadowEnabled = palette.surfaceTone != AutoDesignSurfaceTone.LIGHT,
                shadowRadiusDp = 4.0f,
                shadowColorArgb = palette.shadowColorArgb,
                outlineEnabled = false,
                panelEnabled = true,
                panelColorArgb = palette.panelColorArgb,
                panelOpacity = if (palette.surfaceTone == AutoDesignSurfaceTone.LIGHT) 0.56f else 0.44f,
                panelCornerRadiusDp = 24f,
                contrastOverlayAlpha = palette.baseOverlayAlpha
            )
        }.clamped()

        val decor = when (variationType) {
            AutoDesignVariationType.CLASSIC_CATHOLIC -> DecorativeElementsConfig(
                showCrossDivider = true,
                crossDividerColorArgb = palette.accentColorArgb,
                showGoldLines = true,
                showBorderFrame = true,
                borderColorArgb = palette.accentColorArgb,
                borderThicknessDp = 2.0f,
                showCornerAccents = true,
                vignetteStrength = if (palette.surfaceTone == AutoDesignSurfaceTone.LIGHT) 0.08f else 0.24f
            )
            AutoDesignVariationType.CINEMATIC_HEAVENLY -> DecorativeElementsConfig(
                showCrossDivider = true,
                crossDividerColorArgb = palette.accentColorArgb,
                showGoldLines = false,
                showBorderFrame = false,
                borderColorArgb = palette.accentColorArgb,
                borderThicknessDp = 1.5f,
                showCornerAccents = false,
                vignetteStrength = 0.38f
            )
            AutoDesignVariationType.MINIMALIST -> DecorativeElementsConfig(
                showCrossDivider = false,
                crossDividerColorArgb = palette.accentColorArgb,
                showGoldLines = false,
                showBorderFrame = false,
                borderColorArgb = palette.accentColorArgb,
                borderThicknessDp = 1.0f,
                showCornerAccents = false,
                vignetteStrength = if (palette.surfaceTone == AutoDesignSurfaceTone.LIGHT) 0.03f else 0.08f
            )
            AutoDesignVariationType.EDITORIAL -> DecorativeElementsConfig(
                showCrossDivider = false,
                crossDividerColorArgb = palette.accentColorArgb,
                showGoldLines = true,
                showBorderFrame = false,
                borderColorArgb = palette.accentColorArgb,
                borderThicknessDp = 2.0f,
                showCornerAccents = false,
                vignetteStrength = if (palette.surfaceTone == AutoDesignSurfaceTone.LIGHT) 0.05f else 0.18f
            )
            AutoDesignVariationType.ELEGANT_FLORAL -> DecorativeElementsConfig(
                showCrossDivider = true,
                crossDividerColorArgb = palette.accentColorArgb,
                showGoldLines = true,
                showBorderFrame = true,
                borderColorArgb = palette.accentColorArgb,
                borderThicknessDp = 1.5f,
                showCornerAccents = true,
                vignetteStrength = if (palette.surfaceTone == AutoDesignSurfaceTone.LIGHT) 0.06f else 0.14f
            )
        }.clamped()

        val generatedState = PosterEditorState(
            layoutPreset = variationType.alignedPreset,
            aspectRatio = baseState.aspectRatio,
            customAspectWidth = baseState.customAspectWidth,
            customAspectHeight = baseState.customAspectHeight,
            verseBlock = finalVerse,
            referenceBlock = finalRef,
            reflectionBlock = finalRefl,
            signatureBlock = finalSig,
            textEffects = effects,
            decorativeElements = decor,
            backgroundAdjustments = baseState.backgroundAdjustments,
            stockBackground = baseState.stockBackground
        )

        val verseBound = boundsMap[PosterTextBlockTarget.VERSE]
        val refBound = boundsMap[PosterTextBlockTarget.REFERENCE]
        val crossY = if (decor.showCrossDivider && verseBound != null) {
            if (refBound != null && refBound.topFraction > verseBound.bottomFraction + 0.02f) {
                (verseBound.bottomFraction + refBound.topFraction) * 0.5f
            } else {
                (verseBound.bottomFraction + 0.045f).coerceAtMost(0.86f)
            }
        } else {
            null
        }
        val topRuleY = if (decor.showGoldLines && verseBound != null) {
            val candidateY = verseBound.topFraction - 0.032f
            if (candidateY > 0.07f) candidateY else null
        } else {
            null
        }

        val variation = AutoDesignVariation(
            variationType = variationType,
            title = variationType.displayName,
            subtitle = variationType.subtitle,
            verseText = draft.verseText,
            reference = draft.reference,
            reflection = draft.reflection,
            signature = draft.signature,
            editorState = generatedState,
            blockBounds = boundsMap,
            decorativeSpec = AutoDesignDecorativeSpec(
                crossDividerYFraction = crossY?.let(AutoDesignLayoutRules::computeStableRoundedFraction),
                topRuleYFraction = topRuleY?.let(AutoDesignLayoutRules::computeStableRoundedFraction),
                reservedHorizontalMarginFraction = marginX,
                reservedTopMarginFraction = marginTop,
                reservedBottomMarginFraction = marginBottom,
                usesBorderFrame = decor.showBorderFrame,
                usesCornerAccents = decor.showCornerAccents,
                usesGoldLines = decor.showGoldLines,
                usesFrostedPanel = effects.panelEnabled
            ),
            contrastTreatment = AutoDesignContrastTreatment(
                surfaceTone = palette.surfaceTone,
                contrastOverlayAlpha = effects.contrastOverlayAlpha,
                vignetteStrength = decor.vignetteStrength,
                panelEnabled = effects.panelEnabled,
                panelOpacity = effects.panelOpacity,
                shadowEnabled = effects.shadowEnabled,
                shadowRadiusDp = effects.shadowRadiusDp,
                outlineEnabled = effects.outlineEnabled
            ),
            safeMarginFraction = marginX,
            typographyScaleApplied = AutoDesignLayoutRules.computeStableRoundedFraction(totalScaleFactor)
        )
        return AttemptBuildResult.Valid(variation)
    }

    private data class PositionedBlocks(
        val verse: TextBlockConfig,
        val reference: TextBlockConfig,
        val reflection: TextBlockConfig,
        val signature: TextBlockConfig
    )

    private fun positionBlocksForComposition(
        variationType: AutoDesignVariationType,
        isWideLandscape: Boolean,
        marginTop: Float,
        marginBottom: Float,
        minBlockGap: Float,
        dividerGap: Float,
        verse: MeasuredCandidate,
        reference: MeasuredCandidate?,
        reflection: MeasuredCandidate?,
        signature: MeasuredCandidate?,
        fallbackVerse: TextBlockConfig,
        fallbackRef: TextBlockConfig,
        fallbackRefl: TextBlockConfig,
        fallbackSig: TextBlockConfig
    ): PositionedBlocks? {
        val availableHeight = 1f - marginTop - marginBottom
        if (availableHeight <= 0.1f) return null

        // Special 2-column horizontal split algorithm for Editorial on wide/landscape ratios
        if (variationType == AutoDesignVariationType.EDITORIAL && isWideLandscape) {
            val leftGap = minBlockGap
            val leftTotal = verse.heightFraction + (reflection?.let { leftGap + it.heightFraction } ?: 0f)
            val rightTotal = (reference?.heightFraction ?: 0f) +
                (if (reference != null && signature != null) minBlockGap * 1.4f else 0f) +
                (signature?.heightFraction ?: 0f)
            if (leftTotal > availableHeight || rightTotal > availableHeight) {
                return null
            }
            val leftStart = marginTop + (availableHeight - leftTotal) * 0.45f
            val verseCenterY = leftStart + verse.heightFraction * 0.5f
            val reflCenterY = if (reflection != null) {
                leftStart + verse.heightFraction + leftGap + reflection.heightFraction * 0.5f
            } else {
                fallbackRefl.centerYFraction
            }

            val refCenterY = if (reference != null) {
                marginTop + reference.heightFraction * 0.5f + min(0.06f, (availableHeight - rightTotal) * 0.25f)
            } else {
                fallbackRef.centerYFraction
            }
            val sigCenterY = if (signature != null) {
                (1f - marginBottom) - signature.heightFraction * 0.5f
            } else {
                fallbackSig.centerYFraction
            }

            return PositionedBlocks(
                verse = verse.config.copy(centerYFraction = AutoDesignLayoutRules.computeStableRoundedFraction(verseCenterY)),
                reference = (reference?.config ?: fallbackRef).copy(
                    centerYFraction = AutoDesignLayoutRules.computeStableRoundedFraction(refCenterY)
                ),
                reflection = (reflection?.config ?: fallbackRefl).copy(
                    centerYFraction = AutoDesignLayoutRules.computeStableRoundedFraction(reflCenterY)
                ),
                signature = (signature?.config ?: fallbackSig).copy(
                    centerYFraction = AutoDesignLayoutRules.computeStableRoundedFraction(sigCenterY)
                )
            )
        }

        // Standard vertical stack + optical positioning tailored per variation identity
        val activeBlocks = buildList {
            add(PosterTextBlockTarget.VERSE to verse)
            if (reference != null) add(PosterTextBlockTarget.REFERENCE to reference)
            if (reflection != null) add(PosterTextBlockTarget.REFLECTION to reflection)
            if (signature != null) add(PosterTextBlockTarget.SIGNATURE to signature)
        }

        val gaps = mutableListOf<Float>()
        for (i in 0 until activeBlocks.lastIndex) {
            val currentTarget = activeBlocks[i].first
            val nextTarget = activeBlocks[i + 1].first
            val gap = when {
                currentTarget == PosterTextBlockTarget.VERSE && nextTarget == PosterTextBlockTarget.REFERENCE -> dividerGap
                nextTarget == PosterTextBlockTarget.SIGNATURE -> minBlockGap * 1.25f
                else -> minBlockGap
            }
            gaps.add(gap)
        }

        val totalBlockHeight = activeBlocks.sumOf { it.second.heightFraction.toDouble() }.toFloat()
        val totalMinHeight = totalBlockHeight + gaps.sum()
        if (totalMinHeight > availableHeight) {
            return null
        }
        val slack = availableHeight - totalMinHeight

        val centers = mutableMapOf<PosterTextBlockTarget, Float>()

        when (variationType) {
            AutoDesignVariationType.CINEMATIC_HEAVENLY -> {
                // Hero verse commands the upper golden focal band while footer anchors near the bottom
                val footerBlocks = activeBlocks.drop(1)
                val footerGaps = if (gaps.size > 1) gaps.drop(1) else emptyList()
                val footerHeight = footerBlocks.sumOf { it.second.heightFraction.toDouble() }.toFloat() + footerGaps.sum()
                val heroLift = min(slack * 0.42f, availableHeight * 0.16f)
                val verseTop = marginTop + (slack - heroLift) * 0.35f
                centers[PosterTextBlockTarget.VERSE] = verseTop + verse.heightFraction * 0.5f

                if (footerBlocks.isNotEmpty()) {
                    val footerTop = max(
                        verseTop + verse.heightFraction + dividerGap,
                        (1f - marginBottom) - footerHeight - slack * 0.08f
                    )
                    var cursor = footerTop
                    footerBlocks.forEachIndexed { idx, (target, measured) ->
                        centers[target] = cursor + measured.heightFraction * 0.5f
                        cursor += measured.heightFraction + (footerGaps.getOrNull(idx) ?: 0f)
                    }
                }
            }
            AutoDesignVariationType.EDITORIAL -> {
                // Editorial portrait/square: editorial column anchored upper-left + signature anchored bottom-right
                val mainBlocks = activeBlocks.filter { it.first != PosterTextBlockTarget.SIGNATURE }
                val mainGaps = mutableListOf<Float>()
                for (i in 0 until mainBlocks.lastIndex) {
                    mainGaps.add(if (i == 0) dividerGap else minBlockGap)
                }
                val sigGap = if (signature != null) minBlockGap * 1.25f else 0f
                val sigHeight = signature?.heightFraction ?: 0f
                val mainHeight = mainBlocks.sumOf { it.second.heightFraction.toDouble() }.toFloat() + mainGaps.sum()

                val topOffset = marginTop + (availableHeight - mainHeight - sigGap - sigHeight) * 0.30f
                var cursor = topOffset
                mainBlocks.forEachIndexed { idx, (target, measured) ->
                    centers[target] = cursor + measured.heightFraction * 0.5f
                    cursor += measured.heightFraction + (mainGaps.getOrNull(idx) ?: 0f)
                }
                if (signature != null) {
                    val sigBottomAnchoredTop = (1f - marginBottom) - signature.heightFraction
                    val minSigTop = cursor + sigGap
                    val sigTop = max(minSigTop, sigBottomAnchoredTop)
                        .coerceAtMost((1f - marginBottom) - signature.heightFraction)
                    centers[PosterTextBlockTarget.SIGNATURE] = sigTop + signature.heightFraction * 0.5f
                }
            }
            AutoDesignVariationType.MINIMALIST -> {
                // Generous negative space: airy upper-middle weight + extra breathing pause between verse and citation
                val extraPause = min(slack * 0.25f, 0.045f)
                val remainingSlack = (slack - extraPause).coerceAtLeast(0f)
                var cursor = marginTop + remainingSlack * 0.38f
                activeBlocks.forEachIndexed { idx, (target, measured) ->
                    centers[target] = cursor + measured.heightFraction * 0.5f
                    val baseGap = gaps.getOrNull(idx) ?: 0f
                    val addedPause = if (idx == 0 && activeBlocks.size > 1) extraPause else 0f
                    cursor += measured.heightFraction + baseGap + addedPause
                }
            }
            AutoDesignVariationType.CLASSIC_CATHOLIC,
            AutoDesignVariationType.ELEGANT_FLORAL -> {
                // Symmetrical optical vertical centering inside liturgical frame / botanical panel
                val topBias = if (variationType == AutoDesignVariationType.CLASSIC_CATHOLIC) 0.45f else 0.48f
                var cursor = marginTop + slack * topBias
                activeBlocks.forEachIndexed { idx, (target, measured) ->
                    centers[target] = cursor + measured.heightFraction * 0.5f
                    cursor += measured.heightFraction + (gaps.getOrNull(idx) ?: 0f)
                }
            }
        }

        val finalVerse = verse.config.copy(
            centerYFraction = AutoDesignLayoutRules.computeStableRoundedFraction(
                centers[PosterTextBlockTarget.VERSE] ?: verse.config.centerYFraction
            )
        )
        val finalRef = (reference?.config ?: fallbackRef).copy(
            centerYFraction = AutoDesignLayoutRules.computeStableRoundedFraction(
                centers[PosterTextBlockTarget.REFERENCE] ?: fallbackRef.centerYFraction
            )
        )
        val finalRefl = (reflection?.config ?: fallbackRefl).copy(
            centerYFraction = AutoDesignLayoutRules.computeStableRoundedFraction(
                centers[PosterTextBlockTarget.REFLECTION] ?: fallbackRefl.centerYFraction
            )
        )
        val finalSig = (signature?.config ?: fallbackSig).copy(
            centerYFraction = AutoDesignLayoutRules.computeStableRoundedFraction(
                centers[PosterTextBlockTarget.SIGNATURE] ?: fallbackSig.centerYFraction
            )
        )

        return PositionedBlocks(
            verse = finalVerse,
            reference = finalRef,
            reflection = finalRefl,
            signature = finalSig
        )
    }

    private fun measureCandidate(
        text: String,
        config: TextBlockConfig,
        canvasWidthPx: Float,
        canvasHeightPx: Float
    ): MeasuredCandidate {
        val rawPx = textMeasurer.measureBlockHeightPx(text, config, canvasWidthPx)
        // Align with PosterGeometryCalculator.computeBlockRect minimum 16px block height floor
        val effectivePx = max(rawPx, 16f)
        return MeasuredCandidate(
            config = config,
            heightPx = effectivePx,
            heightFraction = (effectivePx / canvasHeightPx).coerceAtLeast(0.01f)
        )
    }

    companion object {
        private const val WIDE_LANDSCAPE_THRESHOLD = 1.35f

        private val CANDIDATE_ATTEMPTS = listOf(
            CandidateAttempt(scaleFactor = 1.00f, widthExpansion = 0.00f, lineSpacingDelta = 0.00f),
            CandidateAttempt(scaleFactor = 0.92f, widthExpansion = 0.02f, lineSpacingDelta = 0.00f),
            CandidateAttempt(scaleFactor = 0.84f, widthExpansion = 0.04f, lineSpacingDelta = -0.04f),
            CandidateAttempt(scaleFactor = 0.76f, widthExpansion = 0.06f, lineSpacingDelta = -0.06f),
            CandidateAttempt(scaleFactor = 0.68f, widthExpansion = 0.08f, lineSpacingDelta = -0.10f),
            CandidateAttempt(scaleFactor = 0.60f, widthExpansion = 0.10f, lineSpacingDelta = -0.14f),
            CandidateAttempt(scaleFactor = 0.54f, widthExpansion = 0.12f, lineSpacingDelta = -0.16f),
            CandidateAttempt(scaleFactor = 0.48f, widthExpansion = 0.14f, lineSpacingDelta = -0.18f),
            CandidateAttempt(scaleFactor = 0.43f, widthExpansion = 0.16f, lineSpacingDelta = -0.20f)
        )
    }
}
