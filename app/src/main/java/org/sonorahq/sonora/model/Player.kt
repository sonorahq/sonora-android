package org.sonorahq.sonora.model

import android.graphics.Bitmap
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.AwayDevice
import org.sonorahq.sonora.core.Listener
import org.sonorahq.sonora.core.Lyrics
import org.sonorahq.sonora.core.LyricsAnswer
import org.sonorahq.sonora.core.LyricsListener
import org.sonorahq.sonora.core.LyricsPreferences
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.OriginKind
import org.sonorahq.sonora.core.Playback
import org.sonorahq.sonora.core.PlaybackDevice
import org.sonorahq.sonora.core.PlayerNotice
import org.sonorahq.sonora.core.Problem
import org.sonorahq.sonora.core.Queue
import org.sonorahq.sonora.core.Queued
import org.sonorahq.sonora.core.Repeat
import org.sonorahq.sonora.core.SessionNotice
import org.sonorahq.sonora.core.SleepTimer
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.Status
import org.sonorahq.sonora.core.Together
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.ColourSource
import org.sonorahq.sonora.look.Palette
import org.sonorahq.sonora.look.seconds

/** Receives the core's player reports on its background threads and hands them to the main one. */
class PlayerEvents(private val scope: CoroutineScope) : Listener {
    /** Set once, right after the core has started. */
    var player: Player? = null

    /** Set together with [player]. */
    var sessions: Sessions? = null

    /** Shows the account a session plays from. */
    var onFollow: (String) -> Unit = {}

    private fun hand(act: (Player) -> Unit) {
        scope.launch { player?.let(act) }
    }

    override fun playback(playback: Playback) = hand { it.apply(playback) }
    override fun progress(positionMs: ULong, durationMs: ULong) = hand { it.progress(positionMs, durationMs) }
    override fun queue(queue: Queue) = hand { it.apply(queue) }
    override fun problem(problem: Problem) = hand { it.onProblem(problem) }
    override fun notice(notice: PlayerNotice) = hand { it.onNotice(notice) }

    override fun session(together: Together) {
        scope.launch { sessions?.apply(together) }
    }

    override fun sessionNotice(notice: SessionNotice) {
        scope.launch { sessions?.tell(notice) }
    }

    override fun sessionFollows(slug: String) {
        scope.launch { onFollow(slug) }
    }
}

/** Whether a song is liked and what flips that, for the system's buttons. */
class Heart(val on: Boolean, val toggle: () -> Unit)

/** The last place the listener sent a song to. */
data class Seek(val count: Int = 0, val place: Double = 0.0)

private fun now(): Double = System.nanoTime() / 1e9

/**
 * What plays, as the views show it. The core decides everything. This only mirrors its reports and
 * passes the listener's taps on. The core answers a tap at once with what it will lead to, which shows
 * until the core's own report about that tap is here. Use it from the main thread.
 */
class Player(private val core: Sonora, private val images: ImageStore, private val looks: Appearance, private val scope: CoroutineScope) {
    var playback by mutableStateOf(core.playback())
        private set
    var queue by mutableStateOf(Queue(emptyList(), null, emptyList(), null))
        private set

    /** The last position the core reported and when, which [position] counts on from. */
    private var place by mutableDoubleStateOf(0.0)
    private var stamp by mutableDoubleStateOf(now())

    /**
     * How far what is shown was ahead of that report when it came. The count stands until the song is there too, as the words of a
     * lyrics line must never run back. Behind it, it goes twice as fast.
     */
    private var ahead = 0.0
    var duration by mutableDoubleStateOf(0.0)
        private set

    /** Whether a seek is on its way, which holds the clock at its target until sound comes from there. */
    var parked by mutableStateOf(false)
        private set

    /** When the core last reported. A song whose sound stopped arriving is not counted on for long. */
    private var heard = now()

    /** Whether a report from before the running seek was passed over already. */
    private var passedOver = false

    /** The number of the last tap while the core has not reported on it. Reports about earlier ones are out of date. */
    private var awaited by mutableStateOf<ULong?>(null)

    /** Whether the core has yet to say where the last tap led. */
    val waits: Boolean by derivedStateOf { awaited != null }
    private var patience: Job? = null

    var onProblem: (Problem) -> Unit = {}
    var onNotice: (PlayerNotice) -> Unit = {}

    /** Shows the listener a few words. */
    var onMessage: (Words) -> Unit = {}

    /** The heart of a song, or null where its account has none. */
    var heart: (Track) -> Heart? = { null }

    /** Told whenever what the system shows of the player has changed. */
    var onChange: () -> Unit = {}

    /** The collection or station that plays once its songs are read. */
    var opening by mutableStateOf<Origin?>(null)
        private set

    /** The minutes until the sleep timer stops the music, counted up to the next full one. */
    var sleepMinutes by mutableStateOf<Int?>(null)
        private set
    private var sleepTask: Job? = null

    /** The colours of the playing cover, which the full player wears. */
    var sleeve by mutableStateOf(Palette.Neutral)
        private set

    /** The colours the rest of the app wears, which are the cover's where the listener wants them to be. */
    val palette: Palette get() = looks.worn(sleeve)

    /**
     * The colours of the playing cover once they are known, for the row of the song. [palette] still has those of the
     * song before until then.
     */
    val marked: Palette? get() = if (looks.source == ColourSource.Song) mark else palette
    private var mark by mutableStateOf<Palette?>(null)

    /** The playing cover at its large size, once it loaded. */
    var artwork by mutableStateOf<Bitmap?>(null)
        private set

    /** The lyrics of the playing song. Null until a view asked for them. */
    var lyrics by mutableStateOf<Load<LyricsAnswer>?>(null)
        private set

    /** The source the listener picked for the playing song, instead of the one that ranks first. */
    private var lyricsSource by mutableStateOf<String?>(null)

    /** The source another device showed for the playing song. It stays when the music comes over to the phone. */
    private var lyricsThere by mutableStateOf<String?>(null)

    /** What the listener set about the lyrics. */
    var look by mutableStateOf(core.lyricsPreferences())
        private set

    /** The large cover of every album looked up so far, by the address of its small one. */
    private val larges = mutableStateMapOf<String, String>()
    private var artworkTask: Job? = null
    private var lyricsTask: Job? = null

    // Every report changes the position, so what a view reads most is told apart from it.
    val track: Track? by derivedStateOf { playback.track }
    val isPlaying: Boolean by derivedStateOf { playback.status == Status.PLAYING }

    /** Opens the analyzer feed for a player view. The caller destroys it when it stops drawing. */
    fun openSpectrum() = trying(core::spectrumFeed) { null }

    /** Whether the play button shows pause, which it also does while a song loads. */
    val wantsPlay: Boolean by derivedStateOf { isPlaying || playback.status == Status.LOADING }
    private val origin: Origin? by derivedStateOf { playback.origin }

    /** The other device of the listener that all of this is about, while that one has the playback. */
    val away: AwayDevice? by derivedStateOf { playback.away }

    /** Whether music plays or is about to on this phone itself. */
    val sounds: Boolean get() = wantsPlay && away == null

    /** Where the song is right now, in seconds, counted on from the last report while it plays. */
    fun position(): Double = positionAt(now())

    private fun positionAt(time: Double): Double {
        if (parked) return place
        // A song that stops stays where it was shown.
        if (!isPlaying) return place + ahead
        val passed = passed(time)
        val left = if (ahead == 0.0) 0.0 else maxOf(0.0, 1 - passed / abs(ahead))
        val counted = place + passed + ahead * left
        return if (duration > 0) minOf(counted, duration) else counted
    }

    /** How long the song has gone on since the last report that was taken in. */
    private fun passed(time: Double): Double = maxOf(0.0, minOf(time, heard + LONGEST_COUNT) - stamp)

    /** Whether a report says what the count from the last one does. */
    private fun agrees(reported: Double, time: Double): Boolean =
        abs(reported - place - if (isPlaying && !parked) passed(time) else 0.0) <= TOLERANCE

    /** Counts on from [reported]. The [same] song gets there from the place [shown] without a step. */
    private fun count(reported: Double, shown: Double, time: Double, same: Boolean) {
        val gap = shown - reported
        ahead = if (same && abs(gap) <= BRIDGED) gap else 0.0
        parked = false
        heard = time
        place = reported
        stamp = time
    }

    /** Takes a report of the core in, unless it is from before the last tap. */
    fun apply(playback: Playback) {
        awaited?.let { if (playback.tap < it) return }
        awaited = null
        patience?.cancel()
        take(playback)
    }

    /** Shows what a tap will lead to in the same frame and waits for the core to confirm it. */
    private fun expect(foreseen: Playback?) {
        if (foreseen == null) return
        awaited = foreseen.tap
        if (same(foreseen.track, track)) {
            // The clock on screen goes on from where it is. Only a song that starts over jumps.
            val here = position()
            val jumps = abs(foreseen.positionMs.seconds - here) > 0.5
            take(if (jumps) foreseen else foreseen.copy(positionMs = (here * 1000).toLong().toULong()))
            if (jumps) {
                parked = isPlaying
                passedOver = false
                ahead = 0.0
            }
        } else {
            take(foreseen)
        }
        patience?.cancel()
        patience = scope.launch {
            delay(LONGEST_WAIT)
            awaited = null
            take(core.playback())
        }
    }

    private fun take(next: Playback) {
        val changed = !same(next.track, track)
        // A song that came from another device gets the cover of the listener's own server later.
        val dressed = !changed && track?.cover == null && next.track?.cover != null
        val carriesOn = !changed && next.status == playback.status
        val reported = next.positionMs.seconds
        val time = now()
        // A change of shuffle or of the queue comes with the position too, which then says nothing new.
        val agrees = carriesOn && (parked || agrees(reported, time))
        val here = positionAt(time)
        if (next.sleep != playback.sleep) countDown(next.sleep)
        playback = next
        duration = next.durationMs.seconds
        if (agrees) heard = time else count(reported, shown = here, time, same = !changed)
        if (changed) {
            stepped = null
            scrubbed = null
            lyricsTask?.cancel()
            lyrics = null
            lyricsSource = null
            lyricsThere = null
            loadArtwork()
        } else if (dressed) {
            loadArtwork()
        }
        val there = next.away?.lyrics
        if (there != null && there != lyricsThere) {
            lyricsThere = there
            tellLyrics()
        }
        onChange()
    }

    /** Takes a new queue in. */
    fun apply(next: Queue) {
        val coming = next.upcoming.firstOrNull()?.track
        if (coming != queue.upcoming.firstOrNull()?.track && lyrics is Load.Loaded) core.lyricsAhead()
        queue = next
        fetchAround()
        onChange()
    }

    /** Fetches the covers a swipe would bring on screen, which nobody can do while the app is out of sight. */
    private fun fetchAround() {
        if (images.resting) return
        for (track in listOfNotNull(queue.upcoming.firstOrNull()?.track, queue.past.lastOrNull()?.track)) {
            scope.launch {
                // A light that is known brings no picture along.
                images.image(track.cover)
                images.light(track.cover)
                val large = largest(track)
                images.image(large, whole = true)
                images.light(large)
            }
        }
        // The next ones come up when somebody skips several songs in a row.
        for (song in queue.upcoming.drop(1).take(3)) {
            scope.launch {
                images.image(song.track.cover)
                images.light(song.track.cover)
            }
        }
    }

    /** The address of a track's cover at the size the player shows, or the small one while the large one is looked up. */
    fun large(track: Track): String? = track.cover?.let { larges[it] ?: core.coverLarge(track.provider, it) }

    /** The same address, looked up on the track's album where the small one does not tell it. */
    private suspend fun largest(track: Track): String? {
        val cover = track.cover ?: return null
        if (cover !in larges) attempt { core.songCover(track.provider, cover, track.albumId) }?.let { larges[cover] = it }
        return large(track)
    }

    fun progress(positionMs: ULong, durationMs: ULong) {
        // It is about the song or the place the last tap has left.
        if (awaited != null) return
        val reported = positionMs.seconds
        duration = durationMs.seconds
        val time = now()
        if (parked) {
            // A report that was on its way here when the seek was made is about the place it left.
            if (!passedOver && abs(reported - place) > 1.5) {
                passedOver = true
                return
            }
        } else if (isPlaying && agrees(reported, time)) {
            heard = time
            return
        }
        count(reported, shown = positionAt(time), time, same = true)
        onChange()
    }

    /** Plays [track] inside [list], or holds it and goes on while it is what plays. */
    fun tap(track: Track, list: List<Track>, index: Int = list.indexOfFirst { same(it, track) }, from: Origin? = null) =
        if (plays(track)) toggle() else play(list, index, from)

    /** Plays [track] and then songs like it, or holds it and goes on while it is what plays. */
    fun tap(track: Track) = if (plays(track)) toggle() else radio(track)

    /** Plays a whole list, or holds it and goes on while it is what plays. */
    fun tap(list: List<Track>, from: Origin, listed: Boolean = false) = if (plays(list, from, listed)) toggle() else playAll(list, from, listed = listed)

    /** Plays [tracks] from the one at [index] and queues the rest behind it. */
    fun play(tracks: List<Track>, index: Int = 0, from: Origin? = null) {
        val first = tracks.firstOrNull() ?: return
        if (index !in tracks.indices) return
        opening = null
        expect(core.play(first.provider, tracks.map(Track::id), index.toUInt(), from))
    }

    /**
     * Plays a whole collection. The core picks the song it opens with, any one while shuffle is on. [listed] holds it to
     * [tracks], which may be a part of the collection in an order of their own.
     */
    fun playAll(tracks: List<Track>, from: Origin, shuffled: Boolean = false, listed: Boolean = false) {
        val first = tracks.firstOrNull() ?: return
        if (from.kind.isCollection && !listed) return play(from, first.provider, shuffled, tracks.map(Track::id))
        opening = null
        expect(core.playAll(first.provider, tracks.map(Track::id), shuffled, from))
    }

    /**
     * Plays a whole album, playlist, artist or library. The core starts with the songs in [known] when
     * they are all of it and reads the rest first otherwise.
     */
    fun play(origin: Origin, provider: String, shuffled: Boolean = false, known: List<String> = emptyList()) {
        if (known.isNotEmpty()) {
            core.playKnown(provider, origin, shuffled, known)?.let {
                opening = null
                return expect(it)
            }
        }
        open(origin, Words(R.string.toast_track_unplayable, origin.name)) { core.playCollection(provider, origin, shuffled) }
    }

    /** Plays a song and then songs like it. */
    fun radio(from: Track) {
        opening = null
        expect(core.startRadio(from.provider, from.id))
    }

    /** Plays songs like those of a collection, or the station [origin] names. */
    fun radio(origin: Origin, provider: String) =
        open(origin, Words(R.string.toast_radio_failed, origin.name)) { core.startCollectionRadio(provider, origin) }

    /**
     * Plays what a widget names and returns once it sounds, or once it is clear that it does not. It plays on another device
     * only while that one plays, as a paused one may be far away. The core knows only the songs it has read since it started,
     * so one it does not know is read first.
     */
    suspend fun start(tile: TileName, title: String) {
        if (away != null && !wantsPlay) {
            choose(null)
            until(LONGEST_WAIT) { away == null }
        }
        val origin = tile.origin(title)
        when {
            origin == null -> {
                opening = null
                val known = core.startRadio(tile.provider, tile.id)
                val found = known ?: trying({
                    withContext(Dispatchers.Default) { core.song(tile.provider, tile.id) }
                    core.startRadio(tile.provider, tile.id)
                }) { error -> return onMessage(Words(error.reason ?: R.string.problem_failed)) }
                expect(found)
            }
            origin.kind == OriginKind.STATION -> radio(origin, tile.provider)
            else -> play(origin, tile.provider)
        }
        // The core says that it loads a moment after the songs of a collection are read.
        until(LONGEST_START) { opening == null }
        until(LONGEST_WAIT) { wantsPlay }
        until(LONGEST_START) { isPlaying || !wantsPlay }
    }

    /** Runs a start that may have to read songs first, and says so when it fails while the listener still waits for it. */
    private fun open(origin: Origin, failure: Words, start: suspend () -> Unit) {
        if (opening == origin) return
        opening = origin
        scope.launch {
            trying({ start() }) { error -> if (opening == origin) onMessage(error.reason?.let { Words(it) } ?: failure) }
            if (opening == origin) opening = null
        }
    }

    /** Whether [other] is the playing song. */
    fun plays(other: Track): Boolean = same(other, track)

    /** Whether [origin] is what plays. */
    fun plays(origin: Origin): Boolean = track != null && this.origin?.kind == origin.kind && this.origin?.id == origin.id

    /** Whether [origin] is what plays, and with [listed] one of [list] out of it. */
    fun plays(list: List<Track>, origin: Origin, listed: Boolean): Boolean = plays(origin) && (!listed || list.any(::plays))

    /** Hands the playback to a device of the account that Sonora is denied on. */
    fun playOn(provider: String, device: PlaybackDevice) = core.playOn(provider, device)

    /** Moves the playback to another device of the listener's Sonora account, or to this phone without an [id]. */
    fun choose(id: Long?) = expect(core.chooseDevice(id))

    /** Sets the volume of the device on show, in percent. Does nothing where that lets nobody change it. */
    fun setAwayVolume(percent: Int) {
        val now = away?.volume?.toInt() ?: return
        if (percent == 0 && now > 0) loud = now
        core.setAwayVolume(percent.coerceIn(0, 100).toUByte())
    }

    /**
     * Takes the volume of the device on show a step up or down. The core is asked for the volume, since it knows of the press
     * before this one while its report may still be on the way.
     */
    fun nudgeAway(up: Boolean) {
        val now = core.playback().away?.volume?.toInt() ?: return
        setAwayVolume(VolumeSteps.pressed(now, up))
    }

    /** Silences the device on show, or takes it back to how loud it was. */
    fun muteAway(on: Boolean) = setAwayVolume(if (on) 0 else loud)

    /** How loud the device on show was before it was silenced. */
    private var loud = VolumeSteps.SIZE

    fun toggle() = expect(core.togglePlay())
    fun pause() = expect(core.pause())
    fun resume() = expect(core.resume())

    /** Pauses this phone for a call or for headphones that came off. The others of a session and another device play on. */
    fun standAside() {
        if (away == null) expect(core.standAside())
    }
    fun next() = step(true) { core.next() }
    fun previous() = step(false) { core.previous() }

    /** Goes to the track before even from the middle of this one, as a swipe across the cover means. */
    fun stepBack() = step(false) { core.stepBack() }

    /** Which way the listener went when the song that plays now took over from its neighbour. Null when it came another way. */
    var stepped: Boolean? = null
        private set

    /** Goes to a neighbour of the playing song and remembers which way that was. */
    private fun step(forward: Boolean, go: () -> Playback) {
        val last = track
        expect(go())
        if (!same(last, track)) stepped = forward
    }

    /** Where a finger holds the seek bar, in seconds. The song only moves once it lifts. */
    var scrubbed by mutableStateOf<Double?>(null)
        private set

    /** The place the player shows, which is the finger's while one holds the seek bar. */
    fun place(): Double = scrubbed ?: position()

    /** A finger takes hold of the seek bar where the song is. */
    fun grabBar() {
        if (track != null && duration > 0) scrubbed = position()
    }

    /** Takes the held bar to [seconds]. Does nothing once another song has taken it from the finger. */
    fun scrub(seconds: Double) {
        if (scrubbed != null) scrubbed = seconds.coerceIn(0.0, duration)
    }

    /** Lets go of the bar, which sends the song there unless the finger was [cancelled]. */
    fun releaseBar(cancelled: Boolean = false) {
        val place = scrubbed ?: return
        if (!cancelled) seek(place)
        scrubbed = null
    }

    /** Plays a song from [seconds], which only moves there while it is the one that plays. */
    fun play(track: Track, seconds: Double) {
        if (plays(track)) {
            seek(seconds)
            if (!wantsPlay) toggle()
        } else if (track.playable) {
            play(listOf(track))
            seek(seconds)
        }
    }

    var sought by mutableStateOf(Seek())
        private set

    /** Moves to [seconds]. The clock waits there until the core reports sound from the new place. */
    fun seek(seconds: Double) {
        if (track == null || !seconds.isFinite()) return
        place = maxOf(0.0, if (duration > 0) minOf(seconds, duration) else seconds)
        stamp = now()
        ahead = 0.0
        parked = isPlaying
        passedOver = false
        sought = Seek(sought.count + 1, place)
        core.seek((place * 1000).toLong().toULong())
        onChange()
    }

    /** Loads the large cover of the playing song and reads the app's colours from it. */
    private fun loadArtwork() {
        artworkTask?.cancel()
        val track = track
        val small = track?.cover
        if (track == null || small == null) {
            artwork = null
            sleeve = Palette.Neutral
            mark = sleeve
            return
        }
        // A cover that is in memory shows in the same frame as the title it belongs to.
        artwork = images.ready(large(track)) ?: images.ready(small)
        mark = (images.lit(large(track)) ?: images.lit(small))?.palette?.also { sleeve = it }
        artworkTask = scope.launch {
            // The small cover is here first and its colours are the same.
            val light = images.light(small)
            if (artwork == null) artwork = images.ready(small)
            if (images.lit(large(track)) == null) sleeve = light?.palette ?: Palette.Neutral
            mark = sleeve
            onChange()
            val address = largest(track)
            artwork = images.image(address, whole = true) ?: return@launch
            onChange()
            // The small one of a music video is a still from it, with other colours than the cover.
            if (address != core.coverLarge(track.provider, small)) images.light(address)?.let {
                sleeve = it.palette
                mark = sleeve
            }
        }
    }

    /** Loads the covers that did not come or were let go while the app was out of sight. */
    fun missedArtwork() {
        if (artwork == null) loadArtwork()
        fetchAround()
    }

    /** Takes in what was set about the lyrics. What changes the lyrics themselves has those of the playing song looked up again. */
    fun take(next: LyricsPreferences) {
        val same = next.asksLike(look)
        look = next
        if (same) return
        lyricsTask?.cancel()
        val shown = lyrics != null
        lyrics = null
        lyricsSource = null
        lyricsThere = playback.away?.lyrics
        if (shown) needLyrics()
        tellLyrics()
    }

    /**
     * Looks the lyrics of the playing song up, once per song unless that failed, and never while lyrics
     * are switched off. The lyrics view calls it when it opens.
     */
    fun needLyrics() {
        if (!look.on || lyrics is Load.Loading || lyrics is Load.Loaded) return
        val asked = track ?: return
        lyrics = Load.Loading
        val early = object : LyricsListener {
            override fun early(answer: LyricsAnswer) {
                // The song may have changed or the whole answer come before this one.
                scope.launch {
                    if (!same(track, asked) || lyrics !is Load.Loading) return@launch
                    lyrics = Load.Loaded(answer)
                    tellLyrics()
                }
            }
        }
        lyricsTask = scope.launch {
            lyrics = loading { core.lyrics(asked.provider, asked.id, early) }
            tellLyrics()
            if (lyrics is Load.Loaded) core.lyricsAhead()
        }
    }

    /** The lyrics of every source in the order they rank, or nothing while there are none. */
    val sheets: List<Lyrics>
        get() = (lyrics?.loaded as? LyricsAnswer.Found)?.let { listOf(it.lyrics) + it.others }.orEmpty()

    /** The lyrics on show. They are from the source the listener picked, or else from the one another device shows for its song. */
    val sheet: Lyrics?
        get() = sheets.let { all ->
            all.firstOrNull { it.source == lyricsSource } ?: all.firstOrNull { it.source == lyricsThere } ?: all.firstOrNull()
        }

    /** Has the other devices show the lyrics of the same source, whose times may differ from those of another. */
    private fun tellLyrics() {
        val of = track ?: return
        core.tellLyrics(of.provider, of.id, sheet?.source)
    }

    /** Shows the lyrics of another source for as long as this song plays. */
    fun pickLyrics(source: String) {
        lyricsSource = source
        tellLyrics()
    }

    /** Follows the time that is left until the music stops. */
    private fun countDown(timer: SleepTimer?) {
        sleepTask?.cancel()
        sleepMinutes = null
        val end = (timer as? SleepTimer.At)?.millis?.toLong() ?: return
        sleepTask = scope.launch {
            while (true) {
                val left = (end - System.currentTimeMillis()) / 1000.0
                if (left <= 0) break
                val minutes = ceil(left / 60).toInt()
                sleepMinutes = minutes
                delay(((left - (minutes - 1) * 60 + 0.05) * 1000).toLong())
            }
        }
    }

    /** Stops the music in so many minutes. */
    fun sleepAfter(minutes: Int) = expect(core.sleepAfter(minutes.toUInt()))
    fun sleepAtEndOfTrack() = expect(core.sleepAtEndOfTrack())
    fun cancelSleep() = expect(core.cancelSleep())

    /** Puts back what a notice said was taken out of the queue. */
    fun undoQueue(undo: ULong) = core.undoQueue(undo)

    /** Says that such a notice is gone. */
    fun settleQueue(undo: ULong) = core.settleQueue(undo)

    fun shuffle(on: Boolean) = expect(core.setShuffle(on))
    fun toggleShuffle() = shuffle(!playback.shuffle)
    fun repeat(mode: Repeat) = expect(core.setRepeat(mode))

    /** Steps through off, all and one. */
    fun cycleRepeat() = repeat(
        when (playback.repeat) {
            Repeat.OFF -> Repeat.ALL
            Repeat.ALL -> Repeat.ONE
            Repeat.ONE -> Repeat.OFF
        },
    )

    fun toggleAutoplay() = expect(core.setAutoplay(!playback.autoplay))
    fun jump(queued: Queued) = expect(core.jump(queued.uid))
    fun remove(queued: Queued) = core.removeQueued(queued.uid)
    fun moveUpcoming(from: Int, gap: Int) = core.moveUpcoming(from.toUInt(), gap.toUInt())
    fun clearUpcoming() = core.clearUpcoming()

    private companion object {
        /** How long the position is counted on without a report. */
        const val LONGEST_COUNT = 1.5

        /** How long a tap shows without a word from the core before the core's last report counts again. */
        const val LONGEST_WAIT = 3_000L

        /** How long music that was started from a widget may take until it sounds. */
        const val LONGEST_START = 20_000L

        /** How far a report may be from the count and still agree with it. Taking its few milliseconds in would make the lyrics tremble. */
        const val TOLERANCE = 0.08

        /** The most a report may differ from what is shown and be made up for. Anything further is a jump. */
        const val BRIDGED = 0.6
    }
}

/** How large the text of the lyrics is, as a share of its own size. */
val LyricsPreferences.share: Float get() = scale.toInt() / 100f

/** Whether a lookup gives the same lyrics under both. */
private fun LyricsPreferences.asksLike(other: LyricsPreferences) =
    on == other.on && karaoke == other.karaoke && romanized == other.romanized && romanizedFirst == other.romanizedFirst &&
        systems == other.systems &&
        sources == other.sources && wordedFirst == other.wordedFirst

/** Names the song among those of every account. */
val Track.key: String get() = "$provider/$id"

/** Whether both are one song. Two services may give the same id to different songs. */
fun same(one: Track?, other: Track?): Boolean = one?.key == other?.key

/** Whether the core can read all of its songs by its id. */
val OriginKind.isCollection: Boolean
    get() = this == OriginKind.ALBUM || this == OriginKind.PLAYLIST || this == OriginKind.ARTIST || this == OriginKind.LIBRARY

/** Waits until [ready], for [most] milliseconds at the longest, and answers whether it is. No view has to be there to tell of a change. */
suspend fun until(most: Long, ready: () -> Boolean): Boolean {
    val end = System.nanoTime() + most * 1_000_000
    while (!ready()) {
        if (System.nanoTime() > end) return false
        delay(50)
    }
    return true
}
