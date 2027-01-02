package org.sonorahq.sonora.views.player

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class OutputsTest {
    private val speaker = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER to "Phone speaker"
    private val ear = AudioDeviceInfo.TYPE_BUILTIN_EARPIECE to "Phone"
    private val bluetooth = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP to "WH-1000XM5"
    private val usb = AudioDeviceInfo.TYPE_USB_HEADSET to "USB DAC"
    private val wired = AudioDeviceInfo.TYPE_WIRED_HEADPHONES to "Buds"

    @Test
    fun thePhoneSpeakerIsNamedWhenItIsAllThereIs() {
        assertEquals("This phone", pickExternalOutputName(listOf(speaker, ear), "This phone"))
        assertEquals("This phone", pickExternalOutputName(emptyList(), "This phone"))
    }

    @Test
    fun bluetoothIsPreferredOverAUsbDacAndAWire() {
        assertEquals("WH-1000XM5", pickExternalOutputName(listOf(speaker, wired, usb, bluetooth), "This phone"))
    }

    @Test
    fun aUsbDacIsPreferredOverAWire() {
        assertEquals("USB DAC", pickExternalOutputName(listOf(speaker, wired, usb), "This phone"))
        assertEquals("Dock", pickExternalOutputName(listOf(speaker, AudioDeviceInfo.TYPE_USB_DEVICE to "Dock", wired), "This phone"))
    }

    @Test
    fun aWireIsNamedOverThePhoneSpeaker() {
        assertEquals("Buds", pickExternalOutputName(listOf(speaker, wired), "This phone"))
        assertEquals("Buds", pickExternalOutputName(listOf(ear, AudioDeviceInfo.TYPE_WIRED_HEADSET to "Buds", speaker), "This phone"))
    }

    @Test
    fun aDeviceWithNoNameIsPassedOver() {
        val blank = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP to "   "
        assertEquals("Buds", pickExternalOutputName(listOf(speaker, blank, wired), "This phone"))
        assertEquals("This phone", pickExternalOutputName(listOf(speaker, blank, AudioDeviceInfo.TYPE_USB_HEADSET to "\t"), "This phone"))
    }
}
