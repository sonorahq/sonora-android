package org.sonorahq.sonora.model

import android.content.Context
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import kotlin.math.roundToInt

/**
 * The phone's volume for music in percent, which other devices of the listener show and set. [tell] hears of every
 * change, whoever made it, and of the volume there is at first.
 */
class Loudness(context: Context, private val tell: (Int) -> Unit) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val most = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    private var told = -1

    init {
        val main = Handler(Looper.getMainLooper())
        // The volume is among the settings of the system, which tells of all of them alike.
        val changes = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = look()
        }
        context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, changes)
        // Every speaker and every pair of headphones has a volume of its own.
        val outputs = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = look()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = look()
        }
        audio.registerAudioDeviceCallback(outputs, main)
        look()
    }

    private fun look() {
        val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (now == told) return
        told = now
        tell((now * 100f / most).roundToInt())
    }

    fun set(percent: Int) {
        try {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (percent * most / 100f).roundToInt(), 0)
        } catch (error: SecurityException) {
            // The system allows it to nobody while the phone may not be disturbed.
            Log.i("sonora", "the volume stays as it is: $error")
        }
        look()
    }
}
