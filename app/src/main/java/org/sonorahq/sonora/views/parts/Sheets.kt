package org.sonorahq.sonora.views.parts

import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.KeptAccount
import org.sonorahq.sonora.core.Service
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.LocalShrinks
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.RowShape
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.shell.playingPalette

/** A page inside a sheet. */
sealed interface SheetRoute {
    data object Services : SheetRoute
    data class SignIn(val service: Service, val guest: Boolean, val kept: KeptAccount?) : SheetRoute
    data class Identities(val account: KeptAccount) : SheetRoute
    data class Libraries(val account: KeptAccount) : SheetRoute
    data object Session : SheetRoute
    data object Jam : SheetRoute
    data object OwnAccount : SheetRoute
}

/** The pages of an open sheet and the ways between them. */
class SheetPath(
    /** Takes the whole sheet away. */
    val close: () -> Unit,
) {
    internal val pages = mutableStateListOf<SheetRoute>()

    fun open(route: SheetRoute) {
        if (pages.lastOrNull() != route) pages += route
    }

    /** Leaves the page on top, which is the whole sheet on its first one. */
    fun back() {
        if (pages.isEmpty()) close() else pages.removeAt(pages.lastIndex)
    }
}

val LocalSheet = staticCompositionLocalOf<SheetPath> { error("no sheet") }

/** How much narrower and lower the gesture for going back makes a sheet at most, as in material3's `ModalBottomSheet`. */
private val NARROWS = 48.dp
private val LOWERS = 24.dp

/** How tall Material's handle is with the room around it. The pages of a sheet reach up under it. */
private val HANDLE = 48.dp

/**
 * Material's bottom sheet in the app's colours, with the [path] through its pages. Under the system's gesture for going
 * back it yields as `ModalBottomSheet` does by itself, whose own answer would come before that of the pages inside.
 * [onClose] is called once it is out of sight, so one that is caught on its way out stays.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetFrame(onClose: () -> Unit, content: @Composable (SheetPath) -> Unit) {
    val scope = rememberCoroutineScope()
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val way = remember { BackWay() }
    var sheet by remember { mutableStateOf(IntSize.Zero) }
    val path = remember {
        SheetPath {
            scope.launch { state.hide() }.invokeOnCompletion {
                if (state.isVisible) scope.launch { way.rest() } else onClose()
            }
        }
    }

    /** Keeps what is [above] pixels under the top of the sheet in its shape while the sheet around it gets lower. */
    fun GraphicsLayerScope.keepShape(above: Float) {
        if (way.far == 0f || size.height == 0f) return
        scaleY = yielded(sheet.width, NARROWS, way.far) / yielded(sheet.height, LOWERS, way.far)
        transformOrigin = TransformOrigin(0.5f, -above / size.height)
    }
    ModalBottomSheet(
        onDismissRequest = onClose,
        modifier = Modifier.statusBarsPadding().onSizeChanged { sheet = it }.graphicsLayer {
            if (way.far == 0f || sheet.height == 0) return@graphicsLayer
            scaleX = yielded(sheet.width, NARROWS, way.far)
            scaleY = yielded(sheet.height, LOWERS, way.far)
            // The layer begins at the top of the screen and the sheet lies further down in it.
            val top = runCatching { state.requireOffset() }.getOrDefault(0f)
            transformOrigin = TransformOrigin(0.5f, (top + sheet.height) / sheet.height)
        },
        sheetState = state,
        containerColor = Theme.surface,
        contentColor = Theme.body,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        dragHandle = { Box(Modifier.graphicsLayer { keepShape(0f) }) { BottomSheetDefaults.DragHandle() } },
        contentWindowInsets = { WindowInsets(0) },
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
    ) {
        way.Follow(path.pages.isEmpty(), back = path.close)
        SheetMarks()
        CompositionLocalProvider(LocalSheet provides path, LocalShrinks provides false) {
            // The handle lies over it.
            Box(Modifier.zIndex(-1f).graphicsLayer { keepShape(HANDLE.toPx()) }) { content(path) }
        }
    }
}

/** The scale of something [size] pixels long that gets shorter by [most] at the end of a [way] from 0 to 1. */
private fun Density.yielded(size: Int, most: Dp, way: Float): Float = if (size == 0) 1f else 1 - minOf(most.toPx(), size.toFloat()) * way / size

/** A sheet that is a stack of pages. It is as tall as the page on top, and grows or shrinks with the push or the way back. */
@Composable
fun SheetStack(onClose: () -> Unit, page: @Composable (SheetRoute) -> Unit = {}, root: @Composable () -> Unit) = SheetFrame(onClose) { path ->
    // The pages lie under the handle, so the edge of one that moves over another goes all the way up.
    val under = Modifier.layout { view, room ->
        val whole = view.measure(room.copy(maxHeight = room.maxHeight + HANDLE.roundToPx()))
        val handle = HANDLE.roundToPx()
        layout(whole.width, (whole.height - handle).coerceAtLeast(0)) { whole.place(0, -handle) }
    }
    Steps(listOf(null) + path.pages, path::back, under) { route -> if (route == null) root() else page(route) }
}

/** The actions for one thing, under a [head] that says which. It takes the place of a menu too long to be read at a glance. */
@Composable
fun ActionSheet(open: Boolean, onClose: () -> Unit, head: @Composable () -> Unit, actions: @Composable () -> Unit) {
    if (!open) return
    SheetFrame(onClose) { path ->
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 8.dp)) {
            head()
            Actions(path.close, roomy = true, actions)
        }
    }
}

/** Lets the sheet show under the phone's gesture line, which is drawn to be seen on it. A sheet is a window of its own. */
@Composable
private fun SheetMarks() {
    val view = LocalView.current
    val light = !Theme.dark
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = light
    }
}

/**
 * One page of a sheet, which is one of [Steps]: its title, after the way back where there is one, over content that scrolls
 * when it is taller than the screen. The sheet follows as that gets taller or shorter.
 */
@Composable
fun StackPage(title: String, content: @Composable ColumnScope.() -> Unit) {
    val back = LocalStepBack.current
    Column(Modifier.fillMaxWidth().padding(top = HANDLE).verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = if (back != null) 4.dp else Theme.gutter, end = Theme.gutter, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (back != null) BackButton(back)
            Text(title, Modifier.padding(start = if (back != null) 4.dp else 0.dp).semantics { heading() }, style = Type.titleLarge, color = Theme.title)
        }
        Column(Modifier.fillMaxWidth().animateContentSize(tween(GROWS)).padding(horizontal = Theme.gutter).padding(bottom = 20.dp), content = content)
    }
}

/** How long a sheet takes to follow the height of its content in milliseconds, which is material3's `BottomSheetAnimationSpec`. */
private const val GROWS = 300

/**
 * Rows that belong together. They lie on the page itself and reach over its gutter to both edges of the screen, so
 * their words stand in line with the title and a touch lights up the whole width.
 */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.layout { rows, room ->
        val out = Theme.gutter.roundToPx()
        val wide = room.maxWidth + out * 2
        val placed = rows.measure(room.copy(minWidth = wide, maxWidth = wide))
        layout(room.maxWidth, placed.height) { placed.place(-out, 0) }
    },
    content = content,
)

/** Fields to fill in, one under the other. */
@Composable
fun Fields(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), content = content)

/** The words under a panel that say what it is for. */
@Composable
fun PanelNote(text: String) = Text(text, Modifier.padding(vertical = 8.dp), style = Type.bodyMedium, color = Theme.muted)

/**
 * Material's button across the width: in the accent for the main choice, tonal for another. While [busy] a ring turns in
 * place of its title and it takes no taps.
 */
@Composable
fun CapsuleButton(title: String, modifier: Modifier = Modifier, filled: Boolean = true, busy: Boolean = false, enabled: Boolean = true, action: () -> Unit) {
    val room = modifier.fillMaxWidth().heightIn(min = 48.dp)
    val face: @Composable RowScope.() -> Unit = {
        val words = stringResource(R.string.settings_typeface_loading)
        if (busy) {
            CircularProgressIndicator(Modifier.size(20.dp).semantics { contentDescription = words }, LocalContentColor.current, 2.dp)
        } else {
            Text(title, style = Type.labelLarge, textAlign = TextAlign.Center)
        }
    }
    if (filled) Button(action, room, enabled && !busy, content = face) else FilledTonalButton(action, room, enabled && !busy, content = face)
}

/** Why something the listener asked for did not go through, over the form they asked with. */
@Composable
fun FailureNote(text: String) {
    Row(
        Modifier.fillMaxWidth().background(Theme.danger.copy(alpha = 0.14f), Radius.card).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(R.drawable.ic_circle_alert, 20.dp, Theme.danger)
        Text(text, style = Type.bodyMedium, color = Theme.body)
    }
}

/** Material's text field with its [prompt] as the label. A [secret] one is hidden until the listener asks to see it. */
@Composable
fun PanelField(
    value: String,
    onChange: (String) -> Unit,
    prompt: String,
    secret: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
    action: ImeAction = ImeAction.Next,
    onDone: () -> Unit = {},
) {
    var seen by remember { mutableStateOf(false) }
    val eye: @Composable () -> Unit = {
        RoundButton(if (seen) R.drawable.ic_eye_off else R.drawable.ic_eye, stringResource(if (seen) R.string.password_hide else R.string.password_show), tint = Theme.muted) { seen = !seen }
    }
    TextField(
        value, onChange, Modifier.fillMaxWidth(),
        label = { Text(prompt, Modifier.fadesOut(prompt), style = LocalTextStyle.current.oneLine, maxLines = 1, softWrap = false) },
        singleLine = true,
        trailingIcon = eye.takeIf { secret },
        visualTransformation = if (secret && !seen) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
            keyboardType = if (secret) KeyboardType.Password else keyboard, imeAction = action,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }, onGo = { onDone() }),
        shape = Radius.card,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Theme.fill, unfocusedContainerColor = Theme.fill, focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent, unfocusedLabelColor = Theme.muted,
        ),
    )
}

/** A row of a panel that opens a page, with what is set there under its name. */
@Composable
fun LinkRow(title: String, @DrawableRes icon: Int? = null, value: String = "", faces: Boolean = false, run: () -> Unit) =
    PanelRow(title, Modifier.rowPressable(onClick = run), value, icon, faces)

/** A row of a panel that is one of the choices, of which one is taken or, with [several], any number. */
@Composable
fun ChoiceRow(title: String, chosen: Boolean, detail: String = "", several: Boolean = false, run: () -> Unit) {
    val touch = if (several) Modifier.clip(RowShape).toggleable(chosen, role = Role.Checkbox) { run() } else Modifier.clip(RowShape).selectable(chosen, role = Role.RadioButton, onClick = run)
    PanelRow(title, touch, detail, lead = { if (several) Checkbox(chosen, null) else RadioButton(chosen, null) })
}

/** A row of a panel that is on or off. */
@Composable
fun ToggleRow(title: String, on: Boolean, detail: String = "", @DrawableRes icon: Int? = null, change: (Boolean) -> Unit) {
    PanelRow(title, Modifier.clip(RowShape).toggleable(on, role = Role.Switch, onValueChange = change), detail, icon) {
        val palette = playingPalette
        Switch(
            on, null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.ink, checkedTrackColor = palette.accent, uncheckedThumbColor = Theme.muted,
                uncheckedTrackColor = Theme.fill, uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

/**
 * The shape of every row of a panel. [lead] stands before the words where an [icon] is not enough. Among rows that begin
 * with a face it is one of the [faces], and its icon stands in the middle of where theirs are.
 */
@Composable
fun PanelRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String = "",
    @DrawableRes icon: Int? = null,
    faces: Boolean = false,
    lead: @Composable () -> Unit = {},
    end: @Composable () -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = if (faces) Theme.gutter else Theme.inset, end = Theme.inset).padding(vertical = if (faces) 8.dp else 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        lead()
        icon?.let { Box(if (faces) Modifier.size(40.dp) else Modifier, contentAlignment = Alignment.Center) { Icon(it, 24.dp, Theme.body) } }
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.bodyLarge, color = Theme.title)
            if (detail.isNotEmpty()) Text(detail, style = Type.bodyMedium, color = Theme.muted)
        }
        end()
    }
}

/** A row of a panel that is set to one of several [choices] in a dialog, with the taken one under its name. Each may have a line of [details]. */
@Composable
fun PickRow(title: String, choices: List<String>, chosen: Int, details: List<String> = emptyList(), pick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val value = listOfNotNull(choices.getOrNull(chosen), details.getOrNull(chosen)).filter(String::isNotEmpty).joinToString(" · ")
    PanelRow(title, Modifier.rowPressable { open = true }, value)
    if (!open) return
    Asking({ open = false }, title, confirm = {}) {
        Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
            choices.forEachIndexed { index, choice ->
                Row(
                    Modifier.fillMaxWidth().clip(Radius.thumb).selectable(index == chosen, role = Role.RadioButton) {
                        open = false
                        pick(index)
                    }.heightIn(min = if (details.isEmpty()) 48.dp else 56.dp).padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(index == chosen, null)
                    Column {
                        Text(choice, style = Type.bodyLarge, color = Theme.title)
                        details.getOrNull(index)?.takeIf(String::isNotEmpty)?.let { Text(it, style = Type.bodyMedium, color = Theme.muted) }
                    }
                }
            }
        }
    }
}

@Composable
fun sliderColours(): SliderColors = SliderDefaults.colors(
    thumbColor = playingPalette.accent, activeTrackColor = playingPalette.accent, inactiveTrackColor = Theme.track,
)

/** Material's dialog. The system shows nothing of its own as the gesture for going back takes a dialog, so this one gets as small as a page does. */
@Composable
private fun Asking(onClose: () -> Unit, title: String, confirm: @Composable () -> Unit, text: (@Composable () -> Unit)?) {
    val way = remember { BackWay() }
    AlertDialog(
        onDismissRequest = onClose,
        modifier = Modifier.graphicsLayer { way.shrink(this) },
        title = {
            way.Follow(back = onClose)
            Text(title, style = Type.headlineSmall, color = Theme.title)
        },
        text = text,
        confirmButton = confirm,
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.common_cancel)) } },
        containerColor = Theme.slab,
    )
}

/** Asks once before something is done, in the colour of a warning unless [tint] says it takes nothing away. */
@Composable
fun Question(title: String, detail: String?, confirm: String, onClose: () -> Unit, tint: Color = Theme.danger, act: () -> Unit) = Asking(
    onClose, title,
    confirm = {
        TextButton({
            onClose()
            act()
        }) { Text(confirm, color = tint) }
    },
    text = detail?.let { { Text(it, style = Type.bodyMedium, color = Theme.muted) } },
)
