package org.sonorahq.sonora.views.pages

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.PlayLog
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.GhostHead
import org.sonorahq.sonora.look.GhostRows
import org.sonorahq.sonora.look.LocalUnseen
import org.sonorahq.sonora.look.Notice
import org.sonorahq.sonora.look.NoticeDrop
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.month
import org.sonorahq.sonora.look.written
import org.sonorahq.sonora.model.Load
import org.sonorahq.sonora.model.Words
import org.sonorahq.sonora.model.attempt
import org.sonorahq.sonora.model.key
import org.sonorahq.sonora.model.loading
import org.sonorahq.sonora.model.origin
import org.sonorahq.sonora.model.recentsOrigin
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.LocalCard
import org.sonorahq.sonora.views.parts.Action
import org.sonorahq.sonora.views.parts.ActionMenu
import org.sonorahq.sonora.views.parts.OnReturn
import org.sonorahq.sonora.views.parts.Question
import org.sonorahq.sonora.views.parts.SectionHead
import org.sonorahq.sonora.views.parts.SubPage
import org.sonorahq.sonora.views.parts.TrackRow
import org.sonorahq.sonora.views.parts.load
import org.sonorahq.sonora.views.parts.placed
import org.sonorahq.sonora.views.parts.rests
import org.sonorahq.sonora.views.parts.searchAction

/** One play with its place among those of the shown account. */
private class Play(val id: String, val index: Int, val track: Track, val at: Long?)

/** The plays as the page lists them, under the day each was made on. Worked out once for every time they are read. */
private class History(log: PlayLog, slug: String, resources: Resources) {
    /** The songs a tap plays. With a Sonora account the list also has those of other accounts. */
    val tracks = log.plays.map { it.track }.filter { it.provider == slug }
    val isEmpty = log.plays.isEmpty()
    val days: List<Pair<String, List<Play>>>

    init {
        val today = LocalDate.now()
        var index = 0
        val plays = log.plays.placed { "${it.at ?: 0}/${it.track.provider}/${it.track.id}" }.map { (id, play) ->
            Play(id, if (play.track.provider == slug) index++ else 0, play.track, play.at)
        }
        days = plays.groupBy { day(it.at, today, resources) }.toList()
    }

    /** The heading a play stands under. */
    private fun day(at: Long?, today: LocalDate, resources: Resources): String {
        if (at == null) return resources.getString(R.string.shelf_earlier)
        val date = Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault()).toLocalDate()
        val locale = resources.configuration.locales[0]
        val days = ChronoUnit.DAYS.between(date, today)
        return when {
            days <= 0 -> resources.getString(R.string.today)
            days == 1L -> resources.getString(R.string.yesterday)
            days < 7 -> date.written("EEEE", locale)
            date.year == today.year && date.month == today.month -> resources.getString(R.string.this_month)
            else -> date.month(locale)
        }
    }
}

/** Every play the account made, or with a Sonora account every play of the listener, newest first and under the day it was made on. */
@Composable
fun RecentsPage() {
    val app = LocalApp.current
    val card = LocalCard.current
    val scope = rememberCoroutineScope()
    val resources = LocalContext.current.resources
    val last = remember { app.lastShown.value<History>("recents", app.session) }
    var load by remember { mutableStateOf(if (last == null) Load.Loading else Load.Loaded(last)) }

    /** The session whose plays are on the page. */
    var shown by remember { mutableStateOf(if (last == null) "" else app.session) }

    /** Whether the page was in sight already when the song changed. */
    var watching by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var clears by remember { mutableStateOf(false) }

    suspend fun sorted(slug: String, log: PlayLog) = withContext(Dispatchers.Default) { History(log, slug, resources) }

    suspend fun read() {
        val slug = app.active?.slug ?: return
        val session = app.session
        val answer = loading { sorted(slug, app.core.keptRecents(slug)) }
        card.rests()
        if (session != app.session || answer is Load.Failed && load is Load.Loaded) return
        load = answer
        if (answer is Load.Loaded) {
            app.lastShown.keep(answer.value, "recents", session)
            shown = session
        }
    }

    LaunchedEffect(app.session, attempt) {
        if (shown == app.session) return@LaunchedEffect
        load = Load.Loading
        read()
    }
    LaunchedEffect(app.library.forgotten, app.own.plays) { if (load is Load.Loaded) read() }
    // A song joins the list a moment after it sounds. The page catches up when it is looked at.
    val seen = !LocalUnseen.current
    var heard by remember { mutableStateOf<String?>(null) }
    val sounding = app.player.track?.key.takeIf { app.player.isPlaying }
    LaunchedEffect(sounding) { if (sounding != null) heard = sounding }
    LaunchedEffect(seen, heard) {
        val settled = watching
        watching = seen
        if (!seen || load !is Load.Loaded) return@LaunchedEffect
        if (settled) delay(1_500)
        read()
    }
    OnReturn(load) { attempt += 1 }

    SubPage(
        stringResource(R.string.nav_history),
        tool = {
            if (load.loaded?.isEmpty == false) {
                var menu by remember { mutableStateOf(false) }
                Box {
                    RoundButton(R.drawable.ic_ellipsis_vertical, stringResource(R.string.common_more)) { menu = true }
                    ActionMenu(menu, { menu = false }) {
                        Action(R.drawable.ic_trash_2, stringResource(R.string.history_clear), danger = true) { clears = true }
                    }
                }
            }
        },
    ) {
        load(
            load, retry = { attempt += 1 },
            waiting = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    GhostHead(66.dp)
                    GhostRows()
                }
            },
        ) { history ->
            if (history.isEmpty) {
                item {
                    Notice(
                        R.drawable.ic_rotate_ccw_clock, stringResource(R.string.history_empty), Modifier.padding(top = NoticeDrop),
                        action = searchAction(),
                    )
                }
            }
            history.days.forEachIndexed { index, (day, plays) ->
                item(key = "day-$day") { SectionHead(day, Modifier.animateItem().padding(top = if (index == 0) 0.dp else 24.dp, bottom = 7.dp)) }
                items(plays, key = { it.id }) { play ->
                    val forget = play.at?.let { at ->
                        {
                            scope.launch {
                                val done = attempt { app.core.removePlay(play.track.provider, play.track.id, at) }
                                if (done == null) app.say(Words(R.string.toast_history_remove_failed))
                                app.widgets.readRecents()
                                read()
                            }
                            Unit
                        }
                    }
                    TrackRow(
                        play.track, history.tracks, play.index, Modifier.animateItem(), origin = recentsOrigin(stringResource(R.string.nav_history)),
                        forget = forget, aside = app.foreign(play.track),
                    )
                }
            }
        }
    }
    if (clears) {
        val detail = if (app.own.account != null) R.string.history_clear_confirm_account else R.string.history_clear_confirm
        Question(stringResource(R.string.history_clear_title), stringResource(detail), stringResource(R.string.common_clear), { clears = false }) {
            scope.launch {
                val slug = app.active?.slug ?: return@launch
                if (attempt { app.core.clearHistory(slug) } == null) app.say(Words(R.string.toast_history_clear_failed))
                app.widgets.readRecents()
                read()
            }
        }
    }
}
