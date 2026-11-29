package io.github.igarashitm.shadowcast.playback

import io.github.igarashitm.shadowcast.playback.ControllerPolicy.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerPolicyTest {
    private val own = "io.github.igarashitm.shadowcast"
    private val release = ControllerPolicy.Host(own, debuggable = false)
    private val debug = ControllerPolicy.Host(own, debuggable = true)

    private val autoKey = "fdb00c43dbde8b51cb312aa81d3b5fa17713adb94b28f598d77f8eb89daceedf"
    private val wearKey = "85cd5973541be6f477d847a0bcc6aa2527684b819cd5968529664cb07157b6fe"
    private val platformKey = "aa".repeat(32)
    private val strangerKey = "bb".repeat(32)

    private fun caller(name: String, trusted: Boolean = false, vararg keys: String) =
        ControllerPolicy.Caller(name, trusted) { pkg ->
            when (pkg) {
                name -> keys.toSet()
                ControllerPolicy.PLATFORM_PACKAGE -> setOf(platformKey)
                else -> emptySet()
            }
        }

    private fun unread(name: String, trusted: Boolean) =
        ControllerPolicy.Caller(name, trusted) { error("certificates read for $name") }

    @Test
    fun theAppAndWhatAndroidVouchesForConnectWithoutReadingCertificates() {
        assertEquals(Verdict.OWN_APP, ControllerPolicy.judge(unread(own, false), release))
        assertEquals(
            "System UI, Bluetooth, Wear companions",
            Verdict.TRUSTED,
            ControllerPolicy.judge(unread("com.android.bluetooth", true), release),
        )
        assertEquals(
            "legacy platform controllers (Bluetooth buttons)",
            Verdict.LEGACY,
            ControllerPolicy.judge(unread(ControllerPolicy.LEGACY_PACKAGE, false), release),
        )
        assertEquals(
            "an allow-listed app Android vouches for",
            Verdict.TRUSTED,
            ControllerPolicy.judge(unread("com.google.android.projection.gearhead", true), release),
        )
    }

    @Test
    fun allowListedAppsConnectWithTheirKnownCertificates() {
        val auto = caller("com.google.android.projection.gearhead", false, strangerKey, autoKey)
        assertEquals(Verdict.ALLOWED, ControllerPolicy.judge(auto, release))
        val wear = caller("com.google.android.wearable.app", false, wearKey)
        assertEquals(Verdict.ALLOWED, ControllerPolicy.judge(wear, release))
    }

    @Test
    fun aKnownPackageWithAnUnknownSignatureIsTreatedAsUnknown() {
        val lookAlike = caller("com.google.android.projection.gearhead", false, strangerKey)
        assertEquals(Verdict.UNKNOWN_SIGNATURE, ControllerPolicy.judge(lookAlike, release))
        assertFalse(Verdict.UNKNOWN_SIGNATURE.allowed)
        assertEquals(
            "another allow-listed app's key",
            Verdict.UNKNOWN_SIGNATURE,
            ControllerPolicy.judge(caller("com.google.android.wearable.app", false, autoKey), release),
        )
        assertEquals(
            "no certificates (not installed, or the uid doesn't own the name)",
            Verdict.UNKNOWN_SIGNATURE,
            ControllerPolicy.judge(caller("com.google.android.googlequicksearchbox"), release),
        )
    }

    @Test
    fun systemUiMustBeSignedWithThePlatformKey() {
        assertEquals(
            Verdict.ALLOWED,
            ControllerPolicy.judge(caller("com.android.systemui", false, platformKey), release),
        )
        assertEquals(
            Verdict.UNKNOWN_SIGNATURE,
            ControllerPolicy.judge(caller("com.android.systemui", false, strangerKey), release),
        )
        val unsigned = ControllerPolicy.Caller("com.android.systemui", false) { emptySet() }
        assertEquals(Verdict.UNKNOWN_SIGNATURE, ControllerPolicy.judge(unsigned, release))
    }

    @Test
    fun theMedia3TestAppConnectsToDebugBuildsOnly() {
        val testApp = caller("androidx.media3.testapp.controller", false, strangerKey)
        assertEquals(Verdict.ALLOWED, ControllerPolicy.judge(testApp, debug))
        assertEquals(Verdict.UNKNOWN_SIGNATURE, ControllerPolicy.judge(testApp, release))
    }

    @Test
    fun anyOtherAppIsRejected() {
        for (name in listOf("com.example.snooper", "$own.fake", "")) {
            assertEquals(name, Verdict.UNKNOWN, ControllerPolicy.judge(caller(name, false, autoKey), debug))
        }
        assertFalse(Verdict.UNKNOWN.allowed)
    }

    @Test
    fun digestsAreNormalisedFromTheColonForm() {
        val keys = ControllerPolicy.Signing.Keys("AB:cd:01")
        assertEquals(setOf("abcd01"), keys.digests)
        for ((name, signing) in ControllerPolicy.ALLOWED) {
            if (signing is ControllerPolicy.Signing.Keys) {
                assertTrue(name, signing.digests.all { it.length == 64 && it.all { c -> c in "0123456789abcdef" } })
            }
        }
    }
}
