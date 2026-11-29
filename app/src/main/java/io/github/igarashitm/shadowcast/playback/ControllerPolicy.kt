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
 * - controllers Android vouches for ([trusted]: System UI, Bluetooth, apps holding
 *   MEDIA_CONTENT_CONTROL or an enabled notification listener, which is how Wear OS companions
 *   bridge a watch's controls);
 * - the platform session's legacy controllers ([LEGACY_PACKAGE]): they reach the session only
 *   through a token Android hands to such trusted apps, and Media3 1.8 drops their commands
 *   (headset and car Bluetooth buttons) if they are rejected;
 * - by package name ([ALLOWED]): Android Auto and its simulator, Google Assistant (phone and car,
 *   for "play … on Shadowcast"), the Wear OS app, System UI, and Media3's controller test app.
 *
 * Package names are unique on a device and set by the installer, so another app can't claim one
 * while the real one is installed. Checking signing certificates too (as Google's UAMP sample does)
 * would also cover a look-alike installed in its place; that's left for the owner to decide.
 */
object ControllerPolicy {
    const val LEGACY_PACKAGE = "android.media.session.MediaController"

    val ALLOWED = setOf(
        "com.google.android.projection.gearhead",
        "com.google.android.autosimulator",
        "com.google.android.googlequicksearchbox",
        "com.google.android.carassistant",
        "com.google.android.wearable.app",
        "com.android.systemui",
        "androidx.media3.testapp.controller",
    )

    fun allows(packageName: String, ownPackage: String, trusted: Boolean): Boolean =
        packageName == ownPackage || trusted || packageName == LEGACY_PACKAGE || packageName in ALLOWED
}
