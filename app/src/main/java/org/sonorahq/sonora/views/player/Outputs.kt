package org.sonorahq.sonora.views.player

import android.content.Context
import android.content.Intent
import android.media.MediaRouter2
import android.os.Build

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
