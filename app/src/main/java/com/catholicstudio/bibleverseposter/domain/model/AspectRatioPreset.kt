package com.catholicstudio.bibleverseposter.domain.model

enum class AspectRatioPreset(
    val label: String,
    val shortLabel: String,
    val defaultWidthRatio: Float,
    val defaultHeightRatio: Float
) {
    RATIO_4_5("4:5 Portrait", "4:5", 4f, 5f),
    RATIO_1_1("1:1 Square", "1:1", 1f, 1f),
    RATIO_9_16("9:16 Story", "9:16", 9f, 16f),
    RATIO_16_9("16:9 Wide", "16:9", 16f, 9f),
    CUSTOM("Custom", "Custom", 3f, 4f);

    fun resolveAspectRatio(
        customWidth: Float = defaultWidthRatio,
        customHeight: Float = defaultHeightRatio
    ): Float {
        return when (this) {
            CUSTOM -> {
                val safeW = customWidth.coerceIn(1f, 32f)
                val safeH = customHeight.coerceIn(1f, 32f)
                (safeW / safeH).coerceIn(MIN_CUSTOM_ASPECT, MAX_CUSTOM_ASPECT)
            }
            else -> defaultWidthRatio / defaultHeightRatio
        }
    }

    companion object {
        const val MIN_CUSTOM_ASPECT = 0.45f
        const val MAX_CUSTOM_ASPECT = 2.25f

        val STANDARD_PRESETS: List<AspectRatioPreset> = listOf(
            RATIO_4_5,
            RATIO_1_1,
            RATIO_9_16,
            RATIO_16_9
        )

        fun fromStoredValue(value: String?): AspectRatioPreset {
            return entries.firstOrNull { it.name == value } ?: RATIO_4_5
        }
    }
}
