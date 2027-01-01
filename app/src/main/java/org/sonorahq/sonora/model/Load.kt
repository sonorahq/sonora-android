package org.sonorahq.sonora.model

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.CoreException
import org.sonorahq.sonora.core.PlaylistException
import org.sonorahq.sonora.core.SignInProblem

/** Words of the app that are looked up when they are shown. */
class Words private constructor(private val with: Array<out Any>, private val id: Int, private val count: Int?) {
    constructor(@StringRes id: Int, vararg with: Any) : this(with, id, null)

    fun read(resources: Resources): String =
        if (count == null) resources.getString(id, *with) else resources.getQuantityString(id, count, *with)

    companion object {
        /** Words about [count] things, in the form the language has for so many. */
        fun counted(@PluralsRes id: Int, count: Int) = Words(arrayOf(count), id, count)
    }
}

/** How far a page is with its data. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>

    data class Loaded<T>(val value: T) : Load<T>

    /** With the reason in words, where there is one worth showing. */
    data class Failed(@StringRes val reason: Int?) : Load<Nothing> {
        /** Whether it failed for want of a network. */
        val offline: Boolean get() = reason == R.string.trouble_offline
    }

    val loaded: T? get() = (this as? Loaded)?.value
}

/** What [call] answers, or what [failed] makes of the reason it does not. A cancelled one is still cancelled. */
inline fun <T> trying(call: () -> T, failed: (Exception) -> T): T = try {
    call()
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    failed(error)
}

/**
 * The answer of a call to the core, or null when it failed. The call runs off the main thread, since the
 * bindings read a long list one string after another.
 */
suspend fun <T> attempt(call: suspend () -> T): T? = trying({ withContext(Dispatchers.Default) { call() } }) { null }

/** The answer of a call to the core as a page shows it. The call runs off the main thread too. */
suspend fun <T> loading(call: suspend () -> T): Load<T> =
    trying<Load<T>>({ Load.Loaded(withContext(Dispatchers.Default) { call() }) }) { Load.Failed(it.reason) }

/** Why a call did not go through, or null when only the log knows more. */
val Throwable.reason: Int?
    @StringRes get() = when (this) {
        is CoreException.NotSignedIn -> R.string.error_not_signed_in
        is CoreException.Offline -> R.string.trouble_offline
        is CoreException.Busy -> R.string.trouble_busy
        is CoreException.Blocked -> R.string.trouble_blocked
        is CoreException.SignIn -> problem.words
        else -> null
    }

/** Why a sign-in did not go through. */
val Throwable.friendly: Int @StringRes get() = reason ?: R.string.login_failed_title

val SignInProblem.words: Int
    @StringRes get() = when (this) {
        SignInProblem.PREMIUM -> R.string.sign_in_premium
        SignInProblem.SUBSCRIPTION -> R.string.sign_in_subscription
        SignInProblem.REGION -> R.string.sign_in_region
        SignInProblem.CREDENTIALS -> R.string.sign_in_credentials
        SignInProblem.PASSWORD -> R.string.login_problem_password
        SignInProblem.NETWORK -> R.string.login_problem_network
        SignInProblem.BLOCKED -> R.string.login_problem_blocked
        SignInProblem.CANCELLED -> R.string.login_problem_cancelled
        SignInProblem.REFUSED -> R.string.sign_in_refused
    }

/** What the listener is told when a playlist could not be changed. */
val PlaylistException.words: Int
    @StringRes get() = when (this) {
        is PlaylistException.Running -> R.string.toast_playlist_busy
        is PlaylistException.SignedOut -> R.string.toast_playlist_signed_out
        is PlaylistException.Offline -> R.string.trouble_offline
        is PlaylistException.PictureTooLarge -> R.string.playlist_cover_too_large
        is PlaylistException.NotAPicture -> R.string.playlist_cover_not_a_picture
        is PlaylistException.Failed -> R.string.toast_playlist_failed
    }
