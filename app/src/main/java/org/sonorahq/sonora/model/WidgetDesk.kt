package org.sonorahq.sonora.model

import androidx.annotation.StringRes
import kotlin.math.abs
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.HomeFeed
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.Playback
import org.sonorahq.sonora.core.Status
import org.sonorahq.sonora.core.Track

/** The most tiles the widgets show of the songs played last, and of the quick picks, which scroll. */
private const val MOST = 8
private const val MOST_PICKS = 24

/** The fewest things to play a shelf needs to stand in for the quick picks. */
private const val FEWEST = 4

/** How far the end of a song may move before that is told, in milliseconds. */
private const val SLACK = 2_000L

/** How long after its end a song still counts as playing, in milliseconds. The next one takes a moment to be told. */
const val WIDGET_GRACE = 15_000L

/** A board whose covers may still have to be fetched. */
class WidgetDraft(
    val board: WidgetBoard,
    /** Where the cover of each file comes from, the best address first. */
    val covers: Map<String, List<String>>,
)

/**
 * Decides what is on the widgets from what the app hears. [name] gives the file of the cover at an address, [large] finds
 * the large cover of a song and [word] reads a text of the app.
 */
class WidgetDesk(
    private var last: WidgetBoard,
    private val name: (address: String, large: Boolean) -> String,
    private val large: (Track) -> String?,
    private val word: (Int) -> String,
) {
    /** What of the playback the widgets show. */
    private data class Heard(val track: Track?, val playing: Boolean, val device: String?, val next: Boolean, val ends: Long)

    private var heard: Heard? = null
    private var account: String? = null

    /** Whether the app has said whose music it shows. Until then all of the last launch stays. */
    var told = false
        private set

    /** Whether the song on the board stays when nothing is left to play. That of another listener does not. */
    private var lasts = true

    /** Whether the last song was on another device of the listener. */
    private var visiting = last.song?.device != null

    /** The lists read since the app started. Until then the ones of the last launch stay. */
    private var recents: List<Track>? = null
    private var picks: List<Item>? = null

    /** The song heard of last. */
    val track: Track? get() = heard?.track

    /** Whether nobody has read any picks for the account yet. */
    val wantsPicks: Boolean get() = (picks ?: last.picks).isEmpty()

    /** Turns to another account, or to nobody. [handed] tells of another listener on the same one. Answers whether that is news. */
    fun show(account: String?, handed: Boolean = false): Boolean {
        if (told && account == this.account && !handed) return false
        val other = handed || account != (if (told) this.account else last.account)
        if (handed) {
            heard = null
            lasts = false
        }
        if (other) {
            recents = emptyList()
            picks = emptyList()
        }
        this.account = account
        told = true
        return true
    }

    /** Takes in what plays, [position] seconds into the song. Answers whether the widgets have something else to show. */
    fun hear(playback: Playback, position: Double, now: Long): Boolean {
        val playing = playback.status == Status.PLAYING || playback.status == Status.LOADING
        val length = playback.durationMs.toLong()
        val rough = if (playback.away != null && playing && length > 0) now + length - (position * 1000).toLong() else 0
        val before = heard
        val ends = before?.ends?.takeIf { it != 0L && rough != 0L && abs(it - rough) < SLACK } ?: rough
        val next = Heard(playback.track, playing, playback.away?.name, playback.hasNext, ends)
        if (next == before) return false
        heard = next
        if (next.track != null) {
            lasts = true
            visiting = next.device != null
        }
        return true
    }

    /** Takes the song of another device off, since the listener signed out of the account it came by. Answers whether there was one. */
    fun partFromDevices(): Boolean {
        if (visiting) lasts = false
        return visiting
    }

    fun played(tracks: List<Track>) {
        recents = tracks.filter { TileName.of(it) != null }
    }

    /**
     * Takes in the start page. Without quick picks the first shelf with something to play stands in for them, but not the
     * one of what was played last. Answers whether the page has come that far.
     */
    fun pick(feed: HomeFeed): Boolean {
        if (feed.picking) return false
        picks = feed.quickPicks.playable.ifEmpty {
            feed.shelves.filterNot { it.isPlayed }.map { it.items.playable }.firstOrNull { it.size >= FEWEST }.orEmpty()
        }
        return true
    }

    private val List<Item>.playable: List<Item> get() = filter { TileName.of(it) != null }

    /** What the widgets show at the time [now]. */
    fun draft(now: Long): WidgetDraft {
        val covers = mutableMapOf<String, List<String>>()
        val board = WidgetBoard(
            account = account,
            song = song(now, covers),
            recents = recents?.let { tracks -> tiles(singles(tracks).map(Item::Track), covers) } ?: last.recents,
            picks = picks?.let { tiles(it.take(MOST_PICKS), covers) } ?: last.picks,
        )
        return WidgetDraft(board, covers)
    }

    /** The song the widgets show. */
    val song: WidgetBoard.Song? get() = last.song

    /** What the widgets call the tile [id]. */
    fun title(id: String): String? = last.title(id)

    /** Takes in that [board] is what the widgets show now. */
    fun shown(board: WidgetBoard) {
        last = board
    }

    private fun song(now: Long, covers: MutableMap<String, List<String>>): WidgetBoard.Song? {
        val heard = heard
        val track = heard?.track
        // A queue that came back with another account than the shown one waits there, out of sight.
        if (track == null || !(track.provider == account || heard.playing || heard.device != null)) {
            // A queue that is gone leaves the song there to be played again.
            val song = last.song?.takeIf { lasts && TileName.of(it.id)?.provider == account } ?: return null
            return song.copy(device = null, playing = false, next = false, ends = 0)
        }
        val small = track.cover
        val file = small?.let { name(it, true) }
        if (file != null) covers[file] = listOfNotNull(large(track), small).distinct()
        val over = heard.ends != 0L && now >= heard.ends + WIDGET_GRACE
        return WidgetBoard.Song(
            id = TileName.of(track)?.text.orEmpty(), title = WidgetBoard.short(track.name), artists = WidgetBoard.short(track.artists),
            explicit = track.explicit, cover = file, device = heard.device?.let(WidgetBoard::short), playing = heard.playing && !over,
            next = heard.next, ends = if (over) 0 else heard.ends,
        )
    }

    /** One song of each record, since a cover is most of what a tile shows. The record that plays has the large cover already. */
    private fun singles(tracks: List<Track>): List<Track> {
        val playing = heard?.track ?: tracks.firstOrNull { TileName.of(it)?.text == last.song?.id }
        val seen = mutableSetOf<String>()
        playing?.let { seen += it.recorded }
        return tracks.filter { seen.add(it.recorded) }.take(MOST)
    }

    /** What the song came out on, which has one cover for all its songs. */
    private val Track.recorded: String
        get() = albumId?.takeIf(String::isNotEmpty) ?: (if (album.isEmpty()) null else "$album\n$artists") ?: cover ?: id

    private fun tiles(items: List<Item>, covers: MutableMap<String, List<String>>): List<WidgetBoard.Tile> = items.mapNotNull { item ->
        val id = TileName.of(item) ?: return@mapNotNull null
        val face = item.face
        val file = face.cover?.let { name(it, false) }
        if (file != null) covers[file] = listOf(face.cover)
        WidgetBoard.Tile(
            id = id.text, title = WidgetBoard.short(face.title), detail = WidgetBoard.short(item.detail(face)),
            explicit = (item as? Item.Track)?.track?.explicit ?: (item as? Item.Album)?.album?.explicit ?: false, cover = file, round = face.round,
        )
    }

    /** Who made it, or what it is where nobody did. */
    private fun Item.detail(face: Face): String {
        @StringRes val own = if (this is Item.Playlist && playlist.owned) R.string.devices_jam_you else null
        return own?.let(word) ?: face.who.ifEmpty { if (this is Item.Track) "" else word(face.kind) }
    }
}
