package org.sonorahq.sonora.views.signin

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.R
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.model.AppSheet
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.views.parts.CapsuleButton

/**
 * The second page of the way into the app, after the first service: what a Sonora account is good for, and the sign-in to
 * it, which can be skipped. It calls [done] once the listener is signed in or goes on without an account.
 */
@Composable
internal fun AccountStep(done: () -> Unit) {
    val app = LocalApp.current
    val joined = app.own.account != null && app.sheet == null
    LaunchedEffect(joined) { if (joined) done() }
    Column(Modifier.widthIn(max = 460.dp).fillMaxHeight().padding(horizontal = Theme.inset)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            WelcomeMark()
            Text(stringResource(R.string.onboarding_account_title), Modifier.semantics { heading() }, style = Type.headlineMedium.worded, color = Theme.title, textAlign = TextAlign.Center)
            Text(stringResource(R.string.onboarding_account_detail), Modifier.padding(top = 8.dp), style = Type.bodyLarge.worded, color = Theme.muted, textAlign = TextAlign.Center)
            Column(Modifier.padding(top = 32.dp, bottom = 24.dp), Arrangement.spacedBy(20.dp)) {
                Reason(R.drawable.ic_users_round, R.string.onboarding_account_share)
                Reason(R.drawable.ic_monitor_speaker, R.string.onboarding_account_devices)
                Reason(R.drawable.ic_circle_user_round, R.string.onboarding_account_profile)
            }
        }
        Column(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
            CapsuleButton(stringResource(R.string.settings_provider_sign_in)) { app.sheet = AppSheet.OwnAccount }
            CapsuleButton(stringResource(R.string.onboarding_skip), filled = false, action = done)
        }
    }
}

/** One thing the account is good for. */
@Composable
private fun Reason(@DrawableRes icon: Int, @StringRes text: Int) = Row(
    horizontalArrangement = Arrangement.spacedBy(16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, 24.dp, Theme.title)
    Text(stringResource(text), style = Type.bodyLarge.worded, color = Theme.body)
}

/** Leaves no single word on a last line, and lets a Persian text run from the right. */
private val TextStyle.worded: TextStyle
    get() = copy(lineBreak = LineBreak.Heading, textDirection = TextDirection.ContentOrLtr)
