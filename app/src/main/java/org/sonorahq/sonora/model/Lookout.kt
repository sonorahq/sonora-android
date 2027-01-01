package org.sonorahq.sonora.model

import kotlinx.coroutines.delay

/** How long the account may take to tell of the other devices, in milliseconds. What is left of the press has to do for the start of the music. */
private const val ANSWERS = 5_000L

/** How long an account that can be reached stays silent before no other device counts as connected, which it does not say. */
private const val QUIET = 2_500L

/** For how long what the phone knew of the other devices while it was in use still holds. */
private const val HOLDS = 60_000L

/** Where the music of the listener plays, as far as this phone can find out. */
enum class Whereabouts {
    /** On this phone or nowhere, so it may start here. */
    Here,

    /** On another device, which the phone steers. */
    There,

    /** On another device, with music of an account the phone does not have. */
    Apart,

    /** The account did not answer in time. */
    Unknown,
}

/** What the phone knows of the devices of the listener's Sonora account at one moment. */
data class Sight(
    /** Whether the phone takes part in Sonora Remote and has a network. Otherwise it is alone. */
    val shares: Boolean,
    /** Whether music plays on the phone itself. */
    val sounds: Boolean,
    /** Whether the player shows another device, and whether that one plays. */
    val away: Boolean,
    val plays: Boolean,
    /** Whether the account lists other devices, and whether one of them has the music. */
    val listed: Boolean,
    val elsewhere: Boolean,
    /** Whether the server of the account answered or refused since the app started. */
    val settled: Boolean,
) {
    /** Whether another device plays what the phone cannot show. */
    val hidden: Boolean get() = elsewhere && !away
}

/**
 * Finds out whether another device of the listener plays. The core hears of them only while the app is in use and for a while
 * after that, so a press on a widget that wakes the app has to ask first. [follow] has the core listen or not, [see] reads
 * what it knows and [clock] tells the milliseconds, also those the phone slept through.
 */
class Lookout(private val follow: (Boolean) -> Unit, private val clock: () -> Long, private val see: () -> Sight) {
    /** When the phone last knew for sure. */
    private var knew: Long? = null

    /** Takes in that the app is or was in use up to now, in which the core hears of every change. */
    fun note() {
        knew = clock()
    }

    suspend fun find(): Whereabouts {
        val before = see()
        if (before.sounds || !before.shares) return Whereabouts.Here
        if (before.plays) return Whereabouts.There
        val known = knew?.let { clock() - it < HOLDS } == true
        return if (known) before.verdict() else ask(before)
    }

    private fun Sight.verdict() = when {
        plays -> Whereabouts.There
        hidden -> Whereabouts.Apart
        else -> Whereabouts.Here
    }

    private suspend fun ask(before: Sight): Whereabouts {
        val start = clock()
        follow(true)
        try {
            while (true) {
                val now = see()
                val waited = clock() - start
                // A list that was there before may be from before the phone slept.
                val told = now.away && !before.away || now.listed && !before.listed
                if (now.plays || !now.hidden && (told || now.settled && waited >= QUIET)) {
                    note()
                    return now.verdict()
                }
                if (waited >= ANSWERS) return if (now.hidden) Whereabouts.Apart else Whereabouts.Unknown
                delay(50)
            }
        } finally {
            follow(false)
        }
    }
}
