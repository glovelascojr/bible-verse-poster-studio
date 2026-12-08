package com.catholicstudio.bibleverseposter

import android.app.Application
import com.catholicstudio.bibleverseposter.core.di.AppContainer

class BibleVersePosterApplication : Application() {
    lateinit var appContainer: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        appContainer = AppContainer(this)
    }
}
