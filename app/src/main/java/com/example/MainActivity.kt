package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.catholicstudio.bibleverseposter.BibleVersePosterApplication
import com.catholicstudio.bibleverseposter.ui.BibleVersePosterApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appContainer = (application as BibleVersePosterApplication).appContainer
        setContent {
            BibleVersePosterApp(appContainer = appContainer)
        }
    }
}
