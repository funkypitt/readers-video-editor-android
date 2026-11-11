package com.freedomfighter.readersvideoeditor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.freedomfighter.readersvideoeditor.ui.HomeScreen
import com.freedomfighter.readersvideoeditor.ui.LocalColors
import com.freedomfighter.readersvideoeditor.ui.ReaderTheme

class MainActivity : ComponentActivity() {
    val app get() = application as App

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by app.prefs.settings.collectAsState()
            ReaderTheme(settings) {
                val colors = LocalColors.current
                val view = LocalView.current
                // The bars' icons follow the page: dark icons on a light theme, light on a dark one.
                LaunchedEffect(colors.isDark) {
                    WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = !colors.isDark
                        isAppearanceLightNavigationBars = !colors.isDark
                    }
                }
                HomeScreen(this)
            }
        }
    }
}
