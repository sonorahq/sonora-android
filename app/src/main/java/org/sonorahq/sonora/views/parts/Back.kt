package org.sonorahq.sonora.views.parts

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.animate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.GraphicsLayerScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.sonorahq.sonora.look.LocalUnseen
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.PREVIEW
import org.sonorahq.sonora.shell.followed
import org.sonorahq.sonora.shell.mix

/** How much of it is left to see of what goes in its place at the end of the gesture. */
private const val PALE = 0.4f

/**
 * Goes [back] on a page itself before the page is left, with [way] for what goes meanwhile. A page that is kept under
 * another one, another tab or the player has no say.
 */
@Composable
fun PageBack(enabled: Boolean, way: BackWay = remember { BackWay() }, back: () -> Unit) = way.Follow(enabled && !LocalUnseen.current && !LocalApp.current.shell.covering, stays = true, back)

/**
 * How far the system's gesture for going back has come over something that lies on top of the app. That gets smaller
 * with it, and grows again when the finger turns round.
 */
class BackWay {
    /** From 0 to 1, as far as Android moves what it takes itself. */
    var far by mutableFloatStateOf(0f)
        private set

    /** Brings everything back to its size after a finger that turned round. */
    private var growing: Job? = null

    /**
     * Follows the gesture while [enabled] and calls [back] once it is meant. A dialog and a sheet are windows with a
     * way back of their own, so this has to stand inside their content. What [stays] after that gets its size again.
     */
    @Composable
    fun Follow(enabled: Boolean = true, stays: Boolean = false, back: () -> Unit) {
        val scope = rememberCoroutineScope()
        val leave by rememberUpdatedState(back)
        PredictiveBackHandler(enabled) { progress ->
            growing?.cancel()
            try {
                progress.collect { far = followed(it.progress) }
                leave()
                if (stays) growing = scope.launch { rest() }
            } catch (gone: CancellationException) {
                growing = scope.launch { rest() }
                throw gone
            }
        }
    }

    /** Brings everything back to its full size, the way material3 does. */
    suspend fun rest() = animate(far, 0f) { value, _ -> far = value }

    /** Draws something that goes in place, or changes into something else there. */
    fun pale(layer: GraphicsLayerScope) {
        layer.alpha = mix(1f, PALE, far)
    }

    /** Draws what yields to the gesture and gets smaller around its middle. */
    fun shrink(layer: GraphicsLayerScope) = with(layer) {
        val scale = mix(1f, PREVIEW, far)
        scaleX = scale
        scaleY = scale
    }
}
