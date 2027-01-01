package org.sonorahq.sonora.model

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.OriginKind
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.Tint

/** The layout of the file a board is kept in. A file of another one is not read. */
private const val FORMAT = 1

/** What one kind of widget shows of the board. */
enum class WidgetPart { Playing, Picks }

/** What the widgets show. It is kept in a file, since they are drawn again after a restart of the phone, before anything is read. */
data class WidgetBoard(
    /** The account whose music it is, or null while nobody is signed in. */
    val account: String? = null,
    val song: Song? = null,
    /** The songs played last, newest first, one of each record and none of the one [song] is on. */
    val recents: List<Tile> = emptyList(),
    /** What the service of the account picks for the listener. */
    val picks: List<Tile> = emptyList(),
) {
    /** Something that starts with a tap. */
    data class Tile(
        /** The [TileName] as text. */
        val id: String,
        val title: String,
        /** The second line, such as the artists or the kind of a collection. */
        val detail: String,
        val explicit: Boolean = false,
        /** The name of its file among the covers of the widgets. */
        val cover: String? = null,
        /** Whether the cover is the round picture of an artist. */
        val round: Boolean = false,
    )

    /** The song that plays or played last. */
    data class Song(
        /** The tile that plays it again once it is in no queue any more. */
        val id: String,
        val title: String,
        val artists: String,
        val explicit: Boolean = false,
        val cover: String? = null,
        val tint: Tint? = null,
        /** The other device of the listener it is on, if it is not on this phone. */
        val device: String? = null,
        val playing: Boolean = false,
        /** Whether a song comes after it. */
        val next: Boolean = false,
        /** When it ends on another device, in milliseconds since 1970, or zero. Nobody tells a sleeping app of that. */
        val ends: Long = 0,
    )

    /** What the widgets call the tile [id]. */
    fun title(id: String): String? = if (id == song?.id) song.title else (recents + picks).firstOrNull { it.id == id }?.title

    /** The board without what a [part] does not show. */
    fun only(part: WidgetPart): WidgetBoard = when (part) {
        WidgetPart.Playing -> copy(picks = emptyList())
        WidgetPart.Picks -> WidgetBoard(picks = picks)
    }

    /** The accounts the tiles of a [part] play from. */
    fun homes(part: WidgetPart): Set<String> = only(part).run { recents + picks }.mapNotNull { TileName.of(it.id)?.provider }.toSet()

    /** The files of the covers of a [part], that of the song first. */
    fun covers(part: WidgetPart): Set<String> = only(part).run { listOf(song?.cover) + (recents + picks).map { it.cover } }.filterNotNull().toSet()

    fun bytes(): ByteArray = ByteArrayOutputStream().also { bytes ->
        DataOutputStream(bytes).run {
            writeInt(FORMAT)
            text(account)
            writeBoolean(song != null)
            song?.let {
                listOf(it.id, it.title, it.artists, it.cover, it.device).forEach(::text)
                listOf(it.explicit, it.playing, it.next, it.tint != null).forEach(::writeBoolean)
                it.tint?.let { tint ->
                    writeFloat(tint.hue)
                    writeFloat(tint.saturation)
                }
                writeLong(it.ends)
            }
            for (tiles in listOf(recents, picks)) {
                writeInt(tiles.size)
                for (tile in tiles) {
                    listOf(tile.id, tile.title, tile.detail, tile.cover).forEach(::text)
                    writeBoolean(tile.explicit)
                    writeBoolean(tile.round)
                }
            }
        }
    }.toByteArray()

    companion object {
        /** The most letters of a name that are kept, which no widget has room for. */
        private const val LONGEST = 300

        /** The most tiles a file is read for, should it be damaged. */
        private const val MOST = 64

        /** The board in [bytes], or an empty one when they hold none. */
        fun of(bytes: ByteArray): WidgetBoard = try {
            DataInputStream(ByteArrayInputStream(bytes)).run {
                if (readInt() != FORMAT) return WidgetBoard()
                WidgetBoard(text(), if (readBoolean()) song() else null, tiles(), tiles())
            }
        } catch (_: IOException) {
            WidgetBoard()
        }

        private fun DataInputStream.song(): Song {
            val (id, title, artists, cover, device) = List(5) { text() }
            val (explicit, playing, next, tinted) = List(4) { readBoolean() }
            val tint = if (tinted) Tint(readFloat(), readFloat()) else null
            return Song(id.orEmpty(), title.orEmpty(), artists.orEmpty(), explicit, cover, tint, device, playing, next, readLong())
        }

        private fun DataInputStream.tiles() = List(readInt().coerceIn(0, MOST)) {
            val (id, title, detail, cover) = List(4) { text() }
            Tile(id.orEmpty(), title.orEmpty(), detail.orEmpty(), readBoolean(), cover, readBoolean())
        }

        private fun DataInputStream.text(): String? = if (readBoolean()) readUTF() else null

        /** A name without what no widget has room for. */
        fun short(name: String): String = name.take(LONGEST)
    }
}

private fun DataOutputStream.text(text: String?) {
    writeBoolean(text != null)
    if (text != null) writeUTF(text)
}

/** How a tile names what it plays, for as long as that exists. */
data class TileName(val kind: String, val provider: String, val id: String) {
    val text: String get() = listOf(kind, provider, id).joinToString(SEPARATOR)

    /** The collection or the station it stands for, or null for a song. */
    fun origin(title: String): Origin? = Kinds[kind]?.let { Origin(it, id, title) }

    companion object {
        /** The ids of a service never hold it. */
        private const val SEPARATOR = "\u001F"
        private const val TRACK = "track"
        private val Kinds = mapOf(
            "album" to OriginKind.ALBUM, "playlist" to OriginKind.PLAYLIST, "artist" to OriginKind.ARTIST, "station" to OriginKind.STATION,
        )

        /** Reads a [text] back, or answers null for one that names nothing. */
        fun of(text: String): TileName? {
            val parts = text.split(SEPARATOR, limit = 3)
            if (parts.size < 3 || parts[0] != TRACK && parts[0] !in Kinds || parts[1].isEmpty() || parts[2].isEmpty()) return null
            return TileName(parts[0], parts[1], parts[2])
        }

        fun of(track: Track): TileName? = if (track.playable && track.id.isNotEmpty()) TileName(TRACK, track.provider, track.id) else null

        /** Null for what does not play by itself. */
        fun of(item: Item): TileName? = when (item) {
            is Item.Track -> of(item.track)
            is Item.Album -> TileName("album", item.album.provider, item.album.id)
            is Item.Playlist -> TileName("playlist", item.playlist.provider, item.playlist.id)
            is Item.Artist -> TileName("artist", item.artist.provider, item.artist.id)
            is Item.Station -> TileName("station", item.station.provider, item.station.id)
            is Item.Genre, is Item.Account -> null
        }
    }
}
