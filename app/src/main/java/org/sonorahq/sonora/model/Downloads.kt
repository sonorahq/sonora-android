package org.sonorahq.sonora.model

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.CollectionDownload
import org.sonorahq.sonora.core.CollectionKind
import org.sonorahq.sonora.core.DownloadList
import org.sonorahq.sonora.core.DownloadSettings
import org.sonorahq.sonora.core.DownloadState
import org.sonorahq.sonora.core.DownloadUsage
import org.sonorahq.sonora.core.DownloadsListener
import org.sonorahq.sonora.core.DownloadsUnderway
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.Track

/**
 * What can be downloaded as a whole: an album, a playlist or the favorite songs of an account. [name] is only
 * what the listener reads.
 */
class Downloadable(val kind: CollectionKind, val provider: String, val id: String, val name: String) {
    /** Tells it from everything else that can be downloaded. */
    val key get() = Triple(kind, provider, id)

    companion object {
        fun favorites(provider: String, name: String) = Downloadable(CollectionKind.FAVORITES, provider, "", name)
    }
}

/**
 * The songs kept on the phone. The core holds the list and does the work. This asks it whenever a view
 * draws, and tells the views when to draw again.
 */
class Downloads(
    context: Context,
    private val core: Sonora,
    private val images: ImageStore,
    private val scope: CoroutineScope,
) {
    /** Shows the listener a short message. */
    var say: (Words) -> Unit = {}

    /** Goes up when anything was added, finished or removed. */
    private var revision by mutableIntStateOf(0)

    /** Goes up while downloads run, as they get further. */
    private var beat by mutableIntStateOf(0)

    /**
     * The collections whose songs the core is still reading. It tells of them only once it has some, which takes
     * a while for a long list.
     */
    private val listing = mutableStateMapOf<Any, Unit>()

    /** Goes up when the phone has a network again after it had none. */
    var returns by mutableIntStateOf(0)
        private set

    /** What the phone last said about its network, whether it has one and whether that is metered. */
    private var network: Pair<Boolean, Boolean>? = null

    /** Whether the phone has a network, or has not said yet. */
    val online: Boolean get() = network?.first != false

    init {
        core.watchDownloads(object : DownloadsListener {
            override fun changed() {
                scope.launch { revision += 1 }
            }

            override fun progressed() {
                scope.launch { beat += 1 }
            }
        })
        images.kept = { core.offlineCover(it) }
        watchNetwork(context.getSystemService(ConnectivityManager::class.java))
    }

    private fun watchNetwork(system: ConnectivityManager) {
        system.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
                heard(true, !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))

            override fun onLost(network: Network) = heard(reachable = false, metered = false)
        })
        if (system.activeNetwork == null) heard(reachable = false, metered = false)
    }

    /** Takes in what the phone says about its network, which it repeats with every change of the signal. */
    private fun heard(reachable: Boolean, metered: Boolean) {
        scope.launch {
            val before = network
            network = reachable to metered
            if (network == before) return@launch
            core.setNetwork(reachable, metered)
            if (!reachable || before?.first != false) return@launch
            returns += 1
            images.hopeful.tryEmit(Unit)
        }
    }

    /** Whether songs of this account can be downloaded. */
    fun offers(provider: String): Boolean {
        revision
        return core.offersDownloads(provider)
    }

    /** Whether an account has a page of downloads. One that is out of reach shows what it has. */
    fun has(provider: String): Boolean = offers(provider) || list(provider).songs.isNotEmpty()

    /** Where a song stands, or null when it was never asked for. */
    fun state(track: Track): DownloadState? {
        revision
        return core.trackDownload(track.provider, track.id)
    }

    /** Where a collection stands, or null when it was not downloaded as a whole. */
    fun state(whole: Downloadable): CollectionDownload? {
        revision
        beat
        return core.collectionDownload(whole.provider, whole.kind, whole.id)
            ?: if (whole.key in listing) CollectionDownload(DownloadState.WAITING, 0u, 0u, 0f) else null
    }

    /** Everything downloaded from an account but its favorites, which are asked for by themselves. */
    fun list(provider: String): DownloadList {
        revision
        return core.downloads(provider)
    }

    /** What is on its way from an account besides its favorites. */
    fun underway(provider: String): DownloadsUnderway {
        revision
        beat
        return core.downloadsUnderway(provider)
    }

    fun download(tracks: List<Track>) {
        val first = tracks.firstOrNull() ?: return
        val count = core.downloadTracks(first.provider, tracks.map(Track::id)).toInt()
        if (count == 0) return
        say(if (tracks.size == 1) Words(R.string.toast_download_started, first.name) else Words.counted(R.plurals.toast_downloads_started, count))
    }

    /** Downloads a collection with every song there is in it, and those that join it later. */
    fun download(whole: Downloadable) {
        say(Words(R.string.toast_download_started, whole.name))
        listing[whole.key] = Unit
        scope.launch {
            try {
                trying({ core.downloadCollection(whole.provider, whole.kind, whole.id) }) { say(Words(it.reason ?: R.string.toast_download_failed)) }
            } finally {
                listing.remove(whole.key)
            }
        }
    }

    /** Removes songs, or cancels them while they are on their way. */
    fun remove(tracks: List<Track>) {
        val first = tracks.firstOrNull() ?: return
        core.removeDownloadedTracks(first.provider, tracks.map(Track::id))
    }

    /** Removes a collection, or cancels it while it is on its way. */
    fun remove(whole: Downloadable) {
        listing.remove(whole.key)
        core.removeDownloadedCollection(whole.provider, whole.kind, whole.id)
    }

    fun cancelAll(provider: String) {
        val count = core.cancelDownloads(provider).toInt()
        if (count > 0) say(Words.counted(R.plurals.toast_downloads_cancelled, count))
    }

    fun retry(provider: String) = core.retryDownloads(provider)

    suspend fun removeAll() {
        attempt { core.removeAllDownloads() }
    }

    suspend fun clearPlayed() {
        attempt { core.clearPlayed() }
    }

    /** What the songs took when they were last counted, for a page to show while they are counted again. */
    var usage by mutableStateOf<DownloadUsage?>(null)
        private set

    suspend fun count() {
        attempt { core.downloadUsage() }?.let { usage = it }
    }

    var settings: DownloadSettings
        get() {
            revision
            return core.downloadSettings()
        }
        set(value) {
            core.setDownloadSettings(value)
            revision += 1
        }
}
