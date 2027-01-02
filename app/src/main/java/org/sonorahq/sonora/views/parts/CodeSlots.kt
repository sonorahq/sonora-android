package org.sonorahq.sonora.views.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.byValue
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.tabular

/** Two groups of code slots backed by a single field for typing and pasting. [accepts] decides what a slot can hold. */
@Composable
fun CodeSlots(
    state: TextFieldState,
    slots: Int,
    label: String,
    keyboard: KeyboardType,
    onDone: () -> Unit,
    accepts: (Char) -> Boolean,
) {
    var typing by remember { mutableStateOf(false) }
    // The slots show where the next character goes, and a handle on a field nobody sees would hang in the air.
    CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(Color.Transparent, Color.Transparent)) {
        BasicTextField(
            state,
            Modifier.onFocusChanged { typing = it.isFocused }.semantics { contentDescription = label },
            inputTransformation = InputTransformation.byValue { before, proposed ->
                val again = before.length == slots && proposed.length > slots && proposed.startsWith(before)
                val code = (if (again) proposed.drop(slots) else proposed).filter(accepts).take(slots)
                if (code.contentEquals(proposed)) proposed else code
            },
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Go),
            onKeyboardAction = { onDone() },
            decorator = TextFieldDecorator { field ->
                val code = state.text
                Box {
                    // The field has to be laid out for a long press to offer what was copied.
                    Box(Modifier.alpha(0f)) { field() }
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                        repeat(slots) { index ->
                            if (index == slots / 2) Spacer(Modifier.width(2.dp))
                            val next = typing && index == code.length.coerceAtMost(slots - 1)
                            Box(
                                Modifier
                                    .weight(1f, fill = false)
                                    .widthIn(max = 46.dp)
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .background(if (next) Theme.tone.copy(alpha = 0.18f) else Theme.fill, Radius.thumb),
                                contentAlignment = Alignment.Center,
                            ) { Text(code.getOrNull(index)?.uppercaseChar()?.toString().orEmpty(), style = Type.titleLarge.tabular(), color = Theme.title) }
                        }
                    }
                }
            },
        )
    }
}
