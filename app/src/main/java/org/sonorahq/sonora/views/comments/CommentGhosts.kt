package org.sonorahq.sonora.views.comments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.look.GhostLine
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type

/** The widths of the name and the words of a few comments, which repeat after that. */
private val Widths = listOf(92.dp to 230.dp, 64.dp to 150.dp, 80.dp to 260.dp, 108.dp to 190.dp, 72.dp to 240.dp)

/** Comments that are not here yet, as a [CommentRow] lays them out. */
@Composable
fun GhostComments(count: Int = 3, gutter: Dp = Theme.gutter) {
    Column(Modifier.padding(horizontal = gutter)) {
        repeat(count) { index ->
            val (name, words) = Widths[index % Widths.size]
            Row(Modifier.padding(vertical = RowGap / 2), Arrangement.spacedBy(FaceGap)) {
                Box(Modifier.size(FaceSize).background(Theme.mist, CircleShape))
                Column {
                    GhostLine(Type.titleSmall, name)
                    GhostLine(Type.bodyMedium, words)
                    GhostLine(Type.bodySmall, 90.dp, Modifier.padding(vertical = 10.dp))
                }
            }
        }
    }
}

/** Lines of running text that end somewhere in the last one. */
@Composable
fun GhostText(lines: Int = 3) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Theme.gutter)) {
        repeat(lines) { index -> GhostLine(Type.bodyMedium, if (index == lines - 1) 190.dp else 320.dp) }
    }
}
