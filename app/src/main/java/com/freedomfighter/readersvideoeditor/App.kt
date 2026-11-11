package com.freedomfighter.readersvideoeditor

import android.app.Application
import com.freedomfighter.readersvideoeditor.data.Exports
import com.freedomfighter.readersvideoeditor.data.Prefs

class App : Application() {
    // lazy: the service can run before Application.onCreate is done
    val prefs: Prefs by lazy { Prefs(this) }

    override fun onCreate() {
        super.onCreate(); prefs
        Exports.cleanUp(this)
    }
}
