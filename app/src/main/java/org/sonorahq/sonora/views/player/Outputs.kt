package org.sonorahq.sonora.views.player

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter
import android.media.MediaRouter2
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** Opens the system's own list of speakers and headphones, by whichever way this version of Android has. */
internal fun showOutputs(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && MediaRouter2.getInstance(context).showSystemOutputSwitcher()) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val ask = Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG")
            .setPackage("com.android.systemui")
            .putExtra("package_name", context.packageName)
        return context.sendBroadcast(ask)
    }
    val panel = Intent("com.android.settings.panel.action.MEDIA_OUTPUT")
        .putExtra("com.android.settings.panel.extra.PACKAGE_NAME", context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(panel) }
}

/**
 * What the speaker or the headphones are called that the system plays on, which for the phone's own speaker is [here]. It
 * follows the listener as they plug something in or pick another output.
 */
@Composable
internal fun rememberOutput(here: String): String {
    val context = LocalContext.current
    var name by remember(here) { mutableStateOf(output(context) ?: here) }
    DisposableEffect(here) {
        val router = context.getSystemService(MediaRouter::class.java)
        val watch = object : MediaRouter.SimpleCallback() {
            override fun onRouteSelected(router: MediaRouter, type: Int, info: MediaRouter.RouteInfo) = look()
            override fun onRouteChanged(router: MediaRouter, info: MediaRouter.RouteInfo) = look()

            private fun look() {
                name = output(context) ?: here
            }
        }
        router.addCallback(MediaRouter.ROUTE_TYPE_LIVE_AUDIO, watch)
        onDispose { router.removeCallback(watch) }
    }
    return name
}

/** What the system calls the output it plays on, or null for the phone's own speaker. */
private fun output(context: Context): String? {
    val router = context.getSystemService(MediaRouter::class.java)
    val route = router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO) ?: return null
    // The speaker and everything that is plugged in share one route, whose name alone changes.
    val plugged = route != router.defaultRoute ||
        context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in Plugs }
    return route.getName(context)?.toString()?.ifBlank { null }.takeIf { plugged }
}

/** The outputs that take the music from the speaker once they are plugged in. */
private val Plugs = setOf(
    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL,
    AudioDeviceInfo.TYPE_DOCK, AudioDeviceInfo.TYPE_DOCK_ANALOG,
)
