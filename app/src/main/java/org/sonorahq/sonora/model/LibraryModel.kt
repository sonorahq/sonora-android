package org.sonorahq.sonora.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Abilities
import org.sonorahq.sonora.core.Account
import org.sonorahq.sonora.core.CoverChange
import org.sonorahq.sonora.core.ItemKind
import org.sonorahq.sonora.core.Playlist
import org.sonorahq.sonora.core.PlaylistException
import org.sonorahq.sonora.core.SavedIds
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.Track

private val NoAbilities = Abilities(
    radio = false,
    editableLibrary = false,
    playlists = false,
    playlistCovers = false,
    playlistOrder = false,
    playlistVisibility = false,
    follows = false,
)

/** Something that happened to a playlist, for the pages that show it. [serial] tells two of the same kind apart. */
data class PlaylistChange(val provider: String, val id: String, val kind: Kind, val serial: Int) {
    sealed interface Kind {
        /** Songs came, went or moved. */
        data object Songs : Kind

        /** Its name or its visibility changed, and its picture too when [cover] says so. */
        data class Edited(val playlist: Playlist, val cover: Boolean) : Kind

        data object Deleted : Kind
    }
}

/** What the editor changed about a playlist. Whatever is null stays as it is. */
class PlaylistEdit(
    val name: String? = null,
    val cover: CoverChange = CoverChange.Keep,
    /** Whether anybody can find it. */
    val open: Boolean? = null,
    /** The songs before and after. */
    val songs: Pair<List<Track>, List<Track>>? = null,
)

/** Songs on their way into a playlist: some of their own, or everything on an album. */
data class Addition(val provider: String, val name: String, val tracks: List<String> = emptyList(), val album: String? = null)

/**
 * What the shown account keeps: its hearts, its playlists and, on Apple Music, the library beside the
 * favorites. A list that could not be read is null rather than empty, so a heart never claims that a
 * song is not liked when nobody knows. Use it from the main thread.
 */
class LibraryModel(private val core: Sonora, private val scope: CoroutineScope, private val say: (Words) -> Unit) {
    /** A heart or a library mark. */
    private data class Mark(val kind: ItemKind, val id: String, val library: Boolean = false)

    var slug by mutableStateOf("")
        private set
    var abilities by mutableStateOf(NoAbilities)
        private set
    var liked by mutableStateOf<Set<String>?>(null)
        private set

    /** Called whenever a heart may look different, for the buttons the system draws. */
    var heartsChanged: () -> Unit = {}

    /** Told of a playlist that is gone, for whatever still leads to it. */
    var onDelete: (Playlist) -> Unit = {}

    /** The liked songs themselves, newest first where the provider says. */
    var likedTracks by mutableStateOf<List<Track>>(emptyList())
        private set

    /** Every playlist of the account, its own and the ones it follows. */
    var playlists by mutableStateOf<List<Playlist>?>(null)
        private set
    var change by mutableStateOf<PlaylistChange?>(null)
        private set

    /** Called when a song was taken out of the plays on this phone. */
    var onForget: () -> Unit = {}

    /** Goes up when a song is taken out of the plays on this phone. */
    var forgotten by mutableIntStateOf(0)
        private set
    private val saved = mutableStateMapOf<ItemKind, Set<String>>()

    /** What the library holds where it is apart from the favorites. */
    private val held = mutableStateMapOf<ItemKind, Set<String>>()

    /** What the listener last asked of the marks the provider has yet to answer for. They show it at once. */
    private val wanted = mutableStateMapOf<Mark, Boolean>()

    /** Counts the accounts shown, so an answer for the last one is dropped. */
    private var turn = 0
    private var reading: Job? = null

    /** The last change [file] started. */
    private var filing: Job? = null

    /** Whether hearts are shown at all, which a guest has no use for. */
    val likes: Boolean get() = abilities.playlists

    /** Turns to another account and reads what it keeps. */
    fun show(account: Account?) {
        turn += 1
        reading?.cancel()
        reading = null
        slug = account?.slug.orEmpty()
        abilities = account?.let { core.abilities(it.slug) } ?: NoAbilities
        liked = null
        likedTracks = emptyList()
        playlists = null
        saved.clear()
        held.clear()
        wanted.clear()
        heartsChanged()
        if (likes) read()
    }

    /** Reads whatever is still unknown. A read under way is waited for instead of started twice. */
    fun read(): Job {
        reading?.takeIf(Job::isActive)?.let { return it }
        val turn = turn
        return scope.launch {
            joinAll(launch { readLikes(turn) }, launch { readSaved(turn) }, launch { readLibrary(turn) })
        }.also { reading = it }
    }

    private suspend fun readLikes(turn: Int) {
        if (liked != null) return
        val tracks = attempt { core.likedTracks(slug) } ?: return
        if (turn == this.turn) takeLikes(tracks)
    }

    private fun takeLikes(tracks: List<Track>) {
        likedTracks = tracks
        liked = tracks.mapTo(HashSet(), Track::id)
        heartsChanged()
    }

    private suspend fun readSaved(turn: Int) {
        if (playlists != null && ItemKind.ALBUM in saved && ItemKind.ARTIST in saved) return
        val found = attempt { core.savedIds(slug) } ?: return
        if (turn == this.turn) takeSaved(found)
    }

    /** Takes over what an account has saved, apart from the kinds that could not be read. */
    private fun takeSaved(found: SavedIds) {
        found.albums?.let { saved[ItemKind.ALBUM] = it.toSet() }
        found.artists?.let { saved[ItemKind.ARTIST] = it.toSet() }
        found.playlists?.let { lists ->
            playlists = lists
            saved[ItemKind.PLAYLIST] = lists.mapTo(HashSet(), Playlist::id)
        }
    }

    private suspend fun readLibrary(turn: Int) {
        if (!abilities.editableLibrary || held.isNotEmpty()) return
        val ids = attempt { core.libraryIds(slug) } ?: return
        if (turn != this.turn) return
        held[ItemKind.TRACK] = ids.tracks.toSet()
        held[ItemKind.ALBUM] = ids.albums.toSet()
    }

    /** Whether the song has a heart to flip, which takes an account that keeps likes and is shown. */
    fun canLike(track: Track): Boolean = likes && track.provider == slug && track.id.isNotEmpty()

    fun isLiked(track: Track): Boolean =
        track.provider == slug && (wanted[Mark(ItemKind.TRACK, track.id)] ?: liked?.contains(track.id)) == true

    fun isSaved(kind: ItemKind, id: String, provider: String): Boolean =
        provider == slug && (wanted[Mark(kind, id)] ?: saved[kind]?.contains(id)) == true

    /**
     * Flips a song's heart at once and puts it back if the provider refuses. While the likes are unknown
     * they are read first, and a song that turns out to be liked stays so.
     */
    fun toggleLike(track: Track) {
        if (track.provider != slug || track.id.isEmpty()) return
        val before = likedTracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        wish(
            mark = Mark(ItemKind.TRACK, track.id),
            on = !isLiked(track),
            now = { liked?.contains(track.id) },
            show = { on, back -> setLiked(track, on, if (back) before else 0) },
            send = { core.setTrackLiked(track.provider, track.id, it) },
            refused = { say(Words(if (it) R.string.favorite_add_failed else R.string.favorite_remove_failed, track.name)) },
        )
    }

    /** Keeps a page among the favorites, or a playlist in the library, or drops it. */
    fun toggleSaved(page: PageRef) {
        if (page.provider != slug) return
        val list = page.kind == ItemKind.PLAYLIST
        wish(
            mark = Mark(page.kind, page.id),
            on = !isSaved(page.kind, page.id, page.provider),
            now = { saved[page.kind]?.contains(page.id) },
            show = { on, _ -> setSaved(page.id, on, page.kind) },
            send = { core.setSaved(page.provider, page.saved, page.id, it) },
            landed = { keep ->
                if (list) {
                    say(Words(if (keep) R.string.toast_playlist_added else R.string.toast_playlist_removed))
                    if (!keep) playlists = playlists?.filter { it.id != page.id }
                }
            },
            refused = { adding ->
                val words = when {
                    list && adding -> R.string.toast_library_add_failed
                    list -> R.string.toast_library_remove_failed
                    adding -> R.string.favorite_add_failed
                    else -> R.string.favorite_remove_failed
                }
                say(Words(words, page.name))
            },
        )
    }

    /**
     * Shows a mark as the listener wants it and tells the provider. A mark that is flipped again meanwhile
     * waits for the answer, and then only the last wish is sent. A refusal puts the mark back to what the
     * provider holds. [now] answers what the lists say, or null while they are not read. [show] changes
     * them and learns whether that takes a wish back.
     */
    private fun wish(
        mark: Mark,
        on: Boolean,
        now: () -> Boolean?,
        show: (on: Boolean, back: Boolean) -> Unit,
        send: suspend (Boolean) -> Unit,
        landed: (Boolean) -> Unit = {},
        refused: (Boolean) -> Unit,
    ) {
        val known = now()
        val underway = wanted.put(mark, on) != null
        if (known != null) show(on, false)
        heartsChanged()
        if (underway) return
        val turn = turn
        scope.launch {
            try {
                if (known == null && !(knows { now() != null } && turn == this@LibraryModel.turn)) return@launch
                var holds = known ?: now() ?: return@launch
                val first = holds
                while (true) {
                    val next = wanted[mark] ?: break
                    if (next == holds) break
                    show(next, false)
                    val done = attempt { send(next) } != null
                    if (turn != this@LibraryModel.turn) return@launch
                    if (!done) {
                        show(holds, true)
                        if (wanted[mark] != holds) refused(next)
                        return@launch
                    }
                    holds = next
                }
                if (holds != first) landed(holds)
            } finally {
                if (turn == this@LibraryModel.turn) wanted.remove(mark)
                heartsChanged()
            }
        }
    }

    /** Reads what is missing when [there] says it is, and tells the listener when it stays missing. */
    private suspend fun knows(there: () -> Boolean): Boolean {
        if (there()) return true
        val turn = turn
        read().join()
        if (turn == this.turn && !there()) say(Words(R.string.library_unread))
        return there()
    }

    private fun setSaved(id: String, on: Boolean, kind: ItemKind) {
        saved[kind] = saved[kind].orEmpty().with(id, on)
    }

    /** Marks a song and keeps the list of liked ones in step, so an artist's favorites agree with the hearts. */
    private fun setLiked(track: Track, on: Boolean, index: Int = 0) {
        liked = liked?.with(track.id, on)
        val rest = likedTracks.filter { it.id != track.id }
        likedTracks = if (on) rest.toMutableList().apply { add(minOf(index, size), track) } else rest
    }

    /** Whether the library holds an item, or null where there is no such library or it is not read. */
    fun holds(kind: ItemKind, id: String, provider: String): Boolean? {
        val ids = held[kind]
        if (!abilities.editableLibrary || provider != slug || ids == null) return null
        return wanted[Mark(kind, id, library = true)] ?: (id in ids)
    }

    /** Puts a song or an album into the library or takes it out, which drops its heart as well. */
    fun toggleHeld(kind: ItemKind, id: String, name: String, track: Track? = null) {
        val present = holds(kind, id, slug) ?: return
        val slug = slug
        wish(
            mark = Mark(kind, id, library = true),
            on = !present,
            now = { held[kind]?.contains(id) },
            show = { on, _ -> held[kind] = held[kind].orEmpty().with(id, on) },
            send = { core.setInLibrary(slug, kind, id, it) },
            landed = { kept ->
                say(if (kept) Words(R.string.toast_library_added) else Words(R.string.toast_library_removed_one, name))
                if (!kept && track != null) setLiked(track, false)
                if (!kept && track == null) setSaved(id, false, kind)
            },
            refused = { say(Words(if (it) R.string.toast_library_add_failed else R.string.toast_library_remove_failed, name)) },
        )
    }

    /** The playlist as the library lists it, which knows what may be done to it. */
    fun playlist(id: String, provider: String): Playlist? =
        if (provider == slug) playlists?.firstOrNull { it.id == id } else null

    /** The playlists songs can be added to. */
    val takingSongs: List<Playlist> get() = playlists?.filter { it.rights.songs }.orEmpty()

    /**
     * Takes over what the core's library of the account holds now. A heart on its way to the provider is
     * ahead of it, so nothing is taken over before that has landed.
     */
    fun follow(provider: String, withLikes: Boolean = false) {
        if (provider != slug || !likes || reading?.isActive == true) return
        val turn = turn
        scope.launch {
            val (saves, songs) = coroutineScope {
                val saves = async { attempt { core.savedIds(provider, false) } }
                val songs = async { if (withLikes) attempt { core.likedTracks(provider, false) } else null }
                saves.await() to songs.await()
            }
            if (turn != this@LibraryModel.turn || wanted.isNotEmpty()) return@launch
            songs?.let(::takeLikes)
            saves?.let(::takeSaved)
        }
    }

    private fun report(playlist: Playlist, kind: PlaylistChange.Kind) {
        change = PlaylistChange(playlist.provider, playlist.id, kind, (change?.serial ?: 0) + 1)
    }

    /** Runs a change to a playlist, tells the listener why when it fails and answers whether it went through. */
    private suspend fun write(work: suspend () -> Unit): Boolean = trying({
        work()
        true
    }) { error ->
        say(Words((error as? PlaylistException)?.words ?: R.string.toast_playlist_failed))
        false
    }

    /** Makes a playlist with the songs in it and answers it. */
    suspend fun create(name: String, ids: List<String>): Playlist? {
        val turn = turn
        var made: Playlist? = null
        val done = write { made = core.createPlaylist(slug, name, ids) }
        val list = made
        if (!done || list == null || turn != this.turn) return null
        playlists = playlists?.let { listOf(list) + it }
        setSaved(list.id, true, ItemKind.PLAYLIST)
        say(Words(R.string.toast_playlist_created))
        return list
    }

    suspend fun add(ids: List<String>, playlist: Playlist): Boolean {
        if (!write { core.addToPlaylist(playlist.provider, playlist.id, ids) }) return false
        changed(playlist, ids.size)
        say(Words(R.string.toast_track_added, playlist.name))
        return true
    }

    suspend fun remove(ids: List<String>, playlist: Playlist): Boolean {
        if (!write { core.removeFromPlaylist(playlist.provider, playlist.id, ids) }) return false
        changed(playlist, -ids.size)
        say(Words(R.string.toast_track_removed, playlist.name))
        return true
    }

    /** Takes one song out of a playlist from a menu, which does not wait for it. */
    fun drop(track: Track, playlist: Playlist) {
        scope.launch { remove(listOf(track.id), playlist) }
    }

    private fun changed(playlist: Playlist, by: Int) {
        recount(playlist, by)
        report(playlist, PlaylistChange.Kind.Songs)
        redraw(playlist)
    }

    /**
     * Puts songs into a playlist, or takes them out when [taking], and tells in a message how it went. Each
     * waits for the one before it, since the core turns a second change away and two at once could add a
     * song twice.
     */
    fun file(addition: Addition, playlist: Playlist, taking: Boolean) {
        val before = filing
        val turn = turn
        filing = scope.launch {
            before?.join()
            trying({
                val ids = songs(addition)
                if (ids.isEmpty() || turn != this@LibraryModel.turn) return@launch say(Words(R.string.toast_playlist_failed))
                if (taking) {
                    remove(ids, playlist)
                    return@launch
                }
                // What is there already is never added twice, so not knowing it is a reason to stop.
                val held = core.playlistHolds(addition.provider, playlist.id, ids)
                if (turn != this@LibraryModel.turn) return@launch say(Words(R.string.toast_playlist_failed))
                val missing = ids.filter { it !in held }
                if (missing.isEmpty()) say(Words(R.string.playlist_already, playlist.name)) else add(missing, playlist)
            }) { say(Words(it.reason ?: R.string.toast_playlist_failed)) }
        }
    }

    /** The songs to add, which an album has to be asked for. */
    suspend fun songs(addition: Addition): List<String> =
        addition.album?.let { core.albumTrackIds(addition.provider, it) } ?: addition.tracks

    /** Saves what the editor changed, in the order that leaves the least behind if a step fails. */
    suspend fun save(playlist: Playlist, edit: PlaylistEdit): Boolean {
        var next = playlist
        val owner = playlist.provider
        val covers = edit.cover != CoverChange.Keep
        if (edit.name != null || covers) {
            val done = write {
                val edited = core.editPlaylist(owner, playlist.id, edit.name, edit.cover)
                next = next.copy(name = edit.name ?: next.name)
                if (edited != null) next = next.copy(cover = edited.cover, rights = next.rights.copy(coverOff = edited.coverOff))
            }
            if (!done) return false
            replace(next, covers)
        }
        if (edit.open != null) {
            if (!write { core.setPlaylistPublic(owner, playlist.id, edit.open) }) return false
            next = next.copy(public = edit.open)
            replace(next)
        }
        edit.songs?.let { (before, now) ->
            val kept = now.mapTo(HashSet(), Track::id)
            val gone = before.map(Track::id).filter { it !in kept }
            if (!write { core.arrangePlaylist(owner, playlist.id, before.map(Track::id), gone, now.map(Track::id)) }) {
                // Some of it may have gone through, so the page reads the list again.
                report(playlist, PlaylistChange.Kind.Songs)
                return false
            }
            changed(playlist, now.size - before.size)
        }
        say(Words(R.string.toast_playlist_updated))
        return true
    }

    /** Shows a playlist as public or private at once and takes that back when it cannot be saved. */
    fun setPublic(playlist: Playlist, open: Boolean) {
        fun show(open: Boolean) = replace((playlist(playlist.id, playlist.provider) ?: playlist).copy(public = open))
        show(open)
        scope.launch {
            val done = write { core.setPlaylistPublic(playlist.provider, playlist.id, open) }
            if (done) say(Words(R.string.toast_playlist_visibility)) else show(!open)
        }
    }

    /** Takes a playlist off the list at once and puts it back when it cannot be deleted. */
    fun delete(playlist: Playlist) {
        val turn = turn
        val place = row(playlist)
        if (place != null) playlists = playlists?.filterIndexed { at, _ -> at != place }
        scope.launch {
            if (!write { core.deletePlaylist(playlist.provider, playlist.id) }) {
                if (turn == this@LibraryModel.turn && place != null && row(playlist) == null) {
                    playlists = playlists?.toMutableList()?.apply { add(minOf(place, size), playlist) }
                }
                return@launch
            }
            if (playlist.provider == slug) {
                playlists = playlists?.filter { it.id != playlist.id }
                setSaved(playlist.id, false, ItemKind.PLAYLIST)
            }
            report(playlist, PlaylistChange.Kind.Deleted)
            onDelete(playlist)
            say(Words(R.string.toast_playlist_deleted))
        }
    }

    private fun replace(playlist: Playlist, cover: Boolean = false) {
        row(playlist)?.let { at -> playlists = playlists?.toMutableList()?.apply { this[at] = playlist } }
        report(playlist, PlaylistChange.Kind.Edited(playlist, cover))
    }

    /** Where the shown account lists a playlist. */
    private fun row(playlist: Playlist): Int? =
        playlists?.indexOfFirst { it.id == playlist.id && it.provider == playlist.provider }?.takeIf { it >= 0 }

    /** Fetches the picture of a playlist whose songs have changed. */
    private fun redraw(playlist: Playlist) {
        val turn = turn
        scope.launch {
            val cover = attempt { core.redrawPlaylist(playlist.provider, playlist.id) }?.cover ?: return@launch
            val row = playlist(playlist.id, playlist.provider) ?: return@launch
            if (turn == this@LibraryModel.turn && cover != row.cover) replace(row.copy(cover = cover), cover = true)
        }
    }

    /** Keeps the count on a playlist's row in step. Zero stands for a count nobody knows. */
    private fun recount(playlist: Playlist, by: Int) {
        val at = row(playlist) ?: return
        playlists = playlists?.toMutableList()?.apply {
            val now = this[at].trackCount.toInt()
            if (now > 0 || by > 0) this[at] = this[at].copy(trackCount = maxOf(0, now + by).toUInt())
        }
    }

    fun forget(track: Track) {
        core.removeFromHistory(track.provider, track.id)
        forgotten += 1
        onForget()
    }
}

/** The set with [id] in it or without it. */
private fun Set<String>.with(id: String, on: Boolean): Set<String> = if (on) this + id else this - id
