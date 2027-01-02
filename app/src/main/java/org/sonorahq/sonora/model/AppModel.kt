package org.sonorahq.sonora.model

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Account
import org.sonorahq.sonora.core.AccountWatcher
import org.sonorahq.sonora.core.CoreException
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.ItemKind
import org.sonorahq.sonora.core.KeptAccount
import org.sonorahq.sonora.core.LinkAnswer
import org.sonorahq.sonora.core.PlayerNotice
import org.sonorahq.sonora.core.Playlist
import org.sonorahq.sonora.core.Problem
import org.sonorahq.sonora.core.QueuePlace
import org.sonorahq.sonora.core.Service
import org.sonorahq.sonora.core.SignInMethod
import org.sonorahq.sonora.core.SignInProblem
import org.sonorahq.sonora.core.SongFeatures
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.Station
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.shell.PlayerMode
import org.sonorahq.sonora.shell.Shell

/** How long the player waits for a song to open with, in milliseconds. */
private const val QUEUE_WAIT = 4_000L

/** Music asked for in [words], which are empty for whatever played last. */
class MusicRequest(val words: String, val play: () -> Unit)

/** A button on a message. */
class ToastAction(
    val label: Int,
    /** Called once the message is gone, whether the button was tapped or not. */
    val gone: () -> Unit = {},
    val run: () -> Unit,
)

/** A short message shown over the page for a few seconds. The same words said again are a new one. */
class Toast(val words: Words, val action: ToastAction? = null)

/** The app's state above any one page: the core, who is signed in and which account is shown. */
class AppModel(val context: Context, val scope: CoroutineScope) {
    val storage = Storage(context)

    /** What the listener chose on this phone. */
    val kept: SharedPreferences = context.getSharedPreferences("sonora", Context.MODE_PRIVATE)
    val spectrum = SpectrumSettings(kept)
    val core: Sonora
    val images: ImageStore
    val player: Player

    /** The Sonora Session the listener is in. */
    val listening: Sessions
    val downloads: Downloads

    /** What is on the home screen. */
    val widgets: WidgetFeed

    /** The listener's own account with Sonora, whichever services they play from. */
    val own: OwnAccount

    /** Where Spotify plays: the devices of its account, this phone among them. */
    val connect: ConnectModel
    val webPlayer: WebPlayerHost

    var services by mutableStateOf<List<Service>>(emptyList())
        private set
    var accounts by mutableStateOf<List<Account>>(emptyList())
        private set

    /** Every sign-in on the phone, with those that did not come back. */
    var keptAccounts by mutableStateOf<List<KeptAccount>>(emptyList())
        private set

    /** Why a kept sign-in did not come back, by its slug. */
    val lapsed = mutableStateMapOf<String, Int>()

    /** The hearts, the playlists and the library of the active account. */
    val library: LibraryModel

    /** Tells the pages when a library changed. */
    val catalogue: LibraryStore

    /** What pages that are opened again start with. */
    val lastShown = LastShown()

    /**
     * Goes up with every sign-in, so signing in again to a service replaces what its guest saw, and when
     * the shown account comes back, so its pages read again.
     */
    private var sessions by mutableIntStateOf(0)

    var toast by mutableStateOf<Toast?>(null)
        private set

    /** The first sign-in, while the app shows that it went through and then invites to a Sonora account. */
    var arrival by mutableStateOf<Account?>(null)
        private set

    /** Whether the page of the Sonora account has taken the place of the tick of [arrival]. */
    var inviting by mutableStateOf(false)
        private set

    /** The sheet a menu opened. */
    var sheet by mutableStateOf<AppSheet?>(null)

    /** The playlist whose deletion waits for a yes. */
    var deleting by mutableStateOf<Playlist?>(null)

    /** The station a link named, which plays once the listener says so. */
    var tuning by mutableStateOf<Station?>(null)

    /** What a link named on another account, which opens once the listener lets the music go. */
    var leaving by mutableStateOf<Item?>(null)

    /** The music another app asks for, which plays once the listener says so. */
    var requested by mutableStateOf<MusicRequest?>(null)

    /** The collections on their way into the queue, so that two taps add one only once. */
    private val queueing = mutableSetOf<PageRef>()

    /** The comments on the songs opened last. */
    val discussions: Discussions

    /** The page a service wants a person to get past, for as long as it is on screen. */
    val checks: Checks

    /** The bar, the player over it and what each tab has open. */
    val shell = Shell()

    /** The account the open pages belong to. */
    private var settled: Account? = null

    /** The settings of the session they were asked for last, which all of their pages share. */
    private var settings: Pair<String, SettingsModel>? = null

    /** The settings for the account on show. */
    fun settings(): SettingsModel {
        settings?.let { (of, model) -> if (of == session) return model }
        return SettingsModel(this).also { settings = session to it }
    }

    /** How the pages are coloured. */
    val looks = Appearance(kept)

    /** The account chosen to be shown. */
    private var chosen by mutableStateOf(kept.getString("active-account", null))

    /** The account the pages show. Falls back to the first one signed in. */
    val active: Account? get() = accounts.firstOrNull { it.slug == chosen } ?: accounts.firstOrNull()

    /** Names the session the pages show. What a page read belongs to one session, and a page reads again when this changes. */
    val session: String get() = "${active?.slug.orEmpty()}#$sessions"

    init {
        storage.prepare(context)
        val events = PlayerEvents(scope)
        core = Sonora.start(File(storage.caches, "core.log").path, storage.support.path, events)
        webPlayer = WebPlayerHost(context, core)
        images = ImageStore(context, scope, storage.caches, core::picture)
        player = Player(core, images, looks, scope)
        listening = Sessions(core)
        listening.say = ::say
        images.strange = { address ->
            listening.current?.members.orEmpty().any { !it.you && it.image == address } ||
                connect.state.jam?.members.orEmpty().any { !it.you && it.image == address } ||
                connect.state.invite?.jam?.members.orEmpty().any { !it.you && it.image == address }
        }
        events.player = player
        events.sessions = listening
        events.onFollow = ::choose
        downloads = Downloads(context, core, images, scope)
        own = OwnAccount(core, context, scope, ::say)
        connect = ConnectModel(core, context, scope, ::say)
        catalogue = LibraryStore(core, scope)
        library = LibraryModel(core, scope, ::say)
        catalogue.onChange = { slug, whole -> library.follow(slug, whole) }
        downloads.say = ::say
        player.onProblem = ::report
        player.onNotice = ::tell
        player.onMessage = ::say
        player.heart = { track ->
            if (library.canLike(track)) Heart(library.isLiked(track)) { library.toggleLike(track) } else null
        }
        library.heartsChanged = { player.onChange() }
        library.onDelete = { playlist -> shell.forget { it.leadsTo(playlist.route) } }
        core.showAccount(chosen)
        core.attachWebPlayer(webPlayer)
        scope.launch { TokenMinter(context, core).run() }
        discussions = Discussions(core, scope)
        checks = Checks(core)
        scope.launch { checks.run() }
        widgets = WidgetFeed(context, this)
        looks.onColour = widgets::redraw
        library.onForget = { widgets.readRecents() }
        own.onPlays = widgets::hear
        restore()
        // Nobody may be signed in, which nothing else tells them.
        widgets.show(active?.slug)
    }

    /** Whether the app is on screen. Only then does the Sonora account tell at once what the other devices do, and the system shows what plays there. */
    var front = false
        set(value) {
            field = value
            core.followSonoraAccount(value)
            player.onChange()
        }

    /** Whether there is a place besides this phone for the music to play. */
    val hasDevices: Boolean
        get() = own.rows.isNotEmpty() || player.away != null || player.playback.device != null ||
            connect.state.devices.isNotEmpty() || connect.remoteDevice != null

    /** The track shown in the bar and player: local or Sonora Remote first, then Spotify Connect. */
    val shownTrack: Track? get() = player.track ?: connect.state.remoteTrack

    /** Whether the bar and player are showing a Spotify Connect remote track without a local track. */
    val remoteConnectOnly: Boolean get() = player.track == null && connect.state.remoteTrack != null

    /** Opens the list of the places the music can play. */
    fun showDevices() {
        sheet = AppSheet.Devices(player.track?.provider.takeIf { player.playback.device != null })
    }

    /** Whether play and pause wait for the session, which has no say over another device. */
    val holds: Boolean get() = player.away == null && listening.holds

    /** Whether going to another song waits for the session too. */
    val holdsSteps: Boolean get() = player.away == null && listening.holdsSteps

    fun say(words: Words) = show(Toast(words))

    /** Shows a message with a button. */
    fun offer(words: Words, action: ToastAction) = show(Toast(words, action))

    private fun show(next: Toast?) {
        val before = toast?.action
        toast = next
        before?.gone?.invoke()
    }

    /** Takes [toast] away, unless another has taken its place. */
    fun hide(toast: Toast) {
        if (this.toast === toast) show(null)
    }

    /** Chooses the account the pages show. The core stops the music when that is a switch. */
    fun choose(slug: String?) {
        if (slug == chosen) return
        chosen = slug
        kept.edit { putString("active-account", slug) }
        core.showAccount(slug)
        settle()
    }

    /**
     * Turns the app to the active account and reads its hearts. Only one account is in use at a time, so whatever is
     * open of the one before closes. The same account in the hands of another listener counts as another one, as it
     * does for the core.
     */
    private fun settle() {
        val (before, now) = settled to active
        settled = now
        var handed = false
        if (before != null) {
            val other = before.slug != now?.slug
            handed = before.profile != null && now?.profile != null && before.profile != now.profile
            if (other || handed) {
                shell.clear()
                discussions.clear()
                lastShown.clear()
                if (sheet?.belongs == true) sheet = null
                deleting = null
            }
            // The core has to hear of an account that is shown without having been chosen.
            if (other && now != null) core.showAccount(now.slug)
        }
        library.show(now)
        widgets.show(now?.slug, handed)
    }

    /** What the service of an account is called, or a word for any service once the account is gone. */
    fun serviceName(slug: String): String = accounts.firstOrNull { it.slug == slug }?.service ?: context.getString(R.string.the_service)

    /** The service of a song that is not of the shown account, or null for one that is and for a file of the listener's own. */
    fun foreign(track: Track): String? {
        if (track.provider == active?.slug) return null
        return services.firstOrNull { it.kind == track.provider.substringBefore('-') }?.name
    }

    /** Tells the listener why the playing song does not play. */
    private fun report(problem: Problem) {
        val track = player.track
        val slug = track?.provider.orEmpty()
        val words = problem.words(track?.name ?: context.getString(R.string.this_song), serviceName(slug))
        when (problem) {
            is Problem.Unsubscribed -> offer(words, ToastAction(R.string.toast_plan_upgrade) { visit(problem.upgrade) })
            Problem.Denied -> sheet = AppSheet.Devices(slug)
            is Problem.DeviceLost -> {
                // Spotify has devices of its own, which only its part of the list shows.
                val ours = own.remote && (own.rows.any { it.id != null && it.name == problem.device } || slug.substringBefore('-') != "spotify")
                offer(words, ToastAction(R.string.devices) { sheet = AppSheet.Devices(slug.takeIf { !ours }) })
            }
            Problem.Gated -> offerSignIn(words, slug)
            else -> say(words)
        }
    }

    /** Opens a page in the browser. A server may have named the [address], and one that is no web page would open some other app. */
    fun visit(address: String) {
        val page = Uri.parse(address).normalizeScheme()
        if (page.scheme != "https" && page.scheme != "http") return say(Words(R.string.no_browser))
        val intent = Intent(Intent.ACTION_VIEW, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure { say(Words(R.string.no_browser)) }
    }

    /** Says what needs an account, with the way to sign in to it where there is one. */
    fun offerSignIn(words: Words, slug: String) {
        val next = signInSheet(slug) ?: return say(words)
        offer(words, ToastAction(R.string.settings_provider_sign_in) { sheet = next })
    }

    /** The sign-in for an account's place, for a guest or for a session that ended. */
    fun signInSheet(slug: String): AppSheet? {
        val account = keptAccounts.firstOrNull { it.slug == slug }
        val service = services.firstOrNull { it.slug == slug || it.kind == account?.kind } ?: return null
        return AppSheet.SignIn(service, account.takeIf { slug in lapsed })
    }

    private fun tell(notice: PlayerNotice) {
        fun undo(words: Words, number: ULong) =
            offer(words, ToastAction(R.string.common_undo, gone = { player.settleQueue(number) }) { player.undoQueue(number) })
        when (notice) {
            PlayerNotice.SleepEnded -> say(Words(R.string.toast_sleep_ended))
            is PlayerNotice.QueueRemoved -> undo(
                if (notice.count == 1u) {
                    Words(R.string.toast_queue_removed_track, notice.name)
                } else {
                    Words.counted(R.plurals.toast_queue_removed_tracks, notice.count.toInt())
                },
                notice.undo,
            )
            is PlayerNotice.QueueCleared -> undo(Words(R.string.toast_queue_cleared), notice.undo)
            is PlayerNotice.KeyRefused -> say(Words(R.string.toast_scrobble_key_refused, notice.service))
        }
    }

    /**
     * Lists every sign-in kept on the phone, so the first screen shows its account, and brings their
     * sessions back behind it. The core holds what the pages ask until then.
     */
    private fun restore() {
        refresh()
        // Whoever has an account already knows the app.
        if (keptAccounts.isNotEmpty()) onboarded = true
        core.watchAccounts(object : AccountWatcher {
            override fun returned(slug: String) {
                scope.launch { cameBack(slug) }
            }

            override fun lapsed(slug: String, problem: SignInProblem) {
                scope.launch { lapse(slug, problem) }
            }
        })
        for (account in keptAccounts) scope.launch { bringBack(account.slug) }
    }

    /** Tries the kept sign-ins that did not come back once more. */
    suspend fun restoreLapsed() {
        val away = accounts.filter(Account::away).map(Account::slug)
        coroutineScope {
            for (account in keptAccounts) if (account.slug in lapsed || account.slug in away) launch { bringBack(account.slug) }
        }
        for (slug in away) if (accounts.any { it.slug == slug && !it.away }) cameBack(slug)
    }

    private fun cameBack(slug: String) {
        refresh()
        if (slug != active?.slug) return
        sessions += 1
        shell.forget()
        settle()
    }

    /** Takes in that a service refused an account the listener was signed in to. */
    private fun lapse(slug: String, problem: SignInProblem) {
        lapsed[slug] = problem.words
        val words = Words(R.string.toast_session_invalidated, serviceName(slug))
        refresh()
        offerSignIn(words, slug)
    }

    /** Opens one kept sign-in and takes it in. The hearts of the shown one are read then, since nobody knew before whether it has any. */
    private suspend fun bringBack(slug: String) {
        val reason = trying({ if (core.restore(slug) == null) R.string.sign_in_credentials else null }) { error ->
            Log.w("sonora", "restore of $slug failed", error)
            error.friendly
        }
        if (reason == null) lapsed.remove(slug) else lapsed[slug] = reason
        refresh()
        if (reason == null && slug == active?.slug) settle()
    }

    /** The sign-ins that are kept but did not come back. */
    val fallen: List<KeptAccount> get() = keptAccounts.filter { kept -> kept.slug in lapsed && accounts.none { it.slug == kept.slug } }

    /**
     * The services the account sheet offers. One with a guest session stays while it has another way in,
     * and one that keeps several accounts always does. A service whose only account did not come back has
     * its row among the accounts there.
     */
    val offered: List<Service>
        get() = services.filter { service ->
            if (service.several) return@filter true
            if (fallen.any { it.kind == service.kind }) return@filter false
            val account = accounts.firstOrNull { it.slug == service.slug } ?: return@filter true
            !account.authenticated && service.methods.any { it != SignInMethod.ANONYMOUS }
        }

    fun isGuest(service: Service): Boolean = accounts.any { it.slug == service.slug && !it.authenticated }

    /** What an account is called in a list, which for two servers of one name has a number. */
    fun name(account: Account): String {
        if (!account.authenticated) return context.getString(R.string.guest)
        val several = services.any { it.kind == account.kind && it.several }
        val label = if (several) keptAccounts.firstOrNull { it.slug == account.slug }?.label else null
        return label ?: account.name
    }

    /**
     * Reads the services and accounts again after a sign-in or a sign-out. The chosen account stays chosen
     * while its sign-in is kept, so a start without a connection does not forget it.
     */
    fun refresh() {
        services = core.services()
        accounts = core.accounts()
        keptAccounts = core.keptAccounts()
        if (accounts.isEmpty()) {
            shell.restart()
            arrival = null
            inviting = false
        }
        if (active?.slug != chosen && keptAccounts.none { it.slug == chosen }) choose(active?.slug)
        // Another account may be shown without being the chosen one, when that one is out.
        if (library.slug != active?.slug.orEmpty()) settle()
        widgets.publish()
    }

    /** Takes in an account that signed in, or one that was changed and opened again. */
    fun signedIn(account: Account) {
        if (accounts.isEmpty()) arrival = account
        lapsed.remove(account.slug)
        sessions += 1
        shell.forget()
        // What they offer may have been that of a guest.
        discussions.clear()
        refresh()
        if (chosen == account.slug) settle() else choose(account.slug)
    }

    /** Whether the way into the app was gone through once, after which a new first sign-in leads straight to Home. */
    private var onboarded: Boolean
        get() = kept.getBoolean("onboarded", false)
        set(value) = kept.edit { putBoolean("onboarded", value) }

    /** Goes on from the tick of [arrival] to the page of the Sonora account, and tells whether there is a use for that page. */
    fun invite(): Boolean {
        inviting = !onboarded && own.account == null
        return inviting
    }

    /** Ends the way into the app. */
    fun arrived() {
        arrival = null
        inviting = false
        onboarded = true
    }

    fun signOut(slug: String) {
        core.signOut(slug)
        webPlayer.forget()
        lapsed.remove(slug)
        refresh()
    }

    /**
     * What the service of a song offers for it. An account that comes back may offer more than before, so a view that
     * asks is drawn again then.
     */
    fun features(track: Track): SongFeatures {
        session
        return core.songFeatures(track.provider, track.id)
    }

    /** Shows the comments on a song: in the player for the one that plays, and on their own page for any other. */
    fun showComments(track: Track) {
        if (!player.plays(track)) return shell.go(Route.Comments(track.provider, track.id, track.name))
        if (shell.mode != PlayerMode.Comments) shell.show(PlayerMode.Comments)
        if (!shell.covering) shell.settle(open = true)
    }

    /** The liked songs an artist is on. */
    fun favorites(artist: String, provider: String): List<Track> {
        if (provider != active?.slug) return emptyList()
        return library.likedTracks.filter { track -> track.artistRefs.any { it.id == artist } }
    }

    /** Puts songs into the queue and says where, unless they start playing because nothing did. */
    fun queue(tracks: List<Track>, place: QueuePlace) {
        val first = tracks.firstOrNull() ?: return
        val placed = core.queueTracks(first.provider, tracks.map(Track::id), place)
        if (placed.count == 0u) return say(Words(R.string.toast_queue_failed))
        if (placed.started) return
        say(if (tracks.size == 1) place.words(first.name) else place.words(placed.count.toInt()))
    }

    fun queue(page: PageRef, place: QueuePlace) {
        if (!queueing.add(page)) return
        scope.launch {
            try {
                trying({ if (!core.queueCollection(page.provider, page.origin, place).started) say(place.words(page.name)) }) {
                    say(Words(it.reason ?: R.string.toast_queue_failed))
                }
            } finally {
                queueing.remove(page)
            }
        }
    }

    /** Sends a link to an item to another app: its page on the service, or the one on sono.rs that opens on any service. */
    fun share(kind: ItemKind, provider: String, id: String, universal: Boolean) {
        val page = if (universal) null else core.shareWays(provider, kind, id).page
        if (page != null) return send(page)
        scope.launch {
            trying({ send(core.shareLink(provider, kind, id, universal)) }) { error ->
                val words = when {
                    error is CoreException.Offline -> R.string.trouble_offline
                    universal -> R.string.toast_universal_link_failed
                    else -> R.string.toast_share_failed
                }
                say(Words(words))
            }
        }
    }

    /** Sends a link to another app. */
    fun send(link: String) {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
        context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * Plays the [tile] of a widget on the account it belongs to and returns once it sounds. When it does not, the app says
     * why the next time it is open.
     */
    suspend fun play(tile: String) {
        val name = TileName.of(tile) ?: return
        if (accounts.none { it.slug == name.provider }) return hint(tile)
        if (name.provider != active?.slug) choose(name.provider)
        player.start(name, widgets.title(tile).orEmpty())
    }

    /** Says that a [tile] on a widget needs its account back. Nothing else gets a hint, since any app can ask for one. */
    fun hint(tile: String) {
        val title = widgets.title(tile) ?: return
        val name = TileName.of(tile) ?: return
        if (accounts.none { it.slug == name.provider }) offerSignIn(Words(R.string.sign_in_again, title), name.provider)
    }

    /** Opens the player for a tap on the song of a widget. Right after a start the queue may still be on its way. */
    fun openPlayer() {
        scope.launch { if (until(QUEUE_WAIT) { player.track != null }) shell.settle(open = true) }
    }

    /** Opens what a link points at, on the account it belongs to. The core waits for an account that is still being brought back. */
    fun open(link: String) {
        scope.launch { trying({ follow(core.openLink(link)) }) { say(Words(it.reason ?: R.string.toast_link_unreadable)) } }
    }

    private fun follow(answer: LinkAnswer) = when (answer) {
        is LinkAnswer.Item -> show(answer.item)
        is LinkAnswer.SignIn -> offerSignIn(
            Words(R.string.toast_link_sign_in, answer.service),
            services.firstOrNull { it.name == answer.service }?.slug.orEmpty(),
        )
        is LinkAnswer.Jam -> {
            connect.peekJam(answer.link)
            showDevices()
        }
        LinkAnswer.Nowhere -> say(Words(R.string.toast_link_unreadable))
        LinkAnswer.Bare -> {}
    }

    private fun show(item: Item) {
        // A station has no page. Any app or website can send a link, so this one asks before it plays.
        if (item is Item.Station) {
            tuning = item.station
            return
        }
        // Another account takes the music and the queue away.
        if (player.track != null && item.home != active?.slug) leaving = item else enter(item)
    }

    /** Opens [item] on its account, which is chosen for it. */
    fun enter(item: Item) {
        item.home?.let(::choose)
        val route = item.song?.songRoute ?: item.route ?: return
        sheet = null
        shell.go(route)
    }
}

/** What is said about [name] once it is in the queue. */
private fun QueuePlace.words(name: String) = when (this) {
    QueuePlace.NEXT -> Words(R.string.toast_next_track, name)
    QueuePlace.END -> Words(R.string.toast_queued_track, name)
    QueuePlace.LAST -> Words(R.string.toast_last_track, name)
}

private fun QueuePlace.words(count: Int) = when (this) {
    QueuePlace.NEXT -> Words.counted(R.plurals.toast_next_tracks, count)
    QueuePlace.END -> Words.counted(R.plurals.toast_queued_tracks, count)
    QueuePlace.LAST -> Words.counted(R.plurals.toast_last_tracks, count)
}

/** What the listener is told when a track does not play. */
private fun Problem.words(song: String, service: String) = when (this) {
    Problem.Unavailable, Problem.Refused -> Words(R.string.toast_track_unplayable, song)
    Problem.Denied -> Words(R.string.problem_denied, service)
    is Problem.DeviceLost -> Words(R.string.toast_account_device_lost, device)
    Problem.TimedOut -> Words(R.string.toast_track_timed_out, song)
    Problem.Throttled -> Words(R.string.toast_still_throttled, service)
    Problem.Gated -> Words(R.string.toast_sign_in_to_play, service)
    is Problem.Unsubscribed -> Words(R.string.toast_plan_refused, service)
    Problem.Blocked -> Words(R.string.toast_network_blocked, service)
    Problem.Offline -> Words(R.string.trouble_offline)
    is Problem.Stopped -> Words(if (timedOut) R.string.toast_playback_timed_out else R.string.toast_playback_stopped)
    is Problem.NoRadio -> Words(R.string.toast_radio_failed, name)
    // It comes before the core reports the song it is about, so it cannot name it.
    is Problem.Failed -> Words(R.string.problem_failed)
}
