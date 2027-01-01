package org.sonorahq.sonora.model

/**
 * What pages had on them when they were last open: the head of an album, a playlist or an artist, an account, and the
 * whole list of the library, its folders and the recents. A page that is opened again has that from its first frame and reads on
 * behind it. One entry a page for the pages opened last, and only for the session that read it.
 */
class LastShown {
    @PublishedApi
    internal val held = object : LinkedHashMap<String, Pair<String, Any>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, Any>>?): Boolean = size > MOST
    }

    inline fun <reified T> value(page: String, session: String): T? = held[page]?.takeIf { it.first == session }?.second as? T

    fun keep(value: Any, page: String, session: String) {
        held[page] = session to value
    }

    fun clear() = held.clear()

    private companion object {
        const val MOST = 40
    }
}
