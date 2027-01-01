package org.sonorahq.sonora.views.parts

import android.util.Size
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.core.BrowsePage
import org.sonorahq.sonora.core.Genre
import org.sonorahq.sonora.look.Colours
import org.sonorahq.sonora.look.GenreGround
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.shell.LocalApp

/** The height of a [GenreTile]. */
val GenreHeight = 104.dp

/** A tile that opens a genre, with its name at the foot of the [GenreGround] that is its own. */
@Composable
fun GenreTile(genre: Genre, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val route = Route.Browse(genre.provider, BrowsePage.Genre(genre.id, genre.name), genre.name)
    val density = LocalDensity.current.density
    BoxWithConstraints(modifier.fillMaxWidth().height(GenreHeight).pressable(shape = Radius.card) { app.shell.go(route) }) {
        val size = Size(constraints.maxWidth, constraints.maxHeight)
        var ground by remember(genre, size) { mutableStateOf(GenreGround.ready(genre, size)) }
        val light = remember(genre, size) { Animatable(if (ground == null) 0f else 1f) }
        LaunchedEffect(genre, size) {
            if (ground != null) return@LaunchedEffect
            do {
                val picture = app.images.image(genre.cover)
                ground = withContext(Dispatchers.Default) { GenreGround.draw(genre, picture, size, density) }
                light.animateTo(1f, tween(250))
                // One whose picture did not load has a light until the network is back.
                if (genre.cover != null && picture == null) app.images.hopeful.first() else return@LaunchedEffect
            } while (true)
        }
        // A tile that waits for its picture stands there plain. A light takes no time, so such a tile comes in with it.
        val waits = if (genre.cover != null) 1f else 0f
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = max(waits, light.value) }.background(Theme.surface)) {
            ground?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer { alpha = light.value }, contentScale = ContentScale.FillBounds) }
            // Its ground is a dark picture on a light page too.
            val ink = Colours.Dark.title.takeIf { ground != null } ?: Theme.title
            Text(genre.name, Modifier.align(Alignment.BottomStart).padding(horizontal = 14.dp, vertical = 11.dp), style = Type.titleSmall, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
