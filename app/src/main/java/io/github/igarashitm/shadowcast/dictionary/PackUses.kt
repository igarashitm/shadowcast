package io.github.igarashitm.shadowcast.dictionary

/**
 * What Settings says each dictionary pack is for, worked out from [DictionaryRouting], so it
 * always matches how lookups choose a pack: the episodes' language and the lookup languages it
 * answers in, whether it also stands in, translated, for lookup languages without a pack of their
 * own, and whether the user's current languages use it at all.
 */
data class PackUse(
    /** The language of the episodes it's for. */
    val episodes: String,
    /** The lookup languages it answers in as written. */
    val lookups: List<String>,
    /** Also the translated fallback for other lookup languages. */
    val translatedFallback: Boolean,
    /** Whether the current content languages and lookup language use it. */
    val usedNow: Boolean,
)

object PackUses {
    /**
     * [pack]'s use, among lookups from [languages] into [languages] (the app's lookup languages and
     * the content languages), for content in [contentLanguages] looked up in [lookupLanguage].
     */
    fun of(
        pack: DictionaryPackInfo,
        languages: Collection<String>,
        contentLanguages: Collection<String>,
        lookupLanguage: String,
    ): PackUse {
        val all = DictionaryPacks.ALL.map { it.id }.toSet()
        val codes = (languages + contentLanguages + lookupLanguage + pack.sourceLanguage + pack.targetLanguage).toSet()
        val routes = codes.flatMap { source ->
            codes.mapNotNull { answer ->
                DictionaryRouting.routes(source, answer, all).firstOrNull { it.packId == pack.id }
                    ?.let { Triple(source, answer, it.translateGlosses) }
            }
        }
        return PackUse(
            episodes = pack.sourceLanguage,
            lookups = routes.filter { !it.third }.map { it.second }.distinct(),
            translatedFallback = routes.any { it.third },
            usedNow = contentLanguages.any { source ->
                DictionaryRouting.routes(source, lookupLanguage, all).any { it.packId == pack.id }
            },
        )
    }
}
