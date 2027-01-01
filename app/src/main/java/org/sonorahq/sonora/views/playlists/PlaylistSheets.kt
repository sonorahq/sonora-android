package org.sonorahq.sonora.views.playlists

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.CoverChange
import org.sonorahq.sonora.core.Playlist
import org.sonorahq.sonora.core.PlaylistRow
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.core.findPlaylists
import org.sonorahq.sonora.look.GhostRows
import org.sonorahq.sonora.look.Ghosts
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Notice
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.model.Addition
import org.sonorahq.sonora.model.Load
import org.sonorahq.sonora.model.PlaylistEdit
import org.sonorahq.sonora.model.Words
import org.sonorahq.sonora.model.attempt
import org.sonorahq.sonora.model.loading
import org.sonorahq.sonora.model.route
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.views.pages.NewPlaylistRow
import org.sonorahq.sonora.views.pages.songCount
import org.sonorahq.sonora.views.parts.Action
import org.sonorahq.sonora.views.parts.ActionMenu
import org.sonorahq.sonora.views.parts.CapsuleButton
import org.sonorahq.sonora.views.parts.Cover
import org.sonorahq.sonora.views.parts.FailureNotice
import org.sonorahq.sonora.views.parts.Fields
import org.sonorahq.sonora.views.parts.Grip
import org.sonorahq.sonora.views.parts.LocalSheet
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PanelField
import org.sonorahq.sonora.views.parts.RollsAlong
import org.sonorahq.sonora.views.parts.RowBody
import org.sonorahq.sonora.views.parts.SearchField
import org.sonorahq.sonora.views.parts.StackPage
import org.sonorahq.sonora.views.parts.Steps
import org.sonorahq.sonora.views.parts.ToggleRow
import org.sonorahq.sonora.views.parts.carried
import org.sonorahq.sonora.views.parts.placed
import org.sonorahq.sonora.views.parts.rememberReorder

/** The playlists songs can go into. One that holds them all already is checked, and a tap takes them out of it again. */
@Composable
fun AddToPlaylist(addition: Addition) {
    val app = LocalApp.current
    val library = app.library
    var ids by remember { mutableStateOf<List<String>?>(null) }
    var naming by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        failed = false
        if (library.playlists == null) library.read().join()
        failed = library.playlists == null
        ids = attempt { library.songs(addition) }
    }
    Steps(if (naming) listOf(false, true) else listOf(false), back = { naming = false }) { names ->
        if (names) {
            NamePlaylist { name ->
                val songs = ids ?: attempt { library.songs(addition) }
                if (songs == null) app.say(Words(R.string.toast_playlist_failed))
                songs != null && library.create(name, songs) != null
            }
        } else {
            PlaylistChoices(addition, ids, failed, retry = { attempt += 1 }) { naming = true }
        }
    }
}

/** The list of those playlists, with the way to [name] a new one over it. [ids] are the songs once they are known. */
@Composable
private fun PlaylistChoices(addition: Addition, ids: List<String>?, failed: Boolean, retry: () -> Unit, name: () -> Unit) {
    val app = LocalApp.current
    val sheet = LocalSheet.current
    val library = app.library

    /** Which of the songs a playlist holds, by the playlist's id. */
    val held = remember { mutableStateMapOf<String, Set<String>>() }
    // A few are asked at a time, because one that was asked cannot be called back and a tap would have to wait behind them all.
    val asking = remember { Semaphore(4) }
    var query by remember { mutableStateOf("") }
    StackPage(stringResource(R.string.menu_add_to_playlist_1)) {
        SearchField(query, { query = it }, stringResource(R.string.menu_search_playlists), Modifier.padding(bottom = 8.dp))
        val taking = library.takingSongs
        val lists = remember(taking, query) { if (query.isBlank()) taking else findPlaylists(taking.map(PlaylistRow::Playlist), query.trim()).mapNotNull { taking.getOrNull(it.toInt()) } }
        LazyColumn(Modifier.height((LocalConfiguration.current.screenHeightDp * 0.6f).dp)) {
            item(key = "new") { NewPlaylistRow(name) }
            if (library.playlists == null && !failed) item { Ghosts { GhostRows() } }
            if (failed) {
                item { FailureNotice(null, Modifier.padding(top = 60.dp), R.string.playlists_unread, retry) }
            } else if (library.playlists != null && lists.isEmpty()) {
                item { Notice(R.drawable.ic_list_music, stringResource(if (query.isEmpty()) R.string.library_no_playlists else R.string.library_no_matches), Modifier.padding(top = 60.dp)) }
            }
            items(lists.placed(Playlist::id), key = { it.id }) { (_, list) ->
                val songs = ids
                LaunchedEffect(songs) {
                    if (songs == null || list.id in held) return@LaunchedEffect
                    asking.withPermit { attempt { app.core.playlistHolds(addition.provider, list.id, songs) } }?.let { held[list.id] = it.toSet() }
                }
                val whole = !songs.isNullOrEmpty() && held[list.id]?.containsAll(songs) == true
                Box(
                    Modifier.rowPressable {
                        library.file(addition, list, taking = whole)
                        sheet.close()
                    },
                ) {
                    RowBody(list.name, list.cover, detail = if (list.trackCount > 0u) songCount(list.trackCount.toInt()) else "", icon = R.drawable.ic_list_music) {
                        if (whole) Icon(R.drawable.ic_check, 24.dp, playingPalette.accent)
                    }
                }
            }
        }
    }
}

/** Makes an empty playlist and opens it. */
@Composable
fun CreatePlaylist() {
    val app = LocalApp.current
    NamePlaylist { name ->
        val made = app.library.create(name, emptyList())
        if (made != null) app.shell.go(made.route)
        made != null
    }
}

/** Asks for the name of a new playlist. The sheet goes once [create] says the playlist is there. */
@Composable
private fun NamePlaylist(create: suspend (String) -> Boolean) {
    val sheet = LocalSheet.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val submit = {
        if (name.isNotBlank() && !busy) {
            busy = true
            scope.launch {
                val done = create(name.trim())
                busy = false
                if (done) sheet.close()
            }
        }
    }
    StackPage(stringResource(R.string.playlist_create_title)) {
        Fields { PanelField(name, { name = it }, stringResource(R.string.playlist_name_placeholder), action = ImeAction.Done, onDone = submit) }
        CapsuleButton(stringResource(R.string.create), Modifier.padding(top = 14.dp), busy = busy, enabled = name.isNotBlank(), action = submit)
    }
}

/** A song of the editor with a mark of its own, since a playlist may hold one twice. */
private class Entry(val id: Int, val track: Track)

/**
 * Changes a playlist: its cover, its name, who can find it, and its songs, which a handle moves and a cross
 * takes out. Nothing is written before Save. Whatever the provider does not allow is not there.
 */
@Composable
fun PlaylistEditor(playlist: Playlist) {
    val app = LocalApp.current
    val sheet = LocalSheet.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(playlist.name) }
    var open by remember { mutableStateOf(playlist.public) }
    var cover by remember { mutableStateOf<CoverChange>(CoverChange.Keep) }
    var picture by remember { mutableStateOf<Bitmap?>(null) }
    var songs by remember { mutableStateOf<Load<List<Entry>>>(Load.Loading) }

    /** The songs as the provider listed them. */
    var before by remember { mutableStateOf(emptyList<Track>()) }
    var attempt by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        if (!playlist.rights.songs) return@LaunchedEffect
        songs = Load.Loading
        songs = loading {
            before = app.core.playlistTracks(playlist.provider, playlist.id)
            before.mapIndexed(::Entry)
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val taken = withContext(Dispatchers.IO) { runCatching { upright(context.contentResolver, uri) }.getOrNull() }
            if (taken == null) return@launch app.say(Words(R.string.playlist_cover_not_a_picture))
            picture = taken
            cover = CoverChange.Replace(withContext(Dispatchers.Default) { ByteArrayOutputStream().also { taken.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray() })
        }
    }

    fun save() {
        val now = songs.loaded?.map { it.track }
        val edit = PlaylistEdit(
            name = name.trim().takeIf { it.isNotEmpty() && it != playlist.name },
            cover = cover,
            open = open.takeIf { it != playlist.public },
            songs = now?.takeIf { it.map(Track::id) != before.map(Track::id) }?.let { before to it },
        )
        if (edit.name == null && edit.cover == CoverChange.Keep && edit.open == null && edit.songs == null) return sheet.close()
        saving = true
        scope.launch {
            val done = app.library.save(playlist, edit)
            saving = false
            if (done) sheet.close()
        }
    }

    StackPage(stringResource(R.string.playlist_edit_title)) {
        if (playlist.rights.edit) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                CoverPicker(playlist, cover, picture, { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    picture = null
                    cover = if (playlist.rights.coverOff) CoverChange.Remove else CoverChange.Keep
                }
                Fields { PanelField(name, { name = it }, stringResource(R.string.playlist_name_placeholder), action = ImeAction.Done) }
                if (playlist.rights.visibility) Panel { ToggleRow(stringResource(R.string.public_playlist), open) { open = it } }
            }
        }
        CapsuleButton(stringResource(R.string.common_save), Modifier.padding(vertical = 14.dp), busy = saving, enabled = name.isNotBlank(), action = ::save)
        if (playlist.rights.songs) {
            when (val load = songs) {
                Load.Loading -> Ghosts { GhostRows(count = 5) }
                is Load.Failed -> FailureNotice(load, Modifier.padding(vertical = 50.dp), R.string.songs_unread) { attempt += 1 }
                is Load.Loaded -> Entries(load.value, movable = playlist.rights.order && before.none { it.id.isEmpty() }) { songs = Load.Loaded(it) }
            }
        }
        if (playlist.rights.edit) {
            TextButton(
                {
                    sheet.close()
                    app.deleting = playlist
                },
                Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.playlist_delete_title), color = Theme.danger) }
        }
    }
}

/** Reads a picked photo upright and small enough for any provider, which the camera's own files are not. */
private fun upright(resolver: ContentResolver, uri: Uri): Bitmap {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
        @Suppress("DEPRECATION")
        return MediaStore.Images.Media.getBitmap(resolver, uri)
    }
    return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val longest = max(info.size.width, info.size.height)
        if (longest > 2048) decoder.setTargetSize(info.size.width * 2048 / longest, info.size.height * 2048 / longest)
    }
}

@Composable
private fun CoverPicker(playlist: Playlist, cover: CoverChange, picture: Bitmap?, pick: () -> Unit, remove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val words = stringResource(R.string.column_cover)
    Box(Modifier.pressable(0.98f, enabled = playlist.rights.cover, shape = Radius.card) { menu = true }.size(168.dp).semantics { contentDescription = words }) {
        if (picture != null) {
            Image(picture.asImageBitmap(), null, Modifier.size(168.dp).clip(Radius.card).border(Theme.rim, Theme.outline, Radius.card), contentScale = ContentScale.Crop)
        } else {
            Cover(if (cover == CoverChange.Remove) null else playlist.cover, shape = Radius.card, icon = R.drawable.ic_list_music)
        }
        if (playlist.rights.cover) {
            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(36.dp).background(Theme.slab, CircleShape), contentAlignment = Alignment.Center) {
                Icon(R.drawable.ic_pencil, 17.dp, Theme.title)
            }
        }
        ActionMenu(menu, { menu = false }) {
            Action(R.drawable.ic_image, stringResource(R.string.playlist_cover_choose), run = pick)
            if ((cover != CoverChange.Keep || playlist.rights.coverOff) && cover != CoverChange.Remove) {
                Action(R.drawable.ic_trash_2, stringResource(R.string.playlist_cover_remove), danger = true, run = remove)
            }
        }
    }
}

/** The songs of the editor. A handle lifts one and the others step aside for it. */
@Composable
private fun Entries(entries: List<Entry>, movable: Boolean, change: (List<Entry>) -> Unit) {
    val state = rememberLazyListState()
    val reorder = rememberReorder(Theme.pitch)
    RollsAlong(reorder, state)
    LazyColumn(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.45f).dp), state, userScrollEnabled = reorder.held == null) {
        itemsIndexed(entries, key = { _, entry -> entry.id }) { index, entry ->
            Row(
                (if (!reorder.busy) Modifier.animateItem() else Modifier).carried(reorder, entry.id, index),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RowBody(entry.track.name, entry.track.cover, Modifier.weight(1f), subtitle = entry.track.subtitle, detail = entry.track.artists, explicit = entry.track.explicit, gutter = 0.dp)
                // Every copy of a song goes with it.
                RoundButton(R.drawable.ic_x, stringResource(R.string.panels_remove, entry.track.name), tint = Theme.muted) { change(entries.filter { it.track.id != entry.track.id }) }
                if (movable) {
                    Grip(reorder, entry.id, index, entries.size, DpSize(44.dp, Theme.pitch)) { from, to -> change(entries.toMutableList().apply { add(to, removeAt(from)) }) }
                }
            }
        }
    }
}
