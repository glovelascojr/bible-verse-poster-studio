package com.catholicstudio.bibleverseposter

import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignBlockBounds
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignCandidateOutcome
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignFailureCode
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignGenerationResult
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignLayoutRules
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignRequest
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignSurfaceTone
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignTextMeasurer
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignVariation
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignVariationType
import com.catholicstudio.bibleverseposter.domain.autodesign.LocalAutoDesignLayoutEngine
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundAdjustmentsConfig
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.PosterLayoutPresetDefinitions
import com.catholicstudio.bibleverseposter.domain.model.PosterTextAlign
import com.catholicstudio.bibleverseposter.domain.model.PosterTextBlockTarget
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockPosterBackgroundMetadata
import com.catholicstudio.bibleverseposter.domain.model.TextBlockConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoDesignLayoutEngineTest {

    private val engine = LocalAutoDesignLayoutEngine()

    private fun sampleDraft(
        verseText: String = "The Lord is my shepherd; there is nothing I shall want.",
        reference: String = "Psalm 23:1",
        reflection: String = "Rest in quiet confidence under His gentle care.",
        signature: String = "St. Mary Parish"
    ): PosterDraft = PosterDraft(
        id = "draft-autodesign-test",
        verseText = verseText,
        reference = reference,
        language = "English",
        reflection = reflection,
        signature = signature,
        selectedBackgroundId = BuiltInBackgroundCatalog.all.first().id,
        selectedBackgroundType = BackgroundSourceType.BUILT_IN,
        editorState = PosterLayoutPresetDefinitions.classicCatholic(),
        createdAtEpochMs = 1700000000000L,
        updatedAtEpochMs = 1700000000000L
    )

    private fun assertValidBoundsAndNoOverlap(variation: AutoDesignVariation) {
        val bounds = variation.blockBounds
        assertTrue(bounds.containsKey(PosterTextBlockTarget.VERSE))
        val spec = variation.decorativeSpec
        val minLeft = spec.reservedHorizontalMarginFraction
        val maxRight = 1f - spec.reservedHorizontalMarginFraction
        val minTop = spec.reservedTopMarginFraction
        val maxBottom = 1f - spec.reservedBottomMarginFraction

        bounds.values.forEach { bound ->
            assertTrue(
                "${variation.variationType} block ${bound.target} out of safe bounds: $bound " +
                    "(expected X=[$minLeft..$maxRight], Y=[$minTop..$maxBottom])",
                bound.isWithinBounds(
                    minLeftFraction = minLeft,
                    maxRightFraction = maxRight,
                    minTopFraction = minTop,
                    maxBottomFraction = maxBottom
                )
            )
        }

        val ordered = bounds.values.toList()
        for (i in ordered.indices) {
            for (j in (i + 1) until ordered.size) {
                assertFalse(
                    "${variation.variationType} blocks ${ordered[i].target} and ${ordered[j].target} overlap!",
                    ordered[i].overlaps(ordered[j], minGapFraction = 0.005f)
                )
            }
        }
    }

    @Test
    fun `generates exactly five unique variation identities for valid draft`() {
        val result = engine.generateVariations(AutoDesignRequest(draft = sampleDraft()))
        assertTrue("Expected Success, was $result", result is AutoDesignGenerationResult.Success)
        val variations = (result as AutoDesignGenerationResult.Success).variations

        assertEquals(5, variations.size)
        assertEquals(
            AutoDesignVariationType.entries.toSet(),
            variations.map { it.variationType }.toSet()
        )
        assertEquals(5, variations.map { it.title }.distinct().size)
        variations.forEach(::assertValidBoundsAndNoOverlap)
    }

    @Test
    fun `five variations represent genuinely distinct layout compositions rather than preset clones`() {
        val draft = sampleDraft()
        val result = engine.generateVariations(
            AutoDesignRequest(
                draft = draft,
                backgroundItem = PosterBackgroundItem.BuiltIn(BuiltInBackgroundCatalog.all.first())
            )
        ) as AutoDesignGenerationResult.Success

        val byType = result.variations.associateBy { it.variationType }

        // Distinct complete EditorState & structural layout descriptors
        assertEquals(5, result.variations.map { it.editorState }.distinct().size)
        assertEquals(5, result.variations.map { it.decorativeSpec }.distinct().size)

        val classic = byType.getValue(AutoDesignVariationType.CLASSIC_CATHOLIC)
        val cinematic = byType.getValue(AutoDesignVariationType.CINEMATIC_HEAVENLY)
        val minimalist = byType.getValue(AutoDesignVariationType.MINIMALIST)
        val editorial = byType.getValue(AutoDesignVariationType.EDITORIAL)
        val floral = byType.getValue(AutoDesignVariationType.ELEGANT_FLORAL)

        // Classic Catholic: centered framed liturgy with cross divider & corner accents
        assertEquals(PosterTextAlign.CENTER, classic.editorState.verseBlock.textAlign)
        assertTrue(classic.decorativeSpec.usesBorderFrame)
        assertNotNull(classic.decorativeSpec.crossDividerYFraction)

        // Cinematic Heavenly: largest prominent verse scale, borderless atmospheric vignette, footer anchor
        assertTrue(
            cinematic.editorState.verseBlock.fontSizeSp > minimalist.editorState.verseBlock.fontSizeSp
        )
        assertFalse(cinematic.decorativeSpec.usesBorderFrame)
        assertTrue(cinematic.contrastTreatment.vignetteStrength >= 0.35f)
        assertTrue(
            cinematic.blockBounds.getValue(PosterTextBlockTarget.REFERENCE).topFraction >
                cinematic.blockBounds.getValue(PosterTextBlockTarget.VERSE).bottomFraction
        )

        // Minimalist: widest negative-space margins, airy line spacing, zero decorative elements
        assertTrue(minimalist.safeMarginFraction >= 0.13f)
        assertTrue(minimalist.editorState.verseBlock.lineSpacingMultiplier > cinematic.editorState.verseBlock.lineSpacingMultiplier)
        assertFalse(minimalist.decorativeSpec.usesBorderFrame)
        assertFalse(minimalist.decorativeSpec.usesCornerAccents)
        assertFalse(minimalist.decorativeSpec.usesGoldLines)
        assertNull(minimalist.decorativeSpec.crossDividerYFraction)
        assertFalse(minimalist.decorativeSpec.usesFrostedPanel)

        // Editorial portrait: asymmetric left column + opposite right-aligned signature callout
        assertEquals(PosterTextAlign.LEFT, editorial.editorState.verseBlock.textAlign)
        assertEquals(PosterTextAlign.LEFT, editorial.editorState.referenceBlock.textAlign)
        assertEquals(PosterTextAlign.RIGHT, editorial.editorState.signatureBlock.textAlign)
        assertTrue(
            editorial.blockBounds.getValue(PosterTextBlockTarget.VERSE).centerXFraction <
                editorial.blockBounds.getValue(PosterTextBlockTarget.SIGNATURE).centerXFraction
        )
        assertTrue(editorial.decorativeSpec.usesGoldLines)
        assertFalse(editorial.decorativeSpec.usesBorderFrame)

        // Elegant Floral: reserves perimeter corner-accent margin >= 13.5% and uses frosted botanical panel
        assertTrue(floral.safeMarginFraction >= AutoDesignLayoutRules.FLORAL_CORNER_ACCENT_RESERVE_FRACTION)
        assertTrue(floral.decorativeSpec.usesCornerAccents)
        assertTrue(floral.decorativeSpec.usesFrostedPanel)
        assertTrue(floral.contrastTreatment.panelEnabled)

        // Verify typography pairings are meaningfully differentiated across variations
        assertEquals(5, result.variations.map {
            Triple(
                it.editorState.verseBlock.fontFamily,
                it.editorState.referenceBlock.fontFamily,
                it.editorState.verseBlock.textAlign
            )
        }.distinct().size)
    }

    @Test
    fun `editorial switches to true two-column horizontal split on 16 by 9 wide landscape`() {
        val request = AutoDesignRequest(
            draft = sampleDraft(),
            baseEditorState = PosterLayoutPresetDefinitions.classicCatholic().copy(
                aspectRatio = AspectRatioPreset.RATIO_16_9
            )
        )
        val outcome = engine.generateVariation(request, AutoDesignVariationType.EDITORIAL)
        assertTrue(outcome is AutoDesignCandidateOutcome.Valid)
        val editorial = (outcome as AutoDesignCandidateOutcome.Valid).variation

        assertValidBoundsAndNoOverlap(editorial)
        val verseBounds = editorial.blockBounds.getValue(PosterTextBlockTarget.VERSE)
        val refBounds = editorial.blockBounds.getValue(PosterTextBlockTarget.REFERENCE)
        val sigBounds = editorial.blockBounds.getValue(PosterTextBlockTarget.SIGNATURE)

        assertEquals(PosterTextAlign.LEFT, editorial.editorState.verseBlock.textAlign)
        assertEquals(PosterTextAlign.RIGHT, editorial.editorState.referenceBlock.textAlign)
        assertEquals(PosterTextAlign.RIGHT, editorial.editorState.signatureBlock.textAlign)
        // Left column ends cleanly before right column begins (two-column horizontal split)
        assertTrue(
            "Expected horizontal gap between left verse column ($verseBounds) and right reference column ($refBounds)",
            verseBounds.rightFraction < refBounds.leftFraction
        )
        assertTrue(verseBounds.rightFraction < sigBounds.leftFraction)
    }

    @Test
    fun `engine generation is strictly deterministic across repeated invocations`() {
        val request = AutoDesignRequest(
            draft = sampleDraft(),
            backgroundItem = PosterBackgroundItem.BuiltIn(BuiltInBackgroundCatalog.all[3])
        )
        val firstRun = engine.generateVariations(request)
        val secondRun = engine.generateVariations(request)

        assertEquals(firstRun, secondRun)
        AutoDesignVariationType.entries.forEach { type ->
            val singleA = engine.generateVariation(request, type)
            val singleB = engine.generateVariation(request, type)
            assertEquals(singleA, singleB)
        }
    }

    @Test
    fun `preserves exact Bible verse text, reference, reflection, and signature verbatim including whitespace and unicode`() {
        val exactVerse = "  “Be still,\nand know that I am God!” — † Žžñáéíóú  "
        val exactReference = "  Psalm 46:10–11 (NRSVCE)  "
        val exactReflection = "  Silently\nwait upon the Lord… “Amen.”  "
        val exactSignature = "  © St. Joseph Oratory • ’26  "

        val draft = sampleDraft(
            verseText = exactVerse,
            reference = exactReference,
            reflection = exactReflection,
            signature = exactSignature
        )
        val result = engine.generateVariations(AutoDesignRequest(draft = draft))
            as AutoDesignGenerationResult.Success

        result.variations.forEach { variation ->
            assertEquals(exactVerse, variation.verseText)
            assertEquals(exactReference, variation.reference)
            assertEquals(exactReflection, variation.reflection)
            assertEquals(exactSignature, variation.signature)
        }
    }

    @Test
    fun `handles long verses across aspect ratios with adaptive font scaling and no truncation or overlap`() {
        val longVerse =
            "For I am convinced that neither death, nor life, nor angels, nor rulers, " +
                "nor things present, nor things to come, nor powers, nor height, nor depth, " +
                "nor anything else in all creation, will be able to separate us from the love of God " +
                "in Christ Jesus our Lord."
        val draft = sampleDraft(
            verseText = longVerse,
            reference = "Romans 8:38-39",
            reflection = "Nothing can sever our bond with divine mercy.",
            signature = "Daily Lectionary"
        )

        listOf(
            AspectRatioPreset.RATIO_4_5,
            AspectRatioPreset.RATIO_1_1,
            AspectRatioPreset.RATIO_9_16,
            AspectRatioPreset.RATIO_16_9
        ).forEach { aspect ->
            val state = PosterLayoutPresetDefinitions.classicCatholic().copy(aspectRatio = aspect)
            val shortResult = engine.generateVariations(
                AutoDesignRequest(draft = sampleDraft(), baseEditorState = state)
            )
            assertTrue("Expected Success for short verse on $aspect, got $shortResult", shortResult is AutoDesignGenerationResult.Success)
            val longResult = engine.generateVariations(
                AutoDesignRequest(draft = draft, baseEditorState = state)
            )
            assertTrue("Expected Success for long verse on $aspect, got $longResult", longResult is AutoDesignGenerationResult.Success)

            val shortVariations = (shortResult as AutoDesignGenerationResult.Success).variations
            val longVariations = (longResult as AutoDesignGenerationResult.Success).variations
            assertEquals(5, longVariations.size)

            val shortClassic = shortVariations.first { it.variationType == AutoDesignVariationType.CLASSIC_CATHOLIC }
            val longClassic = longVariations.first { it.variationType == AutoDesignVariationType.CLASSIC_CATHOLIC }

            assertEquals(longVerse, longClassic.verseText)
            assertTrue(
                "Expected adaptive scaling for long verse on $aspect (${longClassic.typographyScaleApplied} <= ${shortClassic.typographyScaleApplied})",
                longClassic.editorState.verseBlock.fontSizeSp <= shortClassic.editorState.verseBlock.fontSizeSp
            )
            longVariations.forEach { variation ->
                assertTrue(
                    "Font size fell below readable floor on $aspect: ${variation.editorState.verseBlock.fontSizeSp}",
                    variation.editorState.verseBlock.fontSizeSp >= AutoDesignLayoutRules.MIN_VERSE_READABLE_FONT_SP
                )
                assertValidBoundsAndNoOverlap(variation)
            }
        }
    }

    @Test
    fun `handles multiline and CJK or accented Unicode text cleanly`() {
        val unicodeMultilineVerse =
            "「神愛世人，甚至將他的獨生子賜給他們，\n叫一切信他的，不致滅亡，反得永生。」\n— † Ñandú & Æther"
        val draft = sampleDraft(
            verseText = unicodeMultilineVerse,
            reference = "約翰福音 3:16",
            reflection = "Grace shines across every tongue and nation.",
            signature = "Cathedral Choir"
        )
        val result = engine.generateVariations(AutoDesignRequest(draft = draft))
        assertTrue("Expected Success for CJK/multiline verse, got $result", result is AutoDesignGenerationResult.Success)
        val variations = (result as AutoDesignGenerationResult.Success).variations
        variations.forEach { variation ->
            assertEquals(unicodeMultilineVerse, variation.verseText)
            assertEquals("約翰福音 3:16", variation.reference)
            assertValidBoundsAndNoOverlap(variation)
        }
    }

    @Test
    fun `handles empty optional reflection and signature cleanly without empty block overlap`() {
        val draftOnlyVerseAndRef = sampleDraft(
            verseText = "The light shines in the darkness, and the darkness has not overcome it.",
            reference = "John 1:5",
            reflection = "   ",
            signature = ""
        )
        val result = engine.generateVariations(AutoDesignRequest(draft = draftOnlyVerseAndRef))
            as AutoDesignGenerationResult.Success

        result.variations.forEach { variation ->
            assertEquals(
                setOf(PosterTextBlockTarget.VERSE, PosterTextBlockTarget.REFERENCE),
                variation.blockBounds.keys
            )
            assertValidBoundsAndNoOverlap(variation)
        }

        val draftVerseOnly = sampleDraft(
            verseText = "Rejoice always.",
            reference = "",
            reflection = "",
            signature = ""
        )
        val verseOnlyResult = engine.generateVariations(AutoDesignRequest(draft = draftVerseOnly))
            as AutoDesignGenerationResult.Success
        verseOnlyResult.variations.forEach { variation ->
            assertEquals(setOf(PosterTextBlockTarget.VERSE), variation.blockBounds.keys)
            assertValidBoundsAndNoOverlap(variation)
        }
    }

    @Test
    fun `supports all aspect ratio presets including portrait, square, story, wide landscape, and custom ratios`() {
        val ratioSpecs = listOf(
            Triple(AspectRatioPreset.RATIO_4_5, 4f, 5f),
            Triple(AspectRatioPreset.RATIO_1_1, 1f, 1f),
            Triple(AspectRatioPreset.RATIO_9_16, 9f, 16f),
            Triple(AspectRatioPreset.RATIO_16_9, 16f, 9f),
            Triple(AspectRatioPreset.CUSTOM, 2f, 3f),
            Triple(AspectRatioPreset.CUSTOM, 2f, 1f)
        )

        ratioSpecs.forEach { (preset, customW, customH) ->
            val state = PosterLayoutPresetDefinitions.classicCatholic().copy(
                aspectRatio = preset,
                customAspectWidth = customW,
                customAspectHeight = customH
            )
            val result = engine.generateVariations(
                AutoDesignRequest(
                    draft = sampleDraft(),
                    baseEditorState = state
                )
            )
            assertTrue(
                "Expected Success for $preset ($customW:$customH), got $result",
                result is AutoDesignGenerationResult.Success
            )
            val variations = (result as AutoDesignGenerationResult.Success).variations
            assertEquals(5, variations.size)
            variations.forEach { variation ->
                assertEquals(preset, variation.editorState.aspectRatio)
                assertEquals(customW, variation.editorState.customAspectWidth, 0.001f)
                assertEquals(customH, variation.editorState.customAspectHeight, 0.001f)
                assertValidBoundsAndNoOverlap(variation)
            }
        }
    }

    @Test
    fun `adapts contrast palette to light vs dark built-in surfaces and reserves bottom stock credit clearance`() {
        val darkBg = PosterBackgroundItem.BuiltIn(BuiltInBackgroundCatalog.all.first { it.isDarkSurface })
        val lightBg = PosterBackgroundItem.BuiltIn(BuiltInBackgroundCatalog.all.first { !it.isDarkSurface })
        val stockMeta = StockPosterBackgroundMetadata(
            stableId = "unsplash:abc123",
            provider = StockImageProvider.UNSPLASH,
            providerImageId = "abc123",
            title = "Morning Mist",
            previewUrl = "https://images.unsplash.com/photo-1",
            regularUrl = "https://images.unsplash.com/photo-1",
            downloadUrl = "https://images.unsplash.com/photo-1",
            sourcePageUrl = "https://unsplash.com/photos/abc123",
            widthPx = 1200,
            heightPx = 1600,
            photographerName = "Jane Doe",
            photographerProfileUrl = "https://unsplash.com/@janedoe",
            attributionText = "Photo by Jane Doe on Unsplash",
            licenseName = "Unsplash License",
            licenseUrl = "https://unsplash.com/license",
            downloadTrackingEndpoint = "https://api.unsplash.com/photos/abc123/download",
            requiresDownloadTracking = true,
            requiresVisibleExportCredit = true,
            showCreditOnPoster = true
        )
        val stockState = PosterLayoutPresetDefinitions.classicCatholic().copy(stockBackground = stockMeta)

        val darkResult = engine.generateVariations(
            AutoDesignRequest(draft = sampleDraft(), backgroundItem = darkBg)
        ) as AutoDesignGenerationResult.Success
        val lightResult = engine.generateVariations(
            AutoDesignRequest(draft = sampleDraft(), backgroundItem = lightBg)
        ) as AutoDesignGenerationResult.Success
        val stockResult = engine.generateVariations(
            AutoDesignRequest(
                draft = sampleDraft(),
                baseEditorState = stockState,
                backgroundItem = PosterBackgroundItem.Stock(stockMeta)
            )
        ) as AutoDesignGenerationResult.Success

        val darkClassic = darkResult.variations.first { it.variationType == AutoDesignVariationType.CLASSIC_CATHOLIC }
        val lightClassic = lightResult.variations.first { it.variationType == AutoDesignVariationType.CLASSIC_CATHOLIC }
        assertEquals(AutoDesignSurfaceTone.DARK, darkClassic.contrastTreatment.surfaceTone)
        assertEquals(AutoDesignSurfaceTone.LIGHT, lightClassic.contrastTreatment.surfaceTone)
        assertNotEquals(darkClassic.editorState.verseBlock.colorArgb, lightClassic.editorState.verseBlock.colorArgb)

        // Stock photo background enforces visible credit bottom reserve and preserves stockBackground metadata
        stockResult.variations.forEach { variation ->
            assertEquals(AutoDesignSurfaceTone.PHOTO_MIXED, variation.contrastTreatment.surfaceTone)
            assertEquals(stockMeta, variation.editorState.stockBackground)
            assertTrue(
                "Expected bottom margin >= ${0.055f + AutoDesignLayoutRules.STOCK_CREDIT_BOTTOM_CLEARANCE_FRACTION}, " +
                    "was ${variation.decorativeSpec.reservedBottomMarginFraction}",
                variation.decorativeSpec.reservedBottomMarginFraction >=
                    0.055f + AutoDesignLayoutRules.STOCK_CREDIT_BOTTOM_CLEARANCE_FRACTION - 0.001f
            )
            assertValidBoundsAndNoOverlap(variation)
        }
    }

    @Test
    fun `invalid inputs and impossible text length return structured failures instead of broken layouts`() {
        // 1. Blank verse text
        val emptyResult = engine.generateVariations(
            AutoDesignRequest(draft = sampleDraft(verseText = "   \n  "))
        )
        assertTrue(emptyResult is AutoDesignGenerationResult.Failure)
        assertEquals(AutoDesignFailureCode.EMPTY_VERSE, (emptyResult as AutoDesignGenerationResult.Failure).failureCode)
        assertTrue(emptyResult.validVariationsOrEmpty().isEmpty())

        // 2. Non-positive or non-finite canvas width or custom dimensions
        val badWidthResult = engine.generateVariations(
            AutoDesignRequest(draft = sampleDraft(), canvasReferenceWidthDp = 0f)
        )
        assertTrue(badWidthResult is AutoDesignGenerationResult.Failure)
        assertEquals(
            AutoDesignFailureCode.INVALID_CANVAS_GEOMETRY,
            (badWidthResult as AutoDesignGenerationResult.Failure).failureCode
        )

        val badCustomAspect = engine.generateVariations(
            AutoDesignRequest(
                draft = sampleDraft(),
                baseEditorState = PosterLayoutPresetDefinitions.classicCatholic().copy(
                    aspectRatio = AspectRatioPreset.CUSTOM,
                    customAspectWidth = -3f,
                    customAspectHeight = 4f
                )
            )
        )
        assertTrue(badCustomAspect is AutoDesignGenerationResult.Failure)
        assertEquals(
            AutoDesignFailureCode.INVALID_CANVAS_GEOMETRY,
            (badCustomAspect as AutoDesignGenerationResult.Failure).failureCode
        )

        // 3. Impossibly long verse (thousands of words) rejects cleanly instead of overflowing/overlapping
        val impossibleVerse = List(220) { "Hallelujah praise the Lord forevermore." }.joinToString(" ")
        val impossibleResult = engine.generateVariations(
            AutoDesignRequest(draft = sampleDraft(verseText = impossibleVerse))
        )
        assertTrue("Expected Failure for impossible verse, got $impossibleResult", impossibleResult is AutoDesignGenerationResult.Failure)
        val failure = impossibleResult as AutoDesignGenerationResult.Failure
        assertEquals(5, failure.failures.size)
        assertTrue(
            failure.failureCode == AutoDesignFailureCode.CONTENT_OVERFLOW ||
                failure.failureCode == AutoDesignFailureCode.READABILITY_BELOW_MINIMUM
        )
    }

    @Test
    fun `partial failure surfaces only valid variations when a subset fails`() {
        // Custom measurer returns oversized verse height when font size exceeds 17sp,
        // allowing variations that scale <= 17sp cleanly while rejecting ones that hit readability floor.
        val selectiveOverflowMeasurer = object : AutoDesignTextMeasurer {
            override fun measureBlockHeightPx(
                text: String,
                config: TextBlockConfig,
                canvasWidthPx: Float
            ): Float {
                val baseH = com.catholicstudio.bibleverseposter.domain.autodesign.DeterministicPosterTextMeasurer
                    .measureBlockHeightPx(text, config, canvasWidthPx)
                return if (config.widthFraction < 0.78f && text.length > 30) {
                    canvasWidthPx * 2.5f // force narrow columns to overflow
                } else {
                    baseH
                }
            }
        }
        val customEngine = LocalAutoDesignLayoutEngine(textMeasurer = selectiveOverflowMeasurer)
        val result = customEngine.generateVariations(AutoDesignRequest(draft = sampleDraft()))
        assertTrue("Expected PartialSuccess, got $result", result is AutoDesignGenerationResult.PartialSuccess)
        val partial = result as AutoDesignGenerationResult.PartialSuccess
        assertTrue(partial.variations.isNotEmpty())
        assertTrue(partial.failures.isNotEmpty())
        assertEquals(5, partial.variations.size + partial.failures.size)
        partial.variations.forEach(::assertValidBoundsAndNoOverlap)
    }

    @Test
    fun `generation never mutates original draft or editor state and preserves background adjustments`() {
        val originalAdjustments = BackgroundAdjustmentsConfig(
            brightness = -0.15f,
            blurRadiusDp = 6f,
            darkenOverlayAlpha = 0.25f,
            lightenOverlayAlpha = 0f,
            scale = 1.35f,
            offsetXFraction = 0.08f,
            offsetYFraction = -0.05f
        )
        val originalEditorState = PosterLayoutPresetDefinitions.editorial().copy(
            aspectRatio = AspectRatioPreset.RATIO_1_1,
            backgroundAdjustments = originalAdjustments
        )
        val originalDraft = sampleDraft().copy(editorState = originalEditorState)
        val draftSnapshot = originalDraft.copy()
        val stateSnapshot = originalEditorState.copy()

        val result = engine.generateVariations(
            AutoDesignRequest(
                draft = originalDraft,
                baseEditorState = originalEditorState
            )
        ) as AutoDesignGenerationResult.Success

        // Original draft and editor state remain byte-for-byte identical
        assertEquals(draftSnapshot, originalDraft)
        assertEquals(stateSnapshot, originalEditorState)
        assertEquals(PosterLayoutPresetDefinitions.editorial().layoutPreset, originalEditorState.layoutPreset)

        // Generated variations preserve background adjustments & aspect ratio
        result.variations.forEach { variation ->
            assertEquals(originalAdjustments, variation.editorState.backgroundAdjustments)
            assertEquals(AspectRatioPreset.RATIO_1_1, variation.editorState.aspectRatio)
        }
    }
}
