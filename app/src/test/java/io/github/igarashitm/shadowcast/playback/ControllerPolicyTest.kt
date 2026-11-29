package io.github.igarashitm.shadowcast.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerPolicyTest {
    private val own = "io.github.igarashitm.shadowcast"

    @Test
    fun theAppAndwhatAndroidVouchesForConnect() {
        assertTrue(ControllerPolicy.allows(own, own, trusted = false))
        assertTrue(
            "System UI, Bluetooth, legacy platform controllers",
            ControllerPolicy.allows("com.android.bluetooth", own, trusted = true),
        )
    }

    @Test
    fun androidAutoAndWearConnectByName() {
        assertTrue(ControllerPolicy.allows("com.google.android.projection.gearhead", own, trusted = false))
        assertTrue(ControllerPolicy.allows("com.google.android.wearable.app", own, trusted = false))
        assertTrue(
            "Assistant",
            ControllerPolicy.allows("com.google.android.googlequicksearchbox", own, trusted = false),
        )
        assertTrue(
            "legacy platform controllers (Bluetooth buttons)",
            ControllerPolicy.allows(ControllerPolicy.LEGACY_PACKAGE, own, false),
        )
        assertTrue(
            "other Wear companions connect as trusted",
            ControllerPolicy.allows("com.google.android.apps.wear.companion", own, true),
        )
    }

    @Test
    fun anyOtherAppIsRejected() {
        assertFalse(ControllerPolicy.allows("com.example.snooper", own, trusted = false))
        assertFalse(ControllerPolicy.allows("io.github.igarashitm.shadowcast.fake", own, trusted = false))
        assertFalse(ControllerPolicy.allows("", own, trusted = false))
    }
}
