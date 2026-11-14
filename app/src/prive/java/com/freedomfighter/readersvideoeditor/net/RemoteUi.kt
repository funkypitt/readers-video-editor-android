package com.freedomfighter.readersvideoeditor.net

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.freedomfighter.readersvideoeditor.R
import com.freedomfighter.readersvideoeditor.ui.ReaderTextField
import com.freedomfighter.readersvideoeditor.ui.Seg
import com.freedomfighter.readersvideoeditor.ui.rowPadH

/** The words of the private build: the public one carries none of them. */
object RemoteUi {
    /** On the home screen: an address of a video on YouTube or X, and the button that fetches it. */
    @Composable
    fun AddressRow(onFetch: (String) -> Unit) {
        var text by remember { mutableStateOf("") }
        val ok = Fetcher.isAddress(text)
        Row(Modifier.fillMaxWidth().padding(start = rowPadH, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            ReaderTextField(
                text, { text = it }, Modifier.weight(1f),
                placeholder = stringResource(R.string.address_hint), imeAction = ImeAction.Go,
                onImeAction = { if (ok) { onFetch(text.trim()); text = "" } }, keyboard = KeyboardType.Uri,
            )
            Seg(stringResource(R.string.fetch), active = ok, modifier = Modifier.padding(start = 8.dp), enabled = ok) { onFetch(text.trim()); text = "" }
        }
    }

    /** In the settings: the version of the video fetcher, and a way to bring it up to date. */
    @Composable
    fun SettingsRows() {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        var version by remember { mutableStateOf("…") }
        var updating by remember { mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(updating) {
            if (updating) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { Fetcher.update(ctx) } }
                updating = false
            }
            version = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Fetcher.version(ctx) }.ifBlank { "–" }
        }
        com.freedomfighter.readersvideoeditor.ui.TextRow(
            stringResource(R.string.ytdlp_row),
            secondary = version.take(10) + " · " + stringResource(if (updating) R.string.ytdlp_updating else R.string.ytdlp_update),
            onClick = if (updating) null else ({ updating = true }),
        )
        // SponsorBlock: on by default; what it is told, said under the row.
        val prefs = (ctx.applicationContext as com.freedomfighter.readersvideoeditor.App).prefs
        val on = prefs.settings.collectAsState().value.skipLookup
        com.freedomfighter.readersvideoeditor.ui.TextRow(
            stringResource(R.string.skip_row),
            secondary = stringResource(if (on) R.string.yes else R.string.no),
            onClick = { prefs.setSkipLookup(!on) },
        )
        com.freedomfighter.readersvideoeditor.ui.Small(stringResource(R.string.skip_hint),
            Modifier.padding(horizontal = rowPadH, vertical = 4.dp), maxLines = 8)
    }

    /** What a proposed cut that came from SponsorBlock is called, by its kind. */
    @Composable
    fun skipLabel(category: String): String = stringResource(when (category) {
        "selfpromo" -> R.string.skip_selfpromo
        "interaction" -> R.string.skip_interaction
        else -> R.string.skip_sponsor
    })

    /** What went wrong, in the private build's words. */
    fun fetchError(context: android.content.Context, detail: String): String = context.getString(R.string.error_fetch, detail)
}
