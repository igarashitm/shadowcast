package io.github.igarashitm.shadowcast.playback

/**
 * Which apps may connect to the playback service (#48), now that it's exported for Android Auto
 * and Wear OS.
 *
 * Security review. A connected controller can do what a media controller does: play, pause,
 * seek, skip and repeat phrases, toggle hands-free shadowing, browse the library tree (Up Next,
 * downloads, podcasts, recent), search it by voice and play an episode from it. It sees what a car
 * screen shows: episode and podcast titles, durations, played marks and artwork; never transcripts,
 * files or their paths (browse items carry no file URI, and a played episode is resolved inside the
 * service), and nothing it sends reaches the network. Artwork is served through a provider that
 * isn't exported, read only by the app it was granted to ([ArtworkProvider]). That is still the
 * user's listening history, so only these connect:
 * - the app itself (the player screen and the media notification);
 * - controllers Android vouches for ([Caller.trusted]: System UI, Bluetooth, apps holding
 *   MEDIA_CONTENT_CONTROL or an enabled notification listener, which is how Wear OS companions
 *   bridge a watch's controls);
 * - the platform session's legacy controllers ([LEGACY_PACKAGE]): they reach the session only
 *   through a token Android hands to such trusted apps, and Media3 drops their commands (headset
 *   and car Bluetooth buttons) if they are rejected;
 * - the apps in [ALLOWED], by package name **and** signing certificate (#67): Android Auto and its
 *   simulator, Google Assistant (phone and car, for "play … on Shadowcast") and the Wear OS app,
 *   each with the keys Google's UAMP sample lists (`allowed_media_browser_callers.xml`); System UI
 *   when it's signed with the platform key, which differs per device maker; and Media3's
 *   controller test app in debuggable builds only, since everyone signs their own copy.
 *
 * A package name alone isn't enough because a look-alike installed while the real app is absent
 * (Android Auto isn't preinstalled on most phones) could claim it. An allow-listed name with any
 * other certificate is treated like an unknown app.
 */
object ControllerPolicy {
    const val LEGACY_PACKAGE = "android.media.session.MediaController"

    /** The package whose signing certificate is the device's platform key. */
    const val PLATFORM_PACKAGE = "android"

    /** A connecting controller; [signatures] are the hex SHA-256 digests of its certificates. */
    class Caller(val packageName: String, val trusted: Boolean, val signatures: (String) -> Set<String>)

    /** The app the service runs in. */
    class Host(val ownPackage: String, val debuggable: Boolean)

    /** How an allow-listed package must be signed. */
    sealed interface Signing {
        /** With one of these certificates (lower-case hex SHA-256 digests). */
        class Keys(vararg digests: String) : Signing {
            val digests: Set<String> = digests.map { it.replace(":", "").lowercase() }.toSet()
        }

        /** With the device's platform key. */
        data object Platform : Signing

        /** Any certificate, but only in a debuggable build of this app. */
        data object DebugBuildsOnly : Signing
    }

    enum class Verdict(val allowed: Boolean) {
        OWN_APP(true),
        TRUSTED(true),
        LEGACY(true),
        ALLOWED(true),
        UNKNOWN_SIGNATURE(false),
        UNKNOWN(false),
    }

    private const val GOOGLE_TEST = "1975b2f17177bc89a5dff31f9e64a6cae281a53dc1d1d59b1d147fe1c82afa00"

    val ALLOWED: Map<String, Signing> = mapOf(
        "com.google.android.projection.gearhead" to Signing.Keys(
            GOOGLE_TEST,
            "70811a3eacfd2e83e18da9bfede52df16ce91f2e69a44d21f18ab66991130771",
            "fdb00c43dbde8b51cb312aa81d3b5fa17713adb94b28f598d77f8eb89daceedf",
            "1ca8dcc0bed3cbd872d2cb791200c0292ca9975768a82d676b8b424fb65b5295",
        ),
        "com.google.android.autosimulator" to Signing.Keys(GOOGLE_TEST),
        "com.google.android.googlequicksearchbox" to Signing.Keys(
            GOOGLE_TEST,
            "f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83",
        ),
        "com.google.android.carassistant" to Signing.Keys(
            "17e28111062f97a860797a83705bf82c7cc02935566d4622bc4ecfee1bebf815",
            "74b6fbf710e8d90d44d340125889b42306a62c4379d0e5a66220e3a68abf90e2",
        ),
        "com.google.android.wearable.app" to Signing.Keys(
            "69d072169a2c6b2f5acc590ce433a11ac3df551adfee5d5f63c083b722762e19",
            "85cd5973541be6f477d847a0bcc6aa2527684b819cd5968529664cb07157b6fe",
        ),
        "com.android.systemui" to Signing.Platform,
        "androidx.media3.testapp.controller" to Signing.DebugBuildsOnly,
    )

    /**
     * Decides on [caller]. Certificates are read (through [Caller.signatures]) only for an
     * allow-listed package that Android doesn't already vouch for.
     */
    fun judge(caller: Caller, host: Host): Verdict {
        val name = caller.packageName
        return when {
            name == host.ownPackage -> Verdict.OWN_APP

            caller.trusted -> Verdict.TRUSTED

            name == LEGACY_PACKAGE -> Verdict.LEGACY

            else -> when (val signing = ALLOWED[name]) {
                null -> Verdict.UNKNOWN
                else -> if (signedAs(signing, caller, host)) Verdict.ALLOWED else Verdict.UNKNOWN_SIGNATURE
            }
        }
    }

    private fun signedAs(signing: Signing, caller: Caller, host: Host): Boolean = when (signing) {
        is Signing.Keys -> caller.signatures(caller.packageName).any { it in signing.digests }

        Signing.Platform -> {
            val own = caller.signatures(caller.packageName)
            own.isNotEmpty() && own.any { it in caller.signatures(PLATFORM_PACKAGE) }
        }

        Signing.DebugBuildsOnly -> host.debuggable
    }
}
