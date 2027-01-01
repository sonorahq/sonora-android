package org.sonorahq.sonora

import android.Manifest
import android.app.SearchManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.sonorahq.sonora.model.MusicRequest
import org.sonorahq.sonora.shell.Calm
import org.sonorahq.sonora.shell.RootView
import org.sonorahq.sonora.widgets.Doors

/** The most letters of a search that another app sends. */
private const val LONGEST = 200

class MainActivity : ComponentActivity() {
    private val asking = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private val app get() = (application as SonoraApplication).app

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        setContent { RootView(app) }
        lifecycleScope.launch {
            // The volume buttons mean the device on show, for which the system has a slider of its own.
            snapshotFlow { app.player.away != null }.collect { away ->
                mediaController = if (away) (application as SonoraApplication).media.remote() else null
            }
        }
        if (savedInstanceState == null) take(intent)
        val notify = Manifest.permission.POST_NOTIFICATIONS
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && checkSelfPermission(notify) != PackageManager.PERMISSION_GRANTED) {
            asking.launch(notify)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        take(intent)
    }

    override fun onStart() {
        super.onStart()
        app.front = true
        Calm.on = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        app.looks.readWallpaper(this)
        app.core.checkAccounts()
        app.images.wake()
        app.images.hopeful.tryEmit(Unit)
        app.player.missedArtwork()
    }

    /** Lets go of the covers for later. The phone asks for that by itself, but not while music plays, which it may go on doing for hours. */
    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        app.front = false
        app.images.rest()
    }

    /** Opens a link another app sent, or plays what somebody asked the assistant for. Coming back from the recent apps does neither again. */
    private fun take(intent: Intent) {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (intent.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
            val media = (application as SonoraApplication).media
            val words = intent.getStringExtra(SearchManager.QUERY).orEmpty().take(LONGEST)
            // Any app can send this one, not only the assistant.
            if (starter()?.let(media::admits) == true) media.say(words) else app.requested = MusicRequest(words) { media.say(words) }
            return
        }
        if (intent.action == Doors.PLAYER) return app.openPlayer()
        if (intent.action == Doors.HINT) return intent.data?.schemeSpecificPart?.let(app::hint) ?: Unit
        val link = if (intent.action == Intent.ACTION_SEND) intent.getStringExtra(Intent.EXTRA_TEXT) else intent.dataString
        link?.let(app::open)
    }

    /**
     * The app that sent the intent being taken, as the system saw it. Before Android 11 an app could give
     * the name of another there, so nobody is named.
     */
    private fun starter(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        // What the sender writes into these takes the place of what the system saw.
        intent.removeExtra(Intent.EXTRA_REFERRER)
        intent.removeExtra(Intent.EXTRA_REFERRER_NAME)
        return referrer?.takeIf { it.scheme == "android-app" }?.host
    }
}
