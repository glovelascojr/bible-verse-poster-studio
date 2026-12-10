package com.catholicstudio.bibleverseposter.domain.model

enum class PosterFontFamily(
    val displayName: String,
    val isSerif: Boolean
) {
    PLAYFAIR_DISPLAY("Playfair Display", isSerif = true),
    CINZEL("Cinzel", isSerif = true),
    CORMORANT_GARAMOND("Cormorant Garamond", isSerif = true),
    LORA("Lora", isSerif = true),
    PLUS_JAKARTA_SANS("Plus Jakarta Sans", isSerif = false),
    MONTSERRAT("Montserrat", isSerif = false);

    companion object {
        fun fromStoredValue(value: String?): PosterFontFamily {
            return entries.firstOrNull { it.name == value } ?: PLAYFAIR_DISPLAY
        }
    }
}

enum class PosterTextAlign(val label: String) {
    LEFT("Left"),
    CENTER("Center"),
    RIGHT("Right");

    companion object {
        fun fromStoredValue(value: String?): PosterTextAlign {
            return entries.firstOrNull { it.name == value } ?: CENTER
        }
    }
}

enum class PosterTextBlockTarget(val label: String) {
    VERSE("Verse"),
    REFERENCE("Reference"),
    REFLECTION("Reflection"),
    SIGNATURE("Signature")
}

enum class EditorLayoutPreset(
    val displayName: String,
    val subtitle: String
) {
    CLASSIC_CATHOLIC(
        displayName = "Classic Catholic",
        subtitle = "Liturgical serif, cross divider, and warm framed margins"
    ),
    CINEMATIC_HEAVENLY(
        displayName = "Cinematic Heavenly",
        subtitle = "Luminous editorial serif with dramatic soft vignette"
    ),
    MINIMALIST(
        displayName = "Minimalist",
        subtitle = "Clean sans-serif balance with open breathing room"
    ),
    EDITORIAL(
        displayName = "Editorial",
        subtitle = "Asymmetric left-aligned Scripture and crisp gold rules"
    ),
    ELEGANT_FLORAL(
        displayName = "Elegant Floral",
        subtitle = "Graceful calligraphic poise with frosted backdrop panel"
    );

    companion object {
        fun fromStoredValue(value: String?): EditorLayoutPreset {
            return entries.firstOrNull { it.name == value } ?: CLASSIC_CATHOLIC
        }
    }
}

data class TextBlockConfig(
    val fontFamily: PosterFontFamily,
    val fontSizeSp: Float,
    val isBold: Boolean,
    val isItalic: Boolean,
    val colorArgb: Long,
    val textAlign: PosterTextAlign,
    val lineSpacingMultiplier: Float,
    val letterSpacingEm: Float,
    val opacity: Float,
    val centerXFraction: Float,
    val centerYFraction: Float,
    val widthFraction: Float
) {
    fun clamped(): TextBlockConfig {
        val safeWidth = widthFraction.coerceIn(MIN_WIDTH_FRACTION, MAX_WIDTH_FRACTION)
        val halfWidth = safeWidth / 2f
        val minCenterX = (SAFE_MARGIN_FRACTION + halfWidth).coerceAtMost(0.5f)
        val maxCenterX = (1f - SAFE_MARGIN_FRACTION - halfWidth).coerceAtLeast(0.5f)
        return copy(
            fontSizeSp = fontSizeSp.coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP),
            lineSpacingMultiplier = lineSpacingMultiplier.coerceIn(MIN_LINE_SPACING, MAX_LINE_SPACING),
            letterSpacingEm = letterSpacingEm.coerceIn(MIN_LETTER_SPACING_EM, MAX_LETTER_SPACING_EM),
            opacity = opacity.coerceIn(MIN_OPACITY, 1.0f),
            widthFraction = safeWidth,
            centerXFraction = centerXFraction.coerceIn(minCenterX, maxCenterX),
            centerYFraction = centerYFraction.coerceIn(SAFE_VERTICAL_MIN, SAFE_VERTICAL_MAX)
        )
    }

    companion object {
        const val MIN_FONT_SIZE_SP = 10f
        const val MAX_FONT_SIZE_SP = 54f
        const val MIN_LINE_SPACING = 0.95f
        const val MAX_LINE_SPACING = 2.2f
        const val MIN_LETTER_SPACING_EM = -0.04f
        const val MAX_LETTER_SPACING_EM = 0.35f
        const val MIN_OPACITY = 0.15f
        const val MIN_WIDTH_FRACTION = 0.30f
        const val MAX_WIDTH_FRACTION = 0.90f
        const val SAFE_MARGIN_FRACTION = 0.05f
        const val SAFE_VERTICAL_MIN = 0.08f
        const val SAFE_VERTICAL_MAX = 0.92f
    }
}

data class TextEffectsConfig(
    val shadowEnabled: Boolean = true,
    val shadowRadiusDp: Float = 6f,
    val shadowColorArgb: Long = 0x8C000000,
    val outlineEnabled: Boolean = false,
    val outlineWidthDp: Float = 1.5f,
    val outlineColorArgb: Long = 0xFF1F1619,
    val panelEnabled: Boolean = false,
    val panelColorArgb: Long = 0xFF1C1417,
    val panelOpacity: Float = 0.45f,
    val panelCornerRadiusDp: Float = 16f,
    val contrastOverlayAlpha: Float = 0.12f
) {
    fun clamped(): TextEffectsConfig = copy(
        shadowRadiusDp = shadowRadiusDp.coerceIn(0f, 20f),
        outlineWidthDp = outlineWidthDp.coerceIn(0.5f, 5f),
        panelOpacity = panelOpacity.coerceIn(0f, 0.95f),
        panelCornerRadiusDp = panelCornerRadiusDp.coerceIn(0f, 40f),
        contrastOverlayAlpha = contrastOverlayAlpha.coerceIn(0f, 0.75f)
    )
}

data class DecorativeElementsConfig(
    val showCrossDivider: Boolean = true,
    val crossDividerColorArgb: Long = 0xFFD9AE4C,
    val showGoldLines: Boolean = true,
    val showBorderFrame: Boolean = true,
    val borderColorArgb: Long = 0xFFD9AE4C,
    val borderThicknessDp: Float = 2f,
    val showCornerAccents: Boolean = true,
    val vignetteStrength: Float = 0.18f
) {
    fun clamped(): DecorativeElementsConfig = copy(
        borderThicknessDp = borderThicknessDp.coerceIn(1f, 8f),
        vignetteStrength = vignetteStrength.coerceIn(0f, 0.70f)
    )
}

data class BackgroundAdjustmentsConfig(
    val brightness: Float = 0f,
    val blurRadiusDp: Float = 0f,
    val darkenOverlayAlpha: Float = 0f,
    val lightenOverlayAlpha: Float = 0f,
    val scale: Float = 1.0f,
    val offsetXFraction: Float = 0f,
    val offsetYFraction: Float = 0f
) {
    fun clamped(): BackgroundAdjustmentsConfig = copy(
        brightness = brightness.coerceIn(-0.45f, 0.45f),
        blurRadiusDp = blurRadiusDp.coerceIn(0f, 24f),
        darkenOverlayAlpha = darkenOverlayAlpha.coerceIn(0f, 0.75f),
        lightenOverlayAlpha = lightenOverlayAlpha.coerceIn(0f, 0.75f),
        scale = scale.coerceIn(1.0f, 2.5f),
        offsetXFraction = offsetXFraction.coerceIn(-0.5f, 0.5f),
        offsetYFraction = offsetYFraction.coerceIn(-0.5f, 0.5f)
    )
}

data class PosterEditorState(
    val layoutPreset: EditorLayoutPreset = EditorLayoutPreset.CLASSIC_CATHOLIC,
    val aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_4_5,
    val customAspectWidth: Float = 3f,
    val customAspectHeight: Float = 4f,
    val verseBlock: TextBlockConfig = PosterLayoutPresetDefinitions.classicCatholic().verseBlock,
    val referenceBlock: TextBlockConfig = PosterLayoutPresetDefinitions.classicCatholic().referenceBlock,
    val reflectionBlock: TextBlockConfig = PosterLayoutPresetDefinitions.classicCatholic().reflectionBlock,
    val signatureBlock: TextBlockConfig = PosterLayoutPresetDefinitions.classicCatholic().signatureBlock,
    val textEffects: TextEffectsConfig = PosterLayoutPresetDefinitions.classicCatholic().textEffects,
    val decorativeElements: DecorativeElementsConfig = PosterLayoutPresetDefinitions.classicCatholic().decorativeElements,
    val backgroundAdjustments: BackgroundAdjustmentsConfig = BackgroundAdjustmentsConfig(),
    val stockBackground: StockPosterBackgroundMetadata? = null
) {
    fun blockFor(target: PosterTextBlockTarget): TextBlockConfig = when (target) {
        PosterTextBlockTarget.VERSE -> verseBlock
        PosterTextBlockTarget.REFERENCE -> referenceBlock
        PosterTextBlockTarget.REFLECTION -> reflectionBlock
        PosterTextBlockTarget.SIGNATURE -> signatureBlock
    }

    fun updateBlock(
        target: PosterTextBlockTarget,
        transform: (TextBlockConfig) -> TextBlockConfig
    ): PosterEditorState {
        return when (target) {
            PosterTextBlockTarget.VERSE -> copy(verseBlock = transform(verseBlock).clamped())
            PosterTextBlockTarget.REFERENCE -> copy(referenceBlock = transform(referenceBlock).clamped())
            PosterTextBlockTarget.REFLECTION -> copy(reflectionBlock = transform(reflectionBlock).clamped())
            PosterTextBlockTarget.SIGNATURE -> copy(signatureBlock = transform(signatureBlock).clamped())
        }
    }

    fun resolveAspectRatioValue(): Float {
        return aspectRatio.resolveAspectRatio(customAspectWidth, customAspectHeight)
    }
}

object PosterLayoutPresetDefinitions {

    fun createDefaultEditorState(
        aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_4_5
    ): PosterEditorState {
        return forPreset(
            preset = EditorLayoutPreset.CLASSIC_CATHOLIC,
            aspectRatio = aspectRatio
        )
    }

    fun forPreset(
        preset: EditorLayoutPreset,
        aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_4_5,
        customAspectWidth: Float = 3f,
        customAspectHeight: Float = 4f,
        preserveBackgroundAdjustments: BackgroundAdjustmentsConfig = BackgroundAdjustmentsConfig(),
        preserveStockBackground: StockPosterBackgroundMetadata? = null
    ): PosterEditorState {
        val base = when (preset) {
            EditorLayoutPreset.CLASSIC_CATHOLIC -> classicCatholic()
            EditorLayoutPreset.CINEMATIC_HEAVENLY -> cinematicHeavenly()
            EditorLayoutPreset.MINIMALIST -> minimalist()
            EditorLayoutPreset.EDITORIAL -> editorial()
            EditorLayoutPreset.ELEGANT_FLORAL -> elegantFloral()
        }
        return base.copy(
            aspectRatio = aspectRatio,
            customAspectWidth = customAspectWidth,
            customAspectHeight = customAspectHeight,
            backgroundAdjustments = preserveBackgroundAdjustments,
            stockBackground = preserveStockBackground
        )
    }

    fun classicCatholic(): PosterEditorState = PosterEditorState(
        layoutPreset = EditorLayoutPreset.CLASSIC_CATHOLIC,
        verseBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.PLAYFAIR_DISPLAY,
            fontSizeSp = 22f,
            isBold = false,
            isItalic = true,
            colorArgb = 0xFFFFF8EE,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.32f,
            letterSpacingEm = 0.01f,
            opacity = 1.0f,
            centerXFraction = 0.50f,
            centerYFraction = 0.42f,
            widthFraction = 0.80f
        ),
        referenceBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.CINZEL,
            fontSizeSp = 15f,
            isBold = true,
            isItalic = false,
            colorArgb = 0xFFF2CF77,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.20f,
            letterSpacingEm = 0.10f,
            opacity = 1.0f,
            centerXFraction = 0.50f,
            centerYFraction = 0.68f,
            widthFraction = 0.72f
        ),
        reflectionBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.LORA,
            fontSizeSp = 13f,
            isBold = false,
            isItalic = true,
            colorArgb = 0xFFF3E4D2,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.28f,
            letterSpacingEm = 0.01f,
            opacity = 0.92f,
            centerXFraction = 0.50f,
            centerYFraction = 0.78f,
            widthFraction = 0.76f
        ),
        signatureBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.PLUS_JAKARTA_SANS,
            fontSizeSp = 11f,
            isBold = true,
            isItalic = false,
            colorArgb = 0xFFE6CFA8,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.15f,
            letterSpacingEm = 0.08f,
            opacity = 0.85f,
            centerXFraction = 0.50f,
            centerYFraction = 0.88f,
            widthFraction = 0.65f
        ),
        textEffects = TextEffectsConfig(
            shadowEnabled = true,
            shadowRadiusDp = 6f,
            shadowColorArgb = 0x99000000,
            outlineEnabled = false,
            panelEnabled = false,
            contrastOverlayAlpha = 0.16f
        ),
        decorativeElements = DecorativeElementsConfig(
            showCrossDivider = true,
            crossDividerColorArgb = 0xFFD9AE4C,
            showGoldLines = true,
            showBorderFrame = true,
            borderColorArgb = 0xFFD9AE4C,
            borderThicknessDp = 2f,
            showCornerAccents = true,
            vignetteStrength = 0.22f
        )
    )

    fun cinematicHeavenly(): PosterEditorState = PosterEditorState(
        layoutPreset = EditorLayoutPreset.CINEMATIC_HEAVENLY,
        verseBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.CORMORANT_GARAMOND,
            fontSizeSp = 25f,
            isBold = false,
            isItalic = false,
            colorArgb = 0xFFFFFFFF,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.28f,
            letterSpacingEm = 0.02f,
            opacity = 1.0f,
            centerXFraction = 0.50f,
            centerYFraction = 0.45f,
            widthFraction = 0.84f
        ),
        referenceBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.MONTSERRAT,
            fontSizeSp = 14f,
            isBold = true,
            isItalic = false,
            colorArgb = 0xFFFCE4A6,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.20f,
            letterSpacingEm = 0.14f,
            opacity = 0.96f,
            centerXFraction = 0.50f,
            centerYFraction = 0.70f,
            widthFraction = 0.70f
        ),
        reflectionBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.PLUS_JAKARTA_SANS,
            fontSizeSp = 13f,
            isBold = false,
            isItalic = true,
            colorArgb = 0xFFF5EFE6,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.30f,
            letterSpacingEm = 0.01f,
            opacity = 0.88f,
            centerXFraction = 0.50f,
            centerYFraction = 0.80f,
            widthFraction = 0.78f
        ),
        signatureBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.MONTSERRAT,
            fontSizeSp = 11f,
            isBold = false,
            isItalic = false,
            colorArgb = 0xFFEAD9BC,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.15f,
            letterSpacingEm = 0.10f,
            opacity = 0.80f,
            centerXFraction = 0.50f,
            centerYFraction = 0.89f,
            widthFraction = 0.65f
        ),
        textEffects = TextEffectsConfig(
            shadowEnabled = true,
            shadowRadiusDp = 10f,
            shadowColorArgb = 0xB3000000,
            outlineEnabled = false,
            panelEnabled = false,
            contrastOverlayAlpha = 0.28f
        ),
        decorativeElements = DecorativeElementsConfig(
            showCrossDivider = true,
            crossDividerColorArgb = 0xFFFCE4A6,
            showGoldLines = false,
            showBorderFrame = false,
            borderColorArgb = 0xFFFCE4A6,
            borderThicknessDp = 1.5f,
            showCornerAccents = false,
            vignetteStrength = 0.36f
        )
    )

    fun minimalist(): PosterEditorState = PosterEditorState(
        layoutPreset = EditorLayoutPreset.MINIMALIST,
        verseBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.PLUS_JAKARTA_SANS,
            fontSizeSp = 20f,
            isBold = false,
            isItalic = false,
            colorArgb = 0xFFFFFBF4,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.38f,
            letterSpacingEm = 0.01f,
            opacity = 1.0f,
            centerXFraction = 0.50f,
            centerYFraction = 0.42f,
            widthFraction = 0.78f
        ),
        referenceBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.MONTSERRAT,
            fontSizeSp = 13f,
            isBold = true,
            isItalic = false,
            colorArgb = 0xFFF4E4CE,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.20f,
            letterSpacingEm = 0.12f,
            opacity = 0.90f,
            centerXFraction = 0.50f,
            centerYFraction = 0.64f,
            widthFraction = 0.65f
        ),
        reflectionBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.PLUS_JAKARTA_SANS,
            fontSizeSp = 12f,
            isBold = false,
            isItalic = false,
            colorArgb = 0xFFEAE1D5,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.32f,
            letterSpacingEm = 0.01f,
            opacity = 0.84f,
            centerXFraction = 0.50f,
            centerYFraction = 0.75f,
            widthFraction = 0.72f
        ),
        signatureBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.PLUS_JAKARTA_SANS,
            fontSizeSp = 11f,
            isBold = false,
            isItalic = false,
            colorArgb = 0xFFD9CDBD,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.15f,
            letterSpacingEm = 0.06f,
            opacity = 0.78f,
            centerXFraction = 0.50f,
            centerYFraction = 0.87f,
            widthFraction = 0.60f
        ),
        textEffects = TextEffectsConfig(
            shadowEnabled = true,
            shadowRadiusDp = 4f,
            shadowColorArgb = 0x66000000,
            outlineEnabled = false,
            panelEnabled = false,
            contrastOverlayAlpha = 0.10f
        ),
        decorativeElements = DecorativeElementsConfig(
            showCrossDivider = false,
            crossDividerColorArgb = 0xFFD9AE4C,
            showGoldLines = false,
            showBorderFrame = false,
            borderColorArgb = 0xFFD9AE4C,
            borderThicknessDp = 1.5f,
            showCornerAccents = false,
            vignetteStrength = 0.08f
        )
    )

    fun editorial(): PosterEditorState = PosterEditorState(
        layoutPreset = EditorLayoutPreset.EDITORIAL,
        verseBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.LORA,
            fontSizeSp = 21f,
            isBold = false,
            isItalic = false,
            colorArgb = 0xFFFFF8EE,
            textAlign = PosterTextAlign.LEFT,
            lineSpacingMultiplier = 1.36f,
            letterSpacingEm = 0.00f,
            opacity = 1.0f,
            centerXFraction = 0.48f,
            centerYFraction = 0.36f,
            widthFraction = 0.78f
        ),
        referenceBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.MONTSERRAT,
            fontSizeSp = 14f,
            isBold = true,
            isItalic = false,
            colorArgb = 0xFFEBC365,
            textAlign = PosterTextAlign.LEFT,
            lineSpacingMultiplier = 1.20f,
            letterSpacingEm = 0.10f,
            opacity = 1.0f,
            centerXFraction = 0.48f,
            centerYFraction = 0.63f,
            widthFraction = 0.78f
        ),
        reflectionBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.PLUS_JAKARTA_SANS,
            fontSizeSp = 13f,
            isBold = false,
            isItalic = true,
            colorArgb = 0xFFF2E6D8,
            textAlign = PosterTextAlign.LEFT,
            lineSpacingMultiplier = 1.28f,
            letterSpacingEm = 0.01f,
            opacity = 0.90f,
            centerXFraction = 0.48f,
            centerYFraction = 0.74f,
            widthFraction = 0.78f
        ),
        signatureBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.MONTSERRAT,
            fontSizeSp = 11f,
            isBold = true,
            isItalic = false,
            colorArgb = 0xFFE2D2BC,
            textAlign = PosterTextAlign.LEFT,
            lineSpacingMultiplier = 1.15f,
            letterSpacingEm = 0.08f,
            opacity = 0.85f,
            centerXFraction = 0.48f,
            centerYFraction = 0.88f,
            widthFraction = 0.78f
        ),
        textEffects = TextEffectsConfig(
            shadowEnabled = true,
            shadowRadiusDp = 5f,
            shadowColorArgb = 0x80000000,
            outlineEnabled = false,
            panelEnabled = false,
            contrastOverlayAlpha = 0.22f
        ),
        decorativeElements = DecorativeElementsConfig(
            showCrossDivider = false,
            crossDividerColorArgb = 0xFFEBC365,
            showGoldLines = true,
            showBorderFrame = false,
            borderColorArgb = 0xFFEBC365,
            borderThicknessDp = 2f,
            showCornerAccents = false,
            vignetteStrength = 0.16f
        )
    )

    fun elegantFloral(): PosterEditorState = PosterEditorState(
        layoutPreset = EditorLayoutPreset.ELEGANT_FLORAL,
        verseBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.CORMORANT_GARAMOND,
            fontSizeSp = 23f,
            isBold = false,
            isItalic = true,
            colorArgb = 0xFFFFFBF2,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.32f,
            letterSpacingEm = 0.01f,
            opacity = 1.0f,
            centerXFraction = 0.50f,
            centerYFraction = 0.43f,
            widthFraction = 0.74f
        ),
        referenceBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.PLAYFAIR_DISPLAY,
            fontSizeSp = 15f,
            isBold = true,
            isItalic = false,
            colorArgb = 0xFFF3D78D,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.20f,
            letterSpacingEm = 0.06f,
            opacity = 1.0f,
            centerXFraction = 0.50f,
            centerYFraction = 0.67f,
            widthFraction = 0.68f
        ),
        reflectionBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.LORA,
            fontSizeSp = 13f,
            isBold = false,
            isItalic = true,
            colorArgb = 0xFFF2E6D6,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.28f,
            letterSpacingEm = 0.01f,
            opacity = 0.90f,
            centerXFraction = 0.50f,
            centerYFraction = 0.77f,
            widthFraction = 0.72f
        ),
        signatureBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.PLUS_JAKARTA_SANS,
            fontSizeSp = 11f,
            isBold = false,
            isItalic = false,
            colorArgb = 0xFFEAD9BF,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.15f,
            letterSpacingEm = 0.08f,
            opacity = 0.85f,
            centerXFraction = 0.50f,
            centerYFraction = 0.87f,
            widthFraction = 0.64f
        ),
        textEffects = TextEffectsConfig(
            shadowEnabled = true,
            shadowRadiusDp = 4f,
            shadowColorArgb = 0x66000000,
            outlineEnabled = false,
            panelEnabled = true,
            panelColorArgb = 0xFF1F1619,
            panelOpacity = 0.42f,
            panelCornerRadiusDp = 22f,
            contrastOverlayAlpha = 0.08f
        ),
        decorativeElements = DecorativeElementsConfig(
            showCrossDivider = true,
            crossDividerColorArgb = 0xFFF3D78D,
            showGoldLines = true,
            showBorderFrame = true,
            borderColorArgb = 0xFFF3D78D,
            borderThicknessDp = 1.5f,
            showCornerAccents = true,
            vignetteStrength = 0.14f
        )
    )
}
