package org.sonorahq.sonora.views.signin

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Account
import org.sonorahq.sonora.core.KeptAccount
import org.sonorahq.sonora.core.ServerLibraries
import org.sonorahq.sonora.core.Service
import org.sonorahq.sonora.core.SignInMethod
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.Waiting
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.model.Load
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.friendly
import org.sonorahq.sonora.model.loading
import org.sonorahq.sonora.model.route
import org.sonorahq.sonora.model.trying
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.views.parts.Action
import org.sonorahq.sonora.views.parts.ActionMenu
import org.sonorahq.sonora.views.parts.Badge
import org.sonorahq.sonora.views.parts.CapsuleButton
import org.sonorahq.sonora.views.parts.ChoiceRow
import org.sonorahq.sonora.views.parts.FailureNote
import org.sonorahq.sonora.views.parts.FailureNotice
import org.sonorahq.sonora.views.parts.Line
import org.sonorahq.sonora.views.parts.LinkRow
import org.sonorahq.sonora.views.parts.LocalSheet
import org.sonorahq.sonora.views.parts.ActionLine
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PanelRow
import org.sonorahq.sonora.views.parts.Question
import org.sonorahq.sonora.views.parts.SheetRoute
import org.sonorahq.sonora.views.parts.StackPage

/** How a service looks: its mark, its colour and what its name alone does not say. */
class ServiceLook(
    @DrawableRes val mark: Int,
    /** Null for a mark that is only black or white. */
    val brand: Color? = null,
    val aside: String? = null,
    /** What to paste for a sign-in by hand. Most services need every cookie of a request. */
    @StringRes val pasting: Int = R.string.login_cookie_hint,
)

/** The look of the service a slug belongs to. A second account's slug has its number after a dash. */
fun serviceLook(slug: String): ServiceLook = when (slug.substringBefore('-')) {
    "spotify" -> ServiceLook(R.drawable.ic_spotify, Color(0xFF1ED760))
    "youtube" -> ServiceLook(R.drawable.ic_youtubemusic, Color(0xFFFF0033))
    "deezer" -> ServiceLook(R.drawable.ic_deezer, Color(0xFFA238FF), pasting = R.string.login_cookie_named_hint)
    "apple" -> ServiceLook(R.drawable.ic_applemusic, Color(0xFFFA2D48))
    "subsonic" -> ServiceLook(R.drawable.ic_music, Color(0xFFFFA31A), aside = "Navidrome")
    "jellyfin" -> ServiceLook(R.drawable.ic_jellyfin, Color(0xFF00A4DC))
    "plex" -> ServiceLook(R.drawable.ic_plex, Color(0xFFE5A00D))
    "soundcloud" -> ServiceLook(R.drawable.ic_soundcloud, Color(0xFFFF5500))
    "tidal" -> ServiceLook(R.drawable.ic_tidal)
    else -> ServiceLook(R.drawable.ic_music)
}

/** The accounts signed in, which of them the pages show, and the ways to add, change or drop one and to the settings. */
@Composable
fun AccountsPage() {
    val app = LocalApp.current
    val sheet = LocalSheet.current
    StackPage(stringResource(R.string.settings_provider_accounts)) {
        Panel {
            for (account in app.accounts) { AccountRow(account) }
            for (account in app.fallen) {
                AccountFace(null, account.label ?: account.service, app.lapsed[account.slug]?.let { stringResource(it) }.orEmpty(), account.slug, account.service, { renew(app.services, account)?.let(sheet::open) }) {
                    Icon(R.drawable.ic_circle_alert, 19.dp, Theme.muted)
                }
            }
            if (app.offered.isNotEmpty()) {
                LinkRow(stringResource(R.string.add_service), R.drawable.ic_plus, faces = true) { sheet.open(SheetRoute.Services) }
            }
        }
        if (app.fallen.isNotEmpty() || app.accounts.any { it.away && !it.opening }) RestoreButton(Modifier.padding(top = 12.dp))
        if (app.accounts.isNotEmpty() || app.fallen.isNotEmpty() || app.offered.isNotEmpty()) ActionLine()
        Panel(Modifier.padding(top = 16.dp)) {
            val session = if (app.listening.current == null) "" else stringResource(R.string.on)
            OwnAccountRow()
            LinkRow(stringResource(R.string.player_sessions), R.drawable.ic_users_round_collaboration, session, faces = true) { sheet.open(SheetRoute.Session) }
            LinkRow(stringResource(R.string.nav_settings), R.drawable.ic_settings, faces = true) {
                sheet.close()
                app.shell.go(Route.Settings())
            }
        }
    }
}

/** Opens the Sonora account with its profile picture or the sign-in icon. */
@Composable
private fun OwnAccountRow() {
    val own = LocalApp.current.own
    val sheet = LocalSheet.current
    val account = own.account
    val title = stringResource(R.string.settings_account)
    val open = { sheet.open(SheetRoute.OwnAccount) }
    if (account == null) {
        LinkRow(title, R.drawable.ic_user_round_question_mark, stringResource(R.string.settings_provider_sign_in), faces = true, run = open)
    } else {
        var avatar by remember(account.email, account.page) { mutableStateOf<String?>(null) }
        LaunchedEffect(account.email, account.page) { avatar = own.avatar() }
        PanelRow(title, Modifier.rowPressable(onClick = open), account.name, faces = true, lead = { Badge(account.name, avatar) })
    }
}

/** Tries the kept sign-ins that did not come back once more. */
@Composable
fun RestoreButton(modifier: Modifier) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    var retrying by remember { mutableStateOf(false) }
    CapsuleButton(stringResource(R.string.trouble_retry), modifier, filled = false, busy = retrying) {
        retrying = true
        scope.launch {
            app.restoreLapsed()
            retrying = false
        }
    }
}

private fun renew(services: List<Service>, account: KeptAccount): SheetRoute? =
    services.firstOrNull { it.kind == account.kind }?.let { SheetRoute.SignIn(it, guest = false, kept = account) }

@Composable
private fun AccountRow(account: Account) {
    val app = LocalApp.current
    val sheet = LocalSheet.current
    val detail = if (account.away && !account.opening) "${account.service} · ${stringResource(R.string.trouble_offline)}" else account.service
    AccountFace(account, app.name(account), detail, account.slug, account.service, {
        app.choose(account.slug)
        sheet.close()
    }) {
        if (account.slug == app.active?.slug) Icon(R.drawable.ic_check, 24.dp, playingPalette.accent)
    }
}

/** An account in the list: its picture, its name and a line under it, with what can be done to it behind the dots. */
@Composable
private fun AccountFace(
    account: Account?,
    name: String,
    detail: String,
    slug: String,
    service: String,
    tap: () -> Unit,
    end: @Composable () -> Unit,
) {
    val app = LocalApp.current
    val sheet = LocalSheet.current
    var menu by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val kept = app.keptAccounts.firstOrNull { it.slug == slug }
    Row(
        Modifier.fillMaxWidth().rowPressable(onLongClick = { menu = true }, onClick = tap).heightIn(min = Theme.pitch).padding(start = Theme.gutter, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Badge(account?.name.orEmpty(), account?.avatar)
        Column(Modifier.weight(1f)) {
            Line(name, Type.bodyLarge, Theme.title)
            if (detail.isNotEmpty()) Text(detail, style = Type.bodyMedium, color = Theme.muted)
        }
        end()
        Box {
            RoundButton(R.drawable.ic_ellipsis_vertical, stringResource(R.string.common_more)) { menu = true }
            ActionMenu(menu, { menu = false }) {
                account?.page?.let { page ->
                    Action(R.drawable.ic_user_round, stringResource(R.string.your_profile)) {
                        app.choose(slug)
                        sheet.close()
                        app.shell.go(page.route)
                    }
                }
                if (kept != null && kept.identities.isNotEmpty()) {
                    Action(R.drawable.ic_user_round, stringResource(R.string.switch_account)) { sheet.open(SheetRoute.Identities(kept)) }
                }
                if (kept?.hasLibraries == true) {
                    Action(R.drawable.ic_library_big, stringResource(R.string.libraries)) { sheet.open(SheetRoute.Libraries(kept)) }
                }
                if (kept?.connection != null) {
                    Action(R.drawable.ic_pencil, stringResource(R.string.settings_provider_edit)) { renew(app.services, kept)?.let(sheet::open) }
                }
                Action(R.drawable.ic_log_out, stringResource(R.string.settings_sign_out), danger = true) { leaving = true }
            }
        }
    }
    if (leaving) {
        Question(stringResource(R.string.sign_out_of, kept?.label ?: service), null, stringResource(R.string.settings_sign_out), { leaving = false }) { app.signOut(slug) }
    }
}

/** The services left to add, a page in the sheet of accounts. */
@Composable
fun ServicesPage() {
    val app = LocalApp.current
    val sheet = LocalSheet.current
    StackPage(stringResource(R.string.add_service)) {
        Panel { ServiceRows(app.offered) { sheet.open(SheetRoute.SignIn(it, app.isGuest(it), null)) } }
    }
}

/** A row for each service, with why a kept sign-in to it did not come back. */
@Composable
fun ServiceRows(services: List<Service>, choose: (Service) -> Unit) {
    val app = LocalApp.current
    for (service in services) {
        val look = serviceLook(service.slug)
        val lapsed = app.lapsed[app.fallen.firstOrNull { it.kind == service.kind }?.slug ?: service.slug]
        Row(
            Modifier.fillMaxWidth().rowPressable { choose(service) }.heightIn(min = 56.dp).padding(horizontal = Theme.inset, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(look.mark, 24.dp, Theme.body, Modifier.padding(end = 8.dp))
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(service.name, style = Type.titleMedium, color = Theme.title)
                    look.aside?.let { Text(it, style = Type.bodyMedium, color = Theme.muted) }
                }
                lapsed?.let { Text(stringResource(it), style = Type.bodyMedium, color = Theme.muted) }
            }
            if (SignInMethod.ANONYMOUS in service.methods && !app.isGuest(service)) {
                Text(stringResource(R.string.settings_provider_guest_sign_in), style = Type.bodyMedium, color = Theme.muted)
            }
        }
    }
}

/** The accounts and channels one sign-in can act as. */
@Composable
fun IdentitiesPage(account: KeptAccount) {
    val app = LocalApp.current
    val sheet = LocalSheet.current
    val scope = rememberCoroutineScope()
    var switching by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<Int?>(null) }
    StackPage(stringResource(R.string.login_account_title)) {
        failure?.let { FailureNote(stringResource(it)) }
        Panel(Modifier.padding(top = if (failure == null) 0.dp else 16.dp).selectableGroup()) {
            for (identity in account.identities) {
                val chosen = switching?.let { it == identity.id } ?: identity.active
                ChoiceRow(identity.name, chosen, identity.detail.orEmpty()) {
                    if (identity.active || switching != null) return@ChoiceRow
                    switching = identity.id
                    failure = null
                    scope.launch {
                        trying({
                            app.core.chooseIdentity(account.slug, identity.id)?.let(app::signedIn)
                            sheet.back()
                        }) { failure = it.friendly }
                        switching = null
                    }
                }
            }
        }
        if (switching != null) Waiting()
    }
}

/** The libraries of a server an account reads: all of them, or those that are ticked. */
@Composable
fun LibrariesPage(account: KeptAccount) {
    val app = LocalApp.current
    val sheet = LocalSheet.current
    val scope = rememberCoroutineScope()
    var load by remember { mutableStateOf<Load<ServerLibraries>>(Load.Loading) }
    var chosen by remember { mutableStateOf(emptySet<Long>()) }
    var attempt by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(attempt) {
        load = Load.Loading
        load = loading { app.core.serverLibraries(account.slug) }
        chosen = load.loaded?.all.orEmpty().filter { it.chosen }.map { it.id }.toSet()
    }
    StackPage(stringResource(R.string.libraries)) {
        when (val now = load) {
            Load.Loading -> Waiting(Modifier.heightIn(min = 120.dp))
            is Load.Failed -> FailureNotice(now, Modifier.padding(vertical = 24.dp)) { attempt += 1 }
            is Load.Loaded -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                failure?.let { FailureNote(stringResource(it)) }
                Panel {
                    ChoiceRow(stringResource(R.string.settings_subsonic_library_all), chosen.isEmpty()) { chosen = emptySet() }
                    for (library in now.value.all) {
                        ChoiceRow(
                            library.name ?: "${library.id}", library.id in chosen,
                            if (library.missing) stringResource(R.string.settings_subsonic_library_unavailable) else "", several = now.value.several,
                        ) {
                            chosen = when {
                                library.id in chosen -> chosen - library.id
                                now.value.several -> chosen + library.id
                                else -> setOf(library.id)
                            }
                        }
                    }
                }
                CapsuleButton(stringResource(R.string.common_save), busy = saving) {
                    saving = true
                    failure = null
                    scope.launch {
                        trying({
                            app.core.chooseLibraries(account.slug, chosen.sorted())?.let(app::signedIn)
                            sheet.back()
                        }) { failure = it.friendly }
                        saving = false
                    }
                }
            }
        }
    }
}
