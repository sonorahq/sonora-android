package org.sonorahq.sonora.views.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Queued
import org.sonorahq.sonora.core.QueuedAs
import org.sonorahq.sonora.core.Repeat
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.fades
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.PlayerLayout
import org.sonorahq.sonora.shell.PlayerMode
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.views.parts.Action
import org.sonorahq.sonora.views.parts.ActionLine
import org.sonorahq.sonora.views.parts.Grip
import org.sonorahq.sonora.views.parts.Line
import org.sonorahq.sonora.views.parts.RollsAlong
import org.sonorahq.sonora.views.parts.RowBody
import org.sonorahq.sonora.views.parts.TileRow
import org.sonorahq.sonora.views.parts.TrackActions
import org.sonorahq.sonora.views.parts.TrackSheet
import org.sonorahq.sonora.views.parts.carried
import org.sonorahq.sonora.views.parts.rememberReorder

private val Gutter = PlayerLayout.MARGIN.dp

/** The room over the first song of the list and under its last one. */
private val Brow = 12.dp
private val Foot = 64.dp

/** The room over the switch for similar songs. */
private val SwitchGap = 6.dp

/** How far the plate of a held song stays from the edges. */
private val Inset = 12.dp

/**
 * The queue as one list in time order. What played lies above, dimmed, and the list opens on what comes
 * next. A handle moves a song, and its menu takes it out.
 */
@Composable
fun QueuePane() = BoxWithConstraints {
    val app = LocalApp.current
    val player = app.player
    val scope = rememberCoroutineScope()
    val queue = player.queue
    val state = rememberLazyListState(queue.past.size)
    val reorder = rememberReorder(Theme.pitch)

    /** The songs to come as a drop left them, until the core reports the same order. */
    var dropped by remember { mutableStateOf<List<Queued>?>(null) }
    val upcoming = dropped ?: queue.upcoming
    LaunchedEffect(queue.upcoming) { dropped = null }
    val shown = app.shell.present && app.shell.mode == PlayerMode.Queue
    // The list opens on what comes next, and follows it as the songs go by.
    LaunchedEffect(shown) { if (shown) state.scrollToItem(queue.past.size) }
    LaunchedEffect(queue.past.lastOrNull()?.uid) { if (reorder.held == null && !state.isScrollInProgress) state.animateScrollToItem(queue.past.size) }
    RollsAlong(reorder, state)

    fun move(from: Int, to: Int) {
        dropped = upcoming.toMutableList().apply { add(to, removeAt(from)) }
        player.moveUpcoming(from, if (to > from) to + 1 else to)
        // The core may refuse the move, and then the list shows what it holds.
        scope.launch {
            delay(1_500)
            dropped = null
        }
    }

    // A short queue has room below it, so that it rests with what comes next at the top and what played stays out of sight.
    val pixels = LocalDensity.current
    val heads = remember { mutableStateMapOf<QueuedAs, Int>() }
    val pitch = Theme.pitch
    val reasons = upcoming.map(Queued::reason).toSet()
    // An older app on another device does not let this phone switch what follows its queue.
    val switch = player.away?.switchesAutoplay != false
    // A device of a service's own network only accepts songs at the end of its queue.
    val canEdit = player.away?.editsQueue != false
    val tall = pitch * upcoming.size + (if (switch) pitch + SwitchGap else 0.dp) + with(pixels) { reasons.sumOf { heads[it] ?: 0 }.toDp() }
    val room = (maxHeight - Brow - Foot - tall).coerceAtLeast(0.dp)

    LazyColumn(
        Modifier
            .fillMaxSize()
            .fades {
                val deep = state.canScrollBackward
                Brush.verticalGradient(0f to if (deep) Color.Transparent else Color.Black, 0.12f to Color.Black, 0.86f to Color.Black, 1f to Color.Transparent)
            },
        state = state,
        contentPadding = PaddingValues(top = Brow, bottom = Foot),
    ) {
        items(queue.past, key = { "past-${it.uid}" }) { song -> QueueRow(song, Modifier.animateItem().alpha(0.5f)) }
        for (reason in listOf(QueuedAs.ASKED, QueuedAs.CONTEXT, QueuedAs.SIMILAR)) {
            if (reason == QueuedAs.SIMILAR && switch) item(key = "autoplay") { AutoplayRow(Modifier.animateItem()) }
            val songs = upcoming.withIndex().filter { it.value.reason == reason }
            if (songs.isEmpty()) continue
            item(key = "head-$reason") { Head(reason, queue.source?.name.orEmpty(), clears = reason == upcoming.first().reason, Modifier.animateItem().onSizeChanged { heads[reason] = it.height }) }
            items(songs, key = { it.value.uid }) { (index, song) ->
                if (canEdit) {
                    QueueRow(
                        song,
                        (if (!reorder.busy) Modifier.animateItem() else Modifier).carried(reorder, song.uid, index, inset = Inset),
                        moveUp = if (index > 0) ({ player.moveUpcoming(index, index - 1) }) else null,
                        moveDown = if (index < upcoming.lastIndex) ({ player.moveUpcoming(index, index + 2) }) else null,
                    ) { Grip(reorder, song.uid, index, upcoming.size, DpSize(Gutter + 24.dp, Theme.pitch), move = ::move) }
                } else {
                    QueueRow(song, Modifier.animateItem())
                }
            }
        }
        item(key = "room") { Spacer(Modifier.height(room)) }
    }
}

/** One song of the queue. A tap plays it. The handle of a song to come stands at its [end]. */
@Composable
private fun QueueRow(
    song: Queued,
    modifier: Modifier,
    moveUp: (() -> Unit)? = null,
    moveDown: (() -> Unit)? = null,
    end: (@Composable () -> Unit)? = null,
) {
    val player = LocalApp.current.player
    var menu by remember { mutableStateOf(false) }
    val detail = song.addedBy?.let { "${song.track.artists} · ${stringResource(R.string.queue_added_by, it)}" } ?: song.track.artists
    val up = stringResource(R.string.move_up)
    val down = stringResource(R.string.move_down)
    Box(
        modifier
            .fillMaxWidth()
            .semantics {
                customActions = listOfNotNull(
                    moveUp?.let { CustomAccessibilityAction(up) { it(); true } },
                    moveDown?.let { CustomAccessibilityAction(down) { it(); true } },
                )
            },
    ) {
        Row(
            Modifier.rowPressable(onLongClick = { menu = true }) { player.jump(song) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RowBody(
                song.track.name, song.track.cover, Modifier.weight(1f).padding(start = Gutter, end = if (end == null) Gutter else 0.dp),
                subtitle = song.track.subtitle, detail = detail, explicit = song.track.explicit, gutter = 0.dp,
            )
            end?.invoke()
        }
        TrackSheet(song.track, menu, { menu = false }) {
            TrackActions(song.track)
            if (end != null) {
                ActionLine()
                Action(R.drawable.ic_x, stringResource(R.string.menu_remove_from_queue), danger = true) { player.remove(song) }
            }
        }
    }
}

/** The heading over the songs that were queued for the same reason. */
@Composable
private fun Head(reason: QueuedAs, source: String, clears: Boolean, modifier: Modifier) {
    val player = LocalApp.current.player
    Row(modifier.fillMaxWidth().padding(horizontal = Gutter).padding(top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(if (reason == QueuedAs.ASKED) R.string.queue_next_in_queue else R.string.queue_up_next), Modifier.semantics { heading() },
                style = Type.titleSmall, color = Theme.title,
            )
            if (reason == QueuedAs.CONTEXT && source.isNotEmpty()) Line(stringResource(R.string.queue_from_name, source), Type.bodyMedium, Theme.aside)
        }
        if (clears) {
            // The room around it for the finger does not count towards where it stands.
            Text(
                stringResource(R.string.common_clear), Modifier.offset(6.dp, 6.dp).pressable(0.95f) { player.clearUpcoming() }.padding(6.dp),
                style = Type.bodyMedium, color = Theme.aside,
            )
        }
    }
}

/** The switch for the similar tracks that follow the queue, a row like the others with the radio mark in the place of a cover. */
@Composable
private fun AutoplayRow(modifier: Modifier) {
    val player = LocalApp.current.player
    val on = player.playback.autoplay
    val words = if (on && player.playback.repeat == Repeat.ALL) R.string.paused else if (on) R.string.on else R.string.settings_sleep_off
    TileRow(
        R.drawable.ic_radio, stringResource(R.string.queue_radio), modifier.padding(top = SwitchGap), stringResource(words), Gutter,
        tile = Theme.fill, tint = if (on) playingPalette.accent else Theme.faint, onClick = player::toggleAutoplay,
    )
}
