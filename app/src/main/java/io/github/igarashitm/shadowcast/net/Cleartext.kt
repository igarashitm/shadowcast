package io.github.igarashitm.shadowcast.net

/**
 * Which hosts Shadowcast may reach over plain http, everywhere it would otherwise upgrade an address
 * to https ([Http.toHttps], `FeedUrls.normalize`). It mirrors the network security config, set once
 * at startup: release builds permit no host, debug builds permit `10.0.2.2`, the emulator's address
 * for its host, where `scripts/demo/` serves the test podcast as a feed (#75). Defaults to none, so
 * JVM tests and anything before startup keep the https-only behavior.
 */
object Cleartext {
    @Volatile
    var permitted: (host: String) -> Boolean = { false }
}
