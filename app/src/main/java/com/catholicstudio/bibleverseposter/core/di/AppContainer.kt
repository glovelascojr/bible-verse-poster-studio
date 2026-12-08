package com.catholicstudio.bibleverseposter.core.di

import android.content.Context
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import com.catholicstudio.bibleverseposter.data.local.datastore.StudioPreferencesDataStore
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.export.PosterExportRenderer
import com.catholicstudio.bibleverseposter.data.local.export.PosterShareHelper
import com.catholicstudio.bibleverseposter.data.local.export.PosterStorageManager
import com.catholicstudio.bibleverseposter.data.remote.stock.StockBackgroundProviderRegistry
import com.catholicstudio.bibleverseposter.data.remote.stock.config.DefaultDisabledStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.network.OkHttpStockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PexelsProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PixabayProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.UnsplashProvider
import com.catholicstudio.bibleverseposter.data.repository.LocalBackgroundRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalDraftRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalPosterRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalPreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.DraftRepository
import com.catholicstudio.bibleverseposter.domain.repository.PosterRepository
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderConfigProvider
import com.catholicstudio.bibleverseposter.domain.stock.StockSelectionHandoffStore

class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    private val database: PosterDatabase by lazy {
        PosterDatabase.create(appContext)
    }

    private val preferencesDataStore: StudioPreferencesDataStore by lazy {
        StudioPreferencesDataStore(appContext)
    }

    private val backgroundStorageManager: ImportedBackgroundStorageManager by lazy {
        ImportedBackgroundStorageManager(appContext)
    }

    val posterExportRenderer: PosterExportRenderer by lazy {
        PosterExportRenderer(appContext)
    }

    val posterStorageManager: PosterStorageManager by lazy {
        PosterStorageManager(appContext, posterExportRenderer)
    }

    val posterShareHelper: PosterShareHelper by lazy {
        PosterShareHelper(appContext)
    }

    val backgroundRepository: BackgroundRepository by lazy {
        LocalBackgroundRepository(
            importedBackgroundDao = database.importedBackgroundDao(),
            posterDraftDao = database.posterDraftDao(),
            posterDao = database.posterDao(),
            storageManager = backgroundStorageManager
        )
    }

    val posterRepository: PosterRepository by lazy {
        LocalPosterRepository(
            posterDao = database.posterDao(),
            backgroundRepository = backgroundRepository,
            storageManager = posterStorageManager
        )
    }

    val draftRepository: DraftRepository by lazy {
        LocalDraftRepository(database.posterDraftDao())
    }

    val preferencesRepository: PreferencesRepository by lazy {
        LocalPreferencesRepository(preferencesDataStore)
    }

    val stockProviderConfigProvider: StockProviderConfigProvider by lazy {
        DefaultDisabledStockProviderConfigProvider()
    }

    val stockHttpClient: StockHttpClient by lazy {
        OkHttpStockHttpClient()
    }

    val stockBackgroundProviderRegistry: StockBackgroundProviderRegistry by lazy {
        StockBackgroundProviderRegistry(
            providers = listOf(
                PixabayProvider(stockProviderConfigProvider, stockHttpClient),
                PexelsProvider(stockProviderConfigProvider, stockHttpClient),
                UnsplashProvider(stockProviderConfigProvider, stockHttpClient)
            )
        )
    }

    val stockSelectionHandoffStore: StockSelectionHandoffStore by lazy {
        StockSelectionHandoffStore()
    }
}
