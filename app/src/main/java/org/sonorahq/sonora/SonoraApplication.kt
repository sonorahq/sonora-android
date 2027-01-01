package org.sonorahq.sonora

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.sonorahq.sonora.model.AppModel
import org.sonorahq.sonora.model.SystemMedia

/** Holds what lives as long as the process does, for the screen and the playback service alike. */
class SonoraApplication : Application() {
    init {
        // The clocks of the views wait without a dispatcher that can. This has the main thread wake them, where a thread of its own would wake it first.
        System.setProperty("kotlinx.coroutines.main.delay", "true")
    }

    /** Runs what outlives any screen, on the main thread. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var app: AppModel
        private set
    lateinit var media: SystemMedia
        private set

    override fun onCreate() {
        super.onCreate()
        app = AppModel(this, scope)
        media = SystemMedia(this, app)
    }

    /** The widgets wear the colours and the language of the phone, of which older ones only hear from the app. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        app.widgets.redraw()
    }

    /** Lets go of the closed pages once the phone looks for memory, which it does while another app is on screen. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) app.shell.forget()
    }
}
