package com.catholicstudio.bibleverseposter.domain.autodesign

import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset

/**
 * Five deterministic, locally generated poster composition identities.
 */
enum class AutoDesignVariationType(
    val displayName: String,
    val subtitle: String,
    val alignedPreset: EditorLayoutPreset
) {
    CLASSIC_CATHOLIC(
        displayName = "Classic Catholic",
        subtitle = "Balanced centered Scripture hierarchy with missal framing and cross divider",
        alignedPreset = EditorLayoutPreset.CLASSIC_CATHOLIC
    ),
    CINEMATIC_HEAVENLY(
        displayName = "Cinematic Heavenly",
        subtitle = "Contrast-aware atmospheric focal composition with prominent Scripture weighting",
        alignedPreset = EditorLayoutPreset.CINEMATIC_HEAVENLY
    ),
    MINIMALIST(
        displayName = "Minimalist",
        subtitle = "Generous negative space with clean typography and zero decorative clutter",
        alignedPreset = EditorLayoutPreset.MINIMALIST
    ),
    EDITORIAL(
        displayName = "Editorial",
        subtitle = "Asymmetric magazine-inspired composition with intentional supporting callouts",
        alignedPreset = EditorLayoutPreset.EDITORIAL
    ),
    ELEGANT_FLORAL(
        displayName = "Elegant Floral",
        subtitle = "Graceful calligraphic hierarchy reserving perimeter space for botanical accents",
        alignedPreset = EditorLayoutPreset.ELEGANT_FLORAL
    );

    companion object {
        val ALL_ORDERED: List<AutoDesignVariationType> = entries.toList()
    }
}
