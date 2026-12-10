package com.catholicstudio.bibleverseposter

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.rememberTextMeasurer
import com.catholicstudio.bibleverseposter.core.theme.BibleVersePosterTheme
import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignCandidateOutcome
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignFailureCode
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignGenerationResult
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignRequest
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignVariationType
import com.catholicstudio.bibleverseposter.domain.autodesign.LocalAutoDesignLayoutEngine
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterLayoutPresetDefinitions
import com.catholicstudio.bibleverseposter.ui.screens.editor.AutoDesignPreviewUiState
import com.catholicstudio.bibleverseposter.ui.screens.editor.autodesign.AutoDesignPreviewOverlay
import com.catholicstudio.bibleverseposter.ui.screens.editor.autodesign.AutoDesignRenderBatchVerification
import com.catholicstudio.bibleverseposter.ui.screens.editor.autodesign.AutoDesignRenderVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
class AutoDesignRenderVerifierAndOverlayTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `actual compose renderer verifies all 5 variations cleanly across aspect ratios long verses unicode and missing optional fields`() {
        val engine = LocalAutoDesignLayoutEngine()
        val scenarios = listOf(
            "short_4_5" to (PosterDraft(
                id = "s1",
                verseText = "The Lord is my shepherd; there is nothing I shall want.",
                reference = "Psalm 23:1",
                reflection = "",
                signature = ""
            ) to AspectRatioPreset.RATIO_4_5),
            "long_unicode_1_1" to (PosterDraft(
                id = "s2",
                verseText = "“For God so loved the world,\nthat He gave His only Son, so that everyone who believes in Him might not perish\nbut might have eternal life.” — ñ & 信望愛",
                reference = "John 3:16",
                reflection = "Daily Gospel Meditation",
                signature = "@st.jude.parish"
            ) to AspectRatioPreset.RATIO_1_1),
            "landscape_16_9" to (PosterDraft(
                id = "s3",
                verseText = "Peace I leave with you; my peace I give to you.",
                reference = "John 14:27",
                reflection = "Pray without ceasing",
                signature = "Amen"
            ) to AspectRatioPreset.RATIO_16_9),
            "portrait_9_16" to (PosterDraft(
                id = "s4",
                verseText = "I can do all things through Christ who strengthens me.",
                reference = "Philippians 4:13",
                reflection = "Morning Offering",
                signature = ""
            ) to AspectRatioPreset.RATIO_9_16),
            "custom_3_4" to (PosterDraft(
                id = "s5",
                verseText = "Be still and know that I am God!",
                reference = "Psalm 46:10",
                reflection = "Contemplative prayer",
                signature = "St. Teresa"
            ) to AspectRatioPreset.CUSTOM)
        )

        val bg = PosterBackgroundItem.BuiltIn(BuiltInBackgroundCatalog.all.first())
        val verifications = mutableListOf<Pair<String, AutoDesignRenderBatchVerification>>()

        composeTestRule.setContent {
            val textMeasurer = rememberTextMeasurer()
            val density = LocalDensity.current.density
            if (verifications.isEmpty()) {
                scenarios.forEach { (label, pair) ->
                    val (draft, ratio) = pair
                    val baseState = PosterLayoutPresetDefinitions.classicCatholic().copy(
                        aspectRatio = ratio,
                        customAspectWidth = 3f,
                        customAspectHeight = 4f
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
                    verifications.add(label to verified)
                }
            }
        }
        composeTestRule.waitForIdle()

        assertEquals(scenarios.size, verifications.size)
        verifications.forEach { (label, batch) ->
            assertFalse("Fatal failure for $label: ${batch.fatalFailureMessage}", batch.hasFatalFailure)
            assertEquals(
                "Expected all 5 candidates render-safe for $label (unavailable: ${batch.candidates.filter { !it.isAvailable }.map { it.variationType to it.unavailableReason }})",
                5,
                batch.availableCount
            )
            assertEquals(0, batch.unavailableCount)
        }
    }

    @Test
    fun `render verifier detects overlap and corner interference and UI displays loading partial and failure states honestly`() {
        val engine = LocalAutoDesignLayoutEngine()
        val draft = PosterDraft(
            id = "verify-defect",
            verseText = "Rejoice always. Pray without ceasing.",
            reference = "1 Thessalonians 5:16-17",
            reflection = "Joy in Christ",
            signature = "@parish"
        )
        val bg = PosterBackgroundItem.BuiltIn(BuiltInBackgroundCatalog.all.first())
        val baseSuccess = engine.generateVariations(
            AutoDesignRequest(
                draft = draft,
                baseEditorState = PosterLayoutPresetDefinitions.classicCatholic(),
                backgroundItem = bg
            )
        ) as AutoDesignGenerationResult.Success

        val tamperedList = baseSuccess.variations.map { variation ->
            when (variation.variationType) {
                AutoDesignVariationType.MINIMALIST -> {
                    val badRef = variation.editorState.referenceBlock.copy(
                        centerYFraction = variation.editorState.verseBlock.centerYFraction
                    )
                    variation.copy(
                        editorState = variation.editorState.copy(referenceBlock = badRef)
                    )
                }
                AutoDesignVariationType.ELEGANT_FLORAL -> {
                    val cornerCollisionVerse = variation.editorState.verseBlock.copy(
                        centerXFraction = 0.25f,
                        centerYFraction = 0.08f,
                        widthFraction = 0.44f
                    )
                    variation.copy(
                        editorState = variation.editorState.copy(verseBlock = cornerCollisionVerse)
                    )
                }
                else -> variation
            }
        }
        val tamperedPartialResult = AutoDesignGenerationResult.PartialSuccess(
            variations = tamperedList.filter { it.variationType != AutoDesignVariationType.EDITORIAL },
            failures = listOf(
                AutoDesignCandidateOutcome.Failed(
                    variationType = AutoDesignVariationType.EDITORIAL,
                    reason = "Simulated editorial overflow",
                    failureCode = AutoDesignFailureCode.CONTENT_OVERFLOW
                )
            )
        )

        var previewState by mutableStateOf(
            AutoDesignPreviewUiState(
                isVisible = true,
                isGenerating = true
            )
        )
        var retryClicks = 0
        var dismissClicks = 0

        composeTestRule.setContent {
            BibleVersePosterTheme {
                AutoDesignPreviewOverlay(
                    previewState = previewState,
                    draft = draft,
                    backgroundItem = bg,
                    currentEditorState = PosterLayoutPresetDefinitions.classicCatholic(),
                    stockReloadTrigger = 0,
                    onSelectVariation = { type ->
                        previewState = previewState.copy(selectedVariationType = type)
                    },
                    onRetryGeneration = { retryClicks++ },
                    onDismiss = { dismissClicks++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Loading state visible first
        composeTestRule.onNodeWithTag("auto_design_loading_indicator").assertIsDisplayed()

        // 2. Partial-success state with render-verifier rejections -> 2 valid (Classic, Cinematic), 3 unavailable
        composeTestRule.runOnIdle {
            previewState = AutoDesignPreviewUiState(
                isVisible = true,
                isGenerating = false,
                generationResult = tamperedPartialResult,
                selectedVariationType = AutoDesignVariationType.CLASSIC_CATHOLIC
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("auto_design_partial_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText(
            "2 of 5 variations render cleanly (3 unavailable to avoid clipping or overlap)."
        ).assertIsDisplayed()

        composeTestRule.onNodeWithTag("auto_design_list")
            .performScrollToNode(hasTestTag("auto_design_card_classic_catholic"))
        composeTestRule.onNodeWithTag("auto_design_card_classic_catholic")
            .assert(hasText("Selected"))
        assertEquals(
            1,
            composeTestRule.onAllNodesWithTag("auto_design_selected_badge", useUnmergedTree = true)
                .fetchSemanticsNodes().size
        )

        listOf(
            "auto_design_card_minimalist",
            "auto_design_card_editorial",
            "auto_design_card_elegant_floral"
        ).forEach { cardTag ->
            composeTestRule.onNodeWithTag("auto_design_list")
                .performScrollToNode(hasTestTag(cardTag))
            composeTestRule.onNodeWithTag(cardTag).assert(hasText("Unavailable"))
        }

        composeTestRule.onNodeWithTag("auto_design_list")
            .performScrollToNode(hasTestTag("auto_design_card_cinematic_heavenly"))
        composeTestRule.onNodeWithTag("auto_design_card_cinematic_heavenly").performClick()
        composeTestRule.waitForIdle()
        assertEquals(AutoDesignVariationType.CINEMATIC_HEAVENLY, previewState.selectedVariationType)

        // 3. Complete failure state -> Retry & Cancel actions work
        composeTestRule.runOnIdle {
            previewState = AutoDesignPreviewUiState(
                isVisible = true,
                isGenerating = false,
                generationResult = AutoDesignGenerationResult.Failure(
                    reason = "No variation fits safely.",
                    failureCode = AutoDesignFailureCode.CONTENT_OVERFLOW
                ),
                errorMessage = "No variation fits safely."
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("auto_design_failure_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auto_design_failure_retry_button").performClick()
        composeTestRule.onNodeWithTag("auto_design_cancel_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, retryClicks)
        assertEquals(1, dismissClicks)
    }
}
