package org.sonorahq.sonora.views.signin

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Account
import org.sonorahq.sonora.core.Service
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.model.AppSheet
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.views.parts.Panel

private val Violet = Color(0xFF8B7CFF)

/** What the way into the app shows. */
private sealed interface Scene {
    data object Services : Scene
    data class Arrived(val account: Account) : Scene
    data object Invitation : Scene
}

/**
 * The way into the app: the welcome with the services, the moment after the first sign-in, which has the whole
 * screen, and once the invitation to a Sonora account. Then it fades over Home.
 */
@Composable
fun Threshold() {
    val app = LocalApp.current
    val fade = remember { Animatable(1f) }
    val arrival = app.arrival
    val scope = rememberCoroutineScope()
    suspend fun leave() {
        fade.animateTo(0f, tween(450))
        app.arrived()
    }
    LaunchedEffect(arrival) {
        // The service may have thrown the listener out again on the way.
        if (arrival == null) fade.snapTo(1f)
        if (arrival == null || app.inviting) return@LaunchedEffect
        delay(1_900)
        if (!app.invite()) leave()
    }
    val scene = when {
        arrival == null -> Scene.Services
        app.inviting -> Scene.Invitation
        else -> Scene.Arrived(arrival)
    }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = fade.value }
            .background(Theme.background)
            // The pages behind it get no touch.
            .pointerInput(Unit) {}
            .systemBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(scene, animationSpec = tween(300), label = "arrival") { shown ->
            when (shown) {
                Scene.Services -> Welcome { app.sheet = AppSheet.SignIn(it, app.fallen.firstOrNull { kept -> kept.kind == it.kind }) }
                is Scene.Arrived -> Success(shown.account)
                Scene.Invitation -> AccountStep { scope.launch { leave() } }
            }
        }
    }
}

@Composable
private fun Welcome(choose: (Service) -> Unit) {
    val app = LocalApp.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        WelcomeMark()
        Text(stringResource(R.string.login_welcome_title), Modifier.padding(bottom = 24.dp), style = Type.headlineMedium, color = Theme.title, textAlign = TextAlign.Center)
        Panel(Modifier.widthIn(max = 460.dp)) { ServiceRows(app.services, choose) }
        if (app.fallen.isNotEmpty()) RestoreButton(Modifier.widthIn(max = 460.dp).padding(top = 12.dp))
    }
}

/** Sonora's mark with its lights, over the pages of the way in. */
@Composable
internal fun WelcomeMark() = Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
    DotField(Violet)
    Waveform(Theme.tone, Modifier.size(104.dp))
}

/** A tick over who signed in. */
@Composable
private fun Success(account: Account) {
    val drawn = remember { Animatable(0f) }
    LaunchedEffect(Unit) { drawn.animateTo(1f, tween(450, delayMillis = 200)) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
            DotField(serviceLook(account.slug).brand ?: Theme.tone, Modifier.graphicsLayer { alpha = drawn.value })
            Icon(R.drawable.ic_check, 88.dp, Theme.title, Modifier.graphicsLayer {
                alpha = drawn.value
                scaleX = 0.8f + 0.2f * drawn.value
                scaleY = scaleX
            })
        }
        val title = if (account.authenticated) stringResource(R.string.login_signed_in, account.name) else stringResource(R.string.login_guest_title)
        Text(title, style = Type.titleLarge, color = Theme.title, textAlign = TextAlign.Center)
        Text(account.service, style = Type.bodyLarge, color = Theme.muted)
    }
}

/** Sonora's mark: five bars, drawn rather than shipped as a picture. */
@Composable
private fun Waveform(color: Color, modifier: Modifier) = Canvas(modifier) {
    val unit = size.width / 64
    listOf(9.33f, 23.33f, 37.33f, 23.33f, 9.33f).forEachIndexed { index, height ->
        val bar = Size(unit * 4, unit * (height + 4))
        val left = size.width / 2 + (index - 2) * unit * 9.33f - bar.width / 2
        drawRoundRect(color, Offset(left, (size.height - bar.height) / 2), bar, CornerRadius(bar.width / 2))
    }
}

/** A faint field of dots around a mark, which fades toward its edges. */
@Composable
private fun DotField(color: Color, modifier: Modifier = Modifier) = Canvas(modifier.fillMaxSize()) {
    val gap = 12.dp.toPx()
    val reach = size.height / 2
    var y = size.height / 2 % gap
    while (y < size.height) {
        var x = size.width / 2 % gap
        while (x < size.width) {
            val far = hypot(x - size.width / 2, y - size.height / 2) / reach
            if (far < 1) drawCircle(color.copy(alpha = 0.32f * (1 - far) * (1 - far) + 0.02f), 1.1.dp.toPx(), Offset(x, y))
            x += gap
        }
        y += gap
    }
}
