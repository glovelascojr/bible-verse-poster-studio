package com.catholicstudio.bibleverseposter.domain.model

enum class BackgroundCategory(
    val titleResKey: String,
    val plannedCount: Int
) {
    CLASSIC_CATHOLIC("classic_catholic", 5),
    HEAVENLY_CINEMATIC("heavenly_cinematic", 5),
    FLORAL_BOTANICAL("floral_botanical", 5),
    DARK_ELEGANT("dark_elegant", 5),
    NATURE_LANDSCAPE("nature_landscape", 5),
    SACRED_ART("sacred_art", 5)
}
