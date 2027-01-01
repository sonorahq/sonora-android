package org.sonorahq.sonora.model

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.sonorahq.sonora.core.HomeFeed
import org.sonorahq.sonora.core.HomeSink
import org.sonorahq.sonora.core.coverKey
import org.sonorahq.sonora.look.Tint
import org.sonorahq.sonora.look.reading
import org.sonorahq.sonora.look.within
import org.sonorahq.sonora.widgets.Widgets

/** How long a change waits for the next one, in milliseconds. */
private const val PAUSE = 80L

/** How many covers of the quick picks arrive at once, which leaves room for that of the song, and after how many they are drawn. */
private const val ARRIVING = 2
private const val SEEN = 8

/** How long a cover may hold up the name of its song. The widgets are drawn once more when it comes later. */
private const val PATIENCE = 400L

/** How long after its start a song is among the ones played last. */
private const val JOINS = 3_000L

/** How long a cover no widget shows stays, in milliseconds. Those of another listener go at once. */
private const val STAYS = 3_600_000L

/** The longest side of the covers in dp, for the song in use and for the tiles, and the most pixels they take. */
private const val LARGE = 180
private const val SMALL = 72
private const val MOST_LARGE = 540
private const val MOST_SMALL = 216
private const val QUALITY = 88

/**
 * Keeps the widgets in step with the app. It writes down what they show with the covers beside it, and hands them to the
 * system when that is something else than before. Without a widget on the home screen it does neither. Use it from the
 * main thread.
 */
class WidgetFeed(private val context: Context, private val app: AppModel) {
    private val folder = File(context.filesDir, "widgets")
    private val file = File(folder, "board")
    val widgets = Widgets(context, folder, app.looks)
    private val density = context.resources.displayMetrics.density

    /** The hues of the covers of songs, by their files. */
    private var tints = mutableMapOf<String, Tint?>()

    /** The parts of the board that are on the home screen. */
    private var placed = widgets.placed

    /** What one part shows: which of its accounts can play and which of its covers were there, besides what is on it. */
    private data class Shown(val board: WidgetBoard, val homes: Set<String>, val covers: Set<String>)

    /** What is on the widgets, as far as this process has drawn them. */
    private val shown = mutableMapOf<WidgetPart, Shown>()
    private val desk = WidgetDesk(if (placed.isEmpty()) WidgetBoard() else read(), ::name, app.player::large, context::getString)

    /** Each part is drawn by itself, so that neither waits for the covers of the other. */
    private val bursts = WidgetPart.entries.associateWith { part -> Burst(app.scope, PAUSE) { draw(part) } }
    private val writing = Mutex()

    /** What the file holds, as far as this process has written it. */
    private var written: WidgetBoard? = null
    private var reading: Job? = null

    /** Whether covers of another listener may still be here. */
    private var parting = true

    init {
        desk.song?.let { song -> song.cover?.let { tints[it] = song.tint } }
    }

    /** Turns to another account, whose lists come as they are read. Null has nobody signed in, and [handed] tells of another listener on the same one. */
    fun show(account: String?, handed: Boolean = false) {
        if (!desk.show(account, handed)) return
        parting = true
        publish()
        readRecents()
        // The first page of the app reads them too, but nobody may have opened it.
        if (!app.front && desk.wantsPicks) readPicks()
    }

    /** Takes in what the player shows. */
    fun follow(player: Player) {
        val before = desk.track
        if (!desk.hear(player.playback, player.position(), System.currentTimeMillis())) return
        publish(WidgetPart.Playing)
        if (player.track != null && !same(before, player.track)) readRecents(JOINS)
    }

    /** Takes in the start page of the shown account. */
    fun follow(feed: HomeFeed) {
        if (desk.pick(feed)) publish(WidgetPart.Picks)
    }

    /** Takes in that the history holds other plays. Those of other devices leave with the account they came by. */
    fun hear(signedIn: Boolean) {
        if (!signedIn && desk.partFromDevices()) publish(WidgetPart.Playing)
        readRecents()
    }

    /** Takes in that widgets were added or taken away. The last one takes everything along that was kept for it. */
    fun placed() {
        val before = placed
        placed = widgets.placed
        if (placed.isEmpty()) {
            bursts.values.forEach(Burst::stop)
            shown.clear()
            written = null
            app.scope.launch(Dispatchers.IO) { folder.deleteRecursively() }
            return
        }
        redraw()
        if (WidgetPart.Playing !in before) readRecents()
        if (desk.wantsPicks) readPicks()
    }

    /** Draws the widgets anew though they show the same, as in another theme. */
    fun redraw() {
        shown.clear()
        publish()
    }

    /** What the widgets call the tile [id]. */
    fun title(id: String): String? = desk.title(id)

    /** Returns once the widgets show all that is known of the song now. */
    suspend fun settle() = bursts.getValue(WidgetPart.Playing).settle()

    /** Has the widgets show what is known now, once nothing else changes. */
    fun publish() = WidgetPart.entries.forEach(::publish)

    private fun publish(part: WidgetPart) {
        if (part in placed && desk.told) bursts.getValue(part).ask()
    }

    /** Reads the songs played last, [after] milliseconds from now. */
    fun readRecents(after: Long = 0) {
        reading?.cancel()
        val slug = app.active?.slug
        if (WidgetPart.Playing !in placed || slug == null) return
        reading = app.scope.launch {
            delay(after)
            val plays = attempt { app.core.keptRecents(slug).plays } ?: return@launch
            if (slug != app.active?.slug) return@launch
            desk.played(plays.map { it.track })
            publish(WidgetPart.Playing)
        }
    }

    /** Reads the start page for a widget that was added before the listener has opened it. */
    private fun readPicks() {
        if (WidgetPart.Picks !in placed) return
        val session = app.session
        val slug = app.active?.slug ?: return
        val sink = object : HomeSink {
            override fun feed(feed: HomeFeed) {
                app.scope.launch { if (session == app.session) follow(feed) }
            }

            override fun settled(feed: HomeFeed) {}
        }
        app.scope.launch { attempt { app.core.home(slug, sink) } }
    }

    private suspend fun draw(part: WidgetPart) = coroutineScope {
        val draft = desk.draft(System.currentTimeMillis())
        val names = draft.board.covers(part)
        val song = draft.board.song?.cover.takeIf { part == WidgetPart.Playing }
        val arriving = Semaphore(if (part == WidgetPart.Picks) ARRIVING else names.size + 1)
        val loads = names.filter { it in draft.covers && !File(folder, it).exists() }.map { name ->
            launch { arriving.withPermit { fetch(part, name, draft.covers.getValue(name), large = name == song) } }
        }
        val light = song?.takeIf { it !in tints }?.let { name -> launch { tint(name, draft.covers[name].orEmpty().last()) } }
        val jobs = loads + listOfNotNull(light)
        withTimeoutOrNull(PATIENCE) { jobs.joinAll() }
        commit(part)
        for (some in if (part == WidgetPart.Picks) jobs.chunked(SEEN) else listOf(jobs)) {
            some.joinAll()
            commit(part)
        }
    }

    /** Writes down what is known now and shows a [part] of it with the covers that are there, unless the widgets do already. */
    private suspend fun commit(part: WidgetPart) = writing.withLock {
        withContext(NonCancellable) {
            val draft = desk.draft(System.currentTimeMillis()).board
            val board = draft.copy(song = draft.song?.let { it.copy(tint = it.cover?.let(tints::get)) })
            val homes = app.accounts.map { it.slug }.toSet()
            val covers = withContext(Dispatchers.IO) { board.covers(part).filter { File(folder, it).exists() }.toSet() }
            val now = Shown(board.only(part), homes intersect board.homes(part), covers)
            try {
                if (board != written) withContext(Dispatchers.IO) { write(board) }
                written = board
                desk.shown(board)
                if (shown[part] != now) {
                    withContext(Dispatchers.IO) { widgets.show(part, board, now.homes) }
                    shown[part] = now
                }
            } catch (error: IOException) {
                Log.w("sonora", "the widgets were not told", error)
            }
            val used = placed.flatMap(board::covers).toSet()
            val stays = if (parting) 0 else STAYS
            parting = false
            withContext(Dispatchers.IO) { clean(used, stays) }
        }
    }

    /** Puts the cover from the first address that answers into the file [name]. */
    private suspend fun fetch(part: WidgetPart, name: String, from: List<String>, large: Boolean) {
        val side = if (large) min(MOST_LARGE, (LARGE * density).roundToInt()) else min(MOST_SMALL, (SMALL * density).roundToInt())
        for (address in from) {
            val picture = app.images.image(address, whole = true) ?: continue
            return withContext(NonCancellable + Dispatchers.IO) {
                try {
                    // Both parts may fetch the same cover at once.
                    save(picture, side, File(folder, name), File(folder, "$name.$part"))
                } catch (error: IOException) {
                    Log.w("sonora", "a cover for the widgets was not kept", error)
                }
            }
        }
    }

    /** Keeps the middle of [picture] as a square of [side] pixels at most, written to [part] first. */
    private fun save(picture: Bitmap, side: Int, to: File, part: File) {
        folder.mkdirs()
        picture.reading { whole ->
            val edge = min(whole.width, whole.height)
            val square = Bitmap.createBitmap(whole, (whole.width - edge) / 2, (whole.height - edge) / 2, edge, edge)
            val small = square.within(side)
            part.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        }
        if (!part.renameTo(to)) throw IOException("the cover has no place")
    }

    /** Reads the hue of the song's cover, which the app takes from the small one as well. */
    private suspend fun tint(name: String, address: String) {
        val light = app.images.light(address) ?: return
        if (tints.size > KNOWN) tints = mutableMapOf()
        tints[name] = light.palette.tint
    }

    /** What the widgets showed last, from any thread. */
    fun read(): WidgetBoard = try {
        WidgetBoard.of(file.readBytes())
    } catch (_: IOException) {
        WidgetBoard()
    }

    private fun write(board: WidgetBoard) {
        folder.mkdirs()
        val part = File(folder, "board.part")
        part.writeBytes(board.bytes())
        if (!part.renameTo(file)) throw IOException("the board has no place")
    }

    /** Deletes the covers that are not [used] and have been here for longer than [stays]. */
    private fun clean(used: Set<String>, stays: Long) {
        val old = System.currentTimeMillis() - stays
        folder.listFiles { file -> file.name.endsWith(COVER) && file.name !in used && file.lastModified() < old }?.forEach(File::delete)
    }

    /** The file of the cover at [address], whose name tells nothing of it. */
    private fun name(address: String, large: Boolean): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(coverKey(address).toByteArray())
        return digest.take(12).joinToString("") { "%02x".format(it) } + (if (large) "-large" else "-small") + COVER
    }

    private companion object {
        const val COVER = ".jpg"

        /** How many hues are remembered. */
        const val KNOWN = 64
    }
}
