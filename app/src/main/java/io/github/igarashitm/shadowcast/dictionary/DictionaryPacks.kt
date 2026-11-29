package io.github.igarashitm.shadowcast.dictionary

/**
 * A dictionary pack Shadowcast can download (#50): built from Wiktionary or JMdict by the
 * dictpack repository's script and published there as a release asset, gzipped, pinned by
 * [url] and checked against [sha256] and [bytes] before it's unpacked. A pack can also be loaded
 * from a file, for testing a new build before it's released.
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
    const val RELEASE = "v2026.11.28"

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

    val ALL = listOf(
        DictionaryPackInfo(
            "en-en",
            "English (Wiktionary)",
            "en",
            "en",
            "$BASE/en-en.sqlite.gz",
            56_061_037,
            "56ce607f9c6667fc9bdad0103939fa5c9499f8704b62e0784c8e1a4387a1b645",
            WIKTIONARY_ATTRIBUTION,
        ),
        DictionaryPackInfo(
            "ja-ja",
            "日本語 (Wiktionary)",
            "ja",
            "ja",
            "$BASE/ja-ja.sqlite.gz",
            14_071_138,
            "b0ab69e9ff54b48a035a82dabe1bbb3aed351c444d18da3d232203a375580c8d",
            WIKTIONARY_ATTRIBUTION,
        ),
        DictionaryPackInfo(
            "ja-en",
            "Japanese → English (JMdict)",
            "ja",
            "en",
            "$BASE/ja-en.sqlite.gz",
            19_687_536,
            "83a98d2ce6079c82b0be2fb717c6ce7be2b9558df4b26d819cc1b99df3f6950b",
            JMDICT_ATTRIBUTION,
        ),
    )

    fun of(id: String): DictionaryPackInfo? = ALL.firstOrNull { it.id == id }
}
