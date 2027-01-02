package org.sonorahq.sonora.views.player

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRoute2Info
import android.media.MediaRouter2
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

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
 * The output the music comes out of, as the listener's phone names it: [fallback] while it is the phone's own
 * speaker, and the name of the headphones or the dock while it is one of those. A device is added or let go of while
 * the screen stands, so the name follows both lists the system keeps, that of the sound and that of the routes.
 */
@Composable
internal fun rememberActiveOutputName(fallback: String): String {
    val context = LocalContext.current
    var name by remember(context, fallback) { mutableStateOf(activeOutputName(context, fallback)) }
    DisposableEffect(context, fallback) {
        val main = Handler(Looper.getMainLooper())
        fun update() {
            name = activeOutputName(context, fallback)
        }
        val devices = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
                update()
            }

            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
                update()
            }
        }
        context.getSystemService(AudioManager::class.java)?.registerAudioDeviceCallback(devices, main)
        val watched = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) watchSelectedRoute(context) { update() } else null
        onDispose {
            context.getSystemService(AudioManager::class.java)?.unregisterAudioDeviceCallback(devices)
            watched?.invoke()
        }
    }
    return name
}

/** The name of the output the music is on, or [fallback] when that is the phone's own speaker or nothing says. */
private fun activeOutputName(context: Context, fallback: String): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) selectedRouteName(context, fallback) else audioManagerOutputName(context, fallback)

/**
 * The name of the route the system plays on, from Android 14 on, where the router exposes route types the way the
 * system's own switcher lists them. Nothing is answered while the system plays on the phone's speaker or on a route
 * whose name it does not know, and the sound devices are asked instead.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private fun selectedRouteName(context: Context, fallback: String): String {
    val route = runCatching { MediaRouter2.getInstance(context).systemController.selectedRoutes.firstOrNull() }.getOrNull()
        ?: return audioManagerOutputName(context, fallback)
    val name = route.name.toString().trim()
    return when {
        route.type == MediaRoute2Info.TYPE_BUILTIN_SPEAKER -> fallback
        route.type != MediaRoute2Info.TYPE_UNKNOWN && name.isNotEmpty() -> name
        else -> audioManagerOutputName(context, fallback)
    }
}

/** What the sound manager calls the device the music plays on, which is not the router's answer everywhere. */
private fun audioManagerOutputName(context: Context, fallback: String): String {
    val devices = context.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
    return pickExternalOutputName(devices.map { it.type to it.productName.toString() }, fallback)
}

/**
 * The name of the headphones, the speaker or the dock the music comes out of, given the phone's [devices] as a pair
 * of their [AudioDeviceInfo] type and the name they give themselves, and [fallback] for the phone's own speaker.
 * Bluetooth is the output the listener is most likely to have put on, then a wire of any kind, and a device with no
 * name to show is passed over. Where none is there the phone's speaker is, which is the [fallback].
 */
internal fun pickExternalOutputName(devices: List<Pair<Int, String>>, fallback: String): String =
    devices
        .mapNotNull { (type, raw) ->
            val name = raw.trim()
            val priority = outputPriority(type)
            if (priority > 0 && name.isNotEmpty()) priority to name else null
        }
        // A stable sort keeps the order the system listed devices of one kind in.
        .sortedByDescending { (priority, _) -> priority }
        .firstOrNull()
        ?.second
        ?: fallback

/** How much the listener is likely to be listening on an output of this [type], 0 where it is the phone's own. */
private fun outputPriority(type: Int): Int = when {
    isBluetoothOutput(type) -> 3
    type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_USB_DEVICE -> 2
    isWiredOutput(type) -> 1
    else -> 0
}

/** A pair of headphones or a speaker the phone reaches over Bluetooth. */
private fun isBluetoothOutput(type: Int): Boolean = when {
    type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> true
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && type == AudioDeviceInfo.TYPE_HEARING_AID -> true
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER) -> true
    else -> false
}

/** A speaker or a pair of headphones that is plugged into the phone. */
private fun isWiredOutput(type: Int): Boolean = when (type) {
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_HDMI,
    AudioDeviceInfo.TYPE_LINE_ANALOG,
    AudioDeviceInfo.TYPE_LINE_DIGITAL,
    -> true
    else -> false
}

/** Has the system tell [tell] of the route it plays on, and answers how to stop hearing of it. */
@RequiresApi(Build.VERSION_CODES.R)
private fun watchSelectedRoute(context: Context, tell: () -> Unit): () -> Unit {
    val router = runCatching { MediaRouter2.getInstance(context) }.getOrNull() ?: return {}
    val callback = object : MediaRouter2.ControllerCallback() {
        override fun onControllerUpdated(controller: MediaRouter2.RoutingController) = tell()
    }
    val executor = ContextCompat.getMainExecutor(context)
    router.registerControllerCallback(executor, callback)
    return { router.unregisterControllerCallback(callback) }
}
