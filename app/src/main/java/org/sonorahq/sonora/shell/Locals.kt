package org.sonorahq.sonora.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import org.sonorahq.sonora.look.Palette
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.model.AppModel

/** The app's state, for every view. */
val LocalApp = staticCompositionLocalOf<AppModel> { error("no app") }

/** The page a view is on, or null on the first page of a tab. */
val LocalCard = compositionLocalOf<PageCard?> { null }

/** The pages open in the tab a view belongs to. */
val LocalStack = compositionLocalOf<CardStack?> { null }

/** The cover of the link around a view, which a page can grow out of. */
val LocalSource = compositionLocalOf<CardSource?> { null }

/** Whether a view is on the full player, which wears the colours of the cover whatever the pages are in. */
val LocalSleeve = staticCompositionLocalOf { false }

/** The colours of the playing cover, fit for the page around the view. */
val playingPalette: Palette
    @Composable get() = LocalApp.current.player.run { if (LocalSleeve.current) sleeve else palette }.on(Theme.dark)
