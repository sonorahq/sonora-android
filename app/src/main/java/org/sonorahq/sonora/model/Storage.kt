package org.sonorahq.sonora.model

import android.content.Context
import java.io.File

/** What the core's library asks of the app through Java. */
object NativeHost {
    init {
        System.loadLibrary("sonora_core")
    }

    /** Points the core at the app's folders and gives its audio output the app's context. Call it once, before the core starts. */
    @JvmStatic
    external fun attach(context: Context, files: String, caches: String)
}

/** The app's folders, and what the core reads of the process before it starts. */
class Storage(context: Context) {
    val caches = File(context.cacheDir, "sonora")

    /** What has to last. The sign-ins are in its `accounts` folder, where the core puts them. */
    val support = File(context.filesDir, "sonora")

    /** Makes the folders and hands them to the core. Runs before the core starts. */
    fun prepare(context: Context) {
        for (folder in listOf(caches, support, File(support, "accounts"), File(support, "offline"))) folder.mkdirs()
        NativeHost.attach(context.applicationContext, context.filesDir.path, context.cacheDir.path)
    }
}
