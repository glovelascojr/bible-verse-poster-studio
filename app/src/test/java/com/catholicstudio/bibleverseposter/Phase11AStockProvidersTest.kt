package com.catholicstudio.bibleverseposter

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.core.di.AppContainer
import com.catholicstudio.bibleverseposter.core.theme.BibleVersePosterTheme
import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.data.local.datastore.StudioPreferencesDataStore
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.db.PosterDraftEntity
import com.catholicstudio.bibleverseposter.data.remote.stock.StockBackgroundProviderRegistry
import com.catholicstudio.bibleverseposter.data.remote.stock.config.InMemoryStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.config.PreferencesAwareStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.config.StockBackendProxyResolver
import com.catholicstudio.bibleverseposter.data.remote.stock.config.StockProxyEndpointConfig
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResponse
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockNetworkConfig
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.OpenverseProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PixabayProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.UnsplashProvider
import com.catholicstudio.bibleverseposter.data.repository.LocalPreferencesRepository
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignGenerationResult
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignRequest
import com.catholicstudio.bibleverseposter.domain.autodesign.LocalAutoDesignLayoutEngine
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageAttribution
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.domain.stock.OpenverseCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.RedactedCredential
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig
import com.catholicstudio.bibleverseposter.domain.stock.StockSearchResult
import com.catholicstudio.bibleverseposter.ui.screens.editor.PosterEditorViewModel
import com.catholicstudio.bibleverseposter.ui.screens.settings.SettingsScreen
import com.catholicstudio.bibleverseposter.ui.screens.settings.SettingsViewModel
import com.catholicstudio.bibleverseposter.ui.screens.stock.StockBrowserViewModel
import com.catholicstudio.bibleverseposter.ui.screens.stock.StockImagePreviewSheet
import com.catholicstudio.bibleverseposter.ui.screens.stock.rememberEphemeralStockImageLoader
import com.example.BuildConfig
import com.example.R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
class Phase11AStockProvidersTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() = Unit

    @Test
    fun `registry exposes strictly Pixabay Unsplash and Openverse with zero Pexels or Wikimedia`() = runBlocking {
        assertEquals(
            listOf(StockImageProvider.PIXABAY, StockImageProvider.UNSPLASH, StockImageProvider.OPENVERSE),
            StockImageProvider.entries
        )

        val container = AppContainer(context)
        val registered = container.stockBackgroundProviderRegistry.allProviders().map { it.provider }
        assertEquals(
            listOf(StockImageProvider.PIXABAY, StockImageProvider.UNSPLASH, StockImageProvider.OPENVERSE),
            registered
        )

        // Default production state: Pixabay & Unsplash NotConfigured, Openverse Available anonymously
        assertTrue(container.stockProviderConfigProvider.getConfig(StockImageProvider.PIXABAY).authMode is StockProviderAuthMode.Unconfigured)
        assertTrue(container.stockProviderConfigProvider.getConfig(StockImageProvider.UNSPLASH).authMode is StockProviderAuthMode.Unconfigured)
        assertEquals(
            StockProviderAuthMode.PublicAnonymous,
            container.stockProviderConfigProvider.getConfig(StockImageProvider.OPENVERSE).authMode
        )
        assertTrue(container.stockProviderConfigProvider.getConfig(StockImageProvider.OPENVERSE).enabled)
    }

    @Test
    fun `pixabay honors rate limit reset headers invalid key mapping and 400 api key error cleanly`() = runBlocking {
        var nowSec = 1_700_000_000L
        var mode = "RATE_HEADERS"
        val httpClient = object : StockHttpClient {
            override val config = StockNetworkConfig()
            override suspend fun execute(request: StockHttpRequest): StockHttpResult {
                assertEquals("https://pixabay.com/api/", request.url)
                return when (mode) {
                    "RATE_HEADERS" -> StockHttpResult.Success(
                        StockHttpResponse(
                            statusCode = 200,
                            body = """{"total":1,"totalHits":1,"hits":[{"id":1,"pageURL":"https://pixabay.com/photos/a-1/","previewURL":"https://cdn.pixabay.com/photo/a_150.jpg","webformatURL":"https://pixabay.com/get/a_640.jpg","imageWidth":1200,"imageHeight":1800,"user":"Anna"}]}""",
                            headers = mapOf(
                                "X-RateLimit-Remaining" to "0",
                                "X-RateLimit-Reset" to "45"
                            )
                        )
                    )
                    "INVALID_KEY" -> StockHttpResult.Failure(
                        StockHttpError.ClientError(400, "Invalid or missing key", "Invalid or missing key")
                    )
                    else -> StockHttpResult.Failure(StockHttpError.NetworkFailure("Offline"))
                }
            }
        }
        val configProvider = InMemoryStockProviderConfigProvider(
            mapOf(
                StockImageProvider.PIXABAY to StockProviderRuntimeConfig(
                    provider = StockImageProvider.PIXABAY,
                    enabled = true,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(RedactedCredential.fromRaw("dummy-pixabay-key"))
                )
            )
        )
        val pixabay = PixabayProvider(
            configProvider = configProvider,
            httpClient = httpClient,
            clockEpochSeconds = { nowSec }
        )

        val firstSuccess = pixabay.search(StockImageSearchRequest(query = "cross", page = 1, perPage = 10))
        assertTrue(firstSuccess is StockSearchResult.Success)

        // X-RateLimit-Remaining == 0 transitions provider into cooldown until reset window elapses
        val limitedStatus = pixabay.getStatus()
        assertTrue(limitedStatus is StockProviderStatus.RateLimited)
        assertEquals(45L, (limitedStatus as StockProviderStatus.RateLimited).retryAfterSeconds)

        nowSec += 50L
        assertEquals(StockProviderStatus.Available, pixabay.getStatus())

        mode = "INVALID_KEY"
        val badKeyResult = pixabay.search(StockImageSearchRequest(query = "chapel", page = 1, perPage = 10))
        assertTrue(badKeyResult is StockSearchResult.NotConfigured)
    }

    private fun inMemoryPrefsRepo(): Pair<
        kotlinx.coroutines.flow.MutableStateFlow<com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences>,
        com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
    > {
        val prefsFlow = kotlinx.coroutines.flow.MutableStateFlow(
            com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences()
        )
        val repo = object : com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository {
            override fun observePreferences() = prefsFlow
            override suspend fun setThemeMode(themeMode: com.catholicstudio.bibleverseposter.domain.model.AppThemeMode) {
                prefsFlow.value = prefsFlow.value.copy(themeMode = themeMode)
            }
            override suspend fun setDefaultAspectRatio(aspectRatio: com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset) {
                prefsFlow.value = prefsFlow.value.copy(defaultAspectRatio = aspectRatio)
            }
            override suspend fun setDefaultLanguage(language: String) {
                prefsFlow.value = prefsFlow.value.copy(defaultLanguage = language)
            }
            override suspend fun setStockProviderEnabled(provider: StockImageProvider, enabled: Boolean) {
                prefsFlow.value = when (provider) {
                    StockImageProvider.PIXABAY -> prefsFlow.value.copy(pixabayEnabled = enabled)
                    StockImageProvider.UNSPLASH -> prefsFlow.value.copy(unsplashEnabled = enabled)
                    StockImageProvider.OPENVERSE -> prefsFlow.value.copy(openverseEnabled = enabled)
                }
            }
        }
        return prefsFlow to repo
    }

    @Test
    fun `settings UI prevents enabling unconfigured providers and toggles openverse independently`() {
        val (prefsFlow, prefsRepo) = inMemoryPrefsRepo()
        val unconfiguredConfig = PreferencesAwareStockProviderConfigProvider(prefsRepo)
        val settingsVm = SettingsViewModel(prefsRepo, unconfiguredConfig)

        composeTestRule.setContent {
            BibleVersePosterTheme {
                val state by settingsVm.uiState.collectAsStateWithLifecycle()
                SettingsScreen(
                    uiState = state,
                    onThemeModeSelected = settingsVm::onThemeModeSelected,
                    onDefaultLanguageSelected = settingsVm::onDefaultLanguageSelected,
                    onDefaultAspectRatioSelected = settingsVm::onDefaultAspectRatioSelected,
                    onStockProviderToggled = settingsVm::onStockProviderToggled
                )
            }
        }

        composeTestRule.waitUntil(5_000L) {
            settingsVm.uiState.value.stockProviders.size == 3
        }

        // Pixabay & Unsplash are locked/disabled until configured; Openverse starts enabled
        composeTestRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_stock_switch_pixabay"))
        composeTestRule.onNodeWithTag("settings_stock_switch_pixabay")
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .assertIsOff()

        composeTestRule.onNodeWithTag("settings_stock_switch_unsplash")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .assertIsOff()

        composeTestRule.onNodeWithTag("settings_stock_switch_openverse")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertIsOn()

        // Programmatic attempt to enable unconfigured Pixabay/Unsplash is ignored safely
        settingsVm.onStockProviderToggled(StockImageProvider.PIXABAY, true)
        settingsVm.onStockProviderToggled(StockImageProvider.UNSPLASH, true)
        composeTestRule.waitForIdle()
        assertFalse(prefsFlow.value.pixabayEnabled)
        assertFalse(prefsFlow.value.unsplashEnabled)

        // Toggling Openverse off updates preferences independently without touching Pixabay or Unsplash
        composeTestRule.onNodeWithTag("settings_stock_switch_openverse").performClick()
        composeTestRule.waitUntil(5_000L) {
            !settingsVm.uiState.value.stockProviders
                .first { it.provider == StockImageProvider.OPENVERSE }.isEnabled
        }
        assertFalse(prefsFlow.value.openverseEnabled)
        assertFalse(prefsFlow.value.pixabayEnabled)
        assertFalse(prefsFlow.value.unsplashEnabled)
    }

    @Test
    fun `settings UI allows independent toggles when proxy endpoints exist and never leaks credentials`() {
        val (prefsFlow, prefsRepo) = inMemoryPrefsRepo()
        val secretProxyToken = "SECRET_PROXY_BEARER_DO_NOT_DISPLAY"
        val configuredProxyConfig = PreferencesAwareStockProviderConfigProvider(
            preferencesRepository = prefsRepo,
            proxyResolver = object : StockBackendProxyResolver {
                override fun resolveProxyConfig(provider: StockImageProvider): StockProxyEndpointConfig? {
                    return StockProxyEndpointConfig(
                        proxyBaseUrl = "https://proxy.example.org/${provider.id}",
                        clientToken = RedactedCredential.fromRaw(secretProxyToken)
                    )
                }
            }
        )
        val configuredVm = SettingsViewModel(prefsRepo, configuredProxyConfig)

        composeTestRule.setContent {
            BibleVersePosterTheme {
                val state by configuredVm.uiState.collectAsStateWithLifecycle()
                SettingsScreen(
                    uiState = state,
                    onThemeModeSelected = configuredVm::onThemeModeSelected,
                    onDefaultLanguageSelected = configuredVm::onDefaultLanguageSelected,
                    onDefaultAspectRatioSelected = configuredVm::onDefaultAspectRatioSelected,
                    onStockProviderToggled = configuredVm::onStockProviderToggled
                )
            }
        }

        composeTestRule.waitUntil(5_000L) {
            configuredVm.uiState.value.stockProviders
                .firstOrNull { it.provider == StockImageProvider.PIXABAY }?.canToggle == true
        }

        composeTestRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_stock_switch_pixabay"))
        composeTestRule.onNodeWithTag("settings_stock_switch_pixabay")
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertIsOff()
            .performClick()

        composeTestRule.waitUntil(5_000L) {
            configuredVm.uiState.value.stockProviders
                .firstOrNull { it.provider == StockImageProvider.PIXABAY }?.isEnabled == true
        }
        assertTrue(prefsFlow.value.pixabayEnabled)
        assertFalse(prefsFlow.value.unsplashEnabled)
        assertTrue(prefsFlow.value.openverseEnabled)
        assertEquals(0, composeTestRule.onAllNodesWithText(secretProxyToken, substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `studioPreferencesDataStore persists independent stock provider toggles safely`() = runBlocking {
        val realPrefsRepo = LocalPreferencesRepository(StudioPreferencesDataStore(context))
        try {
            realPrefsRepo.setStockProviderEnabled(StockImageProvider.OPENVERSE, false)
            assertFalse(realPrefsRepo.observePreferences().first().openverseEnabled)
            realPrefsRepo.setStockProviderEnabled(StockImageProvider.PIXABAY, true)
            assertTrue(realPrefsRepo.observePreferences().first().pixabayEnabled)
            assertFalse(realPrefsRepo.observePreferences().first().unsplashEnabled)
        } finally {
            realPrefsRepo.setStockProviderEnabled(StockImageProvider.PIXABAY, false)
            realPrefsRepo.setStockProviderEnabled(StockImageProvider.UNSPLASH, false)
            realPrefsRepo.setStockProviderEnabled(StockImageProvider.OPENVERSE, true)
        }
    }

    @Test
    fun `openverse preview sheet shows attribution creator source license links and blocks restricted licenses`() {
        val ccByImage = StockImage.createValidated(
            provider = StockImageProvider.OPENVERSE,
            providerImageId = "ov-preview-1",
            title = "Quiet Chapel",
            previewUrl = "https://cdn.example.org/openverse/chapel_thumb.jpg",
            regularUrl = "https://cdn.example.org/openverse/chapel_full.jpg",
            downloadUrl = "https://cdn.example.org/openverse/chapel_full.jpg",
            sourcePageUrl = "https://openverse.org/image/ov-preview-1",
            widthPx = 1200,
            heightPx = 1600,
            dominantColorHex = "#334455",
            tags = listOf("chapel"),
            attribution = StockImageAttribution.createSafe(
                provider = StockImageProvider.OPENVERSE,
                photographerName = "Claire",
                photographerProfileUrl = "https://commons.example.org/@claire",
                sourcePageUrl = "https://openverse.org/image/ov-preview-1"
            ).let { base ->
                base.copy(
                    requiredCreditText = OpenverseCompliancePolicy.formatAttributionWithLicense(base, "CC BY 4.0")
                )
            },
            licenseInfo = OpenverseCompliancePolicy.resolveLicenseInfo("by", "4.0", null)
        ).getOrThrow()

        val ndImage = ccByImage.copy(
            providerImageId = "ov-preview-nd",
            licenseInfo = OpenverseCompliancePolicy.resolveLicenseInfo("by-nd", "4.0", null)
        )
        val unspecifiedImage = ccByImage.copy(
            providerImageId = "ov-preview-unknown",
            licenseInfo = OpenverseCompliancePolicy.resolveLicenseInfo(null, null, null)
        )

        val current = androidx.compose.runtime.mutableStateOf(ccByImage)
        composeTestRule.setContent {
            BibleVersePosterTheme {
                val loader = rememberEphemeralStockImageLoader()
                StockImagePreviewSheet(
                    image = current.value,
                    imageLoader = loader,
                    onDismiss = {},
                    onContinueToUseBackground = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Image by Claire (CC BY 4.0) via Openverse")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("stock_preview_profile_link")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("stock_preview_source_link")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("stock_preview_license_link")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("stock_preview_continue_button")
            .performScrollTo()
            .assertIsEnabled()

        // Switching to CC BY-ND disables Continue & shows restriction banner
        current.value = ndImage
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stock_preview_policy_restriction_notice")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("stock_preview_continue_button")
            .performScrollTo()
            .assertIsNotEnabled()

        // Switching to unspecified license also disables Continue & shows restriction banner
        current.value = unspecifiedImage
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stock_preview_policy_restriction_notice")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("stock_preview_continue_button")
            .performScrollTo()
            .assertIsNotEnabled()
    }

    @Test
    fun `offline mode degrades gracefully and core studio guarantees and EN TL strings remain intact`() = runBlocking {
        assertEquals("com.catholicstudio.bibleverseposter", BuildConfig.APPLICATION_ID)
        assertEquals(36, BuiltInBackgroundCatalog.all.size)

        val db = Room.inMemoryDatabaseBuilder(context, PosterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(5, db.openHelper.readableDatabase.version)
            val exactVerse = "  “The Lord bless you and keep you.”\n— Numbers 6:24 ñ  "
            db.posterDraftDao().upsertDraft(
                PosterDraftEntity(
                    id = "offline-safe-draft",
                    verseText = exactVerse,
                    reference = "Numbers 6:24",
                    language = "English",
                    reflection = "",
                    signature = "",
                    createdAtEpochMs = 1L,
                    updatedAtEpochMs = 2L,
                    isActive = true,
                    selectedBackgroundId = BuiltInBackgroundCatalog.all.first().id,
                    selectedBackgroundType = "BUILT_IN",
                    editorStateJson = ""
                )
            )
            assertEquals(exactVerse, db.posterDraftDao().getActiveDraft()?.verseText)

            // Offline stock browser search handles network outage cleanly without crashing
            val offlineClient = object : StockHttpClient {
                override val config = StockNetworkConfig()
                override suspend fun execute(request: StockHttpRequest): StockHttpResult {
                    return StockHttpResult.Failure(StockHttpError.NetworkFailure("No internet connection"))
                }
            }
            val openverseConfig = InMemoryStockProviderConfigProvider(
                mapOf(
                    StockImageProvider.OPENVERSE to StockProviderRuntimeConfig(
                        provider = StockImageProvider.OPENVERSE,
                        enabled = true,
                        authMode = StockProviderAuthMode.PublicAnonymous
                    )
                )
            )
            val registry = StockBackgroundProviderRegistry(
                listOf(
                    PixabayProvider(openverseConfig, offlineClient),
                    UnsplashProvider(openverseConfig, offlineClient),
                    OpenverseProvider(openverseConfig, offlineClient)
                )
            )
            val browserVm = StockBrowserViewModel(registry)
            browserVm.onQueryInputChanged("peace")
            browserVm.onSubmitSearch()
            // Ensure error surface handles failure safely without crashing offline app
            kotlinx.coroutines.delay(50L)
            assertFalse(browserVm.uiState.value.items.any())

            // Five deterministic Auto-Design variations & max 25 undo snapshots remain preserved
            val autoResult = LocalAutoDesignLayoutEngine().generateVariations(
                AutoDesignRequest(
                    draft = PosterDraft(
                        verseText = exactVerse,
                        reference = "Numbers 6:24",
                        reflection = "",
                        signature = "",
                        editorState = com.catholicstudio.bibleverseposter.domain.model.PosterEditorState(
                            aspectRatio = com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset.RATIO_4_5
                        )
                    )
                )
            )
            assertTrue(autoResult is AutoDesignGenerationResult.Success)
            assertEquals(5, autoResult.validVariationsOrEmpty().size)
            assertEquals(25, com.catholicstudio.bibleverseposter.ui.screens.editor.EditorHistoryManager.MAX_HISTORY_ENTRIES)

            // New Phase 11A EN & TL strings are localized and formatted cleanly
            val tlConfig = Configuration(context.resources.configuration).apply {
                setLocale(Locale.forLanguageTag("tl"))
            }
            val tlContext = context.createConfigurationContext(tlConfig)
            listOf(
                R.string.settings_stock_title,
                R.string.settings_stock_desc_openverse,
                R.string.stock_preview_open_license,
                R.string.stock_preview_openverse_restricted_notice
            ).forEach { resId ->
                val en = context.getString(resId)
                val tl = tlContext.getString(resId)
                assertTrue(en.isNotBlank())
                assertTrue(tl.isNotBlank())
                assertFalse("Expected distinct Tagalog translation for $resId", en == tl)
            }
        } finally {
            db.close()
        }
    }
}
