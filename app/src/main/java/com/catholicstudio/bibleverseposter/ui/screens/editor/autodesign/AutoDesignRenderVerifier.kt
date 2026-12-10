package com.catholicstudio.bibleverseposter.ui.screens.editor.autodesign

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignBlockBounds
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignCandidateOutcome
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignFailureCode
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignGenerationResult
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignVariation
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignVariationType
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterTextBlockTarget
import com.catholicstudio.bibleverseposter.ui.components.MeasuredTextBlock
import com.catholicstudio.bibleverseposter.ui.components.measurePosterTextBlocks
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@Immutable
data class AutoDesignRenderVerification(
    val isRenderSafe: Boolean,
    val failureReason: String? = null,
    val measuredBlockBounds: Map<PosterTextBlockTarget, AutoDesignBlockBounds> = emptyMap(),
    val maxBoundsDeltaFraction: Float = 0f
)

@Immutable
data class AutoDesignVerifiedCandidate(
    val variationType: AutoDesignVariationType,
    val variation: AutoDesignVariation?,
    val verification: AutoDesignRenderVerification?,
    val unavailableReason: String? = null
) {
    val isAvailable: Boolean
        get() = variation != null && verification?.isRenderSafe == true
}

@Immutable
data class AutoDesignRenderBatchVerification(
    val candidates: List<AutoDesignVerifiedCandidate>,
    val availableCount: Int,
    val unavailableCount: Int,
    val hasFatalFailure: Boolean,
    val fatalFailureMessage: String? = null
)

object AutoDesignRenderVerifier {

    private const val CANONICAL_WIDTH_DP = 360f
    private const val SAFE_CANVAS_MIN_FRACTION = 0.038f
    private const val SAFE_CANVAS_MAX_FRACTION = 0.962f
    private const val MIN_BLOCK_GAP_FRACTION = 0.004f
    private const val DIMENSION_TOLERANCE_PX = 1.5f

    fun verifyCandidate(
        variation: AutoDesignVariation,
        draft: PosterDraft,
        backgroundItem: PosterBackgroundItem?,
        textMeasurer: TextMeasurer,
        density: Float
    ): AutoDesignRenderVerification {
        if (variation.verseText != draft.verseText ||
            variation.reference != draft.reference ||
            variation.reflection != draft.reflection ||
            variation.signature != draft.signature
        ) {
            return AutoDesignRenderVerification(
                isRenderSafe = false,
                failureReason = "Variation Scripture content drifted from active draft."
            )
        }

        if (!density.isFinite() || density <= 0f) {
            return AutoDesignRenderVerification(
                isRenderSafe = false,
                failureReason = "Invalid display density for render verification."
            )
        }

        val aspectRatio = variation.editorState.resolveAspectRatioValue()
        if (!aspectRatio.isFinite() || aspectRatio <= 0f) {
            return AutoDesignRenderVerification(
                isRenderSafe = false,
                failureReason = "Invalid poster aspect ratio."
            )
        }

        val canvasWidthPx = (CANONICAL_WIDTH_DP * density).coerceAtLeast(1f)
        val canvasHeightPx = (canvasWidthPx / aspectRatio).coerceAtLeast(1f)
        val scaleFactor = 1.0f

        val measuredBlocks = measurePosterTextBlocks(
            draft = draft,
            editorState = variation.editorState,
            textMeasurer = textMeasurer,
            canvasWidthPx = canvasWidthPx,
            canvasHeightPx = canvasHeightPx,
            scaleFactor = scaleFactor
        )

        return evaluateMeasuredBlocks(
            variation = variation,
            backgroundItem = backgroundItem,
            measuredBlocks = measuredBlocks,
            textMeasurer = textMeasurer,
            canvasWidthPx = canvasWidthPx,
            canvasHeightPx = canvasHeightPx,
            density = density,
            scaleFactor = scaleFactor
        )
    }

    internal fun evaluateMeasuredBlocks(
        variation: AutoDesignVariation,
        backgroundItem: PosterBackgroundItem?,
        measuredBlocks: List<MeasuredTextBlock>,
        textMeasurer: TextMeasurer,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
        density: Float,
        scaleFactor: Float
    ): AutoDesignRenderVerification {
        if (measuredBlocks.isEmpty()) {
            return AutoDesignRenderVerification(
                isRenderSafe = false,
                failureReason = "No measurable text blocks were produced."
            )
        }

        val actualBounds = linkedMapOf<PosterTextBlockTarget, AutoDesignBlockBounds>()
        val blockRects = linkedMapOf<PosterTextBlockTarget, Rect>()
        var maxDelta = 0f

        for (block in measuredBlocks) {
            val layout = block.layoutResult
            val rect = block.rect
            if (layout.didOverflowHeight || layout.size.height.toFloat() > rect.height + DIMENSION_TOLERANCE_PX) {
                return AutoDesignRenderVerification(
                    isRenderSafe = false,
                    failureReason = "${block.target.label} text clips vertically at this aspect ratio."
                )
            }
            if (layout.didOverflowWidth || layout.size.width.toFloat() > rect.width + DIMENSION_TOLERANCE_PX) {
                return AutoDesignRenderVerification(
                    isRenderSafe = false,
                    failureReason = "${block.target.label} text overflows horizontal column bounds."
                )
            }

            val norm = AutoDesignBlockBounds(
                target = block.target,
                leftFraction = rect.left / canvasWidthPx,
                topFraction = rect.top / canvasHeightPx,
                rightFraction = rect.right / canvasWidthPx,
                bottomFraction = rect.bottom / canvasHeightPx
            )
            if (!norm.isWithinBounds(
                    minLeftFraction = SAFE_CANVAS_MIN_FRACTION,
                    maxRightFraction = SAFE_CANVAS_MAX_FRACTION,
                    minTopFraction = SAFE_CANVAS_MIN_FRACTION,
                    maxBottomFraction = SAFE_CANVAS_MAX_FRACTION
                )
            ) {
                return AutoDesignRenderVerification(
                    isRenderSafe = false,
                    failureReason = "${block.target.label} extends into unsafe outer canvas margins."
                )
            }

            variation.blockBounds[block.target]?.let { expected ->
                val blockDelta = maxOf(
                    abs(norm.leftFraction - expected.leftFraction),
                    abs(norm.topFraction - expected.topFraction),
                    abs(norm.rightFraction - expected.rightFraction),
                    abs(norm.bottomFraction - expected.bottomFraction)
                )
                maxDelta = max(maxDelta, blockDelta)
            }

            actualBounds[block.target] = norm
            blockRects[block.target] = rect
        }

        // Pairwise overlap check across actual Compose TextMeasurer rectangles
        val orderedBounds = actualBounds.values.toList()
        for (i in orderedBounds.indices) {
            for (j in (i + 1) until orderedBounds.size) {
                val a = orderedBounds[i]
                val b = orderedBounds[j]
                if (a.overlaps(b, minGapFraction = MIN_BLOCK_GAP_FRACTION)) {
                    return AutoDesignRenderVerification(
                        isRenderSafe = false,
                        failureReason = "${a.target.label} and ${b.target.label} overlap in rendered preview.",
                        measuredBlockBounds = actualBounds,
                        maxBoundsDeltaFraction = maxDelta
                    )
                }
            }
        }

        val m = minOf(canvasWidthPx, canvasHeightPx)
        val decor = variation.editorState.decorativeElements.clamped()
        val strokePx = decor.borderThicknessDp * density * scaleFactor

        // Border frame clearance check
        if (decor.showBorderFrame) {
            val innerInset = m * 0.045f + strokePx * 2.2f + maxOf(1f, strokePx * 0.55f)
            for (block in measuredBlocks) {
                val r = block.rect
                if (r.left < innerInset - 1f ||
                    r.top < innerInset - 1f ||
                    r.right > canvasWidthPx - innerInset + 1f ||
                    r.bottom > canvasHeightPx - innerInset + 1f
                ) {
                    return AutoDesignRenderVerification(
                        isRenderSafe = false,
                        failureReason = "${block.target.label} intersects decorative border frame.",
                        measuredBlockBounds = actualBounds,
                        maxBoundsDeltaFraction = maxDelta
                    )
                }
            }
        }

        // Corner accent clearance check (exact match with PosterCanvasRenderer.drawPosterCornerAccents)
        if (decor.showCornerAccents) {
            val inset = m * 0.068f
            val armLen = m * 0.055f
            val extent = inset + armLen
            val cornerZones = listOf(
                Rect(0f, 0f, extent, extent),
                Rect(canvasWidthPx - extent, 0f, canvasWidthPx, extent),
                Rect(0f, canvasHeightPx - extent, extent, canvasHeightPx),
                Rect(canvasWidthPx - extent, canvasHeightPx - extent, canvasWidthPx, canvasHeightPx)
            )
            for (block in measuredBlocks) {
                if (cornerZones.any { zone -> rectsOverlap(block.rect, zone) }) {
                    return AutoDesignRenderVerification(
                        isRenderSafe = false,
                        failureReason = "${block.target.label} collides with decorative corner accents.",
                        measuredBlockBounds = actualBounds,
                        maxBoundsDeltaFraction = maxDelta
                    )
                }
            }
        }

        // Cross / Gold divider interference check (exact match with PosterCanvasRenderer)
        if (decor.showCrossDivider || decor.showGoldLines) {
            val verseRect = blockRects[PosterTextBlockTarget.VERSE]
            val refRect = blockRects[PosterTextBlockTarget.REFERENCE]
            val dividerY = if (verseRect != null && refRect != null && refRect.top > verseRect.bottom + m * 0.02f) {
                (verseRect.bottom + refRect.top) / 2f
            } else if (verseRect != null) {
                (verseRect.bottom + m * 0.045f).coerceAtMost(canvasHeightPx * 0.86f)
            } else {
                canvasHeightPx * 0.58f
            }

            if (decor.showCrossDivider) {
                val crossSize = m * 0.046f
                val cx = canvasWidthPx * 0.50f
                val crossBox = Rect(
                    left = cx - crossSize * 0.42f,
                    top = dividerY - crossSize * 0.52f,
                    right = cx + crossSize * 0.42f,
                    bottom = dividerY + crossSize * 0.62f
                )
                for (block in measuredBlocks) {
                    if (rectsOverlap(block.rect, crossBox)) {
                        return AutoDesignRenderVerification(
                            isRenderSafe = false,
                            failureReason = "${block.target.label} interferes with cross divider.",
                            measuredBlockBounds = actualBounds,
                            maxBoundsDeltaFraction = maxDelta
                        )
                    }
                }
            }

            if (decor.showGoldLines) {
                val dividerRuleBox = Rect(
                    left = canvasWidthPx * 0.22f,
                    top = dividerY - 2f * density,
                    right = canvasWidthPx * 0.78f,
                    bottom = dividerY + 2f * density
                )
                for (block in measuredBlocks) {
                    if (rectsOverlap(block.rect, dividerRuleBox)) {
                        return AutoDesignRenderVerification(
                            isRenderSafe = false,
                            failureReason = "${block.target.label} intersects decorative accent line.",
                            measuredBlockBounds = actualBounds,
                            maxBoundsDeltaFraction = maxDelta
                        )
                    }
                }
            }
        }

        // Stock attribution pill collision check (if background has visible credit)
        val stockMeta = (backgroundItem as? PosterBackgroundItem.Stock)?.metadata
            ?: variation.editorState.stockBackground
        val creditText = stockMeta?.takeIf { it.shouldRenderVisibleCredit }
            ?.attributionText
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        if (creditText != null) {
            val maxCreditW = (canvasWidthPx * 0.84f).roundToInt().coerceAtLeast(48)
            val creditLayout = textMeasurer.measure(
                text = creditText,
                style = TextStyle(
                    fontSize = (9.5f * scaleFactor).sp,
                    textAlign = TextAlign.Center
                ),
                constraints = Constraints(maxWidth = maxCreditW)
            )
            val padH = 8f * density * scaleFactor
            val padV = 3.5f * density * scaleFactor
            val pillW = creditLayout.size.width + padH * 2f
            val pillH = creditLayout.size.height + padV * 2f
            val pillLeft = (canvasWidthPx - pillW) * 0.5f
            val pillBottom = canvasHeightPx - m * 0.022f
            val pillTop = (pillBottom - pillH).coerceAtLeast(0f)
            val pillRect = Rect(pillLeft, pillTop, pillLeft + pillW, pillBottom)

            for (block in measuredBlocks) {
                if (rectsOverlap(block.rect, pillRect)) {
                    return AutoDesignRenderVerification(
                        isRenderSafe = false,
                        failureReason = "${block.target.label} collides with required stock attribution credit.",
                        measuredBlockBounds = actualBounds,
                        maxBoundsDeltaFraction = maxDelta
                    )
                }
            }
        }

        return AutoDesignRenderVerification(
            isRenderSafe = true,
            failureReason = null,
            measuredBlockBounds = actualBounds,
            maxBoundsDeltaFraction = maxDelta
        )
    }

    fun verifyResult(
        result: AutoDesignGenerationResult,
        draft: PosterDraft,
        backgroundItem: PosterBackgroundItem?,
        textMeasurer: TextMeasurer,
        density: Float
    ): AutoDesignRenderBatchVerification {
        if (result is AutoDesignGenerationResult.Failure && result.failures.isEmpty()) {
            return AutoDesignRenderBatchVerification(
                candidates = AutoDesignVariationType.ALL_ORDERED.map { type ->
                    AutoDesignVerifiedCandidate(
                        variationType = type,
                        variation = null,
                        verification = null,
                        unavailableReason = result.reason
                    )
                },
                availableCount = 0,
                unavailableCount = AutoDesignVariationType.entries.size,
                hasFatalFailure = true,
                fatalFailureMessage = result.reason
            )
        }

        val validMap = result.validVariationsOrEmpty().associateBy { it.variationType }
        val failureMap: Map<AutoDesignVariationType, AutoDesignCandidateOutcome.Failed> = when (result) {
            is AutoDesignGenerationResult.PartialSuccess -> result.failures.associateBy { it.variationType }
            is AutoDesignGenerationResult.Failure -> result.failures.associateBy { it.variationType }
            is AutoDesignGenerationResult.Success -> emptyMap()
        }

        val verifiedCandidates = AutoDesignVariationType.ALL_ORDERED.map { type ->
            val variation = validMap[type]
            if (variation == null) {
                val failedOutcome = failureMap[type]
                AutoDesignVerifiedCandidate(
                    variationType = type,
                    variation = null,
                    verification = null,
                    unavailableReason = failedOutcome?.reason
                        ?: if (result is AutoDesignGenerationResult.Failure) result.reason else "Unavailable for this content."
                )
            } else {
                val verification = verifyCandidate(
                    variation = variation,
                    draft = draft,
                    backgroundItem = backgroundItem,
                    textMeasurer = textMeasurer,
                    density = density
                )
                AutoDesignVerifiedCandidate(
                    variationType = type,
                    variation = if (verification.isRenderSafe) variation else null,
                    verification = verification,
                    unavailableReason = if (verification.isRenderSafe) null else verification.failureReason
                )
            }
        }

        val availableCount = verifiedCandidates.count { it.isAvailable }
        val unavailableCount = verifiedCandidates.size - availableCount
        val fatalFailure = availableCount == 0
        val fatalMessage = if (fatalFailure) {
            (result as? AutoDesignGenerationResult.Failure)?.reason
                ?: verifiedCandidates.firstNotNullOfOrNull { it.unavailableReason }
                ?: "No layout variation could render cleanly without clipping or overlap."
        } else {
            null
        }

        return AutoDesignRenderBatchVerification(
            candidates = verifiedCandidates,
            availableCount = availableCount,
            unavailableCount = unavailableCount,
            hasFatalFailure = fatalFailure,
            fatalFailureMessage = fatalMessage
        )
    }

    private fun rectsOverlap(a: Rect, b: Rect): Boolean {
        return a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top
    }
}

@Composable
internal fun rememberVerifiedAutoDesignCandidates(
    result: AutoDesignGenerationResult?,
    draft: PosterDraft?,
    backgroundItem: PosterBackgroundItem?
): AutoDesignRenderBatchVerification? {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current.density

    return remember(result, draft, backgroundItem, density) {
        if (result == null || draft == null) {
            null
        } else {
            AutoDesignRenderVerifier.verifyResult(
                result = result,
                draft = draft,
                backgroundItem = backgroundItem,
                textMeasurer = textMeasurer,
                density = density
            )
        }
    }
}
