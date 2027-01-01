package org.sonorahq.sonora.views.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.R
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.shell.playingPalette

/** The search inside a page's list. */
class Finding {
    var open by mutableStateOf(false)
        private set
    var query by mutableStateOf("")

    /** What is looked for, or nothing while the search is closed. */
    val words: String get() = if (open) query.trim() else ""

    fun start() {
        open = true
    }

    fun stop() {
        open = false
        query = ""
    }
}

/** The app bar of a page while its list is searched, with the page's own [tool] still there. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FindBar(finding: Finding, tool: @Composable () -> Unit = {}) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TopAppBar(
        title = { Typing(finding.query, { finding.query = it }, stringResource(R.string.common_search), Modifier.fillMaxWidth(), focus) },
        navigationIcon = { BackButton(finding::stop) },
        actions = {
            if (finding.query.isNotEmpty()) RoundButton(R.drawable.ic_x, stringResource(R.string.common_clear)) { finding.query = "" }
            tool()
        },
        colors = barColours(Color.Transparent),
    )
}

/** The glass at the start of a search that is still empty. */
val DefaultLead: @Composable () -> Unit = { Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Icon(R.drawable.ic_search, 24.dp, Theme.muted) } }

/** Material's search bar: a round field with [lead] at its start and what [end] adds after the cross that clears it. */
@Composable
fun SearchField(
    value: String,
    onChange: (String) -> Unit,
    prompt: String,
    modifier: Modifier = Modifier,
    focus: FocusRequester = remember { FocusRequester() },
    onSearch: () -> Unit = {},
    lead: @Composable () -> Unit = DefaultLead,
    end: @Composable () -> Unit = {},
    /** How far the system's gesture for going back has come, which takes away what is typed. */
    way: BackWay? = null,
) {
    Row(modifier.fillMaxWidth().background(Theme.surface, CircleShape).height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        lead()
        Typing(value, onChange, prompt, Modifier.weight(1f).padding(start = 8.dp).graphicsLayer { way?.pale(this) }, focus, onSearch)
        if (value.isNotEmpty()) {
            RoundButton(R.drawable.ic_x, stringResource(R.string.common_clear), tint = Theme.muted) {
                onChange("")
                focus.requestFocus()
            }
        }
        end()
    }
}

/** The line of a search that is typed in, with [prompt] while it is empty. */
@Composable
private fun Typing(value: String, onChange: (String) -> Unit, prompt: String, modifier: Modifier, focus: FocusRequester, onSearch: () -> Unit = {}) {
    val keyboard = LocalSoftwareKeyboardController.current
    BasicTextField(
        value, onChange,
        modifier.focusRequester(focus).semantics { contentDescription = prompt },
        singleLine = true,
        textStyle = Type.bodyLarge.copy(color = Theme.title),
        cursorBrush = SolidColor(playingPalette.accent),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            keyboard?.hide()
            onSearch()
        }),
    ) { field ->
        Box(contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Line(prompt, Type.bodyLarge, Theme.muted)
            field()
        }
    }
}
