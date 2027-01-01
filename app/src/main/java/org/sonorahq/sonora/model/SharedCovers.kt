package org.sonorahq.sonora.model

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.SonoraApplication
import org.sonorahq.sonora.look.within

/** How many covers can be asked for. A car shows a few hundred at once. */
private const val KEPT = 1024

/** The longest side of a cover another app gets, in pixels. */
internal const val SHARED = 640
private const val QUALITY = 90

/**
 * The covers the media session and its lists name to other apps. The address of a cover may sign the
 * listener in to their server, so each goes by a random name that only [CoverProvider] and the session can
 * read back, for as long as the process lives.
 */
object SharedCovers {
    private val names = LruCache<String, String>(KEPT)
    private val addresses = LruCache<String, String>(KEPT)

    /** What other apps get to see of the cover at [address]. It stays the same while the cover is in use. */
    @Synchronized
    fun uri(context: Context, address: String): Uri {
        val name = names[address] ?: UUID.randomUUID().toString().also { names.put(address, it) }
        addresses.put(name, address)
        return Uri.Builder().scheme("content").authority("${context.packageName}.covers").appendPath(name).build()
    }

    /** The address of the cover [uri] stands for, or null when it was not handed out lately. */
    @Synchronized
    fun address(uri: Uri): String? = uri.lastPathSegment?.let(addresses::get)
}

/**
 * Hands the pictures of [SharedCovers] to the apps that draw what plays, such as Android Auto. They pass
 * the address on between their processes, so it is open to every app and the name is what lets one in.
 */
class CoverProvider : ContentProvider() {
    override fun onCreate() = true

    override fun getType(uri: Uri): String? = SharedCovers.address(uri)?.let { "image/jpeg" }

    /** Answers at once and sends the picture when it is loaded. One that does not load ends as a broken file. */
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val address = SharedCovers.address(uri)
        if (mode != "r" || address == null) throw FileNotFoundException("no such cover")
        val app = (context?.applicationContext as SonoraApplication).app
        val (end, start) = ParcelFileDescriptor.createReliablePipe()
        app.scope.launch {
            val picture = app.images.image(address)
            withContext(Dispatchers.IO) {
                try {
                    if (picture == null) start.closeWithError("the cover did not load") else send(picture, start)
                } catch (_: IOException) {
                    // The other app has seen enough.
                }
            }
        }
        return end
    }

    private fun send(picture: Bitmap, to: ParcelFileDescriptor) = ParcelFileDescriptor.AutoCloseOutputStream(to).use {
        val small = picture.within(SHARED)
        small.compress(Bitmap.CompressFormat.JPEG, QUALITY, it)
        if (small !== picture) small.recycle()
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
}
