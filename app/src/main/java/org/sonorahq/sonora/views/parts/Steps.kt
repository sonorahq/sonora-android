package org.sonorahq.sonora.views.parts

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import org.sonorahq.sonora.look.LocalUnseen
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.shell.Calm
import org.sonorahq.sonora.shell.CardScreen
import org.sonorahq.sonora.shell.DIM_DARK
import org.sonorahq.sonora.shell.DIM_LIGHT
import org.sonorahq.sonora.shell.Passage
import org.sonorahq.sonora.shell.Stand
import org.sonorahq.sonora.shell.eachFrame
import org.sonorahq.sonora.shell.followed
import org.sonorahq.sonora.shell.mix
import org.sonorahq.sonora.shell.passing

/** The way back from a page of [Steps] to the one before it, or null on the first. */
val LocalStepBack = compositionLocalOf<(() -> Unit)?> { null }

/**
 * Moves a page inside a sheet over the one before it. It comes and goes as any page does. The gesture for going back
 * only moves it aside, since the sheet around it stays as wide as it is, and brings the one beneath into its place.
 */
private class StepPassage : Passage() {
    override val squeezes = false

    override fun preview(progress: Float, left: Boolean, drop: Float): Stand {
        val way = followed(progress)
        val aside = ASIDE * screen.density
        return Stand(x = aside * way, scale = 1f, underX = -aside * (1 - way), underScale = 1f, dim = screen.dim, light = 1f)
    }
}

/** A page of the pile. What it shows may change while it stays where it is. */
private class Step<T>(page: T) {
    var page by mutableStateOf(page)
    val passage = StepPassage()

    /** Whether it is on its way out, and whether the finger has it. */
    var leaves by mutableStateOf(false)
    var held = false

    /** Whether the page over it took its place, so it goes once that covers it. */
    var replaced by mutableStateOf(false)

    val stays: Boolean get() = !leaves && !replaced
}

/** The pages of [Steps] with those that are still on their way out. */
private class StepPile<T>(pages: List<T>, private val screen: CardScreen, private val same: (T, T) -> Boolean) {
    val steps = mutableStateListOf<Step<T>>()

    /** Goes up when something sets off, for the loop that calls [step]. */
    var runs by mutableIntStateOf(0)
        private set

    /** How tall all of it is drawn, which the page on top fills. */
    var tall = 0

    private val aside = Passage.ASIDE * screen.density

    init {
        pages.forEachIndexed { index, page ->
            steps += Step(page).apply { if (index > 0) passage.put(Stand.Rest.copy(underX = -aside)) }
        }
    }

    val top: Step<T>? get() = steps.lastOrNull(Step<T>::stays)

    /** How far [step] is over the page before it, from 0 to 1. That is how much of the height is its own. */
    fun share(step: Step<T>): Float = (-step.passage.now.underX / aside).coerceIn(0f, 1f)

    /** Brings the pile to [pages] from wherever it is drawn, and tells whether another page is on top now. */
    fun go(pages: List<T>): Boolean {
        val here = steps.filter(Step<T>::stays)
        val kept = here.zip(pages).takeWhile { (step, page) -> same(step.page, page) }
        for ((step, page) in kept) step.page = page
        val gone = here.drop(kept.size)
        val fresh = pages.drop(kept.size)
        if (gone.isEmpty() && fresh.isEmpty()) return false
        for (step in gone) {
            if (fresh.isNotEmpty()) {
                step.replaced = true
                continue
            }
            step.leaves = true
            if (step.held) step.passage.commit() else step.passage.close(screen, step.passage.whole)
            step.held = false
        }
        for (page in fresh) {
            val back = steps.lastOrNull { it.leaves && same(it.page, page) }
            val step = back ?: Step(page).also {
                it.passage.enter(screen)
                steps += it
            }
            step.leaves = false
            step.page = page
            step.passage.open(screen)
        }
        runs += 1
        return true
    }

    /** Hands the page on top to the gesture. */
    fun grab() {
        val step = top ?: return
        step.held = true
        step.passage.grab(screen, step.passage.whole)
        runs += 1
    }

    fun follow(progress: Float, left: Boolean) {
        top?.takeIf { it.held }?.passage?.follow(progress, left, 0f)
    }

    /** Lets the page go that the gesture does not take away after all. */
    fun release() {
        val step = steps.lastOrNull { it.held } ?: return
        step.held = false
        step.passage.open(screen)
        runs += 1
    }

    /** Moves everything on by [time] seconds and tells whether any of it has further to go. */
    fun step(time: Float): Boolean {
        for (step in steps) step.passage.step(time)
        val rests = steps.indexOfLast { it.stays && it.passage.whole }
        steps.removeAll(steps.filterIndexed { index, step -> step.leaves && step.passage.done || step.replaced && index < rests })
        return steps.any { it.held || !it.passage.done }
    }
}

/**
 * The [pages] of a sheet, of which the last one shows, and the ways between them. A page comes over the one before it
 * and goes again as pages of the app do, the system's gesture shows the way [back] as far as the finger has come, and the
 * height goes along. Each can be cut short by the next. Two pages that are the [same] change in place.
 */
@Composable
fun <T> Steps(pages: List<T>, back: () -> Unit, modifier: Modifier = Modifier, same: (T, T) -> Boolean = { one, other -> one == other }, page: @Composable (T) -> Unit) {
    val density = LocalDensity.current.density
    val dim = if (Theme.dark) DIM_DARK else DIM_LIGHT
    val focus = LocalFocusManager.current
    val pile = remember { StepPile(pages, CardScreen(density = density, dim = dim), same) }
    val unseen = LocalUnseen.current
    val ground = Theme.surface
    val out = LocalStepBack.current
    LaunchedEffect(pages) { if (pile.go(pages)) focus.clearFocus() }
    LaunchedEffect(pile.runs) { eachFrame(pile::step) }
    PredictiveBackHandler(pages.size > 1 && !unseen) { progress ->
        try {
            var held = false
            progress.collect { event ->
                if (!held && !Calm.on) pile.grab()
                held = true
                pile.follow(event.progress, left = true)
            }
            back()
        } catch (gone: CancellationException) {
            pile.release()
            throw gone
        }
    }
    // A moving mouse can have the pages measured after one leaves the pile and before they are composed again. The layout
    // therefore uses the list they were composed from.
    val shown = pile.steps.toList()
    Layout(
        {
            shown.forEachIndexed { index, step ->
                key(step) {
                    Box(
                        Modifier.graphicsLayer {
                            val now = step.passage.now
                            translationX = now.x + (shown.getOrNull(index + 1)?.passage?.now?.underX ?: 0f)
                            alpha = now.light
                        }.drawWithContent {
                            val over = Size(size.width, max(size.height, pile.tall.toFloat()))
                            if (index > 0) {
                                val fill = step.passage.now.fill
                                drawRect(ground, Offset(-fill, 0f), over.copy(width = over.width + fill))
                            }
                            drawContent()
                            val dark = shown.getOrNull(index + 1)?.passage?.now?.dim ?: 0f
                            if (dark > 0) drawRect(Color.Black.copy(alpha = dark.coerceAtMost(1f)), size = over)
                        }.passing { step.leaves },
                    ) {
                        CompositionLocalProvider(LocalUnseen provides (unseen || step != pile.top), LocalStepBack provides (if (index > 0) back else out)) { page(step.page) }
                    }
                }
            }
        },
        modifier.fillMaxWidth(),
    ) { views, room ->
        val placed = views.map { it.measure(room.copy(minWidth = room.maxWidth, minHeight = 0)) }
        val height = placed.foldIndexed(0f) { index, all, one -> if (index == 0) one.height.toFloat() else mix(all, one.height.toFloat(), pile.share(shown[index])) }.roundToInt()
        pile.tall = height
        layout(room.maxWidth, height) {
            // Whatever lies wholly under another page is not drawn, touched or read out.
            val first = shown.indexOfLast { it.passage.whole && !it.leaves }
            placed.forEachIndexed { index, one -> if (index >= first) one.place(0, 0) }
        }
    }
}
