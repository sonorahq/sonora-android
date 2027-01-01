package org.sonorahq.sonora.model

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.CommentSheet
import org.sonorahq.sonora.core.CommentThread
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.SongComment
import org.sonorahq.sonora.core.SongComments
import org.sonorahq.sonora.core.SongFeatures
import org.sonorahq.sonora.core.TimedComment
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.seconds

/**
 * The comments on one song, as every list of them shows them. The core reads and keeps them, and this mirrors what it
 * has, with what the listener is writing until that is sent. Changes run in [scope], so they outlive the list.
 */
class Discussion private constructor(val track: Track, private val core: Sonora, private val comments: SongComments, private val scope: CoroutineScope) {
    /** What the listener has written so far and where in the song it goes. */
    data class Draft(
        val text: String = "",
        /** The moment of the song it was begun at, in seconds. Null until the field takes the keyboard. */
        val moment: Double? = null,
        /** The comment it answers, whose moment it takes. */
        val answers: SongComment? = null,
        /** The moment it had before it became an answer. */
        val own: Double? = null,
    )

    val features: SongFeatures = core.songFeatures(track.provider, track.id)
    var sheet by mutableStateOf<CommentSheet>(comments.sheet())
        private set

    /** The comments left at a moment of the song, in the song's order. */
    var timed by mutableStateOf<List<TimedComment>>(comments.timed())
        private set
    var failure by mutableStateOf<Load.Failed?>(null)
        private set
    var draft by mutableStateOf(Draft())

    /** Whether the draft is on its way. */
    var posting by mutableStateOf(false)
        private set

    /** What went wrong with the last thing the listener did, until the next one. */
    var trouble by mutableStateOf<Int?>(null)

    /** Set to have the field on screen take the keyboard, which clears it again. */
    var asksForKeyboard by mutableStateOf(false)

    /** Whether a field for a comment is on screen, which says what went wrong by itself. */
    var composing by mutableStateOf(false)

    /** The comment a list on screen is to scroll to, which clears it again. */
    var sought by mutableStateOf<String?>(null)

    /** The comments that show their replies, and those whose replies are being read. */
    private var unfolded by mutableStateOf(emptySet<String>())
    private var unfolding by mutableStateOf(emptySet<String>())

    /** Likes on their way, which show before the service has answered. */
    private val wanted = mutableStateMapOf<String, Boolean>()
    private var reading = false
    private var readTimed = false

    /** When the comments were read from their start. What the core kept from before is of an age nobody knows. */
    private var readAt: Long? = if (sheet.read) Long.MIN_VALUE / 2 else null

    /** Whether the comments can be shown, be it only to say that there are none. */
    val ready: Boolean get() = sheet.read

    /** Whether the listener may write here. */
    val writable: Boolean get() = features.commentWriting && !sheet.closed

    /** Whether there is a place under the comments for a field, or for the word that nobody can write. */
    val footed: Boolean get() = writable || sheet.closed && sheet.threads.isNotEmpty()

    /** Whether something is written that a change of song would lose. */
    val drafted: Boolean get() = draft.text.isNotBlank()

    private fun take() {
        sheet = comments.sheet()
        timed = comments.timed()
    }

    /**
     * Reads the first comments, or reads them again behind the ones on show when those are some minutes old. The count
     * and whether comments are closed come with the notes of the song, which are asked for beside them where nobody has yet.
     */
    suspend fun need() {
        if (reading) return
        coroutineScope {
            if (sheet.count == null) {
                launch {
                    attempt { core.songNotes(track.provider, track.id) }
                    take()
                }
            }
            if (sheet.read) refresh() else more()
        }
    }

    private suspend fun refresh() {
        val since = readAt ?: return
        if (SystemClock.elapsedRealtime() - since < LASTS) return
        reading = true
        try {
            attempt { comments.reload() } ?: return
            readAt = SystemClock.elapsedRealtime()
            readTimed = false
            take()
        } finally {
            reading = false
        }
        needTimed()
    }

    /** Reads the first comments again after they did not come, or the next ones. */
    suspend fun more() {
        if (reading || sheet.read && !sheet.more) return
        reading = true
        val first = !sheet.read
        try {
            failure = null
            val answer = loading { comments.more() }
            if (first && answer is Load.Failed) failure = answer
            take()
            if (first && sheet.read) readAt = SystemClock.elapsedRealtime()
        } finally {
            reading = false
        }
    }

    /**
     * Reads on until the comment [id] is in and has the thread it is in show it. Answers the comment a list is to go to,
     * or null where the comments end without it.
     */
    suspend fun find(id: String): String? {
        var pages = 0
        while (pages < REACH) {
            val thread = sheet.threads.firstOrNull { thread -> thread.comment.id == id || thread.replies.any { it.id == id } }
            if (thread != null) {
                if (thread.comment.id != id) unfolded = unfolded + thread.comment.id
                return thread.comment.id
            }
            if (sheet.read && !sheet.more || failure != null) return null
            // Another list may be reading them already.
            if (reading) {
                delay(100)
            } else {
                pages += 1
                more()
            }
        }
        return null
    }

    /** Reads the comments that are pinned along the song, once, for whatever shows them as it plays. */
    suspend fun needTimed() {
        if (readTimed) return
        readTimed = true
        if (attempt { comments.readTimed() } == null) readTimed = false
        take()
    }

    fun shows(thread: CommentThread): Boolean = thread.comment.id in unfolded

    fun unfolds(thread: CommentThread): Boolean = thread.comment.id in unfolding

    /** Shows the replies to a comment or folds them again. Where the service lists them apart they are read first. */
    fun fold(thread: CommentThread) {
        val id = thread.comment.id
        when {
            id in unfolded -> unfolded = unfolded - id
            thread.replies.isNotEmpty() || !thread.moreReplies -> unfolded = unfolded + id
            else -> readReplies(thread) { unfolded = unfolded + id }
        }
    }

    /** Reads the next replies to a comment. */
    fun moreReplies(thread: CommentThread) = readReplies(thread) {}

    private fun readReplies(thread: CommentThread, then: () -> Unit) {
        val id = thread.comment.id
        if (id in unfolding) return
        unfolding = unfolding + id
        scope.launch {
            try {
                trying({
                    comments.moreReplies(id)
                    then()
                }) { trouble = it.reason ?: R.string.comments_failed }
            } finally {
                unfolding = unfolding - id
                take()
            }
        }
    }

    /** The comment that is up while the song plays past [place]. */
    fun passing(place: Double): SongComment? {
        val now = (place.coerceAtLeast(0.0) * 1000).toULong()
        return timed.lastOrNull { (it.shownFromMs ?: ULong.MAX_VALUE) <= now }?.takeIf { (it.shownUntilMs ?: 0u) > now }?.comment
    }

    /** The comment left nearest to [place]. */
    fun nearest(place: Double): SongComment? = timed.minByOrNull { abs(it.atMs.seconds - place) }?.comment

    /** Has the next thing written answer [comment], and asks for the keyboard. */
    fun answer(comment: SongComment) {
        // What is on its way still stands in the field.
        if (posting) return
        draft = draft.copy(moment = comment.atMs?.seconds ?: 0.0, answers = comment, own = if (draft.answers == null) draft.moment else draft.own)
        asksForKeyboard = true
    }

    /** Goes back from an answer to a comment of its own, at the moment it was begun or else at [now]. */
    fun dropAnswer(now: Double) {
        draft = draft.copy(moment = draft.own ?: now, answers = null)
    }

    /** Sends the draft, which stays when that fails. */
    fun send() {
        val sent = draft
        val body = sent.text.trim()
        if (!writable || posting || body.isEmpty()) return
        posting = true
        trouble = null
        scope.launch {
            try {
                trying({
                    val written = comments.post(body, ((sent.moment ?: 0.0) * 1000).toULong(), sent.answers?.id)
                    take()
                    written.parent?.let { unfolded = unfolded + it }
                    sought = written.parent ?: written.id
                    draft = Draft()
                }) { trouble = it.reason ?: R.string.comments_post_failed }
            } finally {
                posting = false
            }
        }
    }

    fun delete(comment: SongComment) {
        trouble = null
        scope.launch {
            trying({
                comments.delete(comment.id)
                if (draft.answers?.id == comment.id) draft = draft.copy(answers = null)
            }) { trouble = it.reason ?: R.string.toast_comment_delete_failed }
            take()
        }
    }

    fun isLiked(comment: SongComment): Boolean = wanted[comment.id] ?: comment.liked

    /** How many like a comment, the listener's own change taken in. */
    fun likes(comment: SongComment): ULong {
        val counted = comment.likes ?: 0u
        return when {
            isLiked(comment) == comment.liked -> counted
            comment.liked -> maxOf(1u, counted) - 1u
            else -> counted + 1u
        }
    }

    /** Likes a comment or takes the like back. It shows at once and goes back when the service refuses. */
    fun toggleLike(comment: SongComment) {
        if (!features.commentLikes || comment.id in wanted) return
        val liked = !comment.liked
        wanted[comment.id] = liked
        trouble = null
        scope.launch {
            trying({ comments.setLiked(comment.id, liked) }) {
                trouble = it.reason ?: if (liked) R.string.comment_like_failed else R.string.comment_unlike_failed
            }
            take()
            wanted.remove(comment.id)
        }
    }

    companion object {
        /** How long comments are good for, in milliseconds, before a list that opens reads them again. */
        private const val LASTS = 5 * 60_000L

        /** How many pages are read at the most to find one comment. */
        private const val REACH = 20

        /** The comments on [track], or null where its service keeps none. */
        fun of(track: Track, core: Sonora, scope: CoroutineScope): Discussion? =
            core.songComments(track.provider, track.id)?.let { Discussion(track, core, it, scope) }
    }
}

/**
 * The comments of the songs opened last, so that a list which opens again has its comments and what was being written
 * from the first frame.
 */
class Discussions(private val core: Sonora, private val scope: CoroutineScope) {
    /** By song, the one asked for last at the end. */
    private val held = LinkedHashMap<String, Discussion>(16, 0.75f, true)

    /** The comments on a song, or null where its service keeps none. */
    fun of(track: Track): Discussion? {
        held[track.key]?.let { return it }
        val made = Discussion.of(track, core, scope) ?: return null
        held[track.key] = made
        if (held.size > MOST) held.entries.firstOrNull { !it.value.drafted && it.value !== made }?.let { held.remove(it.key) }
        return made
    }

    /** Lets go of all of them, for another account. */
    fun clear() = held.clear()

    private companion object {
        const val MOST = 24
    }
}
