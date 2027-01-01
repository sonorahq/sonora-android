package org.sonorahq.sonora.views.parts

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import org.sonorahq.sonora.R
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.PlayingMark
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.LocalCard
import org.sonorahq.sonora.shell.LocalEaves
import org.sonorahq.sonora.shell.LocalSource
import org.sonorahq.sonora.shell.LocalStack

/**
 * The picture at [address] once it is here, or the one of [stand] until then. It is tried again when the network is back.
 * One that is larger than any on a page has to ask for the [whole] of it.
 */
@Composable
fun rememberCover(address: String?, stand: String? = null, whole: Boolean = false): Bitmap? {
    val images = LocalApp.current.images
    var loaded by remember(address) { mutableStateOf(images.ready(address, whole)) }
    var attempt by remember(address) { mutableIntStateOf(0) }
    LaunchedEffect(address, attempt) {
        if (loaded == null) loaded = images.image(address, whole)
        if (loaded == null && address != null) images.hopeful.collect { attempt += 1 }
    }
    return loaded ?: images.ready(address) ?: images.ready(stand)
}

/**
 * A square cover that fills whatever width it is given. Shows a quiet placeholder until the picture
 * loads, and for a row that has none. A smaller copy at [stand] shows until the one at [address] is here.
 */
@Composable
fun Cover(
    address: String?,
    modifier: Modifier = Modifier,
    stand: String? = null,
    shape: Shape = Radius.thumb,
    @DrawableRes icon: Int = R.drawable.ic_music,
    /** For a cover that is larger than any on a page. */
    whole: Boolean = false,
    /** Off where the cover is no picture of its own, or where the line has to follow its size. */
    outlined: Boolean = true,
) {
    val picture = rememberCover(address, stand, whole)
    var last by remember { mutableStateOf(picture) }
    val light = remember(picture) { Animatable(if (picture === last) 1f else 0f) }
    LaunchedEffect(picture) {
        if (picture != null) light.animateTo(1f, tween(250))
        last = picture
    }
    Box(
        modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(Theme.surface)
            .then(if (outlined) Modifier.border(Theme.rim, Theme.outline, shape) else Modifier),
    ) {
        // The new picture fades in over the last one, which stays whole beneath. Two half clear ones would let the dark ground through.
        val beneath = last.takeIf { picture != null }
        if (beneath != null) Picture(beneath) else Blank(icon)
        if (picture != null && picture !== beneath) Picture(picture, Modifier.graphicsLayer { alpha = light.value })
    }
}

@Composable
private fun Picture(picture: Bitmap, modifier: Modifier = Modifier) =
    Image(picture.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.fillMaxSize())

/** What a cover shows without a picture. */
@Composable
private fun Blank(@DrawableRes icon: Int) = BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    Icon(icon, min(40.dp, maxWidth * 0.36f), Theme.tone.copy(alpha = 0.22f))
}

/** Marks a cover as the place a page grows out of when the link around it is tapped. */
fun Modifier.zoomSource(radius: Float, round: Boolean = false): Modifier = composed {
    val source = LocalSource.current ?: return@composed Modifier
    val stack = LocalStack.current
    val card = LocalCard.current
    val eaves = LocalEaves.current
    val density = LocalDensity.current.density
    DisposableEffect(source, stack) {
        source.radius = radius * density
        source.round = round
        source.page = card
        source.eaves = eaves
        stack?.know(source)
        onDispose {
            source.place = null
            stack?.forget(source)
        }
    }
    onGloballyPositioned { source.place = it }.graphicsLayer { alpha = if (source.lifted) 0f else 1f }
}

/** Dims a small cover under the mark of what plays. */
@Composable
fun PlayingVeil(current: Boolean, round: Boolean = false, content: @Composable () -> Unit) {
    Box {
        content()
        if (current) {
            val player = LocalApp.current.player
            Box(
                Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.52f), if (round) CircleShape else Radius.thumb),
                contentAlignment = Alignment.Center,
            ) {
                PlayingMark(player.isPlaying)
            }
        }
    }
}
