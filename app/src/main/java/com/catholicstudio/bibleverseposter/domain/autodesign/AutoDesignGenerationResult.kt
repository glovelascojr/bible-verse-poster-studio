package com.catholicstudio.bibleverseposter.domain.autodesign

import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState

/**
 * Immutable input request for generating local automatic poster design variations.
 */
data class AutoDesignRequest(
    val draft: PosterDraft,
    val baseEditorState: PosterEditorState = draft.editorState,
    val backgroundItem: PosterBackgroundItem? = null,
    val canvasReferenceWidthDp: Float = DEFAULT_REFERENCE_WIDTH_DP
) {
    companion object {
        const val DEFAULT_REFERENCE_WIDTH_DP = 360f
        const val MIN_REFERENCE_WIDTH_DP = 120f
        const val MAX_REFERENCE_WIDTH_DP = 1440f
    }
}

enum class AutoDesignFailureCode {
    EMPTY_VERSE,
    INVALID_CANVAS_GEOMETRY,
    CONTENT_OVERFLOW,
    TEXT_OVERLAP,
    READABILITY_BELOW_MINIMUM
}

sealed interface AutoDesignCandidateOutcome {
    val variationType: AutoDesignVariationType

    data class Valid(
        val variation: AutoDesignVariation
    ) : AutoDesignCandidateOutcome {
        override val variationType: AutoDesignVariationType get() = variation.variationType
    }

    data class Failed(
        override val variationType: AutoDesignVariationType,
        val reason: String,
        val failureCode: AutoDesignFailureCode
    ) : AutoDesignCandidateOutcome
}

/**
 * Structured outcome of generating automatic design variations.
 * Guarantees no broken, overlapping, or truncated layouts are surfaced as valid variations.
 */
sealed interface AutoDesignGenerationResult {

    data class Success(
        val variations: List<AutoDesignVariation>
    ) : AutoDesignGenerationResult {
        init {
            require(variations.size == AutoDesignVariationType.entries.size) {
                "AutoDesignGenerationResult.Success requires all ${AutoDesignVariationType.entries.size} unique variations."
            }
            require(variations.map { it.variationType }.distinct().size == variations.size) {
                "AutoDesignGenerationResult.Success variations must have unique variationType values."
            }
        }
    }

    data class PartialSuccess(
        val variations: List<AutoDesignVariation>,
        val failures: List<AutoDesignCandidateOutcome.Failed>
    ) : AutoDesignGenerationResult {
        init {
            require(variations.isNotEmpty() && failures.isNotEmpty()) {
                "PartialSuccess requires at least one valid variation and one failed candidate."
            }
        }
    }

    data class Failure(
        val reason: String,
        val failureCode: AutoDesignFailureCode,
        val failures: List<AutoDesignCandidateOutcome.Failed> = emptyList()
    ) : AutoDesignGenerationResult

    fun validVariationsOrEmpty(): List<AutoDesignVariation> = when (this) {
        is Success -> variations
        is PartialSuccess -> variations
        is Failure -> emptyList()
    }
}
