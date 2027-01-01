package org.sonorahq.sonora.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.SongDetail
import org.sonorahq.sonora.core.SongFeatures
import org.sonorahq.sonora.core.SongListening
import org.sonorahq.sonora.core.SongNotes
import org.sonorahq.sonora.core.SongPeople
import org.sonorahq.sonora.core.Track

/**
 * Everything the app shows about one song beside its comments: what it is, who made it, what its uploader wrote, what
 * goes with it and what the listener has to do with it. The core keeps what was read, so a song that is opened again
 * has it from the first frame.
 */
class SongModel(val provider: String, val id: String, private val core: Sonora) {
    /** What is asked for by itself, in the order it stands on a page. */
    enum class Part { Notes, Detail, People, Similar, Listening }

    private val kept = core.keptSong(provider, id)
    var track by mutableStateOf<Track?>(kept?.track)
        private set
    var features by mutableStateOf(core.songFeatures(provider, id))
        private set
    var detail by mutableStateOf<SongDetail?>(kept?.detail)
        private set
    var people by mutableStateOf<SongPeople?>(kept?.people)
        private set
    var notes by mutableStateOf<SongNotes?>(kept?.notes)
        private set
    var similar by mutableStateOf<List<Track>?>(kept?.similar)
        private set
    var listening by mutableStateOf<SongListening?>(null)
        private set

    /** Whether the listener reposted it, or null while nobody knows. */
    var reposted by mutableStateOf(core.isReposted(provider, id))
        private set

    /** The parts that have answered or never will. */
    private var settled by mutableStateOf(
        setOfNotNull(
            Part.Notes.takeIf { notes != null }, Part.Detail.takeIf { detail != null },
            Part.People.takeIf { people != null }, Part.Similar.takeIf { similar != null },
        ),
    )

    /** Why the song itself did not come, which matters only while nothing is known of it. */
    var failure by mutableStateOf<Load.Failed?>(null)
        private set
    private var reposting = false

    /** Whether what the song is has answered. */
    val known: Boolean get() = Part.Detail in settled

    /** Whether a part and all before it have answered. A page that shows a part only then grows at its end alone. */
    fun stands(part: Part): Boolean = Part.entries.all { it > part || it in settled }

    /**
     * Reads what is missing, all of it at once. Every part waits for [ready] before it shows, for a page that is still
     * on its way. The notes are read again behind the ones that were kept, since their counts move.
     */
    suspend fun read(ready: suspend () -> Unit) {
        failure = null
        coroutineScope {
            launch { readHead(ready) }
            launch {
                val found = attempt { core.songNotes(provider, id) }
                ready()
                if (found != null) notes = found
                settled = settled + Part.Notes
            }
            launch {
                if (people != null) return@launch
                val found = attempt { core.songPeople(provider, id) }
                ready()
                people = found
                settled = settled + Part.People
            }
            launch {
                if (similar != null) return@launch
                val found = attempt { core.similarSongs(provider, id) }
                ready()
                similar = found
                settled = settled + Part.Similar
            }
            launch {
                val found = attempt { core.songListening(provider, id) }
                ready()
                if (found != null) listening = found
                settled = settled + Part.Listening
            }
        }
    }

    /** Whether it is reposted comes after the song, since an account that was still on its way offered nothing. */
    private suspend fun readHead(ready: suspend () -> Unit) {
        if (detail == null) {
            val answer = loading { core.song(provider, id) }
            ready()
            when (answer) {
                is Load.Loaded -> {
                    detail = answer.value
                    track = answer.value.track
                    features = core.songFeatures(provider, id)
                }
                is Load.Failed -> failure = answer
                Load.Loading -> {}
            }
            settled = settled + Part.Detail
        }
        if (features.reposts && reposted == null) reposted = attempt { core.readReposted(provider, id) }
    }

    /**
     * Reposts the song to the listener's followers or takes the repost back. It shows at once, and [say] gets what came
     * of it. The call runs in [scope], so it outlives the page.
     */
    fun toggleRepost(scope: CoroutineScope, say: (Words) -> Unit) {
        val before = reposted ?: return
        if (reposting) return
        reposting = true
        reposted = !before
        scope.launch {
            try {
                trying({
                    core.setReposted(provider, id, !before)
                    say(Words(if (before) R.string.toast_repost_removed else R.string.toast_reposted))
                }) {
                    reposted = before
                    say(Words(R.string.toast_repost_failed))
                }
            } finally {
                reposting = false
            }
        }
    }
}
