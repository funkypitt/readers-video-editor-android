package com.freedomfighter.readersvideoeditor.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.freedomfighter.readersvideoeditor.MainActivity
import com.freedomfighter.readersvideoeditor.R

/** The first screen: open a file, pick up a project where it was left. */
@Composable
fun HomeScreen(activity: MainActivity) {
    Page {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
            ScreenTitle(stringResource(R.string.app_name), onBack = null)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                TextRow(stringResource(R.string.open_file), onClick = { })
            }
        }
    }
}
