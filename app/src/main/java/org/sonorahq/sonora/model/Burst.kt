package org.sonorahq.sonora.model

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Makes one run of [work] out of a burst of calls. Each call ends the run before it and waits [pause] milliseconds for the
 * next one, so the last call always has a whole run of its own and two runs never overlap. Call it from one thread.
 */
class Burst(private val scope: CoroutineScope, private val pause: Long, private val work: suspend () -> Unit) {
    private var job: Job? = null

    fun ask() {
        val before = job
        job = scope.launch {
            // What a run does not let itself be stopped in has to end before the next one begins.
            withContext(NonCancellable) { before?.cancelAndJoin() }
            delay(pause)
            work()
        }
    }

    /** Returns once nothing that was asked for is left to do. */
    suspend fun settle() {
        while (true) {
            val running = job?.takeIf(Job::isActive) ?: return
            running.join()
        }
    }

    fun stop() {
        job?.cancel()
    }
}
