package org.sonorahq.sonora.model

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.AccountCard
import org.sonorahq.sonora.core.ProfileCircle
import org.sonorahq.sonora.core.ProfileDetail
import org.sonorahq.sonora.core.ProfileSink

/**
 * The page of one account and whether the listener follows it. The core holds what was read, so two pages of one
 * account agree, and so do the page of an artist and that of their account.
 */
class ProfileModel(val provider: String, val id: String, private val app: AppModel) {
    private val session = app.session
    private val page = "profile/$provider/$id"

    /** The page as it was last shown, which stands there until it is read again. */
    var load by mutableStateOf(app.lastShown.value<ProfileDetail>(page, session)?.let { Load.Loaded(it) } ?: Load.Loading)
        private set

    /** What the listener asked for last while the service has yet to agree. It takes no other press until then. */
    private var wish by mutableStateOf<Boolean?>(null)

    /** Whether it is the listener's own page, which has no way to follow it. */
    private val own = app.accounts.any { it.slug == provider && it.page?.id == id }
    private val follows = app.core.abilities(provider).follows

    val detail: ProfileDetail? get() = load.loaded

    /** Whether the listener follows the account, or null where they cannot change that. */
    val followed: Boolean? get() = detail?.followed?.let { wish ?: it }

    /** Whether the button to follow is still to come, which keeps its place meanwhile. */
    val mayFollow: Boolean get() = load == Load.Loading && !own && follows

    /** Whether there is any button on the page, or one may still come. */
    val acts: Boolean get() = mayFollow || followed != null || artist != null

    /** The artist page of the same account, for one that also puts out music. */
    val artist: Route.ArtistPage?
        get() = detail?.let { shown -> shown.artistId?.let { Route.ArtistPage(provider, it, shown.account.name, shown.account.cover) } }

    /** Shows what the core has from before and reads the page anew behind it. What comes waits for [ready]. */
    suspend fun read(ready: suspend () -> Unit) = coroutineScope {
        if (load !is Load.Loaded) {
            load = Load.Loading
            kept()?.let {
                ready()
                take(it)
            }
        }
        var whole = false
        val early = object : ProfileSink {
            override fun profile(profile: ProfileDetail) {
                launch {
                    ready()
                    if (!whole) take(profile)
                }
            }
        }
        val answer = loading { app.core.profile(provider, id, early) }
        ready()
        whole = true
        if (answer is Load.Loaded) take(answer.value) else if (load !is Load.Loaded) load = answer
    }

    /** Takes over what the core holds by now, after the listener followed the artist of this account. */
    suspend fun follow() {
        if (detail?.artistId != null) kept()?.let(::take)
    }

    /** Follows the account or stops following it. The button shows it at once and goes back when the service refuses. */
    fun toggleFollow() {
        val was = followed ?: return
        if (wish != null) return
        wish = !was
        app.scope.launch {
            trying({
                app.core.setProfileFollowed(provider, id, !was)
                (kept() ?: detail)?.let { take(it.copy(followed = !was)) }
            }) { app.say(Words(it.reason ?: R.string.toast_follow_failed)) }
            wish = null
        }
    }

    private fun take(detail: ProfileDetail) {
        if (detail == this.detail) return
        load = Load.Loaded(detail)
        app.lastShown.keep(detail, page, session)
    }

    /** Copies every song of the page across the bridge, which the main thread is kept out of. */
    private suspend fun kept(): ProfileDetail? = withContext(Dispatchers.Default) { app.core.keptProfile(provider, id) }
}

val AccountCard.route: Route get() = Route.ProfilePage(provider, id, name, cover)

val ProfileCircle.title: Int
    @StringRes get() = when (this) {
        ProfileCircle.FOLLOWERS -> R.string.people_followers
        ProfileCircle.FOLLOWING -> R.string.people_following
    }
