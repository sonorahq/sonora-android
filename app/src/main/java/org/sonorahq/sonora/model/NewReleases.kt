package org.sonorahq.sonora.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.sonorahq.sonora.core.ReleaseFeed
import org.sonorahq.sonora.core.ReleaseFilter
import org.sonorahq.sonora.core.ReleaseListener
import org.sonorahq.sonora.core.ReleaseStep
import org.sonorahq.sonora.core.Sonora

/**
 * The new releases of the artists an account follows, for as long as a page shows them. [rests] is waited
 * for before anything changes, so that a page does not fill while it flies in.
 */
class NewReleases(private val core: Sonora, val provider: String, private val scope: CoroutineScope, private val rests: suspend () -> Unit = {}) {
    var feed by mutableStateOf<ReleaseFeed?>(null)
        private set
    var failed by mutableStateOf<Load.Failed?>(null)
        private set
    var kinds by mutableStateOf(listOf(ReleaseFilter.ALBUMS, ReleaseFilter.SINGLES, ReleaseFilter.COMPILATIONS))
        private set
    private var steps by mutableIntStateOf(0)

    /** Whether a step is still under way. */
    val reads: Boolean get() = steps > 0 || feed?.loading == true

    /** Takes what the core read of the feed before, if that is anything to show. */
    fun recall() {
        core.releaseFeed(provider, kinds).takeIf { it.groups.isNotEmpty() }?.let { feed = it }
    }

    suspend fun step(step: ReleaseStep) {
        steps += 1
        failed = null
        val listener = object : ReleaseListener {
            override fun changed() {
                scope.launch {
                    rests()
                    look()
                }
            }
        }
        try {
            failed = loading { core.readReleases(provider, step, listener) } as? Load.Failed
            rests()
        } finally {
            steps -= 1
        }
        look()
    }

    /** Runs a step the listener asked for with a tap. */
    fun ask(step: ReleaseStep) {
        scope.launch { step(step) }
    }

    /** Shows one kind of releases or hides it. */
    fun toggle(filter: ReleaseFilter) {
        val on = filter !in kinds
        kinds = if (on) kinds + filter else kinds - filter
        look()
        // They take a request for every artist, so they are only read once asked for.
        if (on && filter == ReleaseFilter.APPEARS_ON) ask(ReleaseStep.APPEARANCES)
    }

    private fun look() {
        feed = core.releaseFeed(provider, kinds)
    }
}
