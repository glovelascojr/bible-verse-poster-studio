package com.catholicstudio.bibleverseposter

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.catholicstudio.bibleverseposter.core.theme.BibleVersePosterTheme
import com.catholicstudio.bibleverseposter.data.remote.stock.StockBackgroundProviderRegistry
import com.catholicstudio.bibleverseposter.data.remote.stock.config.InMemoryStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResponse
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockNetworkConfig
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PexelsProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PixabayProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.UnsplashProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.stock.RedactedCredential
import com.catholicstudio.bibleverseposter.domain.stock.StockImageSelectionHandoff
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig
import com.catholicstudio.bibleverseposter.domain.stock.StockSelectionHandoffStore
import com.catholicstudio.bibleverseposter.ui.screens.stock.StockBrowserScreen
import com.catholicstudio.bibleverseposter.ui.screens.stock.StockBrowserViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StockBrowserUiRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private class FakeStockHttpClient(
        private val handler: suspend (StockHttpRequest) -> StockHttpResult
    ) : StockHttpClient {
        override val config = StockNetworkConfig()
        val capturedRequests = mutableListOf<StockHttpRequest>()

        override suspend fun execute(request: StockHttpRequest): StockHttpResult {
            capturedRequests.add(request)
            return handler(request)
        }
    }

    @Test
    fun `stock browser UI displays attribution preview without premature tracking and emits typed handoff`() {
        var shouldFailSearch = true
        val trackingCalls = mutableListOf<String>()
        val fakeClient = FakeStockHttpClient { req ->
            if (req.url.contains("/download")) {
                trackingCalls.add(req.url)
                StockHttpResult.Success(StockHttpResponse(200, """{"url":"ok"}"""))
            } else if (shouldFailSearch) {
                StockHttpResult.Failure(StockHttpError.ServerError(503, "Service unavailable"))
            } else {
                StockHttpResult.Success(
                    StockHttpResponse(
                        statusCode = 200,
                        body = """
                            {
                              "total": 2,
                              "total_pages": 1,
                              "results": [
                                {
                                  "id": "ui-photo-1",
                                  "width": 1200,
                                  "height": 1800,
                                  "color": "#4A3B2C",
                                  "alt_description": "Golden sunlight over serene olive valley",
                                  "urls": {
                                    "small": "https://images.unsplash.com/photo-ui-1?w=400",
                                    "regular": "https://images.unsplash.com/photo-ui-1?w=1080",
                                    "full": "https://images.unsplash.com/photo-ui-1?q=85"
                                  },
                                  "links": {
                                    "html": "https://unsplash.com/photos/ui-photo-1",
                                    "download_location": "https://api.unsplash.com/photos/ui-photo-1/download?ixid=uiTrack99"
                                  },
                                  "user": {
                                    "name": "Helena Moreau",
                                    "links": {
                                      "html": "https://unsplash.com/@helena_m"
                                    }
                                  }
                                }
                              ]
                            }
                        """.trimIndent()
                    )
                )
            }
        }

        val configProvider = InMemoryStockProviderConfigProvider(
            mapOf(
                StockImageProvider.PIXABAY to StockProviderRuntimeConfig(
                    provider = StockImageProvider.PIXABAY,
                    enabled = false,
                    authMode = StockProviderAuthMode.Unconfigured
                ),
                StockImageProvider.PEXELS to StockProviderRuntimeConfig(
                    provider = StockImageProvider.PEXELS,
                    enabled = false,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(RedactedCredential.fromRaw("dummy-pe"))
                ),
                StockImageProvider.UNSPLASH to StockProviderRuntimeConfig(
                    provider = StockImageProvider.UNSPLASH,
                    enabled = true,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(RedactedCredential.fromRaw("dummy-un"))
                )
            )
        )
        val registry = StockBackgroundProviderRegistry(
            listOf(
                PixabayProvider(configProvider, fakeClient),
                PexelsProvider(configProvider, fakeClient),
                UnsplashProvider(configProvider, fakeClient)
            )
        )
        val handoffStore = StockSelectionHandoffStore()
        val viewModel = StockBrowserViewModel(registry, handoffStore)
        val handoffCallbacks = mutableListOf<StockImageSelectionHandoff>()

        composeTestRule.setContent {
            BibleVersePosterTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                LaunchedEffect(viewModel) {
                    viewModel.selectionHandoffEvents.collect { handoffCallbacks.add(it) }
                }
                StockBrowserScreen(
                    uiState = uiState,
                    onBackClick = {},
                    onQueryInputChanged = viewModel::onQueryInputChanged,
                    onSubmitSearch = viewModel::onSubmitSearch,
                    onClearSearch = viewModel::onClearSearch,
                    onProviderFilterSelected = viewModel::onProviderFilterSelected,
                    onOrientationSelected = viewModel::onOrientationSelected,
                    onSafeSearchToggled = viewModel::onSafeSearchToggled,
                    onRefreshStatuses = viewModel::refreshProviderStatuses,
                    onRetrySearch = viewModel::onRetrySearch,
                    onLoadMore = viewModel::onLoadMore,
                    onOpenPreview = viewModel::onOpenPreview,
                    onDismissPreview = viewModel::onDismissPreview,
                    onContinueToUseBackground = viewModel::onContinueToUseBackground,
                    onDismissError = viewModel::onDismissError
                )
            }
        }

        composeTestRule.waitForIdle()
        // Provider statuses reflect independent states: Pixabay Not configured, Pexels Disabled, Unsplash Available
        composeTestRule.onNodeWithTag("stock_results_grid")
            .performScrollToNode(hasTestTag("stock_status_pixabay"))
        composeTestRule.onNodeWithTag("stock_status_pixabay").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stock_results_grid")
            .performScrollToNode(hasTestTag("stock_status_pexels"))
        composeTestRule.onNodeWithTag("stock_status_pexels").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stock_results_grid")
            .performScrollToNode(hasTestTag("stock_status_unsplash"))
        composeTestRule.onNodeWithTag("stock_status_unsplash").assertIsDisplayed()

        // Submit search -> hits error state first
        composeTestRule.onNodeWithTag("stock_results_grid")
            .performScrollToNode(hasTestTag("stock_search_input"))
        composeTestRule.onNodeWithTag("stock_search_input").performTextInput("olive")
        composeTestRule.onNodeWithTag("stock_search_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stock_results_grid")
            .performScrollToNode(hasTestTag("stock_retry_button"))
        composeTestRule.onNodeWithTag("stock_retry_button").assertIsDisplayed()

        // Retry succeeds -> grid displays Unsplash photo card
        shouldFailSearch = false
        composeTestRule.onNodeWithTag("stock_retry_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stock_results_grid")
            .performScrollToNode(hasTestTag("stock_image_card_unsplash:ui-photo-1"))
        composeTestRule.onNodeWithTag("stock_image_card_unsplash:ui-photo-1")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        // Preview sheet displays attribution, links, and Unsplash non-premature tracking notice
        composeTestRule.onNodeWithTag("stock_preview_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stock_preview_photographer_value")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Photo by Helena Moreau on Unsplash")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("stock_preview_profile_link")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("stock_preview_source_link")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("stock_preview_unsplash_notice")
            .performScrollTo()
            .assertIsDisplayed()
        assertTrue(trackingCalls.isEmpty())

        // Tap Continue to Use Background -> typed handoff emitted & stored cleanly
        composeTestRule.onNodeWithTag("stock_preview_continue_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue(trackingCalls.isEmpty())
        assertEquals(1, handoffCallbacks.size)
        val handoff = handoffStore.pendingSelection.value
        assertNotNull(handoff)
        assertEquals("ui-photo-1", handoff!!.stockImage.providerImageId)
        assertEquals(
            "https://api.unsplash.com/photos/ui-photo-1/download?ixid=uiTrack99",
            handoff.downloadTrackingEndpoint
        )
    }
}
