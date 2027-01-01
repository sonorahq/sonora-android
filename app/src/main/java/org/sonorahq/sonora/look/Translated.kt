package org.sonorahq.sonora.look

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/** [text] in the listener's language where the core names it by a Fluent key, and as it is where a service wrote it. */
fun Resources.translated(text: String): String = Keys[text]?.let(::getString) ?: text

/** [text] in the listener's language where the core names it by a Fluent key, and as it is where a service wrote it. */
@Composable
fun translated(text: String): String {
    // Read so that the text follows a change of the language.
    LocalConfiguration.current
    return LocalContext.current.resources.translated(text)
}
