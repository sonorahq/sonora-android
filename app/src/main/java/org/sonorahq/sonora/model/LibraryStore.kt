package org.sonorahq.sonora.model

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlin.random.Random
import kotlin.random.nextULong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.sonorahq.sonora.core.Arrangement
import org.sonorahq.sonora.core.LibraryListener
import org.sonorahq.sonora.core.Sieve
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.SortChoice
import org.sonorahq.sonora.core.SortField
import org.sonorahq.sonora.core.Sorting
import org.sonorahq.sonora.core.Span

/**
 * Tells the pages when the library of an account changed. The lists themselves stay in the core, and a
 * page asks for the one it shows.
 */
class LibraryStore(private val core: Sonora, private val scope: CoroutineScope) {
    /** Goes up with every change of an account's library, at most about three times a second while a long one is read. */
    val revisions = mutableStateMapOf<String, Int>()

    /** Hears of every change, and whether the whole library was read again. */
    var onChange: (String, Boolean) -> Unit = { _, _ -> }
    private val pending = mutableSetOf<String>()

    init {
        core.watchLibrary(object : LibraryListener {
            override fun changed(provider: String) {
                scope.launch { heard(provider) }
            }
        })
    }

    private suspend fun heard(slug: String) {
        if (!pending.add(slug)) return
        delay(300)
        pending.remove(slug)
        revisions[slug] = (revisions[slug] ?: 0) + 1
        onChange(slug, false)
    }

    /**
     * Fills the library of an account and returns once the service has answered. What the last launch
     * kept is there long before that.
     */
    suspend fun open(slug: String, refresh: Boolean = false) {
        attempt { core.openLibrary(slug, refresh) }
        if (refresh) onChange(slug, true)
    }
}

/** Keeps every row. */
val OpenSieve = Sieve(duration = null, years = null, tracks = null, hideExplicit = false, favorites = false, byYou = false)

/** Whether rows arranged this way are in the order of [other] too. A random order is another one every time. */
fun Arrangement.standsFor(other: Arrangement): Boolean =
    sorting == other.sorting && sieve == other.sieve && sorting?.field != SortField.RANDOM

/** Every row of a list, in the order it has before anybody touches it. */
val LibraryShelf.whole: Arrangement get() = Arrangement(standard, OpenSieve, 0u)

/**
 * How the listener wants one list sorted and filtered, kept between launches under a key. [standard] is
 * the order of a list nobody has touched yet. A list that is opened with filters of its own, [visit], has
 * them until it is opened again, so only its order is kept.
 */
class Arranging(
    private val kept: SharedPreferences,
    key: String,
    private val standard: Sorting? = null,
    private val visit: Sieve? = null,
) {
    private val key = "arranged-$key"
    private var seed = Random.nextULong()
    var sorting by mutableStateOf(standard)
        private set
    var sieve by mutableStateOf(visit ?: OpenSieve)
        private set

    init {
        read()?.let { json ->
            sorting = json.sorting
            if (visit == null) sieve = Sieve(
                duration = json.span("duration"),
                years = json.span("years"),
                tracks = json.span("tracks"),
                hideExplicit = json.optBoolean("hideExplicit"),
                favorites = json.optBoolean("favorites"),
                byYou = json.optBoolean("byYou"),
            )
        }
    }

    private fun read(): JSONObject? = kept.getString(key, null)?.let(::JSONObject)

    /** Starts another visit with the filters it brings, and with the order as it was last chosen, which may have been in another list under the same key. */
    fun revisit() {
        val json = read()
        sorting = if (json == null) standard else json.sorting
        sieve = visit ?: return
    }

    val wanted: Arrangement get() = Arrangement(sorting, sieve, seed)

    /** Goes one step on with an order: first its own direction, then the other, then off. */
    fun pick(choice: SortChoice) {
        val now = sorting
        sorting = when {
            now?.field != choice.field -> {
                if (choice.field == SortField.RANDOM) seed = Random.nextULong()
                Sorting(choice.field, choice.descendsFirst)
            }
            choice.directed && now.descending == choice.descendsFirst -> Sorting(choice.field, !choice.descendsFirst)
            else -> null
        }
        store()
    }

    fun filter(next: Sieve) {
        sieve = next
        store()
    }

    private fun store() {
        val sieve = if (visit == null) sieve else OpenSieve
        if (sorting == standard && sieve == OpenSieve) return kept.edit { remove(key) }
        val json = JSONObject()
            .put("field", sorting?.field?.name)
            .put("descending", sorting?.descending == true)
            .put("duration", sieve.duration?.ends)
            .put("years", sieve.years?.ends)
            .put("tracks", sieve.tracks?.ends)
            .put("hideExplicit", sieve.hideExplicit)
            .put("favorites", sieve.favorites)
            .put("byYou", sieve.byYou)
        kept.edit { putString(key, json.toString()) }
    }
}

private val JSONObject.sorting: Sorting?
    get() = SortField.entries.firstOrNull { it.name == optString("field") }?.let { Sorting(it, optBoolean("descending")) }

private val Span.ends: JSONArray get() = JSONArray(listOf(low, high))

private fun JSONObject.span(name: String): Span? =
    optJSONArray(name)?.takeIf { it.length() == 2 }?.let { Span(it.getDouble(0), it.getDouble(1)) }
