package com.freedomfighter.readersvideoeditor.net

import androidx.compose.runtime.Composable

/** Nothing to show: this build fetches nothing from an address. */
object RemoteUi {
    @Composable
    fun AddressRow(onFetch: (String) -> Unit) = Unit

    @Composable
    fun SettingsRows() = Unit

    @Composable
    fun skipLabel(category: String): String = ""

    fun fetchError(context: android.content.Context, detail: String): String = detail
}
