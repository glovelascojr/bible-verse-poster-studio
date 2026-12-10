package com.catholicstudio.bibleverseposter.domain.autodesign

import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.PosterTextBlockTarget

/**
 * Normalized `[0f..1f]` bounding rectangle on the poster canvas for a measured text block.
 */
data class AutoDesignBlockBounds(
    val target: PosterTextBlockTarget,
    val leftFraction: Float,
    val topFraction: Float,
    val rightFraction: Float,
    val bottomFraction: Float
) {
    val widthFraction: Float get() = (rightFraction - leftFraction).coerceAtLeast(0f)
    val heightFraction: Float get() = (bottomFraction - topFraction).coerceAtLeast(0f)
    val centerXFraction: Float get() = (leftFraction + rightFraction) * 0.5f
    val centerYFraction: Float get() = (topFraction + bottomFraction) * 0.5f

    fun isWithinBounds(
        minLeftFraction: Float,
        maxRightFraction: Float,
        minTopFraction: Float,
        maxBottomFraction: Float,
        epsilon: Float = 0.001f
    ): Boolean {
        return leftFraction >= minLeftFraction - epsilon &&
            rightFraction <= maxRightFraction + epsilon &&
            topFraction >= minTopFraction - epsilon &&
            bottomFraction <= maxBottomFraction + epsilon &&
            rightFraction > leftFraction &&
            bottomFraction > topFraction
    }

    fun overlaps(
        other: AutoDesignBlockBounds,
        minGapFraction: Float = 0.0f
    ): Boolean {
        val horizontalOverlap = leftFraction < other.rightFraction + minGapFraction &&
            rightFraction + minGapFraction > other.leftFraction
        val verticalOverlap = topFraction < other.bottomFraction + minGapFraction &&
            bottomFraction + minGapFraction > other.topFraction
        return horizontalOverlap && verticalOverlap
    }
}

enum class AutoDesignSurfaceTone {
    DARK,
    LIGHT,
    PHOTO_MIXED
}

data class AutoDesignContrastTreatment(
    val surfaceTone: AutoDesignSurfaceTone,
    val contrastOverlayAlpha: Float,
    val vignetteStrength: Float,
    val panelEnabled: Boolean,
    val panelOpacity: Float,
    val shadowEnabled: Boolean,
    val shadowRadiusDp: Float,
    val outlineEnabled: Boolean
)

data class AutoDesignDecorativeSpec(
    val crossDividerYFraction: Float?,
    val topRuleYFraction: Float?,
    val reservedHorizontalMarginFraction: Float,
    val reservedTopMarginFraction: Float,
    val reservedBottomMarginFraction: Float,
    val usesBorderFrame: Boolean,
    val usesCornerAccents: Boolean,
    val usesGoldLines: Boolean,
    val usesFrostedPanel: Boolean
)

/**
 * Self-contained, deterministic poster design variation ready for preview or editor application.
 * Preserves verse text, reference, reflection, and signature verbatim without altering saved drafts.
 */
data class AutoDesignVariation(
    val variationType: AutoDesignVariationType,
    val title: String,
    val subtitle: String,
    val verseText: String,
    val reference: String,
    val reflection: String,
    val signature: String,
    val editorState: PosterEditorState,
    val blockBounds: Map<PosterTextBlockTarget, AutoDesignBlockBounds>,
    val decorativeSpec: AutoDesignDecorativeSpec,
    val contrastTreatment: AutoDesignContrastTreatment,
    val safeMarginFraction: Float,
    val typographyScaleApplied: Float
)
