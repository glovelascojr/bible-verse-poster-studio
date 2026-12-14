package com.catholicstudio.bibleverseposter.ui.navigation

import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.catholicstudio.bibleverseposter.core.di.AppContainer
import com.catholicstudio.bibleverseposter.ui.screens.create.CreatePosterScreen
import com.catholicstudio.bibleverseposter.ui.screens.create.CreatePosterViewModel
import com.catholicstudio.bibleverseposter.ui.screens.create.PosterStagePreviewScreen
import com.catholicstudio.bibleverseposter.ui.screens.create.PosterStagePreviewViewModel
import com.catholicstudio.bibleverseposter.ui.screens.editor.PosterEditorScreen
import com.catholicstudio.bibleverseposter.ui.screens.editor.PosterEditorViewModel
import com.catholicstudio.bibleverseposter.ui.screens.home.HomeScreen
import com.catholicstudio.bibleverseposter.ui.screens.home.HomeViewModel
import com.catholicstudio.bibleverseposter.ui.screens.library.MyPostersScreen
import com.catholicstudio.bibleverseposter.ui.screens.library.MyPostersViewModel
import com.catholicstudio.bibleverseposter.ui.screens.library.PosterDetailScreen
import com.catholicstudio.bibleverseposter.ui.screens.library.PosterDetailViewModel
import com.catholicstudio.bibleverseposter.ui.screens.settings.BackupRestoreViewModel
import com.catholicstudio.bibleverseposter.ui.screens.settings.SettingsScreen
import com.catholicstudio.bibleverseposter.ui.screens.settings.SettingsViewModel
import com.catholicstudio.bibleverseposter.ui.screens.stock.StockBrowserScreen
import com.catholicstudio.bibleverseposter.ui.screens.stock.StockBrowserViewModel
import com.catholicstudio.bibleverseposter.ui.screens.themes.BackgroundThemesScreen
import com.catholicstudio.bibleverseposter.ui.screens.themes.BackgroundThemesViewModel

const val ROUTE_STAGE_PREVIEW_PREFIX = "poster_stage_preview"
private const val ROUTE_STAGE_PREVIEW_PATTERN = "$ROUTE_STAGE_PREVIEW_PREFIX/{draftId}"
const val ROUTE_POSTER_EDITOR_PREFIX = "poster_editor"
private const val ROUTE_POSTER_EDITOR_DRAFT_PATTERN = "$ROUTE_POSTER_EDITOR_PREFIX/draft/{draftId}"
private const val ROUTE_POSTER_EDITOR_SAVED_PATTERN = "$ROUTE_POSTER_EDITOR_PREFIX/saved/{posterId}"
const val ROUTE_POSTER_DETAIL_PREFIX = "poster_detail"
private const val ROUTE_POSTER_DETAIL_PATTERN = "$ROUTE_POSTER_DETAIL_PREFIX/{posterId}"
private const val ROUTE_SELECT_BG_FOR_POSTER_PATTERN = "select_background_for_poster/{posterId}"
const val ROUTE_STOCK_BROWSER = "stock_background_browser"

@Composable
fun BibleVersePosterNavHost(
    navController: NavHostController,
    appContainer: AppContainer,
    modifier: Modifier = Modifier
) {
    fun navigateSingleTop(destination: StudioDestination) {
        navController.navigate(destination.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    NavHost(
        navController = navController,
        startDestination = StudioDestination.HOME.route,
        modifier = modifier,
        enterTransition = { fadeIn(animationSpec = tween(200)) },
        exitTransition = { fadeOut(animationSpec = tween(160)) }
    ) {
        composable(StudioDestination.HOME.route) {
            val homeViewModel: HomeViewModel = viewModel(
                factory = HomeViewModel.Factory(appContainer.posterRepository)
            )
            val uiState by homeViewModel.uiState.collectAsStateWithLifecycle()
            HomeScreen(
                uiState = uiState,
                onNavigateToCreate = { navigateSingleTop(StudioDestination.CREATE_POSTER) },
                onNavigateToThemes = { navigateSingleTop(StudioDestination.BACKGROUND_THEMES) },
                onNavigateToLibrary = { navigateSingleTop(StudioDestination.MY_POSTERS) },
                onPosterClick = { posterId ->
                    navController.navigate("$ROUTE_POSTER_DETAIL_PREFIX/$posterId")
                }
            )
        }

        composable(StudioDestination.CREATE_POSTER.route) {
            val createViewModel: CreatePosterViewModel = viewModel(
                factory = CreatePosterViewModel.Factory(
                    draftRepository = appContainer.draftRepository,
                    preferencesRepository = appContainer.preferencesRepository,
                    backgroundRepository = appContainer.backgroundRepository
                )
            )
            val uiState by createViewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(createViewModel) {
                createViewModel.navigateToPreviewEvents.collect { draftId ->
                    navController.navigate("$ROUTE_STAGE_PREVIEW_PREFIX/${Uri.encode(draftId)}")
                }
            }

            CreatePosterScreen(
                uiState = uiState,
                onVerseChanged = createViewModel::onVerseChanged,
                onReferenceChanged = createViewModel::onReferenceChanged,
                onLanguageSelected = createViewModel::onLanguageSelected,
                onReflectionChanged = createViewModel::onReflectionChanged,
                onSignatureChanged = createViewModel::onSignatureChanged,
                onContinueClicked = createViewModel::onContinueClicked,
                onClearRequested = createViewModel::onClearRequested,
                onConfirmClear = createViewModel::onConfirmClear,
                onDismissClearDialog = createViewModel::onDismissClearDialog,
                onNewDraftRequested = createViewModel::onStartNewDraftRequested,
                onConfirmNewDraft = createViewModel::onConfirmStartNewDraft,
                onDismissNewDraftDialog = createViewModel::onDismissNewDraftDialog,
                onDismissError = createViewModel::onDismissError,
                onChooseBackgroundClick = { navigateSingleTop(StudioDestination.BACKGROUND_THEMES) }
            )
        }

        composable(
            route = ROUTE_STAGE_PREVIEW_PATTERN,
            arguments = listOf(navArgument("draftId") { type = NavType.StringType })
        ) { backStackEntry ->
            val draftId = backStackEntry.arguments?.getString("draftId").orEmpty()
            val previewViewModel: PosterStagePreviewViewModel = viewModel(
                factory = PosterStagePreviewViewModel.Factory(
                    draftId = draftId,
                    draftRepository = appContainer.draftRepository,
                    backgroundRepository = appContainer.backgroundRepository
                )
            )
            val uiState by previewViewModel.uiState.collectAsStateWithLifecycle()
            PosterStagePreviewScreen(
                uiState = uiState,
                onBackClick = { navController.popBackStack() },
                onBrowseThemesClick = { navigateSingleTop(StudioDestination.BACKGROUND_THEMES) },
                onOpenEditorClick = { targetDraftId ->
                    navController.navigate("$ROUTE_POSTER_EDITOR_PREFIX/draft/${Uri.encode(targetDraftId)}")
                }
            )
        }

        composable(
            route = ROUTE_POSTER_EDITOR_DRAFT_PATTERN,
            arguments = listOf(navArgument("draftId") { type = NavType.StringType })
        ) { backStackEntry ->
            val draftId = backStackEntry.arguments?.getString("draftId").orEmpty()
            val editorViewModel: PosterEditorViewModel = viewModel(
                factory = PosterEditorViewModel.Factory(
                    draftId = draftId,
                    savedPosterId = null,
                    draftRepository = appContainer.draftRepository,
                    posterRepository = appContainer.posterRepository,
                    backgroundRepository = appContainer.backgroundRepository,
                    preferencesRepository = appContainer.preferencesRepository,
                    storageManager = appContainer.posterStorageManager,
                    shareHelper = appContainer.posterShareHelper,
                    stockImageProcessingService = appContainer.stockImageProcessingService,
                    autoDesignLayoutEngine = appContainer.autoDesignLayoutEngine
                )
            )
            val uiState by editorViewModel.uiState.collectAsStateWithLifecycle()
            PosterEditorScreen(
                uiState = uiState,
                shareHelper = appContainer.posterShareHelper,
                onBackClick = {
                    editorViewModel.flushSave()
                    navController.popBackStack()
                },
                onBrowseThemesClick = {
                    editorViewModel.flushSave()
                    navigateSingleTop(StudioDestination.BACKGROUND_THEMES)
                },
                onUndo = editorViewModel::undo,
                onRedo = editorViewModel::redo,
                onRequestResetPreset = editorViewModel::onRequestResetToPreset,
                onDismissResetPreset = editorViewModel::onDismissResetToPreset,
                onConfirmResetPreset = editorViewModel::confirmResetDesignToSelectedPreset,
                onRequestSaveToLibrary = editorViewModel::onRequestSaveToLibrary,
                onSavePosterTitleChanged = editorViewModel::onSavePosterTitleChanged,
                onDismissSavePosterDialog = editorViewModel::onDismissSavePosterDialog,
                onConfirmSavePoster = editorViewModel::onConfirmSavePoster,
                onDismissLibraryBanner = editorViewModel::onDismissLibraryBanner,
                onOpenSavedPosterDetail = { posterId ->
                    navController.navigate("$ROUTE_POSTER_DETAIL_PREFIX/$posterId")
                },
                onOpenExportSheet = editorViewModel::onOpenExportSheet,
                onDismissExportSheet = editorViewModel::onDismissExportSheet,
                onExportToPictures = editorViewModel::onExportToPictures,
                onExportToDocumentUri = editorViewModel::onExportToDocumentUri,
                onSharePoster = editorViewModel::onSharePoster,
                onDocumentPickerLaunched = editorViewModel::onDocumentPickerLaunched,
                onShareIntentConsumed = editorViewModel::onShareIntentConsumed,
                onReportExportError = editorViewModel::onReportExportError,
                onTabSelected = editorViewModel::onControlTabSelected,
                onBlockSelected = editorViewModel::onSelectTextBlock,
                onDragTransformStart = editorViewModel::onBeginInteractiveTransform,
                onDragBlock = editorViewModel::onDragBlock,
                onResizeBlock = editorViewModel::onResizeBlock,
                onDragTransformEnd = editorViewModel::onEndInteractiveTransform,
                onPresetSelected = editorViewModel::applyLayoutPreset,
                onFontSelected = editorViewModel::onFontFamilySelected,
                onFontSizeChanged = editorViewModel::onFontSizeChanged,
                onBoldToggled = editorViewModel::onBoldToggled,
                onItalicToggled = editorViewModel::onItalicToggled,
                onTextAlignSelected = editorViewModel::onTextAlignSelected,
                onTextColorSelected = editorViewModel::onTextColorSelected,
                onLineSpacingChanged = editorViewModel::onLineSpacingChanged,
                onLetterSpacingChanged = editorViewModel::onLetterSpacingChanged,
                onTextOpacityChanged = editorViewModel::onTextOpacityChanged,
                onBlockPositionChanged = editorViewModel::onBlockPositionChanged,
                onCenterBlockHorizontally = {
                    editorViewModel.onBlockPositionChanged(centerXFraction = 0.50f)
                },
                onTextEffectsChanged = editorViewModel::onTextEffectsChanged,
                onDecorChanged = editorViewModel::onDecorativeElementsChanged,
                onBackgroundAdjustmentsChanged = editorViewModel::onBackgroundAdjustmentsChanged,
                onAspectRatioSelected = editorViewModel::onAspectRatioSelected,
                onCustomAspectRatioChanged = editorViewModel::onCustomAspectRatioChanged,
                onResetBlockStyle = editorViewModel::resetCurrentBlockStyle,
                onResetBlockPosition = editorViewModel::resetCurrentBlockPosition,
                onResetBackgroundAdjustments = editorViewModel::resetBackgroundAdjustments,
                onToggleStockCreditVisibility = editorViewModel::onToggleStockCreditVisibility,
                onRetryLoadStockBackground = editorViewModel::onRetryLoadStockBackground,
                onOpenAutoDesignPreviews = editorViewModel::openAutoDesignPreviews,
                onSelectAutoDesignPreview = editorViewModel::selectAutoDesignPreview,
                onRetryAutoDesignPreviews = editorViewModel::retryAutoDesignPreviews,
                onDismissAutoDesignPreviews = editorViewModel::dismissAutoDesignPreviews,
                onRequestApplyAutoDesign = { isRenderSafe ->
                    editorViewModel.requestApplySelectedAutoDesign(isRenderSafe)
                },
                onDismissApplyAutoDesignConfirm = editorViewModel::dismissApplyAutoDesignConfirmation,
                onConfirmApplyAutoDesign = { isRenderSafe ->
                    editorViewModel.confirmApplySelectedAutoDesign(isRenderSafe)
                },
                onDismissAppliedAutoDesignBanner = editorViewModel::onDismissAppliedAutoDesignBanner
            )
        }

        composable(
            route = ROUTE_POSTER_EDITOR_SAVED_PATTERN,
            arguments = listOf(navArgument("posterId") { type = NavType.LongType })
        ) { backStackEntry ->
            val posterId = backStackEntry.arguments?.getLong("posterId") ?: 0L
            val editorViewModel: PosterEditorViewModel = viewModel(
                factory = PosterEditorViewModel.Factory(
                    draftId = "",
                    savedPosterId = posterId,
                    draftRepository = appContainer.draftRepository,
                    posterRepository = appContainer.posterRepository,
                    backgroundRepository = appContainer.backgroundRepository,
                    preferencesRepository = appContainer.preferencesRepository,
                    storageManager = appContainer.posterStorageManager,
                    shareHelper = appContainer.posterShareHelper,
                    stockImageProcessingService = appContainer.stockImageProcessingService,
                    autoDesignLayoutEngine = appContainer.autoDesignLayoutEngine
                )
            )
            val uiState by editorViewModel.uiState.collectAsStateWithLifecycle()
            PosterEditorScreen(
                uiState = uiState,
                shareHelper = appContainer.posterShareHelper,
                onBackClick = {
                    editorViewModel.flushSave()
                    navController.popBackStack()
                },
                onBrowseThemesClick = {
                    editorViewModel.flushSave()
                    navController.navigate("select_background_for_poster/$posterId")
                },
                onUndo = editorViewModel::undo,
                onRedo = editorViewModel::redo,
                onRequestResetPreset = editorViewModel::onRequestResetToPreset,
                onDismissResetPreset = editorViewModel::onDismissResetToPreset,
                onConfirmResetPreset = editorViewModel::confirmResetDesignToSelectedPreset,
                onRequestSaveToLibrary = editorViewModel::onRequestSaveToLibrary,
                onSavePosterTitleChanged = editorViewModel::onSavePosterTitleChanged,
                onDismissSavePosterDialog = editorViewModel::onDismissSavePosterDialog,
                onConfirmSavePoster = editorViewModel::onConfirmSavePoster,
                onDismissLibraryBanner = editorViewModel::onDismissLibraryBanner,
                onOpenSavedPosterDetail = { savedId ->
                    navController.navigate("$ROUTE_POSTER_DETAIL_PREFIX/$savedId") {
                        launchSingleTop = true
                    }
                },
                onOpenExportSheet = editorViewModel::onOpenExportSheet,
                onDismissExportSheet = editorViewModel::onDismissExportSheet,
                onExportToPictures = editorViewModel::onExportToPictures,
                onExportToDocumentUri = editorViewModel::onExportToDocumentUri,
                onSharePoster = editorViewModel::onSharePoster,
                onDocumentPickerLaunched = editorViewModel::onDocumentPickerLaunched,
                onShareIntentConsumed = editorViewModel::onShareIntentConsumed,
                onReportExportError = editorViewModel::onReportExportError,
                onTabSelected = editorViewModel::onControlTabSelected,
                onBlockSelected = editorViewModel::onSelectTextBlock,
                onDragTransformStart = editorViewModel::onBeginInteractiveTransform,
                onDragBlock = editorViewModel::onDragBlock,
                onResizeBlock = editorViewModel::onResizeBlock,
                onDragTransformEnd = editorViewModel::onEndInteractiveTransform,
                onPresetSelected = editorViewModel::applyLayoutPreset,
                onFontSelected = editorViewModel::onFontFamilySelected,
                onFontSizeChanged = editorViewModel::onFontSizeChanged,
                onBoldToggled = editorViewModel::onBoldToggled,
                onItalicToggled = editorViewModel::onItalicToggled,
                onTextAlignSelected = editorViewModel::onTextAlignSelected,
                onTextColorSelected = editorViewModel::onTextColorSelected,
                onLineSpacingChanged = editorViewModel::onLineSpacingChanged,
                onLetterSpacingChanged = editorViewModel::onLetterSpacingChanged,
                onTextOpacityChanged = editorViewModel::onTextOpacityChanged,
                onBlockPositionChanged = editorViewModel::onBlockPositionChanged,
                onCenterBlockHorizontally = {
                    editorViewModel.onBlockPositionChanged(centerXFraction = 0.50f)
                },
                onTextEffectsChanged = editorViewModel::onTextEffectsChanged,
                onDecorChanged = editorViewModel::onDecorativeElementsChanged,
                onBackgroundAdjustmentsChanged = editorViewModel::onBackgroundAdjustmentsChanged,
                onAspectRatioSelected = editorViewModel::onAspectRatioSelected,
                onCustomAspectRatioChanged = editorViewModel::onCustomAspectRatioChanged,
                onResetBlockStyle = editorViewModel::resetCurrentBlockStyle,
                onResetBlockPosition = editorViewModel::resetCurrentBlockPosition,
                onResetBackgroundAdjustments = editorViewModel::resetBackgroundAdjustments,
                onToggleStockCreditVisibility = editorViewModel::onToggleStockCreditVisibility,
                onRetryLoadStockBackground = editorViewModel::onRetryLoadStockBackground,
                onOpenAutoDesignPreviews = editorViewModel::openAutoDesignPreviews,
                onSelectAutoDesignPreview = editorViewModel::selectAutoDesignPreview,
                onRetryAutoDesignPreviews = editorViewModel::retryAutoDesignPreviews,
                onDismissAutoDesignPreviews = editorViewModel::dismissAutoDesignPreviews,
                onRequestApplyAutoDesign = { isRenderSafe ->
                    editorViewModel.requestApplySelectedAutoDesign(isRenderSafe)
                },
                onDismissApplyAutoDesignConfirm = editorViewModel::dismissApplyAutoDesignConfirmation,
                onConfirmApplyAutoDesign = { isRenderSafe ->
                    editorViewModel.confirmApplySelectedAutoDesign(isRenderSafe)
                },
                onDismissAppliedAutoDesignBanner = editorViewModel::onDismissAppliedAutoDesignBanner
            )
        }

        composable(StudioDestination.BACKGROUND_THEMES.route) {
            val themesViewModel: BackgroundThemesViewModel = viewModel(
                factory = BackgroundThemesViewModel.Factory(
                    backgroundRepository = appContainer.backgroundRepository,
                    draftRepository = appContainer.draftRepository,
                    preferencesRepository = appContainer.preferencesRepository,
                    stockImageProcessingService = appContainer.stockImageProcessingService
                )
            )
            val uiState by themesViewModel.uiState.collectAsStateWithLifecycle()
            val pendingHandoff by appContainer.stockSelectionHandoffStore
                .pendingSelection
                .collectAsStateWithLifecycle()

            LaunchedEffect(themesViewModel) {
                themesViewModel.openEditorForDraftEvents.collect { targetDraftId ->
                    navController.navigate("$ROUTE_POSTER_EDITOR_PREFIX/draft/${Uri.encode(targetDraftId)}") {
                        launchSingleTop = true
                    }
                }
            }

            BackgroundThemesScreen(
                uiState = uiState,
                onFilterSelected = themesViewModel::onFilterSelected,
                onSearchQueryChanged = themesViewModel::onSearchQueryChanged,
                onPreviewItem = themesViewModel::onPreviewItem,
                onDismissPreview = themesViewModel::onDismissPreview,
                onSelectBackground = themesViewModel::onSelectBackground,
                onImportUriSelected = themesViewModel::onImportUriSelected,
                onRequestRename = themesViewModel::onRequestRename,
                onRenameInputChanged = themesViewModel::onRenameInputChanged,
                onConfirmRename = themesViewModel::onConfirmRename,
                onDismissRename = themesViewModel::onDismissRename,
                onRequestDelete = themesViewModel::onRequestDelete,
                onConfirmDelete = themesViewModel::onConfirmDelete,
                onDismissDelete = themesViewModel::onDismissDelete,
                onDismissFeedback = themesViewModel::onDismissFeedback,
                onOpenStockBrowser = { navController.navigate(ROUTE_STOCK_BROWSER) },
                pendingStockHandoff = pendingHandoff,
                onDismissStockHandoff = appContainer.stockSelectionHandoffStore::clearPendingSelection,
                onProcessStockHandoff = themesViewModel::onProcessStockHandoff,
                onRetryStockHandoff = {
                    themesViewModel.onRetryStockHandoff(
                        appContainer.stockSelectionHandoffStore::clearPendingSelection
                    )
                },
                onCancelStockHandoff = {
                    themesViewModel.onCancelStockHandoff(
                        appContainer.stockSelectionHandoffStore::clearPendingSelection
                    )
                }
            )
        }

        composable(ROUTE_STOCK_BROWSER) {
            val stockViewModel: StockBrowserViewModel = viewModel(
                factory = StockBrowserViewModel.Factory(
                    providerRegistry = appContainer.stockBackgroundProviderRegistry,
                    handoffStore = appContainer.stockSelectionHandoffStore
                )
            )
            val uiState by stockViewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(stockViewModel) {
                stockViewModel.selectionHandoffEvents.collect {
                    navController.popBackStack()
                }
            }

            StockBrowserScreen(
                uiState = uiState,
                onBackClick = { navController.popBackStack() },
                onQueryInputChanged = stockViewModel::onQueryInputChanged,
                onSubmitSearch = stockViewModel::onSubmitSearch,
                onClearSearch = stockViewModel::onClearSearch,
                onProviderFilterSelected = stockViewModel::onProviderFilterSelected,
                onOrientationSelected = stockViewModel::onOrientationSelected,
                onSafeSearchToggled = stockViewModel::onSafeSearchToggled,
                onRefreshStatuses = stockViewModel::refreshProviderStatuses,
                onRetrySearch = stockViewModel::onRetrySearch,
                onLoadMore = stockViewModel::onLoadMore,
                onOpenPreview = stockViewModel::onOpenPreview,
                onDismissPreview = stockViewModel::onDismissPreview,
                onContinueToUseBackground = stockViewModel::onContinueToUseBackground,
                onDismissError = stockViewModel::onDismissError
            )
        }

        composable(
            route = ROUTE_SELECT_BG_FOR_POSTER_PATTERN,
            arguments = listOf(navArgument("posterId") { type = NavType.LongType })
        ) { backStackEntry ->
            val posterId = backStackEntry.arguments?.getLong("posterId") ?: 0L
            val themesViewModel: BackgroundThemesViewModel = viewModel(
                factory = BackgroundThemesViewModel.Factory(
                    backgroundRepository = appContainer.backgroundRepository,
                    draftRepository = appContainer.draftRepository,
                    preferencesRepository = appContainer.preferencesRepository,
                    savedPosterId = posterId,
                    posterRepository = appContainer.posterRepository,
                    stockImageProcessingService = appContainer.stockImageProcessingService
                )
            )
            val uiState by themesViewModel.uiState.collectAsStateWithLifecycle()
            val pendingHandoff by appContainer.stockSelectionHandoffStore
                .pendingSelection
                .collectAsStateWithLifecycle()

            LaunchedEffect(themesViewModel) {
                themesViewModel.savedPosterBackgroundAppliedEvents.collect {
                    navController.popBackStack()
                }
            }

            BackgroundThemesScreen(
                uiState = uiState,
                onFilterSelected = themesViewModel::onFilterSelected,
                onSearchQueryChanged = themesViewModel::onSearchQueryChanged,
                onPreviewItem = themesViewModel::onPreviewItem,
                onDismissPreview = themesViewModel::onDismissPreview,
                onSelectBackground = themesViewModel::onSelectBackground,
                onImportUriSelected = themesViewModel::onImportUriSelected,
                onRequestRename = themesViewModel::onRequestRename,
                onRenameInputChanged = themesViewModel::onRenameInputChanged,
                onConfirmRename = themesViewModel::onConfirmRename,
                onDismissRename = themesViewModel::onDismissRename,
                onRequestDelete = themesViewModel::onRequestDelete,
                onConfirmDelete = themesViewModel::onConfirmDelete,
                onDismissDelete = themesViewModel::onDismissDelete,
                onDismissFeedback = themesViewModel::onDismissFeedback,
                onOpenStockBrowser = { navController.navigate(ROUTE_STOCK_BROWSER) },
                pendingStockHandoff = pendingHandoff,
                onDismissStockHandoff = appContainer.stockSelectionHandoffStore::clearPendingSelection,
                onProcessStockHandoff = themesViewModel::onProcessStockHandoff,
                onRetryStockHandoff = {
                    themesViewModel.onRetryStockHandoff(
                        appContainer.stockSelectionHandoffStore::clearPendingSelection
                    )
                },
                onCancelStockHandoff = {
                    themesViewModel.onCancelStockHandoff(
                        appContainer.stockSelectionHandoffStore::clearPendingSelection
                    )
                }
            )
        }

        composable(StudioDestination.MY_POSTERS.route) {
            val libraryViewModel: MyPostersViewModel = viewModel(
                factory = MyPostersViewModel.Factory(appContainer.posterRepository)
            )
            val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()
            MyPostersScreen(
                uiState = uiState,
                onSearchQueryChanged = libraryViewModel::onSearchQueryChanged,
                onFavoritesFilterSelected = libraryViewModel::onFavoritesFilterSelected,
                onSortOptionSelected = libraryViewModel::onSortOptionSelected,
                onPosterClick = { posterId ->
                    navController.navigate("$ROUTE_POSTER_DETAIL_PREFIX/$posterId")
                },
                onEditPosterClick = { posterId ->
                    navController.navigate("$ROUTE_POSTER_EDITOR_PREFIX/saved/$posterId")
                },
                onToggleFavorite = libraryViewModel::toggleFavorite,
                onRequestRename = libraryViewModel::onRequestRename,
                onRenameInputChanged = libraryViewModel::onRenameInputChanged,
                onDismissRename = libraryViewModel::onDismissRename,
                onConfirmRename = libraryViewModel::onConfirmRename,
                onDuplicatePoster = libraryViewModel::duplicatePoster,
                onRequestDelete = libraryViewModel::onRequestDelete,
                onDismissDelete = libraryViewModel::onDismissDelete,
                onConfirmDelete = libraryViewModel::onConfirmDelete,
                onDismissFeedback = libraryViewModel::onDismissFeedback,
                onCreatePosterClick = { navigateSingleTop(StudioDestination.CREATE_POSTER) }
            )
        }

        composable(
            route = ROUTE_POSTER_DETAIL_PATTERN,
            arguments = listOf(navArgument("posterId") { type = NavType.LongType })
        ) { backStackEntry ->
            val posterId = backStackEntry.arguments?.getLong("posterId") ?: 0L
            val detailViewModel: PosterDetailViewModel = viewModel(
                factory = PosterDetailViewModel.Factory(
                    posterId = posterId,
                    posterRepository = appContainer.posterRepository,
                    backgroundRepository = appContainer.backgroundRepository,
                    storageManager = appContainer.posterStorageManager,
                    shareHelper = appContainer.posterShareHelper,
                    stockImageProcessingService = appContainer.stockImageProcessingService
                )
            )
            val uiState by detailViewModel.uiState.collectAsStateWithLifecycle()
            PosterDetailScreen(
                uiState = uiState,
                shareHelper = appContainer.posterShareHelper,
                onBackClick = { navController.popBackStack() },
                onEditClick = { targetId ->
                    navController.navigate("$ROUTE_POSTER_EDITOR_PREFIX/saved/$targetId")
                },
                onToggleFavorite = detailViewModel::toggleFavorite,
                onRequestRename = detailViewModel::onRequestRename,
                onRenameInputChanged = detailViewModel::onRenameInputChanged,
                onDismissRename = detailViewModel::onDismissRename,
                onConfirmRename = detailViewModel::onConfirmRename,
                onDuplicateClick = {
                    detailViewModel.duplicatePoster { duplicatedId ->
                        navController.navigate("$ROUTE_POSTER_DETAIL_PREFIX/$duplicatedId")
                    }
                },
                onRequestDelete = detailViewModel::onRequestDelete,
                onDismissDelete = detailViewModel::onDismissDelete,
                onConfirmDelete = {
                    detailViewModel.onConfirmDelete {
                        navController.popBackStack()
                    }
                },
                onDismissFeedback = detailViewModel::onDismissFeedback,
                onOpenExportSheet = detailViewModel::onOpenExportSheet,
                onDismissExportSheet = detailViewModel::onDismissExportSheet,
                onExportToPictures = detailViewModel::onExportToPictures,
                onExportToDocumentUri = detailViewModel::onExportToDocumentUri,
                onSharePoster = detailViewModel::onSharePoster,
                onDocumentPickerLaunched = detailViewModel::onDocumentPickerLaunched,
                onShareIntentConsumed = detailViewModel::onShareIntentConsumed,
                onReportExportError = detailViewModel::onReportExportError
            )
        }

        composable(StudioDestination.SETTINGS.route) {
            val settingsViewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(
                    preferencesRepository = appContainer.preferencesRepository,
                    stockProviderConfigProvider = appContainer.stockProviderConfigProvider
                )
            )
            val backupRestoreViewModel: BackupRestoreViewModel = viewModel(
                factory = BackupRestoreViewModel.Factory(appContainer.backupRepository)
            )
            val uiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
            val backupState by backupRestoreViewModel.uiState.collectAsStateWithLifecycle()
            val lifecycleOwner = LocalLifecycleOwner.current

            DisposableEffect(lifecycleOwner, backupRestoreViewModel, settingsViewModel) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        backupRestoreViewModel.refreshPendingRecoveryState()
                        settingsViewModel.refreshStockProviderStatuses()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            SettingsScreen(
                uiState = uiState,
                onThemeModeSelected = settingsViewModel::onThemeModeSelected,
                onDefaultLanguageSelected = settingsViewModel::onDefaultLanguageSelected,
                onDefaultAspectRatioSelected = settingsViewModel::onDefaultAspectRatioSelected,
                onStockProviderToggled = settingsViewModel::onStockProviderToggled,
                backupState = backupState,
                onCreateBackupClicked = backupRestoreViewModel::onCreateBackupClicked,
                onCreateDocumentPickerLaunched = backupRestoreViewModel::onCreateDocumentPickerLaunched,
                onExportDestinationSelected = backupRestoreViewModel::onExportDestinationSelected,
                onImportBackupClicked = backupRestoreViewModel::onImportBackupClicked,
                onOpenDocumentPickerLaunched = backupRestoreViewModel::onOpenDocumentPickerLaunched,
                onBackupArchiveSelected = backupRestoreViewModel::onBackupArchiveSelected,
                onRecoverInterruptedRestoreClicked = backupRestoreViewModel::onRecoverInterruptedRestoreClicked,
                onReportPickerUnavailable = backupRestoreViewModel::onReportPickerUnavailable,
                onDismissBackupFeedback = backupRestoreViewModel::onDismissFeedback,
                onDismissBackupPreview = backupRestoreViewModel::onDismissPreviewSheet,
                onToggleRestorePreferences = backupRestoreViewModel::onToggleRestorePreferences,
                onRequestRestoreConfirmation = backupRestoreViewModel::onRequestRestoreConfirmation,
                onDismissRestoreConfirmation = backupRestoreViewModel::onDismissRestoreConfirmation,
                onConfirmExecuteRestore = backupRestoreViewModel::onConfirmExecuteRestore
            )
        }
    }
}
