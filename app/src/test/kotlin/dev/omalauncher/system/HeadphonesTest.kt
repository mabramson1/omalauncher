package dev.omalauncher.system

import android.bluetooth.BluetoothClass
import android.media.AudioDeviceInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadphonesTest {
    private val music = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP

    @Test fun earbudsCountAndCarsAndSpeakersDoNot() {
        assertTrue(Headphones.counts(music, BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET, null))
        assertTrue(Headphones.counts(music, BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES, null))
        assertTrue(Headphones.counts(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES, null))
        assertFalse(Headphones.counts(music, BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO, null))
        assertFalse(Headphones.counts(music, BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER, null))
        assertFalse(Headphones.counts(music, BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE, null))
        assertFalse(Headphones.counts(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO, null))
    }

    @Test fun anUnknownDeviceCountsOnlyWhenPicked() {
        assertFalse(Headphones.counts(music, null, null))
        assertTrue(Headphones.counts(music, null, true))
        assertTrue(Headphones.counts(music, BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO, true))
        assertFalse(Headphones.counts(music, BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES, false))
        assertFalse(Headphones.counts(AudioDeviceInfo.TYPE_BLE_HEADSET, null, false))
    }

    @Test fun aCableCountsAndThePhoneItselfNever() {
        assertTrue(Headphones.counts(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, null, null))
        assertTrue(Headphones.counts(AudioDeviceInfo.TYPE_USB_HEADSET, null, null))
        for (own in listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, AudioDeviceInfo.TYPE_HDMI)) assertFalse(Headphones.counts(own, null, true))
    }
}
