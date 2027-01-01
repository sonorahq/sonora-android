package org.sonorahq.sonora.model

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import coil.ImageLoader
import coil.annotation.ExperimentalCoilApi
import coil.decode.BitmapFactoryDecoder
import coil.decode.DataSource
import coil.decode.Decoder
import coil.decode.ImageSource
import coil.disk.DiskCache
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.Options
import coil.request.SuccessResult
import coil.size.Precision
import coil.size.Scale
import coil.size.Size
import coil.size.pxOrElse
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.lang.ref.WeakReference
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okio.Buffer
import org.sonorahq.sonora.core.coverKey
import org.sonorahq.sonora.look.GenreGround
import org.sonorahq.sonora.look.Palette
import org.sonorahq.sonora.look.reading
import org.sonorahq.sonora.look.softened

/** The most pixels a picture may claim to have, which take 200 MB. */
private const val MOST_PIXELS = 50_000_000L

/** How many pictures may arrive at once. Each lies in memory whole, and the core lets one take 32 MB. */
private const val MOST_ARRIVING = 4

/** The longest side a cover is kept at, in pixels. A music server may send the scan it was given. */
private const val LONGEST = 1400

/** What a cover does to the page around it. */
class Light(
    val palette: Palette,
    /** The cover blurred to nothing but light, for the top of a page. */
    val glow: ImageBitmap?,
)

/**
 * Covers by address, kept in memory for as long as there is room. The files themselves are cached on
 * disk, under an address that never signs the listener in. What is not there comes from [fetch]. Use it
 * from the main thread.
 */
class ImageStore(private val context: Context, private val scope: CoroutineScope, folder: File, fetch: suspend (String) -> ByteArray) {
    private val loader = ImageLoader.Builder(context)
        .components {
            add(WebPictures(fetch) { strange(it) })
            add(BoundedDecoder())
        }
        .memoryCache { MemoryCache.Builder(context).maxSizeBytes(room(context)).weakReferencesEnabled(false).build() }
        .diskCache { DiskCache.Builder().directory(File(folder, "covers")).maxSizeBytes(256L shl 20).build() }
        .build()

    /**
     * How long the shorter side of a cover is kept at most, in pixels. No page draws a larger one, and what a service calls the
     * large cover, which every card of an album asks for, would take several times the memory.
     */
    private val page = max(SHARED, (LARGEST * context.resources.displayMetrics.density).roundToInt())

    /** Every page keeps the light it shows, so this only spares the next visit the work. */
    private val lights = LruCache<String, Light>(64)

    /** The covers some view still holds, also those the cache dropped. */
    private val shown = HashMap<MemoryCache.Key, WeakReference<Bitmap>>()

    /** Whether the app is out of sight, where it keeps no cover for later. It may well start there, for a button of the headphones. */
    var resting = true
        private set

    /** The covers on their way, so that several views that want one get it by a single load. */
    private val underway = HashMap<MemoryCache.Key, Load>()

    /** A cover on its way and how many views wait for it. */
    private class Load(val picture: Deferred<Bitmap?>) {
        var waiting = 0
    }

    /** Names the file of a cover that came with a download. */
    @Volatile
    var kept: (String) -> String? = { null }

    /** Tells the pictures somebody else in a session picked from the rest. */
    @Volatile
    var strange: (String) -> Boolean = { false }

    /** Tells when covers that did not load are worth another try. */
    val hopeful = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The picture at [address] if it is in memory already, in any size or as sharp as [whole] asks for. */
    fun ready(address: String?, whole: Boolean = false): Bitmap? {
        if (address == null) return null
        held(address, whole = true)?.let { return it }
        // One that is smaller than a page takes is all there is.
        return held(address, whole = false)?.takeIf { !whole || min(it.width, it.height) < page - 1 }
    }

    private fun held(address: String, whole: Boolean): Bitmap? {
        val key = key(address, whole)
        return loader.memoryCache?.get(key)?.bitmap ?: shown[key]?.get()
    }

    private fun key(address: String, whole: Boolean) = MemoryCache.Key(if (whole) "$address#whole" else address)

    /** Lets go of the covers no view holds, and keeps no other until [wake]. */
    fun rest() {
        resting = true
        loader.memoryCache?.clear()
        tidy()
        GenreGround.forget()
        // A picture leaves memory only as garbage is collected, which nothing brings about in an app that rests.
        scope.launch(Dispatchers.Default) { Runtime.getRuntime().gc() }
    }

    private fun tidy() = shown.values.removeAll { it.get() == null }

    /** The app is on screen again. */
    fun wake() {
        resting = false
    }

    /** The light of the cover at [address] if it was read already. */
    fun lit(address: String?): Light? = address?.let(lights::get)

    /**
     * The picture at [address], or null when it is no web address or does not load. One that waits for its turn
     * loses it once nobody asks for it any longer, so rows that flew past do not hold up those on screen. It is only as
     * large as a page draws one, unless the [whole] is asked for.
     */
    suspend fun image(address: String?, whole: Boolean = false): Bitmap? {
        if (address == null || !address.startsWith("http")) return null
        ready(address, whole)?.let { return it }
        val key = key(address, whole)
        val load = underway.getOrPut(key) { Load(scope.async { load(address, whole) }) }
        load.waiting += 1
        try {
            val picture = load.picture.await() ?: return null
            if (shown.size > KNOWN) tidy()
            shown[key] = WeakReference(picture)
            return picture
        } finally {
            load.waiting -= 1
            if (load.waiting == 0) {
                underway.remove(key)
                load.picture.cancel()
            }
        }
    }

    private suspend fun load(address: String, whole: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        val file = kept(address)?.let(::File)?.takeIf(File::exists)
        val request = ImageRequest.Builder(context)
            .data(file ?: address)
            .memoryCacheKey(key(address, whole))
            .diskCacheKey(coverKey(address))
            .size(if (whole) LONGEST else page)
            .scale(if (whole) Scale.FIT else Scale.FILL)
            .precision(Precision.INEXACT)
            .memoryCachePolicy(if (resting) CachePolicy.DISABLED else CachePolicy.ENABLED)
            .build()
        when (val answer = loader.execute(request)) {
            is SuccessResult -> (answer.drawable as? BitmapDrawable)?.bitmap
            is ErrorResult -> null
        }
    }

    /** The colours and the light of the cover at [address], read once and kept. */
    suspend fun light(address: String?): Light? {
        if (address == null) return null
        lit(address)?.let { return it }
        val image = image(address) ?: return null
        return withContext(Dispatchers.Default) {
            image.reading { Light(Palette.of(it), it.softened()) }
        }.also { lights.put(address, it) }
    }

    private companion object {
        /** The side of the largest cover on a page, in dp. */
        const val LARGEST = 244

        /** The most memory the covers take that no view holds. A phone with a large heap would give them far more. */
        const val MOST = 64 shl 20

        /** How many covers are remembered before those that are gone are forgotten. */
        const val KNOWN = 512

        fun room(context: Context): Int = min(MOST, context.getSystemService(ActivityManager::class.java).memoryClass shl 20 shr 2)
    }
}

/**
 * Fetches web pictures with [ask], which is the core's own loader. It reaches a private address only on a
 * server the listener signed in to and gives up on an endless answer. What came is kept on disk. The
 * pictures that are [strange] arrive one at a time and beside the rest, so a server that never finishes
 * holds up none of the covers.
 */
@OptIn(ExperimentalCoilApi::class)
private class WebPictures(
    private val ask: suspend (String) -> ByteArray,
    private val strange: (String) -> Boolean,
) : Fetcher.Factory<Uri> {
    private val arriving = Semaphore(MOST_ARRIVING)
    private val doubtful = Semaphore(1)

    override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
        if (data.scheme != "http" && data.scheme != "https") return null
        val cache = imageLoader.diskCache ?: return null
        return Fetcher { fetch(data.toString(), options, cache) }
    }

    private suspend fun fetch(address: String, options: Options, cache: DiskCache): FetchResult {
        val key = options.diskCacheKey ?: coverKey(address)
        cache.openSnapshot(key)?.let { return it.result(key, cache, DataSource.DISK) }
        val line = if (strange(address)) doubtful else arriving
        // The core cannot be stopped once it was asked, so a picture keeps its place until it is here.
        return line.withPermit { withContext(NonCancellable) { arrive(address, key, options, cache) } }
    }

    private suspend fun arrive(address: String, key: String, options: Options, cache: DiskCache): FetchResult {
        val bytes = ask(address)
        val bounds = bounds(bytes.inputStream())
        if (!affordable(bounds) || bounds.outWidth <= 0) throw IOException("the picture cannot be drawn")
        keep(key, bytes, cache)?.let { return it.result(key, cache, DataSource.NETWORK) }
        return SourceResult(ImageSource(Buffer().write(bytes), options.context), null, DataSource.NETWORK)
    }

    /** Puts the picture into [cache], or answers nothing when there is no room or somebody else is at it. */
    private fun keep(key: String, bytes: ByteArray, cache: DiskCache): DiskCache.Snapshot? {
        val editor = cache.openEditor(key) ?: return null
        try {
            cache.fileSystem.write(editor.data) { write(bytes) }
            // The cache only holds an entry whose two files are both there.
            cache.fileSystem.write(editor.metadata) {}
            return editor.commitAndOpenSnapshot()
        } catch (_: IOException) {
            editor.abort()
            return null
        }
    }

    private fun DiskCache.Snapshot.result(key: String, cache: DiskCache, from: DataSource) =
        SourceResult(ImageSource(data, cache.fileSystem, key, this), null, from)
}

/**
 * Refuses a picture whose header claims more than [MOST_PIXELS] and leaves the rest to Coil. Android sets
 * the whole size aside for some pictures, however small they are asked for. A strip that would be longer than
 * [LONGEST] once its short side is as asked for fits into that.
 */
private class BoundedDecoder : Decoder.Factory {
    private val pictures = BitmapFactoryDecoder.Factory()

    override fun create(result: SourceResult, options: Options, imageLoader: ImageLoader) = Decoder {
        val bounds = bounds(result.source.source().peek().inputStream())
        if (!affordable(bounds)) throw IOException("the picture is too large to draw")
        val (short, long) = min(bounds.outWidth, bounds.outHeight) to max(bounds.outWidth, bounds.outHeight)
        val side = options.size.width.pxOrElse { LONGEST }
        val strip = options.scale == Scale.FILL && long.toLong() * side > LONGEST.toLong() * short
        val wanted = if (strip) options.copy(size = Size(LONGEST, LONGEST), scale = Scale.FIT) else options
        pictures.create(result, wanted, imageLoader).decode()
    }
}

/** The size the header of [picture] claims, which stays below one when it cannot be read. */
private fun bounds(picture: InputStream) = BitmapFactory.Options().apply {
    inJustDecodeBounds = true
    BitmapFactory.decodeStream(picture, null, this)
}

private fun affordable(bounds: BitmapFactory.Options) = bounds.outWidth.toLong() * bounds.outHeight <= MOST_PIXELS
