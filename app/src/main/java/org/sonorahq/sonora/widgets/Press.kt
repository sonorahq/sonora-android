package org.sonorahq.sonora.widgets

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.net.Uri

private const val TILE = "tile"
private const val THERE = "there"

/** Names the tile [id] in an intent, both for a press and for the hint in the app. */
fun tileAddress(id: String): Uri = Uri.fromParts(TILE, id, null)

/**
 * What a button of a widget asks for. It tells what the widget showed, since the app may have slept or ended since it was
 * drawn and then know something else.
 */
class Press(
    val kind: Kind,
    /** The tile to play, or the one that plays the song again once it is in no queue. */
    val tile: String? = null,
    /** Whether the song was on another device. */
    val there: Boolean = false,
) {
    enum class Kind { Play, Pause, Next, Previous, Tile }

    /** Writes it into [intent]. */
    fun into(intent: Intent): Intent = intent.setAction(PREFIX + kind.name).putExtra(TILE, tile).putExtra(THERE, there)

    /** What the system sends when the button is pressed. No other app can change it or send to its receiver. */
    fun pending(context: Context): PendingIntent {
        val intent = into(Intent(context, WidgetReceiver::class.java)).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        // Two presses whose intents only differ in extras would be one to Android.
        if (kind == Kind.Tile) intent.setData(tileAddress(tile.orEmpty()))
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    companion object {
        private const val PREFIX = "org.sonorahq.sonora.widget."

        /** The press an [intent] holds, or null for one that holds none. */
        fun of(intent: Intent): Press? {
            val kind = Kind.entries.firstOrNull { intent.action == PREFIX + it.name } ?: return null
            return Press(kind, intent.getStringExtra(TILE) ?: intent.data?.takeIf { it.scheme == TILE }?.schemeSpecificPart, intent.getBooleanExtra(THERE, false))
        }

        /**
         * What the system sends for a tile of a list, which adds the address of that tile. Android lets nothing else be added:
         * the receiver and what it is asked for stay as they are here.
         */
        fun template(context: Context): PendingIntent {
            val intent = Intent(context, WidgetReceiver::class.java).setAction(PREFIX + Kind.Tile.name).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or OPEN)
        }

        /** Lets the system fill in a tile. Before Android 12 it always could. */
        val OPEN = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
    }
}
