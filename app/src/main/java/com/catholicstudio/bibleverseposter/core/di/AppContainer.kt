package com.catholicstudio.bibleverseposter.core.di

import android.content.Context
import com.catholicstudio.bibleverseposter.data.local.backup.BackupPackageExporter
import com.catholicstudio.bibleverseposter.data.local.backup.BackupPackageInspector
import com.catholicstudio.bibleverseposter.data.local.backup.BackupRestoreManager
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import com.catholicstudio.bibleverseposter.data.local.backgrounds.StockTempFileManager
import com.catholicstudio.bibleverseposter.data.local.datastore.StudioPreferencesDataStore
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.export.PosterExportRenderer
import com.catholicstudio.bibleverseposter.data.local.export.PosterShareHelper
import com.catholicstudio.bibleverseposter.data.local.export.PosterStorageManager
import com.catholicstudio.bibleverseposter.data.remote.stock.StockBackgroundProviderRegistry
import com.catholicstudio.bibleverseposter.data.remote.stock.StockImageProcessingManager
import com.catholicstudio.bibleverseposter.data.remote.stock.config.CloudflareStockBackendProxyResolver
import com.catholicstudio.bibleverseposter.data.remote.stock.config.PreferencesAwareStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.network.OkHttpStockBinaryDownloader
import com.catholicstudio.bibleverseposter.data.remote.stock.network.OkHttpStockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockBinaryDownloader
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.OpenverseProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PixabayProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.UnsplashProvider
import com.catholicstudio.bibleverseposter.data.repository.LocalBackupRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalBackgroundRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalDraftRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalPosterRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalPreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.BackupRepository
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.DraftRepository
import com.catholicstudio.bibleverseposter.domain.repository.PosterRepository
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.example.BuildConfig
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignLayoutEngine
import com.catholicstudio.bibleverseposter.domain.autodesign.LocalAutoDesignLayoutEngine
import com.catholicstudio.bibleverseposter.domain.stock.StockImageProcessingService
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderConfigProvider
import com.catholicstudio.bibleverseposter.domain.stock.StockSelectionHandoffStore
import kotlinx.coroutines.Dispatchers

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

    val stockTempFileManager: StockTempFileManager by lazy {
        StockTempFileManager(appContext)
    }

    val stockProviderConfigProvider: StockProviderConfigProvider by lazy {
        PreferencesAwareStockProviderConfigProvider(
            preferencesRepository = preferencesRepository,
            proxyResolver = CloudflareStockBackendProxyResolver()
        )
    }

    val stockHttpClient: StockHttpClient by lazy {
        OkHttpStockHttpClient()
    }

    val stockBinaryDownloader: StockBinaryDownloader by lazy {
        OkHttpStockBinaryDownloader()
    }

    val stockBackgroundProviderRegistry: StockBackgroundProviderRegistry by lazy {
        StockBackgroundProviderRegistry(
            providers = listOf(
                PixabayProvider(
                    configProvider = stockProviderConfigProvider,
                    httpClient = stockHttpClient
                ),
                UnsplashProvider(
                    configProvider = stockProviderConfigProvider,
                    httpClient = stockHttpClient
                ),
                OpenverseProvider(
                    configProvider = stockProviderConfigProvider,
                    httpClient = stockHttpClient
                )
            )
        )
    }

    val stockImageProcessingService: StockImageProcessingService by lazy {
        StockImageProcessingManager(
            providerRegistry = stockBackgroundProviderRegistry,
            binaryDownloader = stockBinaryDownloader,
            tempFileManager = stockTempFileManager
        )
    }

    val stockSelectionHandoffStore: StockSelectionHandoffStore by lazy {
        StockSelectionHandoffStore()
    }

    val posterExportRenderer: PosterExportRenderer by lazy {
        PosterExportRenderer(
            context = appContext,
            stockTempFileManager = stockTempFileManager
        )
    }

    val posterStorageManager: PosterStorageManager by lazy {
        PosterStorageManager(
            context = appContext,
            exportRenderer = posterExportRenderer,
            stockImageProcessingService = stockImageProcessingService
        )
    }

    val posterShareHelper: PosterShareHelper by lazy {
        PosterShareHelper(appContext)
    }

    val backgroundRepository: BackgroundRepository by lazy {
        LocalBackgroundRepository(
            importedBackgroundDao = database.importedBackgroundDao(),
            posterDraftDao = database.posterDraftDao(),
            posterDao = database.posterDao(),
            storageManager = backgroundStorageManager,
            ioDispatcher = Dispatchers.IO
        )
    }

    val posterRepository: PosterRepository by lazy {
        LocalPosterRepository(
            posterDao = database.posterDao(),
            backgroundRepository = backgroundRepository,
            storageManager = posterStorageManager,
            ioDispatcher = Dispatchers.IO
        )
    }

    val draftRepository: DraftRepository by lazy {
        LocalDraftRepository(
            posterDraftDao = database.posterDraftDao()
        )
    }

    val preferencesRepository: PreferencesRepository by lazy {
        LocalPreferencesRepository(preferencesDataStore)
    }

    val autoDesignLayoutEngine: AutoDesignLayoutEngine by lazy {
        LocalAutoDesignLayoutEngine()
    }

    val backupRepository: BackupRepository by lazy {
        val inspector = BackupPackageInspector(context = appContext)
        LocalBackupRepository(
            exporter = BackupPackageExporter(
                context = appContext,
                database = database,
                preferencesRepository = preferencesRepository,
                appVersionName = BuildConfig.VERSION_NAME,
                appVersionCode = BuildConfig.VERSION_CODE
            ),
            inspector = inspector,
            restoreManager = BackupRestoreManager(
                context = appContext,
                database = database,
                preferencesRepository = preferencesRepository,
                inspector = inspector
            )
        )
    }
}
