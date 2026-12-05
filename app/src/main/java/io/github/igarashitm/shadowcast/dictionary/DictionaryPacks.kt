package io.github.igarashitm.shadowcast.dictionary

/**
 * A dictionary pack Shadowcast can download (#50): built from Wiktionary or JMdict by the
 * dictpack repository's script and published there as a release asset, gzipped, pinned by
 * [url] and checked against [sha256] and [bytes] before it's unpacked. A pack without a [url] isn't
 * in the pinned release yet: it downloads from dictpack's newest release once its signed manifest
 * lists it. A pack can also be loaded from a file, for testing a new build before it's released.
 */
data class DictionaryPackInfo(
    val id: String,
    val name: String,
    val sourceLanguage: String,
    val targetLanguage: String,
    val url: String?,
    val bytes: Long,
    val sha256: String?,
    /** Shown on the credits screen and under every entry, as the licences ask. */
    val attribution: String,
)

object DictionaryPacks {
    const val WIKTIONARY_ATTRIBUTION = "From Wiktionary, by its contributors, CC BY-SA 4.0 and GFDL."

    /**
     * EDRDG's standard acknowledgement for software that uses JMdict, word for word, with the
     * links its licence asks for (edrdg.org/edrdg/licence.html, section 3).
     */
    const val JMDICT_ATTRIBUTION = "This package uses the JMdict/EDICT dictionary files. These files are the " +
        "property of the Electronic Dictionary Research and Development Group, and are used in conformance " +
        "with the Group's licence. https://www.edrdg.org/wiki/index.php/JMdict-EDICT_Dictionary_Project · " +
        "https://www.edrdg.org/edrdg/licence.html"

    /**
     * The dictpack release the app downloads. JMdict's licence asks apps to keep its data up to
     * date, so a newer release is pinned here from time to time (the release notes give each
     * pack's size and SHA-256).
     */
    const val RELEASE = "v2026.11.29"

    /** Where the updater asks for dictpack's newest release. */
    const val LATEST_RELEASE_API = "https://api.github.com/repos/igarashitm/dictpack/releases/latest"

    /**
     * dictpack's manifest signing key (ECDSA P-256, X.509 SubjectPublicKeyInfo, DER, Base64): the
     * public half of the key dictpack's release workflow signs with, also published there as
     * `dictpack-public.pem`. Only manifests signed by it are trusted.
     */
    const val SIGNING_KEY =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEr8IoUC0mqSW7Tfbazd7QKYd0VhI1M5yciUocHNPD6HoZXXWWH+B4o4hVbQQqfEBMQthNx9Kj8dltLNUqToYBgg=="
    private const val BASE = "https://github.com/igarashitm/dictpack/releases/download/$RELEASE"

    /**
     * The credit for an entry of a merged pack by its `source` (#82's en-ja: Japanese Wiktionary,
     * English Wiktionary's translation tables, JMdict reversed), so a card names only the sources
     * it shows; null for a source the app doesn't know.
     */
    fun attributionOf(source: String): String? = when (source) {
        "ja.wiktionary", "en.wiktionary" -> WIKTIONARY_ATTRIBUTION
        "jmdict" -> JMDICT_ATTRIBUTION
        else -> null
    }

    val ALL = listOf(
        DictionaryPackInfo(
            "en-en",
            "English (Wiktionary)",
            "en",
            "en",
            "$BASE/en-en.sqlite.gz",
            58_572_536,
            "72e771669c92a50adc2e64f192f3f6b9f6c7edc49de763f702ea8ebe40ab5dc1",
            WIKTIONARY_ATTRIBUTION,
        ),
        DictionaryPackInfo(
            "ja-ja",
            "日本語 (Wiktionary)",
            "ja",
            "ja",
            "$BASE/ja-ja.sqlite.gz",
            14_183_200,
            "d74f43e1158d465712857178218f35f5590e86e02b7313f3b029cc30d70390eb",
            WIKTIONARY_ATTRIBUTION,
        ),
        DictionaryPackInfo(
            "ja-en",
            "Japanese → English (JMdict)",
            "ja",
            "en",
            "$BASE/ja-en.sqlite.gz",
            19_791_502,
            "50c002d4e66ac7ce5b1595316ef17069db6e8c6461168a57ab003c6c6fbf7724",
            JMDICT_ATTRIBUTION,
        ),
        DictionaryPackInfo(
            "en-ja",
            "English → 日本語 (Wiktionary, JMdict)",
            "en",
            "ja",
            null,
            0,
            null,
            "$WIKTIONARY_ATTRIBUTION $JMDICT_ATTRIBUTION",
        ),
    )

    fun of(id: String): DictionaryPackInfo? = ALL.firstOrNull { it.id == id }
}
