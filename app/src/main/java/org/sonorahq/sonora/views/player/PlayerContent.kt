package org.sonorahq.sonora.views.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.OriginKind
import org.sonorahq.sonora.core.Repeat
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.ExplicitBadge
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.HeartButton
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.PlayGlyph
import org.sonorahq.sonora.look.TapBox
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.clock
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.look.rememberTime
import org.sonorahq.sonora.look.seconds
import org.sonorahq.sonora.look.tabular
import org.sonorahq.sonora.model.LibraryShelf
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.albumRoute
import org.sonorahq.sonora.model.isRecents
import org.sonorahq.sonora.model.key
import org.sonorahq.sonora.model.routes
import org.sonorahq.sonora.model.songRoute
import org.sonorahq.sonora.shell.Held
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.PlayerLayout
import org.sonorahq.sonora.shell.PlayerMode
import org.sonorahq.sonora.shell.Shown
import org.sonorahq.sonora.shell.StagePose
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.views.parts.ArtistLink
import org.sonorahq.sonora.views.parts.Cover
import org.sonorahq.sonora.views.parts.DevicesButton
import org.sonorahq.sonora.views.parts.Line
import org.sonorahq.sonora.views.parts.RunningLine
import org.sonorahq.sonora.views.parts.TrackActions
import org.sonorahq.sonora.views.parts.TrackSheet

/** The page the queue was started from, where it has one. */
private fun Origin.route(track: Track): Route? = when (kind) {
    OriginKind.ALBUM -> Route.AlbumPage(track.provider, id, name, track.cover)
    OriginKind.PLAYLIST -> Route.PlaylistPage(track.provider, id, name, null)
    OriginKind.ARTIST -> Route.ArtistPage(track.provider, id, name, null)
    OriginKind.LIBRARY -> Route.Library(LibraryShelf.SONGS)
    OriginKind.HOME -> Route.Recents.takeIf { isRecents }
    OriginKind.SEARCH, OriginKind.RADIO, OriginKind.STATION -> null
}

/** Fades and shifts a finished part of the player to where the pose has it. */
private fun Modifier.stands(place: () -> Shown): Modifier = graphicsLayer {
    val now = place()
    alpha = now.light
    translationX = now.shift.x * density
    translationY = now.shift.y * density
}

/** Takes the controls out of focus as far as they are [away], as the desktop's do. Android 11 and older only fade them. */
private fun Modifier.drowses(away: () -> Float): Modifier = graphicsLayer {
    val blur = away() * 8.dp.toPx()
    renderEffect = if (blur > 0.5f) BlurEffect(blur, blur, TileMode.Decal) else null
}

/** The words and buttons of the player around its cover. */
@Composable
fun PlayerContent(layout: PlayerLayout, lyrics: State<LyricsPage>, pose: () -> StagePose) {
    val app = LocalApp.current
    val shell = app.shell
    val track = app.shownTrack

    /** The playing song once its service turned out to have drawn no waveform for it. */
    var waveless by remember { mutableStateOf<String?>(null) }

    /** Whether a waveform stands in for the seek bar while comments show. */
    val waved = track != null && waveless != track.key && app.features(track).waveform
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = pose().content }) {
        if (app.spectrum.enabled && shell.mode != PlayerMode.Queue) {
            val remote = app.player.away != null || app.connect.remoteDevice != null || app.player.playback.device != null
            PlayerSpectrum(layout, pose, Modifier.align(if (remote) Alignment.TopCenter else Alignment.BottomCenter), inverted = remote)
        }
        Box(
            Modifier
                .offset(((layout.size.width - 60) / 2).dp, (layout.grabber - 2).dp)
                .size(60.dp, 4.dp)
                .graphicsLayer { alpha = pose().grabber }
                .background(Color.White.copy(alpha = 0.34f), CircleShape),
        )
        Pane(shell.mode == PlayerMode.Lyrics, layout.page.top, layout.page.height, { pose().lyrics }) {
            LyricsPane(lyrics.value, layout, pose)
        }
        Pane(shell.mode == PlayerMode.Queue, layout.pane.top, layout.pane.height, { pose().queue }) { QueuePane() }
        Pane(shell.mode == PlayerMode.Comments, layout.page.top, layout.page.height, { pose().comments }) { CommentsPane(layout, waved) }
        Held {
            val over by remember { derivedStateOf { pose().source > 0f } }
            if (over || shell.mode == PlayerMode.Cover) {
                SourceLine(layout, pose)
                if (!layout.paired) Corners(Modifier.offset(y = (layout.source - 14).dp).graphicsLayer { alpha = pose().source })
            }
            Heading(layout, beside = false, Modifier.stands { pose().large })
            Heading(layout, beside = true, Modifier.stands { pose().small })
        }
        Aids(layout, pose)
        // They are drawn until they have faded, and not after that.
        val gone by remember(shell) { derivedStateOf { shell.aside && !shell.motion.isMoving } }
        if (!gone) {
            val wave = shell.mode == PlayerMode.Comments && waved
            Controls(layout, wave, Modifier.stands { pose().controls }.drowses { 1 - pose().controls.light })
            val seen by remember { derivedStateOf { pose().comments.light > 0f } }
            if (wave || seen && waved) {
                PlayerWave(layout, Modifier.stands { Shown(pose().comments.light * pose().controls.light, pose().controls.shift) }) { waveless = it.key }
            }
        }
    }
}

/** The room between the header and the controls for the lyrics, the queue or the comments, for as long as any of it shows. */
@Composable
private fun Pane(shown: Boolean, top: Float, height: Float, place: () -> Shown, content: @Composable () -> Unit) {
    val seen by remember { derivedStateOf { place().light > 0f } }
    if (!shown && !seen) return
    Box(Modifier.offset(y = top.dp).fillMaxWidth().height(height.dp).stands(place)) { content() }
}

/** Where the song plays from, or what a session waits for. A tap opens that page. */
@Composable
private fun SourceLine(layout: PlayerLayout, pose: () -> StagePose) {
    val app = LocalApp.current
    val track = app.shownTrack ?: return
    val origin = app.player.playback.origin
    val waiting = app.listening.waiting.takeIf { app.player.away == null }
    val route = if (waiting == null) origin?.route(track) ?: track.albumRoute else null
    val resources = LocalContext.current.resources
    // One line stands on the middle of the buttons beside it, whatever the size of its text.
    val one = waiting == null
    Column(
        Modifier
            .offset(y = (if (one) layout.source - 14 else layout.source).dp)
            .fillMaxWidth()
            .then(if (one) Modifier.height(PlayerLayout.AID.dp) else Modifier)
            .padding(horizontal = (PlayerLayout.AID_MARGIN + PlayerLayout.AID + 4).dp)
            .graphicsLayer { alpha = pose().source }
            .pressable(0.97f, enabled = route != null) { route?.let { app.shell.go(it) } },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (waiting != null) {
            Text(waiting.read(resources), style = Type.bodyMedium, color = Color.White.copy(alpha = 0.88f), textAlign = TextAlign.Center, maxLines = 2)
            return@Column
        }
        val name = origin?.name?.ifEmpty { null } ?: track.album
        val words = stringResource(R.string.playing_from, name)
        Line(name, Type.bodyMedium, Color.White.copy(alpha = 0.88f), Modifier.clearAndSetSemantics { contentDescription = words })
    }
}

/**
 * The song's name and artist, either under the large cover or beside the small one. Both are there all the
 * time, and the stage fades from one to the other while the cover travels.
 */
@Composable
private fun Heading(layout: PlayerLayout, beside: Boolean, modifier: Modifier) {
    val app = LocalApp.current
    val shell = app.shell
    if (beside != (shell.mode != PlayerMode.Cover) && !shell.motion.isMoving) return
    val left = if (beside) PlayerLayout.MARGIN + PlayerLayout.CORNER_ART + 13 else PlayerLayout.MARGIN
    val middle = if (beside) layout.cornerCover.center.y else layout.title + PlayerLayout.LINES_LARGE / 2
    val track = app.shownTrack
    val likes = track != null && app.library.canLike(track)
    // The first glyph begins 61 from the edge of the screen, and further in with each one more. Under the large cover there is the heart alone, unless the menu stands beside it there too.
    val aids = (if (beside || layout.paired) 1 else 0) + (if (likes) 1 else 0)
    val room = layout.size.width - left - if (aids == 0) PlayerLayout.MARGIN else 61 + PlayerLayout.AID * (aids - 1) + 24
    // Only the heading in sight runs, and only once the player rests.
    val runs = shell.covered && beside == (shell.mode != PlayerMode.Cover)

    /** Opens the album of a song, or the song itself where it came out on none or where the songs of its service mostly stand on their own. */
    fun open(song: Track) {
        val album = song.albumRoute.takeIf { !app.features(song).titleOpensSong }
        if (song.id.isNotEmpty()) shell.go(album ?: song.songRoute)
    }
    Box(
        // The place comes first. A layer that fades cuts off whatever is drawn outside of it.
        Modifier.offset(left.dp, (middle - 30).dp).then(modifier).size(room.dp, 60.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Crossfade(track, animationSpec = tween(250), label = "heading") { shown ->
            if (shown == null) return@Crossfade
            Column {
                Row(
                    Modifier.pressable(0.98f) { open(shown) },
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RunningLine(shown.name, if (beside) Type.titleMedium else Type.titleLarge, Theme.title, runs, Modifier.weight(1f, fill = false))
                    if (shown.explicit) ExplicitBadge(15.dp)
                }
                ArtistLink(shown.artists, shown.artistRefs.routes(shown.provider), if (beside) Type.bodyMedium else Type.bodyLarge, Theme.aside, runs)
            }
        }
    }
}

/** The place of a button beside the name or over the cover. */
private val Aid = DpSize(PlayerLayout.AID.dp, PlayerLayout.AID.dp)

/** The way to the devices and the menu in the corners over the large cover. */
@Composable
private fun Corners(modifier: Modifier) {
    val app = LocalApp.current
    val track = app.shownTrack ?: return
    Box(modifier.fillMaxWidth().padding(horizontal = PlayerLayout.AID_MARGIN.dp)) {
        DevicesButton(Aid, 22.dp)
        MenuButton(track, Modifier.align(Alignment.TopEnd))
    }
}

/** The heart, which goes up and down with the name of the playing song. It makes room for the menu beside the small cover, and in a paired layout under the large one too. */
@Composable
private fun Aids(layout: PlayerLayout, pose: () -> StagePose) {
    val app = LocalApp.current
    val track = app.shownTrack ?: return
    val likes = app.library.canLike(track)
    val end = layout.size.width - PlayerLayout.AID_MARGIN
    val menu by remember { derivedStateOf { pose().menu > 0f } }
    if (menu) {
        MenuButton(
            track,
            Modifier.offset((end - PlayerLayout.AID).dp).graphicsLayer {
                alpha = pose().menu
                translationY = (pose().aids.y - PlayerLayout.AID / 2) * density
            },
        )
    }
    if (!likes) return
    Box(
        Modifier.offset((end - PlayerLayout.AID).dp).graphicsLayer {
            translationX = pose().aids.x * density
            translationY = (pose().aids.y - PlayerLayout.AID / 2) * density
        },
    ) {
        HeartButton(app.library.isLiked(track), 22.dp) { app.library.toggleLike(track) }
    }
}

/** What can be done with the playing song. */
@Composable
private fun MenuButton(track: Track, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    var menu by remember { mutableStateOf(false) }
    TapBox(stringResource(R.string.common_more), Aid, modifier, onClick = { menu = true }) {
        Icon(R.drawable.ic_ellipsis_vertical, 24.dp, Theme.title)
    }
    TrackSheet(track, menu, { menu = false }) { TrackActions(track, app.player.playback.origin, sleeps = true) }
}

/** The part of the player that never moves between the cover, the lyrics, the queue and the comments. A waveform lies over the seek bar while it is [waved]. */
@Composable
private fun Controls(layout: PlayerLayout, waved: Boolean, modifier: Modifier) {
    Box(modifier.fillMaxSize()) {
        Scrubber(waved, Modifier.offset(PlayerLayout.MARGIN.dp, (layout.bar - 17.5f).dp).width((layout.size.width - PlayerLayout.MARGIN * 2).dp))
        Transport(layout, Modifier.offset(y = (layout.transport - 32).dp))
        ModeCapsule(Modifier.offset(y = (layout.modes - 23).dp).align(Alignment.TopCenter))
    }
}

/**
 * The song's progress with both times under it, and between them the other device that plays. It thickens under the finger, and the song only moves once
 * the finger lifts. While it is [waved] a waveform stands in for the bar, which leaves the times alone in their place.
 */
@Composable
private fun Scrubber(waved: Boolean, modifier: Modifier) {
    val player = LocalApp.current.player
    val view = LocalView.current
    val tick = rememberTime(player.isPlaying, 100)
    val held = player.scrubbed
    var width by remember { mutableFloatStateOf(1f) }
    val duration = player.duration
    val bared by animateFloatAsState(if (waved) 0f else 1f, tween(160), label = "scrubber-light")
    val thick by animateDpAsState(if (held == null) 7.dp else 13.dp, spring(dampingRatio = 0.8f, stiffness = 400f), label = "scrubber")

    /** The seconds shown right now. Reading it while drawing follows the song. */
    fun shown(): Double {
        tick()
        return player.place()
    }

    fun share() = if (duration > 0) (shown() / duration).toFloat().coerceIn(0f, 1f) else 0f

    /** The time in full seconds, which is all that is written out. */
    val second by remember(duration) { derivedStateOf { shown().toLong().toDouble() } }
    val words = stringResource(R.string.song_position)
    // It moves by how far the finger goes, so touching the bar never jumps the song.
    val drag = rememberDraggableState { step -> player.scrubbed?.let { player.scrub(it + step / width * duration) } }
    Column(modifier) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(35.dp)
                .graphicsLayer { alpha = bared }
                .onSizeChanged { width = it.width.toFloat() }
                .draggable(
                    drag, Orientation.Horizontal,
                    onDragStarted = {
                        Haptic.tick(view)
                        player.grabBar()
                    },
                    onDragStopped = { player.releaseBar() },
                )
                .then(if (waved) Modifier.clearAndSetSemantics {} else Modifier)
                .semantics {
                    contentDescription = words
                    progressBarRangeInfo = ProgressBarRangeInfo(if (duration > 0) (second / duration).toFloat().coerceIn(0f, 1f) else 0f, 0f..1f)
                    setProgress {
                        player.seek(it * duration)
                        true
                    }
                },
        ) {
            val line = Size(size.width, thick.toPx())
            val top = (size.height - line.height) / 2
            val bar = Path().apply { addRoundRect(RoundRect(line.toRect().translate(0f, top), CornerRadius(line.height / 2))) }
            val done = share()
            clipPath(bar) {
                drawRect(Color.White.copy(alpha = 0.22f))
                drawRect(Color.White.copy(alpha = if (held == null) 0.74f else 1f), size = Size(size.width * done, size.height))
                // A part that is passed over is lighter while it is ahead and darker once it is behind.
                if (duration > 0) for (part in player.playback.skipped) {
                    val from = (part.startMs.seconds / duration).toFloat()
                    val to = (part.endMs.seconds / duration).toFloat()
                    val turn = done.coerceIn(from, maxOf(from, to))
                    drawRect(Color.Black.copy(alpha = 0.45f), Offset(size.width * from, 0f), Size(size.width * (turn - from), size.height))
                    drawRect(Color.White.copy(alpha = 0.28f), Offset(size.width * turn, 0f), Size(size.width * (to - turn), size.height))
                }
            }
            if (duration > 0) {
                val thumbRadius = (line.height / 2 + 2.5.dp.toPx()).coerceAtMost(size.width / 2)
                val thumbX = (size.width * done).coerceIn(thumbRadius, size.width - thumbRadius)
                drawCircle(Color.White, thumbRadius, Offset(thumbX, center.y))
            }
        }
        Box(Modifier.fillMaxWidth().offset(y = (-4).dp)) {
            val light = if (held == null) Theme.aside else Color.White
            Text(clock(second), style = Type.bodySmall.tabular(), color = light)
            AwayName(Modifier.align(Alignment.TopCenter).padding(horizontal = 56.dp))
            Text(if (duration > 0) clock(duration) else "", Modifier.align(Alignment.TopEnd), style = Type.bodySmall.tabular(), color = light)
        }
    }
}

/** Names the other device the music plays on, of Sonora Remote or of Spotify. A tap leads to the devices. */
@Composable
private fun AwayName(modifier: Modifier) {
    val app = LocalApp.current
    val name = app.player.away?.name ?: app.connect.remoteDevice?.name ?: return
    Line(stringResource(R.string.playing_on, name), Type.bodySmall, playingPalette.accent, modifier.pressable(0.97f) { app.showDevices() })
}

@Composable
private fun Transport(layout: PlayerLayout, modifier: Modifier) {
    val app = LocalApp.current
    val player = app.player
    val holds = app.holds
    val still = app.holdsSteps
    val view = LocalView.current
    val width = layout.size.width
    val centre = width / 2
    val remoteOnly = app.remoteConnectOnly
    val wantsPlay = if (remoteOnly) app.connect.state.remotePlaying else player.wantsPlay
    Box(modifier.fillMaxWidth().height(64.dp)) {
        fun at(x: Float, half: Float) = Modifier.offset((x - half).dp)
        Switch(R.drawable.ic_shuffle, player.playback.shuffle, stringResource(R.string.player_shuffle), at(PlayerLayout.MARGIN + 9, 24f)) { player.toggleShuffle() }
        Skip(R.drawable.ic_skip_back_solid, -5f, stringResource(R.string.common_previous), at(centre - 88, 36f), !still) {
            if (remoteOnly) app.connect.previous() else player.previous()
        }
        TapBox(stringResource(if (wantsPlay) R.string.play_pause else R.string.common_play), DpSize(72.dp, 64.dp), at(centre, 36f).alpha(if (holds) 0.35f else 1f), scale = 0.82f, enabled = !holds, onClick = {
            Haptic.tap(view)
            if (remoteOnly) app.connect.togglePlay() else player.toggle()
        }) { PlayGlyph(wantsPlay, 44.dp) }
        Skip(R.drawable.ic_skip_forward_solid, 5f, stringResource(R.string.common_next), at(centre + 88, 36f), (remoteOnly || player.playback.hasNext) && !still) {
            if (remoteOnly) app.connect.next() else player.next()
        }
        val repeat = player.playback.repeat
        Switch(
            if (repeat == Repeat.ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
            repeat != Repeat.OFF,
            stringResource(
                when (repeat) {
                    Repeat.OFF -> R.string.player_repeat
                    Repeat.ALL -> R.string.player_repeat_all
                    Repeat.ONE -> R.string.player_repeat_one
                },
            ),
            at(width - PlayerLayout.MARGIN - 9, 24f),
        ) { player.cycleRepeat() }
    }
}

/** A skip, whose glyph nudges the way it goes. */
@Composable
private fun Skip(icon: Int, nudge: Float, words: String, modifier: Modifier, enabled: Boolean = true, action: () -> Unit) {
    val view = LocalView.current
    val shift = remember { Animatable(0f) }
    var taps by remember { mutableIntStateOf(0) }
    LaunchedEffect(taps) {
        if (taps == 0) return@LaunchedEffect
        shift.animateTo(nudge, tween(120))
        shift.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = 400f))
    }
    TapBox(words, DpSize(72.dp, 64.dp), modifier.alpha(if (enabled) 1f else 0.35f), scale = 0.82f, enabled = enabled, onClick = {
        Haptic.tap(view)
        taps += 1
        action()
    }) { Icon(icon, 30.dp, Color.White, Modifier.graphicsLayer { translationX = shift.value * density }) }
}

/** One of the two small switches at the ends. On is the accent with a dot under it. */
@Composable
private fun Switch(icon: Int, on: Boolean, words: String, modifier: Modifier, action: () -> Unit) {
    val view = LocalView.current
    val accent = playingPalette.accent
    val tint by animateColorAsState(if (on) accent else Color.White.copy(alpha = 0.56f), label = "switch")
    val dot by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 400f), label = "switch-dot")
    TapBox(words, DpSize(48.dp, 64.dp), modifier, scale = 0.82f, onClick = {
        Haptic.tick(view)
        action()
    }) {
        Icon(icon, 20.dp, tint)
        Box(
            Modifier.offset(y = 18.dp).size(4.dp).graphicsLayer {
                scaleX = dot
                scaleY = dot
                alpha = dot.coerceIn(0f, 1f)
            }.background(accent, CircleShape),
        )
    }
}
