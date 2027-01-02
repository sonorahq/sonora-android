package org.sonorahq.sonora.views

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CoroutineScope
import org.sonorahq.sonora.R
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.model.AppSheet
import org.sonorahq.sonora.model.face
import org.sonorahq.sonora.model.home
import org.sonorahq.sonora.model.origin
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.views.parts.Question
import org.sonorahq.sonora.views.parts.SheetRoute
import org.sonorahq.sonora.views.parts.SheetStack
import org.sonorahq.sonora.views.player.DeviceSheet
import org.sonorahq.sonora.views.player.SleepSheet
import org.sonorahq.sonora.views.playlists.AddToPlaylist
import org.sonorahq.sonora.views.playlists.CreatePlaylist
import org.sonorahq.sonora.views.playlists.PlaylistEditor
import org.sonorahq.sonora.views.sessions.JamSheet
import org.sonorahq.sonora.views.sessions.SessionSheet
import org.sonorahq.sonora.views.signin.AccountsPage
import org.sonorahq.sonora.views.signin.IdentitiesPage
import org.sonorahq.sonora.views.signin.LibrariesPage
import org.sonorahq.sonora.views.signin.OwnAccountPage
import org.sonorahq.sonora.views.signin.OwnAccountSignIn
import org.sonorahq.sonora.views.signin.ServicesPage
import org.sonorahq.sonora.views.signin.SignInPage
import org.sonorahq.sonora.views.signin.WebDialog

/** Shows the sheet a menu opened, from anywhere in the app. [scope] runs what outlives a sheet. */
@Composable
fun MenuSheets(scope: CoroutineScope) {
    val app = LocalApp.current
    val sheet = app.sheet
    if (sheet != null) {
        key(sheet) {
            // Another sheet may have taken this one's place by the time it is out of sight.
            SheetStack({ if (app.sheet == sheet) app.sheet = null }, { SheetRoom(it, scope) }) {
                when (sheet) {
                    AppSheet.Accounts -> AccountsPage()
                    is AppSheet.SignIn -> SignInPage(sheet.service, app.isGuest(sheet.service), sheet.kept, scope)
                    is AppSheet.Add -> AddToPlaylist(sheet.addition)
                    AppSheet.Create -> CreatePlaylist()
                    is AppSheet.Edit -> PlaylistEditor(sheet.playlist)
                    is AppSheet.Devices -> DeviceSheet(sheet.denied)
                    AppSheet.OwnAccount -> OwnAccountSignIn()
                    AppSheet.Session -> SessionSheet()
                    AppSheet.Jam -> JamSheet()
                    AppSheet.Sleep -> SleepSheet()
                }
            }
        }
    }
    app.checks.open?.let { check ->
        key(check) {
            WebDialog(stringResource(R.string.challenge_window_title, check.service), check.web.url, check.web, { app.checks.answer(null) }, script = check.script) { app.checks.answer(it) }
        }
    }
    app.deleting?.let { list ->
        Question(stringResource(R.string.delete_question, list.name), stringResource(R.string.cannot_undo), stringResource(R.string.common_delete), { app.deleting = null }) {
            app.library.delete(list)
        }
    }
    app.tuning?.let { station ->
        Question(
            stringResource(R.string.station_question, station.name), stringResource(R.string.kind_provider_station), stringResource(R.string.common_play),
            { app.tuning = null }, Theme.title,
        ) {
            app.player.radio(station.origin, station.provider)
        }
    }
    app.leaving?.let { item ->
        Question(
            stringResource(R.string.open_question, item.face.title), stringResource(R.string.open_elsewhere, app.serviceName(item.home.orEmpty())),
            stringResource(R.string.powerbar_open), { app.leaving = null },
        ) {
            app.enter(item)
        }
    }
    app.requested?.let { request ->
        Question(
            if (request.words.isBlank()) stringResource(R.string.resume_question) else stringResource(R.string.station_question, request.words),
            stringResource(R.string.requested), stringResource(R.string.common_play), { app.requested = null }, Theme.title, request.play,
        )
    }
}

/** The page a route of a sheet leads to. */
@Composable
private fun SheetRoom(route: SheetRoute, scope: CoroutineScope) {
    when (route) {
        SheetRoute.Services -> ServicesPage()
        is SheetRoute.SignIn -> SignInPage(route.service, route.guest, route.kept, scope)
        is SheetRoute.Identities -> IdentitiesPage(route.account)
        is SheetRoute.Libraries -> LibrariesPage(route.account)
        SheetRoute.Session -> SessionSheet()
        SheetRoute.Jam -> JamSheet()
        SheetRoute.OwnAccount -> OwnAccountPage()
    }
}

