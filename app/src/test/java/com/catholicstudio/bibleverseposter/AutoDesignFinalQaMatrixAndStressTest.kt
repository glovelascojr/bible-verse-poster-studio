package com.catholicstudio.bibleverseposter

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.data.local.backgrounds.StockTempFileManager
import com.catholicstudio.bibleverseposter.data.local.export.PosterExportRenderer
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignGenerationResult
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignRequest
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignVariationType
import com.catholicstudio.bibleverseposter.domain.autodesign.LocalAutoDesignLayoutEngine
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterLayoutPresetDefinitions
import com.catholicstudio.bibleverseposter.domain.model.SavedPoster
import com.catholicstudio.bibleverseposter.ui.screens.editor.autodesign.AutoDesignRenderBatchVerification
import com.catholicstudio.bibleverseposter.ui.screens.editor.autodesign.AutoDesignRenderVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
class AutoDesignFinalQaMatrixAndStressTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private data class QaAspectRatioSpec(
        val label: String,
        val preset: AspectRatioPreset,
        val customW: Float = 3f,
        val customH: Float = 4f
    )

    private data class QaStressCase(
        val id: String,
        val draft: PosterDraft,
        val requireAllFiveAvailable: Boolean = true
    )

    @Test
    fun `qa matrix verifies all five designs across six aspect ratios light dark backgrounds and renderer fidelity`() {
        val engine = LocalAutoDesignLayoutEngine()
        val aspectRatios = listOf(
            QaAspectRatioSpec("4:5", AspectRatioPreset.RATIO_4_5),
            QaAspectRatioSpec("1:1", AspectRatioPreset.RATIO_1_1),
            QaAspectRatioSpec("9:16", AspectRatioPreset.RATIO_9_16),
            QaAspectRatioSpec("16:9", AspectRatioPreset.RATIO_16_9),
            QaAspectRatioSpec("Custom 2:3", AspectRatioPreset.CUSTOM, 2f, 3f),
            QaAspectRatioSpec("Custom 2:1", AspectRatioPreset.CUSTOM, 2f, 1f)
        )
        val lightBg = PosterBackgroundItem.BuiltIn(BuiltInBackgroundCatalog.all.first { !it.isDarkSurface })
        val darkBg = PosterBackgroundItem.BuiltIn(BuiltInBackgroundCatalog.all.first { it.isDarkSurface })
        val draft = PosterDraft(
            id = "qa-matrix-draft",
            verseText = "“The Lord is my shepherd; there is nothing I shall want.”",
            reference = "Psalm 23:1",
            reflection = "Trust in the Good Shepherd each day.",
            signature = "@catholic.studio"
        )

        val verifiedBatches = mutableListOf<Triple<String, String, AutoDesignRenderBatchVerification>>()
        composeTestRule.setContent {
            val textMeasurer = rememberTextMeasurer()
            val density = LocalDensity.current.density
            if (verifiedBatches.isEmpty()) {
                listOf("light" to lightBg, "dark" to darkBg).forEach { (toneLabel, bg) ->
                    aspectRatios.forEach { ratioSpec ->
                        val baseState = PosterLayoutPresetDefinitions.classicCatholic().copy(
                            aspectRatio = ratioSpec.preset,
                            customAspectWidth = ratioSpec.customW,
                            customAspectHeight = ratioSpec.customH
                        )
                        val result = engine.generateVariations(
                            AutoDesignRequest(
                                draft = draft,
                                baseEditorState = baseState,
                                backgroundItem = bg
                            )
                        )
                        val verified = AutoDesignRenderVerifier.verifyResult(
                            result = result,
                            draft = draft,
                            backgroundItem = bg,
                            textMeasurer = textMeasurer,
                            density = density
                        )
                        verifiedBatches.add(Triple(toneLabel, ratioSpec.label, verified))
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        assertEquals(12, verifiedBatches.size)
        verifiedBatches.forEach { (toneLabel, ratioLabel, batch) ->
            assertFalse("Fatal failure for $toneLabel / $ratioLabel: ${batch.fatalFailureMessage}", batch.hasFatalFailure)
            assertEquals(
                "All 5 designs must pass Compose TextMeasurer verification for $toneLabel / $ratioLabel; failures: ${
                    batch.candidates.filter { !it.isAvailable }.map { it.variationType to it.unavailableReason }
                }",
                5,
                batch.availableCount
            )
            val variations = batch.candidates.mapNotNull { it.variation }
            // Visual & structural distinctness across all 5
            assertEquals(5, variations.map { it.editorState.copy(aspectRatio = AspectRatioPreset.RATIO_4_5) }.toSet().size)
            assertNotEquals(
                variations.first { it.variationType == AutoDesignVariationType.CLASSIC_CATHOLIC }.editorState.verseBlock,
                variations.first { it.variationType == AutoDesignVariationType.EDITORIAL }.editorState.verseBlock
            )
            // Contrast & decoration rules check
            variations.forEach { v ->
                when (v.variationType) {
                    AutoDesignVariationType.ELEGANT_FLORAL -> {
                        assertTrue(v.contrastTreatment.panelEnabled)
                        assertTrue(v.decorativeSpec.usesCornerAccents)
                    }
                    AutoDesignVariationType.MINIMALIST -> {
                        assertFalse(v.decorativeSpec.usesBorderFrame)
                        assertFalse(v.decorativeSpec.usesCornerAccents)
                        assertFalse(v.contrastTreatment.panelEnabled)
                    }
                    AutoDesignVariationType.CINEMATIC_HEAVENLY -> {
                        assertTrue(v.contrastTreatment.contrastOverlayAlpha >= 0.25f)
                        assertTrue(v.contrastTreatment.shadowEnabled)
                    }
                    AutoDesignVariationType.CLASSIC_CATHOLIC -> {
                        assertTrue(v.decorativeSpec.usesBorderFrame)
                        assertTrue(v.editorState.decorativeElements.showCrossDivider)
                    }
                    AutoDesignVariationType.EDITORIAL -> {
                        assertTrue(v.decorativeSpec.usesGoldLines)
                    }
                }
                if (toneLabel == "light" && v.variationType != AutoDesignVariationType.CINEMATIC_HEAVENLY) {
                    // Dark readable ink on light surface
                    val r = (v.editorState.verseBlock.colorArgb ushr 16) and 0xFF
                    assertTrue("Light-surface ink should remain dark readable for ${v.variationType}", r < 0x80)
                }
                if (toneLabel == "dark") {
                    // Luminous bright ink on dark surface
                    val r = (v.editorState.verseBlock.colorArgb ushr 16) and 0xFF
                    assertTrue("Dark-surface ink should remain luminous for ${v.variationType}", r >= 0xE0)
                }
            }
        }
    }

    @Test
    fun `content stress tests preserve exact text across extreme inputs and export cleanly without clipping`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = LocalAutoDesignLayoutEngine()
        val exportRenderer = PosterExportRenderer(context, StockTempFileManager(context))
        val bg = PosterBackgroundItem.BuiltIn(BuiltInBackgroundCatalog.all[2])

        val stressCases = listOf(
            QaStressCase(
                id = "very_long_verse",
                draft = PosterDraft(
                    id = "stress-long",
                    verseText = "For I am convinced that neither death, nor life, nor angels, nor principalities, nor present things, nor future things, nor powers, nor height, nor depth, nor any other creature will be able to separate us from the love of God in Christ Jesus our Lord.",
                    reference = "Romans 8:38-39",
                    reflection = "Unbreakable charity in Christ",
                    signature = "@romans.study"
                )
            ),
            QaStressCase(
                id = "short_verse",
                draft = PosterDraft(
                    id = "stress-short",
                    verseText = "Jesus wept.",
                    reference = "John 11:35",
                    reflection = "",
                    signature = ""
                )
            ),
            QaStressCase(
                id = "multi_paragraph",
                draft = PosterDraft(
                    id = "stress-paragraphs",
                    verseText = "Come to me, all you who labor and are burdened,\nand I will give you rest.\n\nTake my yoke upon you and learn from me.",
                    reference = "Matthew 11:28-29",
                    reflection = "Silence before the Blessed Sacrament",
                    signature = "St. Joseph Chapel"
                )
            ),
            QaStressCase(
                id = "empty_optional_fields",
                draft = PosterDraft(
                    id = "stress-empty-optionals",
                    verseText = "Rejoice in the Lord always. I shall say it again: rejoice!",
                    reference = "Philippians 4:4",
                    reflection = "",
                    signature = ""
                )
            ),
            QaStressCase(
                id = "long_reference",
                draft = PosterDraft(
                    id = "stress-long-ref",
                    verseText = "Rejoice always. Pray without ceasing. In all circumstances give thanks.",
                    reference = "1 Thessalonians 5:16–18 (New American Bible Revised Edition — Morning Liturgy)",
                    reflection = "Daily thanksgiving",
                    signature = "@st.jude.parish"
                )
            ),
            QaStressCase(
                id = "unicode_diacritics_smart_quotes_em_dashes",
                draft = PosterDraft(
                    id = "stress-unicode-punct",
                    verseText = "“¡Paz a vosotros!” — Jesús dijo: ‘No se turbe vuestro corazón… ni tenga miedo.’ (ñ, á, é, ó, ú, ü, ç, Łódź)",
                    reference = "Juan 14:27 — Evangelio",
                    reflection = "Oración nocturna — ‘Fiat voluntas tua’",
                    signature = "@parroquia.san.josé"
                )
            ),
            QaStressCase(
                id = "cjk_scripture",
                draft = PosterDraft(
                    id = "stress-cjk",
                    verseText = "「神愛世人，甚至將他的獨生子賜給他們，叫一切信他的，不致滅亡，反得永生。」",
                    reference = "約翰福音 3:16",
                    reflection = "每日福音默想",
                    signature = "天主教聖經海報工坊"
                )
            ),
            QaStressCase(
                id = "multiline_preserved_whitespace",
                draft = PosterDraft(
                    id = "stress-whitespace",
                    verseText = "  Seek first the kingdom of God  \n   and his righteousness,   \nand all these things will be given you besides.",
                    reference = "Matthew 6:33",
                    reflection = "  Lead with prayer  ",
                    signature = "  Amen  "
                )
            ),
            QaStressCase(
                id = "extreme_overflow_honest_availability",
                draft = PosterDraft(
                    id = "stress-extreme-overflow",
                    verseText = List(16) { idx ->
                        "Paragraph ${idx + 1}: Praise the Lord from the heavens, praise Him in the heights; praise Him all His angels and hosts throughout every generation."
                    }.joinToString("\n\n"),
                    reference = "Psalm 148 Extended Canticle",
                    reflection = "Long reflection line for overflow stress verification",
                    signature = "@cathedral.choir"
                ),
                requireAllFiveAvailable = false
            )
        )

        val verifications = mutableListOf<Triple<QaStressCase, AutoDesignGenerationResult, AutoDesignRenderBatchVerification>>()
        composeTestRule.setContent {
            val textMeasurer = rememberTextMeasurer()
            val density = LocalDensity.current.density
            if (verifications.isEmpty()) {
                stressCases.forEach { testCase ->
                    val ratiosToRun = if (testCase.id == "extreme_overflow_honest_availability") {
                        listOf(AspectRatioPreset.CUSTOM to (2f to 1f))
                    } else if (testCase.id in setOf("long_reference", "cjk_scripture", "unicode_diacritics_smart_quotes_em_dashes")) {
                        listOf(
                            AspectRatioPreset.RATIO_4_5 to (3f to 4f),
                            AspectRatioPreset.CUSTOM to (2f to 1f)
                        )
                    } else {
                        listOf(AspectRatioPreset.RATIO_4_5 to (3f to 4f))
                    }
                    ratiosToRun.forEach { (ratio, customPair) ->
                        val req = AutoDesignRequest(
                            draft = testCase.draft,
                            baseEditorState = PosterLayoutPresetDefinitions.classicCatholic().copy(
                                aspectRatio = ratio,
                                customAspectWidth = customPair.first,
                                customAspectHeight = customPair.second
                            ),
                            backgroundItem = bg
                        )
                        val res = engine.generateVariations(req)
                        val batch = AutoDesignRenderVerifier.verifyResult(
                            result = res,
                            draft = testCase.draft,
                            backgroundItem = bg,
                            textMeasurer = textMeasurer,
                            density = density
                        )
                        verifications.add(Triple(testCase.copy(id = "${testCase.id}_${ratio.name}"), res, batch))
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        assertEquals(stressCases.size + 3, verifications.size)
        verifications.forEach { (testCase, result, batch) ->
            // Verbatim Scripture invariance across EVERY valid candidate (never truncated or normalized)
            result.validVariationsOrEmpty().forEach { v ->
                assertEquals("Verse text altered for ${testCase.id}", testCase.draft.verseText, v.verseText)
                assertEquals("Reference altered for ${testCase.id}", testCase.draft.reference, v.reference)
                assertEquals("Reflection altered for ${testCase.id}", testCase.draft.reflection, v.reflection)
                assertEquals("Signature altered for ${testCase.id}", testCase.draft.signature, v.signature)
            }
            if (testCase.requireAllFiveAvailable) {
                assertEquals(
                    "Stress case '${testCase.id}' expected 5 render-verified variations, unavailable: ${
                        batch.candidates.filter { !it.isAvailable }.map { it.variationType to it.unavailableReason }
                    }",
                    5,
                    batch.availableCount
                )
            } else {
                // Extreme overflow: must NEVER emit unsafe/broken variation—report unavailable or failure honestly
                assertTrue(batch.unavailableCount > 0 || batch.hasFatalFailure)
                batch.candidates.filter { it.isAvailable }.forEach { candidate ->
                    assertEquals(testCase.draft.verseText, candidate.variation!!.verseText)
                }
            }
        }

        // Verify PNG export rendering across ALL 6 supported aspect ratios after applying designs
        val exportRatios = listOf(
            QaAspectRatioSpec("4:5", AspectRatioPreset.RATIO_4_5),
            QaAspectRatioSpec("1:1", AspectRatioPreset.RATIO_1_1),
            QaAspectRatioSpec("9:16", AspectRatioPreset.RATIO_9_16),
            QaAspectRatioSpec("16:9", AspectRatioPreset.RATIO_16_9),
            QaAspectRatioSpec("Custom 2:3", AspectRatioPreset.CUSTOM, 2f, 3f),
            QaAspectRatioSpec("Custom 2:1", AspectRatioPreset.CUSTOM, 2f, 1f)
        )
        val exportDraft = stressCases.first().draft
        exportRatios.forEachIndexed { idx, ratioSpec ->
            val targetType = AutoDesignVariationType.entries[idx % AutoDesignVariationType.entries.size]
            val baseState = PosterLayoutPresetDefinitions.classicCatholic().copy(
                aspectRatio = ratioSpec.preset,
                customAspectWidth = ratioSpec.customW,
                customAspectHeight = ratioSpec.customH
            )
            val outcome = engine.generateVariation(
                AutoDesignRequest(draft = exportDraft, baseEditorState = baseState, backgroundItem = bg),
                targetType
            )
            assertTrue("Expected valid variation for export at ${ratioSpec.label}", outcome is com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignCandidateOutcome.Valid)
            val variation = (outcome as com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignCandidateOutcome.Valid).variation
            val dims = SavedPoster.resolveExportDimensions(variation.editorState)
            val bmp = exportRenderer.renderPosterBitmap(
                draft = exportDraft,
                backgroundItem = bg,
                editorState = variation.editorState,
                targetWidthPx = dims.widthPx,
                targetHeightPx = dims.heightPx
            )
            assertEquals("Export width mismatch for ${ratioSpec.label}", dims.widthPx, bmp.width)
            assertEquals("Export height mismatch for ${ratioSpec.label}", dims.heightPx, bmp.height)
            bmp.recycle()
        }
    }

    @Test
    fun `performance audit measures fast deterministic five variation generation time`() {
        val engine = LocalAutoDesignLayoutEngine()
        val bg = PosterBackgroundItem.BuiltIn(BuiltInBackgroundCatalog.all.first())
        val draft = PosterDraft(
            id = "perf-timing",
            verseText = "Be still, and know that I am God. I will be exalted among the nations!",
            reference = "Psalm 46:10",
            reflection = "Quiet adoration",
            signature = "@catholic.studio"
        )
        val request = AutoDesignRequest(
            draft = draft,
            baseEditorState = PosterLayoutPresetDefinitions.classicCatholic(),
            backgroundItem = bg
        )

        // Warm-up once, then measure 10 batch runs
        engine.generateVariations(request)
        val startNs = System.nanoTime()
        repeat(10) {
            val result = engine.generateVariations(request)
            assertTrue(result is AutoDesignGenerationResult.Success)
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        val avgMs = elapsedMs / 10.0

        // Local pure-Kotlin measurement should remain well under 1000ms per 5-variation batch even on slow JVM CI
        assertTrue("Expected average 5-variation generation < 1000ms, got ${avgMs}ms", avgMs < 1000.0)
        // Verify BitmapFactory constants untouched & cache bounded for 4GB devices
        assertEquals(2048, com.catholicstudio.bibleverseposter.ui.components.BackgroundBitmapCache.MAX_STOCK_SAMPLED_EDGE_PX)
    }
}
