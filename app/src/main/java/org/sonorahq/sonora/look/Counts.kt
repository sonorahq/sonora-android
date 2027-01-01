package org.sonorahq.sonora.look

import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import org.sonorahq.sonora.R

/** A count as short as it can be, `812`, `1.2K` or `34M`. */
@Composable
fun short(count: ULong): String {
    val whole = count.toLong()
    val locale = LocalConfiguration.current.locales[0]

    /** So many of [unit] with one digit after the point, as long as there is room for it. */
    fun scaled(unit: Long): String {
        val tenths = whole * 10 / unit
        return if (tenths % 10 == 0L || tenths >= 100) "${tenths / 10}" else String.format(locale, "%.1f", tenths / 10.0)
    }
    return when {
        whole < 1_000 -> "$whole"
        whole < 1_000_000 -> stringResource(R.string.comments_count_thousands, scaled(1_000))
        else -> stringResource(R.string.comments_count_millions, scaled(1_000_000))
    }
}

/** Words about [count] things in the form the language has for so many, with the number itself written [short]. */
@Composable
fun counted(@PluralsRes words: Int, count: ULong): String = pluralStringResource(words, count.quantity, short(count))

/** The count as the plural rules of a language take it. The last digits decide, so a very large one keeps those. */
val ULong.quantity: Int get() = if (this < 1_000_000uL) toInt() else (this % 1_000_000uL + 1_000_000uL).toInt()

/** How long ago something was written, given in seconds since 1970, no closer than the services tell it. */
@Composable
fun age(written: Long): String {
    val minutes = ((System.currentTimeMillis() / 1000 - written).coerceAtLeast(0) / 60).toInt()
    val (hours, days) = minutes / 60 to minutes / (60 * 24)

    @Composable
    fun ago(@PluralsRes words: Int, count: Int) = pluralStringResource(words, count, count)
    return when {
        minutes == 0 -> stringResource(R.string.date_just_now)
        hours == 0 -> ago(R.plurals.comments_age_minutes, minutes)
        days == 0 -> ago(R.plurals.comments_age_hours, hours)
        days < 7 -> ago(R.plurals.comments_age_days, days)
        days < 30 -> ago(R.plurals.comments_age_weeks, days / 7)
        days < 365 -> ago(R.plurals.comments_age_months, days / 30)
        else -> ago(R.plurals.comments_age_years, days / 365)
    }
}
