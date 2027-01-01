package org.sonorahq.sonora.views.parts

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.fades
import org.sonorahq.sonora.shell.segment

/** How far down from the top of the screen the picture reaches. */
private val BannerHeight = 230.dp

/**
 * The wide picture an account put at the top of its page. It runs out into the page under it and fades in where it stands,
 * with the page's own colour at its top for the clock to be read on. [offset] is how far the page has scrolled.
 */
@Composable
internal fun Banner(address: String, offset: () -> Float) {
    val picture = rememberCover(address, whole = true)
    val shows by animateFloatAsState(if (picture == null) 0f else 1f, tween(300), label = "banner")
    val ground = Theme.background
    val strength = if (Theme.dark) 0.6f else 0.75f
    // The layer has its size before the picture does, so nothing moves as that comes.
    Box(
        Modifier.fillMaxWidth().height(BannerHeight).graphicsLayer {
            translationY = -offset()
            alpha = if (offset() < size.height) shows * strength else 0f
        }.fades {
            Brush.verticalGradient(*Array(9) { step -> (0.2f + step / 8f * 0.8f) to Color.Black.copy(alpha = 1 - segment(step / 8f, 0f, 1f)) })
        },
    ) {
        if (picture != null) Image(picture.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxWidth().height(110.dp).graphicsLayer { alpha = 0.55f }) { Scrim(110.dp, 0.35f) { 1f } }
    }
}
