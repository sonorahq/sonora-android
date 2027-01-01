package org.sonorahq.sonora.views.parts

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Choices
import org.sonorahq.sonora.core.Sieve
import org.sonorahq.sonora.core.SortField
import org.sonorahq.sonora.core.Span
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.RowShape
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.clock
import org.sonorahq.sonora.look.tabular
import org.sonorahq.sonora.model.Arranging
import org.sonorahq.sonora.model.OpenSieve
import org.sonorahq.sonora.shell.playingPalette

/** Whether a filter holds rows back. */
val Arranging.filters: Boolean get() = sieve != OpenSieve

private val SortField.title: Int
    @StringRes get() = when (this) {
        SortField.TITLE -> R.string.column_title
        SortField.ARTIST -> R.string.kind_artist
        SortField.ALBUM -> R.string.kind_album
        SortField.GENRE -> R.string.column_genre
        SortField.DATE_ADDED -> R.string.column_date_added
        SortField.DATE_LIKED -> R.string.column_date_liked
        SortField.ADDED_BY -> R.string.column_added_by
        SortField.LENGTH -> R.string.column_length
        SortField.NAME -> R.string.column_name
        SortField.OWNER -> R.string.column_owner
        SortField.YEAR -> R.string.column_year
        SortField.MODIFIED -> R.string.column_modified
        SortField.TRACKS -> R.string.nav_songs
        SortField.RANDOM -> R.string.column_random
    }

/** The button in a page's app bar that sorts and filters its list. It lights up while a filter holds rows back. */
@Composable
fun ArrangeButton(arranging: Arranging, choices: Choices) {
    val palette = playingPalette
    var open by remember { mutableStateOf(false) }
    val lit = arranging.filters
    RoundButton(
        R.drawable.ic_arrow_up_down, stringResource(R.string.sort_and_filter),
        fill = if (lit) palette.accent else Color.Transparent, tint = if (lit) palette.ink else Theme.title,
    ) { open = true }
    if (open) ArrangeSheet(arranging, choices) { open = false }
}

/**
 * The orders and filters of a list in a sheet, which stays open while they are picked. An order that is picked again
 * turns round, and once more it is off.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArrangeSheet(arranging: Arranging, choices: Choices, onClose: () -> Unit) = SheetStack(onClose) {
    val sieve = arranging.sieve
    val ranges = narrowings(choices)
    StackPage(stringResource(R.string.sort_and_filter)) {
        val switches = listOfNotNull(
            Triple(R.string.filter_favorites, sieve.favorites, sieve.copy(favorites = !sieve.favorites)).takeIf { choices.favorites },
            Triple(R.string.filter_owned, sieve.byYou, sieve.copy(byYou = !sieve.byYou)).takeIf { choices.byYou },
            Triple(R.string.filter_hide_explicit, sieve.hideExplicit, sieve.copy(hideExplicit = !sieve.hideExplicit)).takeIf { choices.hideExplicit },
        )
        if (switches.isNotEmpty()) {
            FlowRow(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((title, on, next) in switches) Chip(stringResource(title), on) { arranging.filter(next) }
            }
        }
        for (one in ranges) Range(one, one.get(sieve)) { arranging.filter(one.set(arranging.sieve, it)) }
        if (arranging.filters) TextButton({ arranging.filter(OpenSieve) }, Modifier.align(Alignment.End)) { Text(stringResource(R.string.filter_reset)) }
        Panel(Modifier.padding(top = 8.dp).selectableGroup()) {
            for (choice in choices.sorts) {
                val sorting = arranging.sorting?.takeIf { it.field == choice.field }
                val turns = sorting != null && choice.directed
                val way = if (sorting?.descending == true) R.string.smart_rules_order_desc else R.string.smart_rules_order_asc
                PanelRow(
                    stringResource(choice.field.title), Modifier.clip(RowShape).selectable(sorting != null, role = Role.RadioButton) { arranging.pick(choice) },
                    if (turns) stringResource(way) else "", lead = { RadioButton(sorting != null, null) },
                ) { if (turns) Icon(if (sorting?.descending == true) R.drawable.ic_arrow_down else R.drawable.ic_arrow_up, 24.dp, playingPalette.accent) }
            }
        }
    }
}

/** Material's chip for a filter, with a tick while it is on. */
@Composable
fun Chip(title: String, on: Boolean, toggle: () -> Unit) {
    val palette = playingPalette
    FilterChip(
        on, toggle, { Text(title) },
        leadingIcon = if (on) ({ Icon(R.drawable.ic_check, 18.dp, palette.ink) }) else null,
        shape = CircleShape, border = null,
        colors = FilterChipDefaults.filterChipColors(containerColor = Theme.fill, labelColor = Theme.title, selectedContainerColor = palette.accent, selectedLabelColor = palette.ink),
    )
}

/** An entry of a menu that carries a tick while it is on. */
@Composable
fun Pick(title: String, on: Boolean, closes: Boolean = false, run: () -> Unit) =
    Action(if (on) R.drawable.ic_check else R.drawable.ic_blank, title, closes = closes, run = run)

/** A filter that keeps the rows between two values of the ones the list covers. */
private class Narrowing(
    @StringRes val title: Int,
    val bounds: Span,
    val get: (Sieve) -> Span?,
    val set: (Sieve, Span?) -> Sieve,
    /** How one value reads. */
    val word: (Double) -> String,
)

private fun narrowings(choices: Choices): List<Narrowing> {
    val whole = { value: Double -> value.roundToInt().toString() }
    return listOfNotNull(
        choices.duration?.let { span -> Narrowing(R.string.column_length, span, { it.duration }, { sieve, to -> sieve.copy(duration = to) }, ::clock) },
        choices.years?.let { span -> Narrowing(R.string.column_year, span, { it.years }, { sieve, to -> sieve.copy(years = to) }, whole) },
        choices.tracks?.let { span -> Narrowing(R.string.nav_songs, span, { it.tracks }, { sieve, to -> sieve.copy(tracks = to) }, whole) },
    ).filter { it.bounds.high - it.bounds.low >= 1 }
}

/** One range with two knobs. [set] is called once a finger lifts, since the whole list is sorted anew for it. */
@Composable
private fun Range(one: Narrowing, kept: Span?, set: (Span?) -> Unit) {
    val (low, high) = one.bounds
    fun whole(value: Float) = value.roundToInt().toDouble().coerceIn(low, high)
    var from by remember(kept) { mutableDoubleStateOf((kept?.low ?: low).coerceIn(low, high)) }
    var to by remember(kept) { mutableDoubleStateOf((kept?.high ?: high).coerceIn(from, high)) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(one.title), Modifier.weight(1f), style = Type.titleMedium, color = Theme.title)
            Text("${one.word(from)} – ${one.word(to)}", style = Type.bodyMedium.tabular(), color = Theme.muted)
        }
        RangeSlider(
            from.toFloat()..to.toFloat(),
            onValueChange = { range ->
                from = whole(range.start)
                to = whole(range.endInclusive)
            },
            onValueChangeFinished = { set(Span(from, to).takeIf { it != one.bounds }) },
            valueRange = low.toFloat()..high.toFloat(),
            colors = sliderColours(),
        )
    }
}

