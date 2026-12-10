package com.catholicstudio.bibleverseposter

import android.app.Application
import com.catholicstudio.bibleverseposter.core.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BibleVersePosterApplication : Application() {
    lateinit var appContainer: AppContainer
        private set

    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        appContainer = AppContainer(this)
        if (appContainer.backupRepository.hasPendingRestoreJournal()) {
            startupScope.launch {
                runCatching {
                    appContainer.backupRepository.recoverPendingRestoreIfNeeded()
                }
            }
        }
    }
}
