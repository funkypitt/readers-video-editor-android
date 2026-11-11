package com.freedomfighter.readersvideoeditor.net

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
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

    /** What went wrong, in the private build's words. */
    fun fetchError(context: android.content.Context, detail: String): String = context.getString(R.string.error_fetch, detail)
}
