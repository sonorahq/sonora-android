package org.sonorahq.sonora.model

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LookoutTest {
    private val fresh = Sight(shares = true, sounds = false, away = false, plays = false, listed = false, elsewhere = false, settled = false)
    private val asked = mutableListOf<Boolean>()

    /** The time of a phone on which every look takes a tenth of a second. */
    private var time = 1_000_000L

    /** A phone that sees what [see] says so many milliseconds after the start. */
    private fun phone(see: (Long) -> Sight): Lookout {
        val start = time
        return Lookout({ asked += it }, { time }) { see(time - start).also { time += 100 } }
    }

    private fun Lookout.found() = runBlocking { find() }

    @Test
    fun aFreshAppAsksAndFindsTheDeviceThatPlays() {
        val phone = phone { if (it < 900) fresh else fresh.copy(away = true, plays = true, listed = true, elsewhere = true) }
        assertEquals(Whereabouts.There, phone.found())
        assertEquals(listOf(true, false), asked)
    }

    @Test
    fun theListMayComeBeforeTheSong() {
        val phone = phone {
            when {
                it < 600 -> fresh
                it < 1_500 -> fresh.copy(listed = true, elsewhere = true, settled = true)
                else -> fresh.copy(listed = true, elsewhere = true, settled = true, away = true, plays = true)
            }
        }
        assertEquals(Whereabouts.There, phone.found())
    }

    @Test
    fun devicesThatPlayNothingLeaveTheMusicHereAtOnce() {
        val start = time
        for (away in listOf(false, true)) {
            assertEquals(Whereabouts.Here, phone { if (it < 500) fresh else fresh.copy(listed = true, away = away, elsewhere = away) }.found())
        }
        assertTrue(time - start < 2_000)
    }

    @Test
    fun anAccountWithoutOtherDevicesIsAskedForAWhile() {
        val start = time
        assertEquals(Whereabouts.Here, phone { fresh.copy(settled = it > 500) }.found())
        assertTrue(time - start in 2_500..3_500)
    }

    @Test
    fun withoutAnAnswerNobodyKnows() {
        assertEquals(Whereabouts.Unknown, phone { fresh }.found())
        assertEquals(listOf(true, false), asked)
    }

    @Test
    fun musicThePhoneCannotShowPlaysElsewhereAllTheSame() {
        assertEquals(Whereabouts.Apart, phone { fresh.copy(listed = true, elsewhere = true, settled = true) }.found())
    }

    @Test
    fun aPhoneThatPlaysOrIsAloneAsksNobody() {
        assertEquals(Whereabouts.Here, phone { fresh.copy(sounds = true) }.found())
        assertEquals(Whereabouts.Here, phone { fresh.copy(shares = false) }.found())
        assertTrue(asked.isEmpty())
    }

    @Test
    fun whatIsKnownHoldsForAMinute() {
        var plays = false
        val phone = phone { fresh.copy(listed = true, settled = true, away = plays, plays = plays, elsewhere = plays) }
        phone.note()
        time += 50_000
        assertEquals(Whereabouts.Here, phone.found())
        assertTrue(asked.isEmpty())
        // The phone slept, and what it knows may be old.
        time += 20_000
        val start = time
        assertEquals(Whereabouts.Here, phone.found())
        assertEquals(listOf(true, false), asked)
        assertTrue(time - start >= 2_500)
        plays = true
        assertEquals(Whereabouts.There, phone.found())
    }
}
