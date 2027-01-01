package org.sonorahq.sonora.look

import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import org.sonorahq.sonora.R

/** Every colour of a page, in one set for dark pages and one for light ones. The names are those of [Theme]. */
@Immutable
class Colours private constructor(
    val dark: Boolean,
    val tone: Color,
    val background: Color,
    val surface: Color,
    val slab: Color,
    val lifted: Color,
    val danger: Color,
    val title: Color = tone.copy(alpha = 0.96f),
    val body: Color,
    val muted: Color,
    val faint: Color,
    val hairline: Color,
    val aside: Color = tone.copy(alpha = 0.76f),
    val fill: Color,
    val panel: Color,
    val track: Color = tone.copy(alpha = 0.13f),
    val mist: Color = tone.copy(alpha = 0.11f),
    val outline: Color,
) {
    /** The same set over other grounds, with everything drawn on them in [tone]. */
    private fun on(tone: Color, background: Color, surface: Color, slab: Color, lifted: Color) = Colours(
        dark, tone, background, surface, slab, lifted, danger,
        body = tone.copy(alpha = body.alpha), muted = tone.copy(alpha = muted.alpha), faint = tone.copy(alpha = faint.alpha),
        hairline = tone.copy(alpha = hairline.alpha), fill = tone.copy(alpha = fill.alpha), panel = tone.copy(alpha = panel.alpha),
        outline = tone.copy(alpha = outline.alpha),
    )

    companion object {
        /** The black pages, and the player whatever the pages are in. */
        val Dark = Colours(
            dark = true, tone = Color.White,
            background = Color.Black, surface = Color(0xFF1C1C1F), slab = Color(0xFF222225), lifted = Color(0xFF38383B), danger = Color(0xFFFF6B6B),
            body = Color.White.copy(alpha = 0.9f), muted = Color.White.copy(alpha = 0.64f), faint = Color.White.copy(alpha = 0.45f),
            hairline = Color.White.copy(alpha = 0.09f), outline = Color.White.copy(alpha = 0.08f), fill = Color.White.copy(alpha = 0.11f), panel = Color.White.copy(alpha = 0.06f),
        )
        private val Light = Colours(
            dark = false, tone = Color.Black,
            background = Color.White, surface = Color(0xFFF2F2F7), slab = Color(0xFFF7F7FA), lifted = Color(0xFFEBEBF0), danger = Color(0xFFC62828),
            body = Color.Black.copy(alpha = 0.88f), muted = Color.Black.copy(alpha = 0.6f), faint = Color.Black.copy(alpha = 0.4f),
            hairline = Color.Black.copy(alpha = 0.12f), outline = Color.Black.copy(alpha = 0.1f), fill = Color.Black.copy(alpha = 0.07f), panel = Color.Black.copy(alpha = 0.045f),
        )

        /**
         * The colours of the pages. The black ones take no tint, and neither do the light ones unless they are
         * [adaptive]. The others are the greys of the desktop's themes with the hue of the cover washed in.
         */
        fun of(dark: Boolean, amoled: Boolean, adaptive: Boolean, tint: Tint?): Colours {
            fun washed(grey: Int, strength: Float): Color {
                val saturation = if (tint == null) 0f else min(0.7f, tint.saturation * strength)
                return Color(ColorUtils.HSLToColor(floatArrayOf(tint?.hue ?: 0f, saturation, grey / 255f)))
            }
            return when {
                dark && amoled -> Dark
                dark -> Dark.on(washed(0xFA, TEXT), washed(0x0B, GROUND), washed(0x17, GROUND), washed(0x1E, GROUND), washed(0x2C, GROUND))
                adaptive -> Light.on(washed(0x0E, TEXT), washed(0xFA, GROUND), washed(0xEE, GROUND), washed(0xF4, GROUND), washed(0xFF, GROUND))
                else -> Light
            }
        }

        /** The colours of a [scheme] that the phone made of its wallpaper. On [amoled] black only the page itself stays without them. */
        fun of(scheme: ColorScheme, dark: Boolean, amoled: Boolean): Colours = (if (dark) Dark else Light).on(
            tone = scheme.onSurface, background = if (dark && amoled) Color.Black else scheme.surface, surface = scheme.surfaceContainer,
            slab = scheme.surfaceContainerHigh, lifted = scheme.surfaceContainerHighest,
        )

        /** How much of the cover's saturation goes into a ground and into a text. */
        private const val GROUND = 0.5f
        private const val TEXT = 0.12f
    }
}

/** The colours around a view. The player sets the dark ones for itself, since it lies on its cover's light. */
val LocalColours = staticCompositionLocalOf { Colours.Dark }

/** Which colours the listener wants the pages in. */
enum class ThemeChoice(@StringRes val title: Int) {
    System(R.string.theme_system),
    Light(R.string.theme_light),
    Dark(R.string.theme_dark),
}

/** Where the colours of the pages come from. The full player wears those of its cover either way. */
enum class ColourSource(@StringRes val title: Int) {
    Song(R.string.colours_song),

    /** The phone's own, which it makes of the wallpaper from Android 12 on. */
    System(R.string.colours_system),
    Neutral(R.string.colours_neutral),
    ;

    companion object {
        /** Those this phone has. */
        val offered: List<ColourSource> get() = entries.filter { it != System || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }
    }
}

/** The colours the phone made of its wallpaper, for its dark theme and its light one. */
@Immutable
class Wallpaper private constructor(private val night: ColorScheme, private val day: ColorScheme) {
    val palette = Palette(night.primary, night.onPrimary, light = Palette(day.primary, day.onPrimary))

    fun colours(dark: Boolean, amoled: Boolean): Colours = Colours.of(if (dark) night else day, dark, amoled)

    companion object {
        /** Reads them from the phone, or null where it has none. */
        fun of(context: Context): Wallpaper? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Wallpaper(dynamicDarkColorScheme(context), dynamicLightColorScheme(context)) else null
    }
}

/** The looks of the app, with the colours of the set around the view. Colours that follow the music come from [Palette]. */
object Theme {
    val dark: Boolean @Composable @ReadOnlyComposable get() = LocalColours.current.dark

    /** White on a dark page and black on a light one, for a shade that has no name here. */
    val tone: Color @Composable @ReadOnlyComposable get() = LocalColours.current.tone

    /** The page itself. The dark one is black that an OLED screen turns off for. */
    val background: Color @Composable @ReadOnlyComposable get() = LocalColours.current.background

    /** What a sheet, a field or a quiet button is made of. */
    val surface: Color @Composable @ReadOnlyComposable get() = LocalColours.current.surface

    /** The paint of a menu and of a short message. */
    val slab: Color @Composable @ReadOnlyComposable get() = LocalColours.current.slab
    val title: Color @Composable @ReadOnlyComposable get() = LocalColours.current.title
    val body: Color @Composable @ReadOnlyComposable get() = LocalColours.current.body
    val muted: Color @Composable @ReadOnlyComposable get() = LocalColours.current.muted
    val faint: Color @Composable @ReadOnlyComposable get() = LocalColours.current.faint
    val hairline: Color @Composable @ReadOnlyComposable get() = LocalColours.current.hairline

    /** The words of the player that are not the title, over whatever cover is behind them. */
    val aside: Color @Composable @ReadOnlyComposable get() = LocalColours.current.aside

    /** A quiet button on any ground. */
    val fill: Color @Composable @ReadOnlyComposable get() = LocalColours.current.fill

    /** Rows or fields that belong together. */
    val panel: Color @Composable @ReadOnlyComposable get() = LocalColours.current.panel

    /** What is still ahead on a slider. */
    val track: Color @Composable @ReadOnlyComposable get() = LocalColours.current.track

    /** A row that a finger carries. */
    val lifted: Color @Composable @ReadOnlyComposable get() = LocalColours.current.lifted

    /** What takes something away. */
    val danger: Color @Composable @ReadOnlyComposable get() = LocalColours.current.danger

    /** The colour of everything that is not here yet. */
    val mist: Color @Composable @ReadOnlyComposable get() = LocalColours.current.mist

    /** The line along the edge of a cover, without which a black one would vanish on a black page and a white one on a white page. */
    val outline: Color @Composable @ReadOnlyComposable get() = LocalColours.current.outline

    /** How thick that line is. */
    val rim = 1.dp

    /** The space between a page's edge and its content. */
    val gutter = 16.dp

    /** Where a row of words begins, with or without an icon before them. A touch lights it up from 8 dp on, which leaves the same room on both sides of the icon. */
    val inset = 24.dp
    val cardWidth = 156.dp

    /** The width of an artist's round picture on a shelf. */
    val face = 96.dp

    /** The height of a row with a cover, from one cover to the next. It grows with the listener's text. */
    val pitch: Dp
        @Composable @ReadOnlyComposable get() = 72.dp + 40.dp * max(0f, LocalDensity.current.fontScale - 1)
    val art = 56.dp
}

/** How round things are, by size, in dp. Nested corners are worked out from these. */
object Radius {
    const val HERO = 28f
    const val CARD = 16f
    const val THUMB = 12f

    val hero = RoundedCornerShape(HERO.dp)
    val card = RoundedCornerShape(CARD.dp)
    val thumb = RoundedCornerShape(THUMB.dp)
}

/** The desktop app's typeface, which only the lyrics are set in. Everything else takes the phone's own. */
val Inter = FontFamily(
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
)

/**
 * Material's type scale in the phone's own typeface, a little tighter and with a medium weight for whatever is a
 * heading. Nothing else in the app picks a size, apart from the lyrics.
 */
object Type {
    val displaySmall = style(36, 44, -0.4, FontWeight.Medium)
    val headlineMedium = style(28, 36, -0.3, FontWeight.Medium)
    val headlineSmall = style(24, 32, -0.2, FontWeight.Medium)
    val titleLarge = style(20, 26, -0.1, FontWeight.Medium)
    val titleMedium = style(16, 24, 0.0, FontWeight.Medium)
    val titleSmall = style(14, 20, 0.1, FontWeight.Medium)
    val bodyLarge = style(16, 24, 0.0)
    val bodyMedium = style(14, 20, 0.0)
    val bodySmall = style(12, 16, 0.1)
    val labelLarge = style(14, 20, 0.1, FontWeight.Medium)
    val labelMedium = style(12, 16, 0.5, FontWeight.Medium)
    val labelSmall = style(11, 16, 0.5, FontWeight.Medium)

    /** The same scale for the parts Material draws by itself. A page's app bar sets its title in the smaller headline, which is too small here. */
    val material = Typography(
        displaySmall = displaySmall, headlineMedium = headlineMedium, headlineSmall = headlineMedium,
        titleLarge = titleLarge, titleMedium = titleMedium, titleSmall = titleSmall,
        bodyLarge = bodyLarge, bodyMedium = bodyMedium, bodySmall = bodySmall,
        labelLarge = labelLarge, labelMedium = labelMedium, labelSmall = labelSmall,
    )

    /** One style, all of it in sp. */
    private fun style(size: Int, line: Int, tracking: Double, weight: FontWeight = FontWeight.Normal) = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = size.sp,
        lineHeight = line.sp,
        letterSpacing = tracking.sp,
        fontWeight = weight,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
}

/**
 * The app's own colours by the names Material's parts ask for, so none of them brings a tint of its own.
 */
fun Colours.roles(palette: Palette): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val quiet = fill.compositeOver(background)
    return base.copy(
        primary = palette.accent, onPrimary = palette.ink,
        primaryContainer = palette.accent.copy(alpha = 0.24f).compositeOver(background), onPrimaryContainer = title,
        inversePrimary = if (dark) palette.accent else Color.White,
        secondary = palette.accent, onSecondary = palette.ink, secondaryContainer = quiet, onSecondaryContainer = title,
        tertiary = palette.accent, onTertiary = palette.ink, tertiaryContainer = quiet, onTertiaryContainer = title,
        background = background, onBackground = title, surface = background, onSurface = title,
        surfaceVariant = quiet, onSurfaceVariant = muted, surfaceTint = Color.Transparent,
        surfaceDim = background, surfaceBright = lifted, surfaceContainerLowest = background, surfaceContainerLow = surface,
        surfaceContainer = slab, surfaceContainerHigh = slab, surfaceContainerHighest = lifted,
        inverseSurface = if (dark) lifted else Color(0xFF2C2C2F), inverseOnSurface = Color.White,
        outline = faint, outlineVariant = hairline, error = danger, onError = if (dark) Color.Black else Color.White,
        scrim = Color.Black,
    )
}

/** Puts [colours] around [content], for the app's own views and for Material's parts alike. */
@Composable
fun Dressed(colours: Colours, palette: Palette, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = remember(colours, palette) { colours.roles(palette) }, typography = Type.material) {
        CompositionLocalProvider(LocalColours provides colours, LocalContentColor provides colours.title, content = content)
    }
}

/** Digits that all take the same room, for a clock or a count that changes. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/** A length of time as a player shows it, `3:07` or `1:02:45`. */
fun clock(seconds: Double): String {
    val total = seconds.coerceAtLeast(0.0).toLong()
    val (hours, minutes, rest) = Triple(total / 3600, total % 3600 / 60, total % 60)
    return if (hours > 0) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, rest)
    } else {
        String.format(Locale.ROOT, "%d:%02d", minutes, rest)
    }
}

/** Milliseconds of the core as seconds. */
val ULong.seconds: Double get() = toDouble() / 1000

/** A total running time as a page's meta line shows it, `43m` or `1h 08m`. */
@Composable
fun runtime(milliseconds: Long): String {
    val minutes = (milliseconds / 60_000).toInt()
    return if (minutes >= 60) stringResource(R.string.runtime_hours, minutes / 60, "${minutes % 60}".padStart(2, '0')) else stringResource(R.string.runtime_short, maxOf(1, minutes))
}

/** The day by [pattern] in the listener's language, set as a heading. */
fun LocalDate.written(pattern: String, locale: Locale): String =
    format(DateTimeFormatter.ofPattern(pattern, locale)).replaceFirstChar { it.titlecase(locale) }

/** The month of the day, with its year where that is another one than now. */
fun LocalDate.month(locale: Locale): String = written(if (year == LocalDate.now().year) "LLLL" else "LLLL yyyy", locale)
