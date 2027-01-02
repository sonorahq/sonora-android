package org.sonorahq.sonora.model

import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Album
import org.sonorahq.sonora.core.ArtistCard
import org.sonorahq.sonora.core.ArtistRef
import org.sonorahq.sonora.core.BrowsePage
import org.sonorahq.sonora.core.CollectionKind
import org.sonorahq.sonora.core.Genre
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.ItemKind
import org.sonorahq.sonora.core.KeptAccount
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.OriginKind
import org.sonorahq.sonora.core.Playlist
import org.sonorahq.sonora.core.ProfileCircle
import org.sonorahq.sonora.core.ReleaseKind
import org.sonorahq.sonora.core.SavedKind
import org.sonorahq.sonora.core.Scrobbler
import org.sonorahq.sonora.core.Service
import org.sonorahq.sonora.core.Shelf
import org.sonorahq.sonora.core.ShelfLink
import org.sonorahq.sonora.core.SortField
import org.sonorahq.sonora.core.Sorting
import org.sonorahq.sonora.core.Station
import org.sonorahq.sonora.core.StreamNetwork
import org.sonorahq.sonora.core.Track

/** One of the lists the library tab leads to. */
enum class LibraryShelf(@StringRes val title: Int, @DrawableRes val icon: Int, val standard: Sorting) {
    SONGS(R.string.nav_songs, R.drawable.ic_music, Sorting(SortField.DATE_ADDED, true)),
    PLAYLISTS(R.string.nav_playlists, R.drawable.ic_list_music, Sorting(SortField.MODIFIED, true)),
    ALBUMS(R.string.nav_albums, R.drawable.ic_disc_3, Sorting(SortField.DATE_ADDED, true)),
    ARTISTS(R.string.nav_artists, R.drawable.ic_user_round, Sorting(SortField.DATE_ADDED, true)),

    /** The liked songs of a library that holds more than those. */
    FAVORITES(R.string.library_liked_songs, R.drawable.ic_heart, Sorting(SortField.DATE_LIKED, true)),
}

/** Where a tap on a card or a link goes. */
sealed interface Route {
    /** The picture the link that opens the page shows. */
    val cover: String? get() = null

    /** The account the page belongs to, or null for one that shows whichever account is active. */
    val provider: String? get() = null

    /** The album, playlist or artist the route leads to. */
    val page: PageRef? get() = null

    data class AlbumPage(override val provider: String, val id: String, val name: String, override val cover: String?) : Route {
        override val page get() = PageRef(ItemKind.ALBUM, provider, id, name, cover)
    }

    data class PlaylistPage(override val provider: String, val id: String, val name: String, override val cover: String?) : Route {
        override val page get() = PageRef(ItemKind.PLAYLIST, provider, id, name, cover)
    }

    /** Somebody whose page a name leads to. */
    sealed interface Someone : Route {
        val name: String
    }

    data class ArtistPage(override val provider: String, val id: String, override val name: String, override val cover: String?) : Someone {
        override val page get() = PageRef(ItemKind.ARTIST, provider, id, name, cover)
    }

    /** The page of an account, the listener's own or anyone else's. */
    data class ProfilePage(override val provider: String, val id: String, override val name: String, override val cover: String?) : Someone

    /** A shelf of an account's page in full, by its title. */
    data class ProfileShelf(override val provider: String, val id: String, val shelf: String, val name: String) : Route

    /** Who follows an account, or whom it follows. */
    data class People(override val provider: String, val id: String, val circle: ProfileCircle, val name: String) : Route

    data class SongPage(override val provider: String, val id: String, val name: String, override val cover: String?) : Route

    /** The comments on a song that is not playing. */
    data class Comments(override val provider: String, val id: String, val name: String) : Route

    data class Library(val shelf: LibraryShelf) : Route
    data object Downloads : Route

    /** Every play the account made. */
    data object Recents : Route

    /** A folder of playlists. */
    data class Folder(override val provider: String, val id: String, val name: String) : Route

    /** Every song of an artist. With [favorites] the page opens on the liked ones among them. */
    data class ArtistSongs(override val provider: String, val artist: String, val name: String, val favorites: Boolean = false) : Route

    /** A genre, the editors' picks or a whole shelf of the home page. */
    data class Browse(override val provider: String, val what: BrowsePage, val name: String) : Route

    /** The new releases of the artists the account follows. */
    data class Releases(override val provider: String) : Route

    /** A page of the settings. */
    data class Settings(val room: SettingsRoom = SettingsRoom.Home) : Route

    /** Whether both lead to one page. Links to a page may name it differently or lack its cover. */
    fun leadsTo(other: Route): Boolean {
        val (one, two) = page to other.page
        if (one != null || two != null) return one?.kind == two?.kind && one?.id == two?.id && provider == other.provider
        return when {
            this is Browse && other is Browse -> provider == other.provider && what == other.what
            this is Folder && other is Folder -> provider == other.provider && id == other.id
            this is ArtistSongs && other is ArtistSongs -> copy(name = other.name) == other
            this is ProfilePage && other is ProfilePage -> provider == other.provider && id == other.id
            this is People && other is People -> copy(name = other.name) == other
            this is SongPage && other is SongPage -> provider == other.provider && id == other.id
            this is Comments && other is Comments -> copy(name = other.name) == other
            else -> this == other
        }
    }
}

/** The pages of the settings. */
sealed interface SettingsRoom {
    data object Home : SettingsRoom
    data object Appearance : SettingsRoom
    data object Playback : SettingsRoom
    data class Stream(val network: StreamNetwork) : SettingsRoom
    data object Equalizer : SettingsRoom
    data object Lyrics : SettingsRoom
    data object LyricsSources : SettingsRoom
    data object Romanization : SettingsRoom
    data object Scrobbling : SettingsRoom
    data class Scrobbler(val id: String) : SettingsRoom
    data object Sessions : SettingsRoom
    data object Storage : SettingsRoom
    data object About : SettingsRoom

    /** The licences of the Rust libraries inside the core. */
    data object Notices : SettingsRoom
}

/** An album, a playlist or an artist as a menu takes it, whichever card, row or header it is on. */
data class PageRef(val kind: ItemKind, val provider: String, val id: String, val name: String, val cover: String? = null) {
    val origin: Origin
        get() = Origin(
            when (kind) {
                ItemKind.ALBUM, ItemKind.TRACK -> OriginKind.ALBUM
                ItemKind.PLAYLIST -> OriginKind.PLAYLIST
                ItemKind.ARTIST -> OriginKind.ARTIST
            },
            id,
            name,
        )

    val saved: SavedKind
        get() = when (kind) {
            ItemKind.ALBUM, ItemKind.TRACK -> SavedKind.ALBUM
            ItemKind.PLAYLIST -> SavedKind.PLAYLIST
            ItemKind.ARTIST -> SavedKind.ARTIST
        }

    /** What the page downloads as, or null when it is no album or playlist. */
    val downloadable: Downloadable?
        get() = when (kind) {
            ItemKind.ALBUM -> Downloadable(CollectionKind.ALBUM, provider, id, name)
            ItemKind.PLAYLIST -> Downloadable(CollectionKind.PLAYLIST, provider, id, name)
            ItemKind.TRACK, ItemKind.ARTIST -> null
        }

    /** What the kind is called. */
    val word: Int
        @StringRes get() = when (kind) {
            ItemKind.TRACK -> R.string.kind_song
            ItemKind.ALBUM -> R.string.kind_album
            ItemKind.PLAYLIST -> R.string.kind_playlist
            ItemKind.ARTIST -> R.string.kind_artist
        }
}

val Album.route: Route get() = Route.AlbumPage(provider, id, name, cover)
val Playlist.route: Route get() = Route.PlaylistPage(provider, id, name, cover)
val ArtistCard.route: Route get() = Route.ArtistPage(provider, id, name, cover)

/** The page of the song's album, for a song that names it. */
val Track.albumRoute: Route? get() = albumId?.takeIf(String::isNotEmpty)?.let { Route.AlbumPage(provider, it, album, cover) }

/** The song's own page. */
val Track.songRoute: Route get() = Route.SongPage(provider, id, name, cover)

/** The page of whoever made the playlist, where the service keeps one. */
val Playlist.ownerRoute: Route.ProfilePage? get() = ownerId?.let { Route.ProfilePage(provider, it, owner, null) }

/** The pages of everyone named, for those that have one. */
fun List<ArtistRef>.routes(provider: String): List<Route.ArtistPage> =
    mapNotNull { artist -> artist.id?.takeIf(String::isNotEmpty)?.let { Route.ArtistPage(provider, it, artist.name, null) } }

val Item.route: Route?
    get() = when (this) {
        is Item.Album -> album.route
        is Item.Playlist -> playlist.route
        is Item.Artist -> artist.route
        is Item.Account -> account.route
        is Item.Track, is Item.Genre, is Item.Station -> null
    }

/** How an item introduces itself. [who] is empty where nobody made it, and [round] is set for a person. */
class Face(val title: String, @StringRes val kind: Int, val who: String, val cover: String?, val round: Boolean = false)

val Item.face: Face
    get() = when (this) {
        is Item.Track -> Face(track.name, R.string.kind_song, track.artists, track.cover)
        is Item.Album -> Face(album.name, album.kind.word, album.artists, album.cover)
        is Item.Playlist -> Face(playlist.name, R.string.kind_playlist, playlist.owner, playlist.cover)
        is Item.Artist -> Face(artist.name, R.string.kind_artist, "", artist.cover, round = true)
        is Item.Station -> Face(station.name, R.string.kind_provider_station, "", station.cover)
        is Item.Genre -> Face(genre.name, R.string.column_genre, "", genre.cover)
        is Item.Account -> Face(account.name, R.string.user_eyebrow, "", account.cover, round = true)
    }

/** The song of an item that is one. */
val Item.song: Track? get() = (this as? Item.Track)?.track

/** The account an item with a page or a song belongs to. */
val Item.home: String? get() = song?.provider ?: route?.provider

/** Tells the items of one list apart. */
val Item.key: String
    get() = when (this) {
        is Item.Track -> "t:" + track.id
        is Item.Album -> "a:" + album.id
        is Item.Playlist -> "p:" + playlist.id
        is Item.Artist -> "r:" + artist.id
        is Item.Genre -> "g:" + genre.id
        is Item.Station -> "s:" + station.id
        is Item.Account -> "u:" + account.id
    }

/** Whether it is the shelf of what was played lately. */
val Shelf.isPlayed: Boolean get() = more == ShelfLink.Recents

/**
 * The albums of what was played lately, each once. A song stands for the album it is on, and what is no album is left
 * out. A service whose songs name no album keeps the shelf as it is.
 */
val Shelf.records: List<Item>
    get() {
        val albums = mutableListOf<Album>()
        for (album in items.mapNotNull { if (it is Item.Album) it.album else it.song?.record }) {
            val at = albums.indexOfFirst { it.isAlso(album) }
            // What a song knows of its album gives way to the album itself.
            if (at < 0) albums += album else if (!albums[at].told && album.told) albums[at] = album
        }
        return albums.map(Item::Album).ifEmpty { items }
    }

/**
 * Whether [other] is the same album, which some services list under several ids. The year and the kind tell apart what
 * an artist put out twice under one name, as far as both are known.
 */
private fun Album.isAlso(other: Album): Boolean {
    if (id == other.id) return true
    if (lead.isEmpty() || !lead.equals(other.lead, ignoreCase = true) || !name.equals(other.name, ignoreCase = true)) return false
    return !told || !other.told || kind == other.kind && (year == other.year || year == 0 || other.year == 0)
}

/** Whether more of the album is known than a song has of it. */
private val Album.told: Boolean get() = year != 0 || trackCount > 0u

/** The first artist, who stays the same where a song adds its guests. */
private val Album.lead: String get() = artistRefs.firstOrNull()?.name ?: artists

/** The album a song names, as far as the song knows it. */
private val Track.record: Album?
    get() = albumId?.takeIf { it.isNotEmpty() && album.isNotEmpty() }?.let { id ->
        Album(provider, id, album, artists, artistRefs, cover, ReleaseKind.ALBUM, year = 0, trackCount = 0u, explicit = false, rights = null)
    }

/** The page with the rest of a shelf. */
fun ShelfLink.route(provider: String, name: String): Route = when (this) {
    ShelfLink.Releases -> Route.Releases(provider)
    ShelfLink.Picks -> Route.Browse(provider, BrowsePage.Picks, name)
    ShelfLink.Recents -> Route.Recents
    is ShelfLink.Shelf -> Route.Browse(provider, BrowsePage.Shelf(id), name)
}

/** The list of songs played lately, whose menu can take one out. [name] is what the listener reads. */
fun recentsOrigin(name: String) = Origin(OriginKind.HOME, "recents", name)

val Origin.isRecents: Boolean get() = kind == OriginKind.HOME && id == "recents"

fun quickPicksOrigin(name: String) = Origin(OriginKind.HOME, "quick-picks", name)

fun LibraryShelf.origin(name: String) = Origin(OriginKind.LIBRARY, this.name.lowercase(), name)

val Station.origin: Origin get() = Origin(OriginKind.STATION, id, name)

val ReleaseKind.word: Int
    @StringRes get() = when (this) {
        ReleaseKind.ALBUM -> R.string.kind_album
        ReleaseKind.SINGLE -> R.string.release_single
        ReleaseKind.COMPILATION -> R.string.release_compilation
        ReleaseKind.EP -> R.string.release_ep
        ReleaseKind.AUDIOBOOK -> R.string.release_audiobook
        ReleaseKind.PODCAST -> R.string.release_podcast
    }

/** The second line of an album's card: who made it, or its year when nobody is named. */
val Album.detail: String get() = artists.ifEmpty { released }

/** The year it came out, or nothing when the service does not say. */
val Album.released: String get() = if (year > 0) year.toString() else ""

/** A sheet that opens from anywhere in the app. One takes the place of another. */
sealed interface AppSheet {
    data object Accounts : AppSheet
    data class Add(val addition: Addition) : AppSheet
    data object Create : AppSheet
    data class Edit(val playlist: Playlist) : AppSheet

    /** The places the music can play, with the devices of the account whose service [denied] it Sonora where there is one. */
    data class Devices(val denied: String?) : AppSheet

    /** The sign-in to the listener's own account with Sonora, which closes once it went through. */
    data object OwnAccount : AppSheet

    /** The way into a Sonora Session, and who is in it. */
    data object Session : AppSheet

    /** The way into a Jam of Spotify, and who is in it. */
    data object Jam : AppSheet

    /** The minutes until the music stops. */
    data object Sleep : AppSheet

    /** A service to sign in to, with the kept sign-in that is renewed where there is one. */
    data class SignIn(val service: Service, val kept: KeptAccount?) : AppSheet

    /** Whether it shows something of the active account, and so closes with it. */
    val belongs: Boolean
        get() = when (this) {
            is Add, Create, is Edit -> true
            is Devices -> denied != null
            Accounts, OwnAccount, Session, Jam, Sleep, is SignIn -> false
        }
}
