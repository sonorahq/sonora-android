package org.sonorahq.sonora.views.signin

import android.content.ClipData
import android.content.ClipboardManager
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.AccountChoice
import org.sonorahq.sonora.core.AccountKind
import org.sonorahq.sonora.core.Choices
import org.sonorahq.sonora.core.CoreException
import org.sonorahq.sonora.core.KeptAccount
import org.sonorahq.sonora.core.Service
import org.sonorahq.sonora.core.SignInMethod
import org.sonorahq.sonora.core.SignInProblem
import org.sonorahq.sonora.core.SignInPrompt
import org.sonorahq.sonora.core.SignInPrompts
import org.sonorahq.sonora.core.SignInRequest
import org.sonorahq.sonora.core.WebSignIn
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.LocalUnseen
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.Waiting
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.model.AppModel
import org.sonorahq.sonora.model.friendly
import org.sonorahq.sonora.model.reason
import org.sonorahq.sonora.model.trying
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.Stage
import org.sonorahq.sonora.views.parts.Badge
import org.sonorahq.sonora.views.parts.CapsuleButton
import org.sonorahq.sonora.views.parts.FailureNote
import org.sonorahq.sonora.views.parts.Fields
import org.sonorahq.sonora.views.parts.LocalSheet
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PanelField
import org.sonorahq.sonora.views.parts.PanelNote
import org.sonorahq.sonora.views.parts.PanelRow
import org.sonorahq.sonora.views.parts.StackPage
import org.sonorahq.sonora.views.parts.Steps

/** What the page of a sign-in shows. */
private sealed interface Stage {
    data object Choose : Stage
    data object Form : Stage
    data object Waiting : Stage
    data class Web(val web: WebSignIn) : Stage
    data object Paste : Stage
    data class Page(val address: String) : Stage

    /** A page the browser shows, which sends the listener back by itself. */
    data class Browser(val address: String) : Stage
    data class Code(val code: String, val address: String) : Stage
    data class Accounts(val kind: AccountKind, val choices: List<AccountChoice>) : Stage

    /** Whether the page itself only waits, for the service or for what lies over it. */
    val waits: Boolean get() = this == Waiting || this is Web || this is Page
}

/**
 * One sign-in from its first choice to the account. The core runs the flow and asks through prompts. This
 * keeps what the page shows for each prompt and sends the answers back.
 */
private class Talk(
    private val app: AppModel,
    private val scope: CoroutineScope,
    private val service: Service,
    private val guest: Boolean,
    private val kept: KeptAccount?,
    private val done: () -> Unit,
) {
    /** The account the sign-in goes to. */
    val slug = kept?.slug ?: service.slug

    /** The ways in this service offers, guest mode last. */
    val ways = service.methods.filter { it != SignInMethod.ANONYMOUS } +
        if (guest) emptyList() else service.methods.filter { it == SignInMethod.ANONYMOUS }

    /** Whether the form changes a server the phone already knows. */
    val editing = kept?.connection != null

    /** The way in that is under way. */
    var running by mutableStateOf<SignInMethod?>(null)
        private set

    @get:StringRes
    var failure by mutableStateOf<Int?>(null)
        private set
    var stage by mutableStateOf(opening())

    /** Whether the answer under way was pasted by hand. */
    private var pasted = false

    /** A new number tells answers of an earlier sign-in apart. */
    private var attempt = 0

    /** Where the page starts, and where it returns after a failure. */
    private fun opening(): Stage = when {
        ways == listOf(SignInMethod.CREDENTIALS) -> Stage.Form
        ways.size == 1 && failure == null -> Stage.Waiting
        else -> Stage.Choose
    }

    /** Goes straight into the only way there is. */
    fun begin() {
        if (stage == Stage.Waiting && running == null) ways.firstOrNull()?.let(::choose)
    }

    fun choose(way: SignInMethod) {
        when (way) {
            SignInMethod.CREDENTIALS -> stage = Stage.Form
            SignInMethod.DEFAULT -> start(way, SignInRequest.Default)
            SignInMethod.ANONYMOUS -> start(way, SignInRequest.Anonymous)
            SignInMethod.SECRET -> start(way, SignInRequest.Secret)
        }
    }

    fun connect(server: String, username: String, password: String, name: String) = start(
        SignInMethod.CREDENTIALS,
        SignInRequest.Credentials(server.trim(), username.trim(), password, name.trim().ifEmpty { null }),
    )

    private fun start(way: SignInMethod, request: SignInRequest) {
        if (running != null) return
        val origin = if (way == SignInMethod.CREDENTIALS) Stage.Form else Stage.Choose
        val mine = ++attempt
        running = way
        failure = null
        pasted = false
        val prompts = object : SignInPrompts {
            override fun prompt(prompt: SignInPrompt) {
                scope.launch { if (running != null && attempt == mine) show(prompt) }
            }
        }
        // It runs on past the page, since an account that comes through as the sheet closes is signed in all the same.
        scope.launch {
            trying({
                app.signedIn(app.core.signIn(slug, request, prompts))
                if (attempt == mine) done()
            }) { error ->
                if (attempt != mine) return@launch
                running = null
                failure = message(error, origin)
                stage = origin
            }
        }
    }

    /**
     * What to say about a failed sign-in. A server's own form can name what was wrong, and what was pasted by
     * hand can only be wrong itself where the core gives no other reason.
     */
    @StringRes
    private fun message(error: Exception, origin: Stage): Int {
        if (pasted && error.reason == null) return R.string.sign_in_credentials
        if (origin == Stage.Form && (error as? CoreException.SignIn)?.problem == SignInProblem.NETWORK) return R.string.sign_in_server
        return error.friendly
    }

    fun answer(input: String) {
        pasted = stage == Stage.Paste
        stage = Stage.Waiting
        app.core.answerSignIn(slug, input)
    }

    private fun show(prompt: SignInPrompt) {
        stage = when (prompt) {
            is SignInPrompt.Accounts -> Stage.Accounts(prompt.kind, prompt.choices)
            is SignInPrompt.Code -> Stage.Code(prompt.code, prompt.url)
            is SignInPrompt.Url -> Stage.Browser(prompt.url).also { app.visit(prompt.url) }
            is SignInPrompt.Window -> Stage.Page(prompt.url)
            SignInPrompt.Secret -> service.web?.let(Stage::Web) ?: Stage.Paste
        }
    }

    /** Whether going back leads to the ways in rather than out of the sign-in. */
    val returns: Boolean get() = stage != Stage.Choose && ways.size > 1

    /** Gives up the way in that was chosen and offers all of them again. */
    fun again() {
        end()
        failure = null
        stage = Stage.Choose
    }

    /** Gives the sign-in up, while there is one. */
    fun end() {
        attempt += 1
        if (running != null) app.core.cancelSignIn(slug)
        running = null
    }
}

/**
 * One service's sign-in from its first choice to the account. Going back or closing the sheet gives it up.
 * [guest] is set for a guest who is signing in to an account, and [kept] is the sign-in this one renews.
 */
@Composable
fun SignInPage(service: Service, guest: Boolean, kept: KeptAccount?, scope: CoroutineScope) {
    val app = LocalApp.current
    val sheet = LocalSheet.current
    val talk = remember { Talk(app, scope, service, guest, kept) { if (kept == null) sheet.close() else sheet.back() } }
    DisposableEffect(talk) { onDispose { talk.end() } }
    LaunchedEffect(talk) { talk.begin() }
    // It is given up as soon as the page goes and not once that is out of sight.
    val left = LocalUnseen.current
    LaunchedEffect(left) { if (left) talk.end() }
    Steps(if (talk.returns) listOf(Stage.Choose, talk.stage) else listOf(talk.stage), talk::again, same = { one, other -> one == other || one.waits && other.waits }) { stage ->
        StagePage(stage, talk, service, kept)
    }
}

/** The page of a sign-in for a [stage] of it, which may be one the sign-in has just left. */
@Composable
private fun StagePage(stage: Stage, talk: Talk, service: Service, kept: KeptAccount?) {
    val app = LocalApp.current
    val sheet = LocalSheet.current
    val leave: () -> Unit = { if (talk.returns) talk.again() else sheet.back() }
    val title = when {
        stage is Stage.Accounts -> stringResource(
            when (stage.kind) {
                AccountKind.SESSION -> R.string.login_account_title
                AccountKind.PROFILE -> R.string.login_profile_title
                AccountKind.SERVER -> R.string.login_server_pick_title
                AccountKind.LIBRARY -> R.string.login_library_title
            },
        )
        talk.editing && stage == Stage.Form -> stringResource(R.string.settings_provider_edit)
        else -> service.name
    }
    StackPage(title) {
        when (stage) {
            Stage.Choose -> Choices(service, talk)
            Stage.Form -> ServerForm(service, talk, kept)
            Stage.Waiting -> Waiting(Modifier.heightIn(min = 120.dp))
            is Stage.Web -> {
                Waiting(Modifier.heightIn(min = 120.dp))
                if (stage == talk.stage) WebDialog(service.name, stage.web.url, stage.web, leave, paste = { talk.stage = Stage.Paste }, done = talk::answer)
            }
            Stage.Paste -> Paste(service, talk)
            is Stage.Page -> {
                Waiting(Modifier.heightIn(min = 120.dp))
                if (stage == talk.stage) WebDialog(service.name, stage.address, null, leave)
            }
            is Stage.Browser -> {
                Waiting()
                CapsuleButton(stringResource(R.string.common_open_named, service.name)) { app.visit(stage.address) }
            }
            is Stage.Code -> Code(stage, service)
            is Stage.Accounts -> AccountList(stage.choices, talk::answer)
        }
    }
}

@Composable
private fun Choices(service: Service, talk: Talk) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        talk.failure?.let { FailureNote(stringResource(it)) }
        for (way in talk.ways) {
            val guest = way == SignInMethod.ANONYMOUS
            CapsuleButton(
                if (guest) stringResource(R.string.login_guest_use) else stringResource(R.string.login_sign_in, service.name),
                filled = !guest, busy = talk.running == way, enabled = talk.running == null,
            ) { talk.choose(way) }
        }
    }
}

@Composable
private fun ServerForm(service: Service, talk: Talk, kept: KeptAccount?) {
    val known = kept?.connection
    var server by remember { mutableStateOf(known?.server.orEmpty()) }
    var username by remember { mutableStateOf(known?.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(known?.name.orEmpty()) }
    val filled = server.isNotBlank() && username.isNotBlank() && (talk.editing || service.quickConnect || password.isNotEmpty())
    val connect = { if (filled) talk.connect(server, username, password, name) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        talk.failure?.let { FailureNote(stringResource(it)) }
        Column {
            Fields {
                PanelField(server, { server = it }, stringResource(R.string.common_server_address), keyboard = KeyboardType.Uri)
                PanelField(username, { username = it }, stringResource(R.string.login_username_hint))
                PanelField(password, { password = it }, stringResource(R.string.login_password_hint), secret = true)
                PanelField(name, { name = it }, stringResource(R.string.name_optional), action = ImeAction.Go, onDone = connect)
            }
            if (talk.editing) PanelNote(stringResource(R.string.login_password_keep))
        }
        CapsuleButton(stringResource(if (talk.editing) R.string.common_save else R.string.settings_provider_sign_in), busy = talk.running != null, enabled = filled, action = connect)
        if (service.quickConnect && !talk.editing) {
            CapsuleButton(stringResource(R.string.login_quick_connect), filled = false, enabled = server.isNotBlank() && talk.running == null) {
                talk.connect(server, "", "", name)
            }
        }
    }
}

@Composable
private fun Paste(service: Service, talk: Talk) {
    var secret by remember { mutableStateOf("") }
    val send = { if (secret.isNotBlank()) talk.answer(secret.trim()) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Fields { PanelField(secret, { secret = it }, stringResource(serviceLook(service.slug).pasting), secret = true, action = ImeAction.Go, onDone = send) }
        CapsuleButton(stringResource(R.string.login_cookie_submit), enabled = secret.isNotBlank(), action = send)
    }
}

/** The code of a device sign-in in large letters, which a tap copies. */
@Composable
private fun Code(stage: Stage.Code, service: Service) {
    val app = LocalApp.current
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.login_device_code, stage.address), style = Type.bodyMedium, color = Theme.muted, textAlign = TextAlign.Center)
        Row(
            Modifier.padding(top = 8.dp).heightIn(min = 56.dp).pressable(0.97f, shape = Radius.thumb) {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(service.name, stage.code))
                copied = true
            }.padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stage.code, style = Type.displaySmall, color = Theme.title)
            Icon(if (copied) R.drawable.ic_check else R.drawable.ic_copy, 19.dp, Theme.muted)
        }
        Waiting()
        CapsuleButton(stringResource(R.string.common_open_named, service.name)) {
            app.visit(webAddress(stage.address))
        }
    }
}

@Composable
private fun AccountList(choices: List<AccountChoice>, pick: (String) -> Unit) {
    Panel {
        for (choice in choices) {
            PanelRow(choice.name, Modifier.rowPressable { pick(choice.id) }, choice.detail.orEmpty(), faces = true, lead = { Badge(choice.name) })
        }
    }
}
