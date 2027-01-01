package org.sonorahq.sonora.model

import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BurstTest {
    /** Runs [test] on one thread, as the app does on its main one. */
    private fun alone(test: suspend (CoroutineScope) -> Unit) = Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { thread ->
        runBlocking { withContext(thread) { test(CoroutineScope(thread)) } }
    }

    @Test
    fun manyCallsAreOneRun() = alone { scope ->
        var runs = 0
        val burst = Burst(scope, 40) { runs += 1 }
        repeat(10) { burst.ask() }
        burst.settle()
        assertEquals(1, runs)
    }

    @Test
    fun tenSkipsInTwoSecondsEndOnTheLast() = alone { scope ->
        var song = 0
        val shown = mutableListOf<Int>()
        var inside = 0
        var most = 0
        val burst = Burst(scope, 80) {
            val drawn = song
            // A cover on its way, which the next skip makes pointless.
            delay(150)
            withContext(NonCancellable) {
                inside += 1
                most = maxOf(most, inside)
                delay(60)
                shown += drawn
                inside -= 1
            }
        }
        repeat(10) {
            song += 1
            burst.ask()
            delay(200)
        }
        burst.settle()
        assertEquals(10, shown.last())
        assertEquals(shown.sorted(), shown)
        assertEquals(1, most)
        assertTrue("drew ${shown.size} times", shown.size <= 10)
    }

    @Test
    fun aRunThatCannotBeStoppedEndsBeforeTheNext() = alone { scope ->
        val log = mutableListOf<String>()
        var turn = 0
        val burst = Burst(scope, 10) {
            val mine = ++turn
            withContext(NonCancellable) {
                log += "in $mine"
                delay(100)
                log += "out $mine"
            }
        }
        burst.ask()
        delay(50)
        repeat(3) {
            burst.ask()
            delay(5)
        }
        burst.settle()
        assertEquals(listOf("in 1", "out 1", "in 2", "out 2"), log)
    }
}
