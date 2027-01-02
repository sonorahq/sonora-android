package org.sonorahq.sonora.model

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.session.MediaController
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player as MediaPlayer
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.MainActivity
import org.sonorahq.sonora.R
import org.sonorahq.sonora.SonoraApplication
import org.sonorahq.sonora.core.HistorySync
import org.sonorahq.sonora.core.Repeat
import org.sonorahq.sonora.core.Status
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.within
import org.sonorahq.sonora.widgets.Press

/** The longest side of a cover the system shows, in dp. */
private const val SHOWN = 320

/** What the system's own buttons send for the heart. */
private val Like = SessionCommand("org.sonorahq.sonora.LIKE", Bundle.EMPTY)

/** The most milliseconds that fit once they are microseconds. The length a file or a web player reports has no limit of its own. */
private const val LONGEST = Long.MAX_VALUE / 1000

/** The notification of a service that has no music yet: one a widget started, and one another app did, which is gone before anybody sees it. */
private const val STARTED = "started"
private const val STARTED_ID = 2

/** How long the queue of the last launch may take to come back, in milliseconds. */
private const val COMES_BACK = 4_000L

/**
 * How long the app stays awake for its word to another device, in milliseconds, and how long over a connection that is open
 * already. The system holds the next press back until then, and ends a receiver after 10 seconds.
 */
private const val FAREWELL = 2_500L
private const val WORD = 700L

/** How long the music may take to come over from another device, in milliseconds. */
private const val COMES_OVER = 3_000L

/** How long a song may take to have a notification of its own. */
private const val APPEARS = 20_000L

/**
 * The parts of Android a music player answers to: the audio focus, headphones that are pulled out, and
 * the session behind the lock screen, the notification and the buttons of headphones.
 */
@OptIn(UnstableApi::class)
class SystemMedia(private val context: Context, private val app: AppModel) {
    private val player = app.player
    private val tree = BrowseTree(app)
    private val callers = Callers(context)
    private val audio = context.getSystemService(AudioManager::class.java)
    private var active = false

    /** Whether the heart the system shows is filled, or null while it shows none. */
    private var heart: Boolean? = null

    /** Whether an interruption stopped music that should go on after it. */
    private var interrupted = false

    /** Whether music played on this phone since the process started. */
    private var played = false

    /** Whether the app was on screen or played when that was last looked at. */
    private var used = false
    private val lookout = Lookout({ app.core.followSonoraAccount(it || app.front) }, SystemClock::elapsedRealtime) {
        Sight(
            shares = app.own.remote && app.downloads.online, sounds = player.sounds, away = player.away != null,
            plays = player.away != null && player.wantsPlay, listed = app.own.rows.isNotEmpty(), elsewhere = app.own.elsewhere,
            settled = app.own.account?.sync != HistorySync.SYNCING,
        )
    }
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
        )
        .setOnAudioFocusChangeListener(::focused)
        .build()
    private val deck: Deck = Deck(player, { app.front }, ::route, { SharedCovers.uri(context, it) }, tree::play)

    /** The other devices of the listener in the system's list of outputs, which Android has since version 11. */
    val routes: SystemRoutes? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) SystemRoutes(context, app) { deck.refresh() } else null

    /** Headphones that were unplugged or walked away with must not leave the music on the speaker. */
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = player.standAside()
    }

    /** Whether [noisy] is told of headphones, which is worth it while music plays here. */
    private var listens = false
    val session: MediaLibrarySession = MediaLibrarySession.Builder(context, deck, Answers())
        .setId(secret())
        .setSessionActivity(
            PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
        )
        .setBitmapLoader(Covers())
        // The system counts the position on by itself between two changes.
        .setPeriodicPositionUpdateEnabled(false)
        .build()

    init {
        player.onChange = ::update
        app.webPlayer.onOutput = ::update
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) app.own.onRows = { routes?.follow() }
        update()
    }

    /** The playback on another device, as the system's list of outputs knows it. */
    private fun route(): String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) routes?.session else null

    /** What the volume buttons turn while the app shows another device. */
    fun remote() = MediaController(context, session.platformToken)

    /** Plays what somebody asked for by voice, or goes on with the last queue when [words] is empty. */
    fun say(words: String) = tree.say(words)

    /** Whether the app [name] may start music without the listener's yes. */
    fun admits(name: String) = callers.admits(name)

    /**
     * Whether [intent] starts the service for Sonora or for a button Android was given for this session. The
     * service is open to every app and is not told who starts it, but only these carry the id of the session.
     */
    fun owns(intent: Intent): Boolean {
        val named = intent.data
        if (named?.schemeSpecificPart == session.id || named?.pathSegments?.firstOrNull() == session.id) return true
        // After a restart of the phone Android 11 and older know the service alone, until Sonora has played.
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S && intent.action == Intent.ACTION_MEDIA_BUTTON && named == null && !played
    }

    /** Writes the id of the session into [intent], so that the service knows it for Sonora's own. */
    fun named(intent: Intent): Intent = intent.setData(Uri.fromParts("sonora", session.id, null))

    /**
     * The id of the session, which media3 writes into the buttons it hands to Android. No other app learns
     * it. It outlives the process, since a button of headphones on Android 11 and older does too.
     */
    private fun secret(): String =
        app.kept.getString("media-session", null)
            ?: UUID.randomUUID().toString().also { app.kept.edit { putString("media-session", it) } }

    /**
     * Does what a button of a widget asks for and returns once the system may put the app to sleep again. Nothing starts on
     * this phone while another device plays, nor before it is known that none does. Music that starts here goes through the
     * service, which the system lets come to the foreground for a few seconds after the press.
     */
    suspend fun press(press: Press) {
        val shown = player.away != null
        // What the widget showed on another device goes on there, also when it is paused.
        val stays = press.there && shown
        val place = if (stays) Whereabouts.There else lookout.find()
        when {
            place == Whereabouts.There || press.there && player.away != null -> direct(press, if (shown) WORD else FAREWELL)
            press.there -> app.widgets.publish()
            press.kind == Press.Kind.Pause || place == Whereabouts.Here && PlaybackService.ongoing -> carryOut(press)
            place == Whereabouts.Here -> {
                val start = press.into(named(Intent(context, PlaybackService::class.java)))
                try {
                    ContextCompat.startForegroundService(context, start)
                } catch (error: IllegalStateException) {
                    Log.i("sonora", "the widget did not start the playback service: $error")
                }
            }
            else -> Log.i("sonora", "the widget starts nothing, since the music is $place")
        }
    }

    /**
     * Does on this phone what a button asks for, for which the queue of the last launch may have to come back first. What
     * another device has paused comes over. Returns once the widgets show it, or at once while music keeps the app awake.
     */
    suspend fun carryOut(press: Press) {
        if (press.kind != Press.Kind.Tile) {
            if (press.kind != Press.Kind.Pause && player.away != null && !player.wantsPlay) {
                player.choose(null)
                until(COMES_OVER) { player.away == null }
            }
            until(COMES_BACK) { player.track != null }
        }
        act(press)
        if (!player.sounds) app.widgets.settle()
    }

    /** Has the other device the player shows do what a button asks for, and leaves [time] for that to get there. */
    private suspend fun direct(press: Press, time: Long) = coroutineScope {
        launch { act(press) }
        val drawn = launch { app.widgets.settle() }
        delay(time)
        // A process that was just woken may end as soon as this returns.
        if (time == FAREWELL) drawn.join() else drawn.cancel()
    }

    /** Does what a button asks for on the device the player shows. A song that is in no queue any more starts by its tile. */
    private suspend fun act(press: Press) {
        when (press.kind) {
            Press.Kind.Pause -> player.pause()
            Press.Kind.Next -> player.next()
            Press.Kind.Previous -> player.previous()
            Press.Kind.Play -> if (player.track == null) press.tile?.let { app.play(it) } else player.resume()
            Press.Kind.Tile -> press.tile?.let { app.play(it) }
        }
    }

    private fun focused(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                // Another device may have taken the playback meanwhile.
                if (interrupted && !app.own.elsewhere) player.resume()
                interrupted = false
            }
            // A call that ended gives the music back. Another player that took over does not.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                interrupted = player.sounds
                player.standAside()
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                active = false
                interrupted = false
                player.standAside()
            }
        }
    }

    /**
     * Shows the playing song to the system, and takes the output as soon as the core sets out to play here,
     * whoever asked for it. Music on another device takes none of that, and an interruption does not bring it back.
     * While Apple's web player plays, its web view holds the focus instead.
     */
    private fun update() {
        val here = player.away == null
        if (here && player.isPlaying) played = true
        // The core hears of the other devices up to the moment the app is left or the music stops.
        val uses = app.front || player.sounds
        if (uses || used) lookout.note()
        used = uses
        val lent = app.webPlayer.holdsOutput
        if (!here || lent) interrupted = false
        if (player.sounds && !interrupted && !active && !lent) {
            active = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        if ((player.track == null || !here || lent) && active) {
            active = false
            audio.abandonAudioFocusRequest(focus)
        }
        listen(player.sounds)
        if (player.sounds && !PlaybackService.runs) keepAwake()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) routes?.follow()
        deck.refresh()
        app.widgets.follow(player)
        val now = player.track?.takeIf { deck.shows }?.let(player.heart)?.on
        if (now != heart) {
            heart = now
            session.setCustomLayout(listOfNotNull(now?.let(::button)))
        }
    }

    /** Has [noisy] told of headphones, or no longer. */
    private fun listen(on: Boolean) {
        if (on == listens) return
        listens = on
        if (!on) return context.unregisterReceiver(noisy)
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        ContextCompat.registerReceiver(context, noisy, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** Starts the service that keeps the music going with the app out of sight. */
    private fun keepAwake() {
        try {
            context.startService(named(Intent(context, PlaybackService::class.java)))
        } catch (error: IllegalStateException) {
            // The system allows no start from the background, where a running service goes on anyway.
            Log.i("sonora", "the playback service was not started: $error")
        }
    }

    private fun button(liked: Boolean): CommandButton =
        CommandButton.Builder(if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
            .setDisplayName(context.getString(if (liked) R.string.menu_remove_from_library else R.string.menu_add_to_library))
            .setSessionCommand(Like)
            .build()

    /** The covers of the notification, from the store the pages have theirs from, so they are there offline too. */
    private inner class Covers : BitmapLoader {
        /** Android scales a larger one down itself, but the session, the notification and their parcels would each hold all of it. */
        private val side = (SHOWN * context.resources.displayMetrics.density).roundToInt()

        override fun supportsMimeType(mimeType: String) = Util.isBitmapFactorySupportedMimeType(mimeType)

        // No song brings its picture along as bytes.
        override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = Futures.immediateFailedFuture(UnsupportedOperationException())

        override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
            val address = SharedCovers.address(uri) ?: return Futures.immediateFailedFuture(IOException("no such cover"))
            val waiting = SettableFuture.create<Bitmap>()
            app.scope.launch {
                val image = app.images.image(address, whole = true)
                if (image == null) waiting.setException(IOException("no cover")) else waiting.set(withContext(Dispatchers.Default) { image.within(side) })
            }
            return waiting
        }
    }

    private inner class Answers : MediaLibrarySession.Callback {
        /** Lets in whom [Callers] admits. Anyone else sees neither the library nor what plays. */
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            if (!callers.admits(controller)) {
                Log.i("sonora", "${controller.packageName} may not control the playback")
                return MediaSession.ConnectionResult.reject()
            }
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(Like).build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(commands).build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand == Like) player.track?.let(player.heart)?.toggle?.invoke()
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?) =
            Futures.immediateFuture(tree.root)

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ) = tree.children(parentId, page, pageSize, params)

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            tree.search(session, browser, query, params)
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ) = tree.found(query, page, pageSize, params)

        /**
         * What played last, which the system offers on the lock screen and in its quick settings after Sonora has
         * ended or the phone was started again. The core keeps the queue, so a tap there goes on with it.
         */
        override fun onPlaybackResumption(mediaSession: MediaSession, controller: MediaSession.ControllerInfo): ListenableFuture<MediaItemsWithStartPosition> {
            val last = deck.last ?: return Futures.immediateFailedFuture(UnsupportedOperationException("nothing played yet"))
            val place = if (player.away == null) (player.position() * 1000).toLong() else 0
            return Futures.immediateFuture(MediaItemsWithStartPosition(listOf(last), 0, place))
        }

        /** The ids go to the player as they are, since the core plays from its own lists. */
        override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>) =
            Futures.immediateFuture(mediaItems)
    }
}

/**
 * The core's player as Android's media session knows one. The song before and the one after stand around the playing one.
 *
 * What another device plays is on it as remote playback while the app is on screen, as [seen] says. After that nobody tells
 * the phone what goes on there, so the system shows nothing, and what it is asked to start is about this phone again.
 */
@OptIn(UnstableApi::class)
private class Deck(
    private val player: Player,
    private val seen: () -> Boolean,
    private val route: () -> String?,
    private val cover: (String) -> Uri,
    private val pick: (MediaItem) -> Unit,
) : SimpleBasePlayer(Looper.getMainLooper()) {
    fun refresh() {
        if (player.away == null) last = player.track?.let(::shown)
        invalidateState()
    }

    /** The song that plays or played last on this phone, as the system shows one. */
    var last: MediaItem? = null
        private set

    /** Whether the system is told of the song in the player. */
    val shows: Boolean get() = player.away == null || seen()

    private fun shown(track: Track): MediaItem {
        val data = MediaMetadata.Builder()
            .setTitle(track.name)
            .setArtist(track.artists)
            .setAlbumTitle(track.album)
            .setArtworkUri(player.large(track)?.let(cover))
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .build()
        return MediaItem.Builder().setMediaId(track.key).setMediaMetadata(data).build()
    }

    private fun item(id: String, track: Track, current: Boolean): MediaItemData {
        val length = if (current && player.duration > 0) (player.duration * 1000).toLong() else track.durationMs.toLong()
        return MediaItemData.Builder(id)
            .setMediaItem(shown(track))
            .setDurationUs(if (length > 0) length.coerceAtMost(LONGEST) * 1000 else C.TIME_UNSET)
            .setIsSeekable(true)
            .build()
    }

    override fun getState(): State {
        val now = player.playback
        val track = now.track.takeIf { shows }
        val away = now.away.takeIf { shows }
        val commands = MediaPlayer.Commands.Builder().addAll(
            MediaPlayer.COMMAND_PLAY_PAUSE,
            MediaPlayer.COMMAND_STOP,
            MediaPlayer.COMMAND_PREPARE,
            MediaPlayer.COMMAND_SET_MEDIA_ITEM,
            MediaPlayer.COMMAND_CHANGE_MEDIA_ITEMS,
            MediaPlayer.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            MediaPlayer.COMMAND_SEEK_TO_PREVIOUS,
            MediaPlayer.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            MediaPlayer.COMMAND_SET_SHUFFLE_MODE,
            MediaPlayer.COMMAND_SET_REPEAT_MODE,
            MediaPlayer.COMMAND_GET_CURRENT_MEDIA_ITEM,
            MediaPlayer.COMMAND_GET_TIMELINE,
            MediaPlayer.COMMAND_GET_METADATA,
        ).addIf(MediaPlayer.COMMAND_SEEK_TO_NEXT, now.hasNext).addIf(MediaPlayer.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, now.hasNext)
        val volume = away?.volume?.toInt()
        if (volume != null) {
            commands.addAll(
                MediaPlayer.COMMAND_GET_DEVICE_VOLUME,
                MediaPlayer.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS,
                MediaPlayer.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS,
            )
        }
        val state = State.Builder().setAvailableCommands(commands.build())
        if (away != null) {
            // Without a volume of its own to set it is a fixed one.
            val info = DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMaxVolume(if (volume == null) 0 else VolumeSteps.MOST).setRoutingControllerId(route())
            state.setDeviceInfo(info.build())
                .setDeviceVolume(VolumeSteps.of(volume ?: 0)).setIsDeviceMuted(volume == 0)
        }
        if (track == null) return state.setPlaybackState(MediaPlayer.STATE_IDLE).build()
        val before = player.queue.past.lastOrNull()
        val after = player.queue.upcoming.firstOrNull()
        val items = listOfNotNull(
            before?.let { item("past:${it.uid}", it.track, false) },
            item("now:${track.key}", track, true),
            after?.let { item("next:${it.uid}", it.track, false) },
        )
        return state
            .setPlaylist(items)
            .setCurrentMediaItemIndex(if (before == null) 0 else 1)
            .setPlayWhenReady(player.wantsPlay, MediaPlayer.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(if (now.status == Status.LOADING) MediaPlayer.STATE_BUFFERING else MediaPlayer.STATE_READY)
            .setContentPositionMs(clock())
            .setShuffleModeEnabled(now.shuffle)
            .setRepeatMode(
                when (now.repeat) {
                    Repeat.OFF -> MediaPlayer.REPEAT_MODE_OFF
                    Repeat.ALL -> MediaPlayer.REPEAT_MODE_ALL
                    Repeat.ONE -> MediaPlayer.REPEAT_MODE_ONE
                },
            )
            .build()
    }

    /**
     * Counts on from where the song is now. A clock that asked the player each time would tell the old state and the new one
     * the same place, and the system would never hear that a song was sent elsewhere.
     */
    private fun clock(): PositionSupplier {
        val place = (player.position() * 1000).toLong()
        return if (player.isPlaying) PositionSupplier.getExtrapolating(place, 1f) else PositionSupplier.getConstant(place)
    }

    /** Does what the system asks for, unless that is about a device it does not show. */
    private fun done(act: () -> Unit): ListenableFuture<*> {
        if (shows) act()
        return Futures.immediateVoidFuture()
    }

    /** Starts music, on this phone while the system does not show another device. */
    private fun starts(act: () -> Unit): ListenableFuture<*> {
        if (!shows) player.choose(null)
        act()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean) = if (playWhenReady) starts(player::resume) else done(player::pause)

    override fun handleStop() = done(player::pause)

    /** The core loads a song by itself, so there is nothing to get ready. */
    override fun handlePrepare() = done {}

    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) =
        starts { (mediaItems.getOrNull(startIndex) ?: mediaItems.firstOrNull())?.let(pick) }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int) = done {
        when (seekCommand) {
            MediaPlayer.COMMAND_SEEK_TO_NEXT, MediaPlayer.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> player.next()
            MediaPlayer.COMMAND_SEEK_TO_PREVIOUS -> player.previous()
            MediaPlayer.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> player.stepBack()
            else -> player.seek(positionMs / 1000.0)
        }
    }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean) = done { player.shuffle(shuffleModeEnabled) }

    override fun handleSetRepeatMode(repeatMode: Int) = done {
        player.repeat(
            when (repeatMode) {
                MediaPlayer.REPEAT_MODE_ALL -> Repeat.ALL
                MediaPlayer.REPEAT_MODE_ONE -> Repeat.ONE
                else -> Repeat.OFF
            },
        )
    }

    override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int) = done { player.setAwayVolume(VolumeSteps.percent(deviceVolume)) }

    override fun handleIncreaseDeviceVolume(flags: Int) = done { player.nudgeAway(up = true) }

    override fun handleDecreaseDeviceVolume(flags: Int) = done { player.nudgeAway(up = false) }

    override fun handleSetDeviceMuted(muted: Boolean, flags: Int) = done { player.muteAway(muted) }
}

/** The buttons that start music. The others have nothing to do while none plays. */
private val Starts = setOf(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK)

/**
 * Takes the play button of headphones while Sonora is not running. That there is a receiver also tells media3 that
 * what played last can go on. Only the system may send to it, which the manifest sees to.
 */
class ButtonReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val press = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java) ?: return
        val app = context.applicationContext as SonoraApplication
        // A service that is started for the foreground has to get there, which it does only with music.
        if (intent.action != Intent.ACTION_MEDIA_BUTTON || press.keyCode !in Starts || app.app.player.track == null) return
        val start = app.media.named(Intent(intent).setClass(context, PlaybackService::class.java))
        try {
            ContextCompat.startForegroundService(context, start)
        } catch (error: IllegalStateException) {
            Log.i("sonora", "the button did not start the playback service: $error")
        }
    }
}

/** Keeps the app alive while music plays, with the notification that shows the song. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    /** The presses on widgets that are still being answered, and the one among them that starts something of its own. */
    private var answering = 0
    private val answers = SupervisorJob()
    private var starting: Job? = null

    /** Whether the player's own notification has to wait until the last press is answered. */
    private var waits = false

    override fun onCreate() {
        super.onCreate()
        running = this
        // The process before may have ended without taking it along.
        NotificationManagerCompat.from(this).cancel(STARTED_ID)
        addSession((application as SonoraApplication).media.session)
    }

    override fun onDestroy() {
        running = null
        answers.cancel()
        NotificationManagerCompat.from(this).cancel(STARTED_ID)
        super.onDestroy()
    }

    /** Leaves out what another app starts the service with, such as a button it made up. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || (application as SonoraApplication).media.owns(intent)) {
            val press = intent?.let(Press::of) ?: return super.onStartCommand(intent, flags, startId)
            answer(press)
            return START_STICKY
        }
        // media3 starts the service without a word as well, but only while it is in the foreground.
        if (isPlaybackOngoing) return START_STICKY
        Log.i("sonora", "another app started the playback service")
        if (appear() && answering == 0) stopForeground(STOP_FOREGROUND_REMOVE)
        return START_STICKY
    }

    /**
     * Starts what a widget asks for. Its songs may have to be read first, and the service stays in the foreground for that.
     * Steps to other songs add up, while whatever is pressed after a tile takes the place of that.
     */
    private fun answer(press: Press) {
        val sonora = application as SonoraApplication
        // Every start for the foreground has to get there, also one that finds music playing by now.
        if (isPlaybackOngoing && sonora.app.player.away == null) onUpdateNotification(sonora.media.session, true) else if (!appear()) return
        answering += 1
        starting?.cancel()
        val answer = sonora.scope.launch(answers) {
            try {
                sonora.media.carryOut(press)
                until(APPEARS) { isPlaybackOngoing || !sonora.app.player.sounds }
            } finally {
                answering -= 1
                if (answering == 0 && running === this@PlaybackService) leave()
            }
        }
        starting = answer.takeIf { press.kind == Press.Kind.Tile }
    }

    /** Takes the notification of the start away, and has the player show its own if that had to wait. */
    private fun leave() {
        if (!isPlaybackOngoing) stopForeground(STOP_FOREGROUND_REMOVE)
        NotificationManagerCompat.from(this).cancel(STARTED_ID)
        if (waits) onUpdateNotification((application as SonoraApplication).media.session, false)
        waits = false
    }

    /**
     * Comes to the foreground without music, and answers whether the system allowed it. Android ends an app whose service
     * was started for the foreground and does not get there, and any app can start this one that way.
     */
    private fun appear(): Boolean {
        val channel = NotificationChannelCompat.Builder(STARTED, NotificationManagerCompat.IMPORTANCE_MIN).setName(getString(R.string.app_name)).build()
        NotificationManagerCompat.from(this).createNotificationChannel(channel)
        try {
            startForeground(STARTED_ID, NotificationCompat.Builder(this, STARTED).setSmallIcon(R.drawable.ic_music).build())
            return true
        } catch (error: IllegalStateException) {
            // It was not started for the foreground, and the system allows none from the background.
            Log.i("sonora", "the service stays in the background: $error")
            return false
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession =
        (application as SonoraApplication).media.session

    /**
     * Music on another device needs nothing to keep this phone awake. For a song that does not play media3 takes the service out
     * of the foreground and leaves whatever notification it had there behind, which may not happen to the one of a start.
     */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        val plays = startInForegroundRequired && (application as SonoraApplication).app.player.away == null
        waits = !plays && answering > 0 && !isPlaybackOngoing
        if (!waits) super.onUpdateNotification(session, plays)
    }

    /** Swiping the app away ends it, unless it plays. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!(application as SonoraApplication).app.player.sounds) stopSelf()
    }

    companion object {
        private var running: PlaybackService? = null

        /** Whether the service is up, which it need not be started for again. */
        val runs: Boolean get() = running != null

        /** Whether it is in the foreground with music, where the system lets it start more. */
        val ongoing: Boolean get() = running?.isPlaybackOngoing == true
    }
}
