package org.sonorahq.sonora.views.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.R
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.shell.BarGeometry
import org.sonorahq.sonora.shell.BarLook
import org.sonorahq.sonora.shell.TabID
import org.sonorahq.sonora.shell.playingPalette

/** The part of a screen a drawing shows, which ends right over the highest bar. */
private val PART = Size(402f, 190f)

/** The ways the bar can be put together, each drawn over its name. */
@Composable
internal fun BarChoices(chosen: BarLook, pick: (BarLook) -> Unit) {
    val view = LocalView.current
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).selectableGroup(), Arrangement.spacedBy(12.dp)) {
        for (look in BarLook.entries) {
            val on = look == chosen
            Column(
                Modifier.weight(1f).clip(Radius.card).selectable(on, role = Role.RadioButton) {
                    Haptic.tick(view)
                    pick(look)
                },
                Arrangement.spacedBy(8.dp),
                Alignment.CenterHorizontally,
            ) {
                BarDrawing(look, Modifier.border(2.dp, if (on) playingPalette.accent else Color.Transparent, Radius.card))
                Text(stringResource(look.title), Modifier.padding(bottom = 8.dp), style = Type.bodyMedium, color = if (on) Theme.title else Theme.muted)
            }
        }
    }
}

/** The end of a page with the open bar on it, made smaller from the bar's own measures. */
@Composable
private fun BarDrawing(look: BarLook, modifier: Modifier) {
    val bar = BarGeometry(PART, 0f, 1f, 0f, look)
    val accent = playingPalette.accent
    val page = Theme.mist.compositeOver(Theme.background)
    val glass = Theme.track.compositeOver(page)
    val dent = Color.Black.copy(alpha = if (Theme.dark) 0.3f else 0.08f)
    Box(modifier.padding(4.dp).fillMaxWidth().aspectRatio(PART.width / PART.height).clip(Radius.thumb).background(page).clearAndSetSemantics {}) {
        Box(
            Modifier
                // It is laid out as large as on the screen and drawn smaller.
                .layout { whole, room ->
                    val placed = whole.measure(Constraints.fixed(PART.width.dp.roundToPx(), PART.height.dp.roundToPx()))
                    layout(room.maxWidth, room.maxHeight) {
                        placed.placeWithLayer(0, 0) {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = room.maxWidth / placed.width.toFloat()
                            scaleY = scaleX
                        }
                    }
                }
                .clipToBounds(),
        ) {
            Piece(bar.main, glass, bar.radius)
            if (look == BarLook.Separate) Piece(bar.drop, glass)
            bar.search?.let { Piece(it, glass) }
            Piece(bar.pill(0f), dent.copy(alpha = dent.alpha * bar.pillLight))
            Piece(Rect(bar.row.topLeft, Size(bar.art, bar.art)), accent, Radius.THUMB)
            val names = Offset(bar.row.left + bar.art + bar.artGap, bar.row.center.y)
            Piece(Rect(names + Offset(0f, -12f), Size(118f, 9f)), Theme.title.copy(alpha = 0.8f))
            Piece(Rect(names + Offset(0f, 4f), Size(76f, 9f)), Theme.title.copy(alpha = 0.4f))
            Mark(R.drawable.ic_heart, Offset(bar.heart, bar.row.center.y), Theme.title)
            Mark(R.drawable.ic_play, Offset(bar.play, bar.row.center.y), Theme.title)
            for (tab in TabID.entries) {
                val at = bar.icon(tab, selected = false).centre
                val tint = if (tab == TabID.Home) accent else Theme.title.copy(alpha = 0.7f)
                Mark(tab.icon, at, tint)
                if (look == BarLook.Separate && tab != TabID.Search) {
                    Piece(Rect(at + Offset(-15f, BarGeometry.CAPTION - 3), Size(30f, 6f)), tint)
                }
            }
        }
    }
}

/** A plain shape at [place], given in dp, whose ends are round without a [radius]. */
@Composable
private fun Piece(place: Rect, color: Color, radius: Float? = null) = Box(
    Modifier.offset(place.left.dp, place.top.dp).requiredSize(place.width.dp, place.height.dp)
        .background(color, radius?.let { RoundedCornerShape(it.dp) } ?: CircleShape),
)

/** An icon with its middle [at] a place, given in dp. */
@Composable
private fun Mark(icon: Int, at: Offset, tint: Color) = Icon(icon, 27.dp, tint, Modifier.offset((at.x - 13.5f).dp, (at.y - 13.5f).dp).size(27.dp))
