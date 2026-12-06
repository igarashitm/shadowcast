package io.github.igarashitm.shadowcast.dictionary

import io.github.igarashitm.shadowcast.language.JapaneseWords
import io.github.igarashitm.shadowcast.language.WordForm
import java.io.File
import java.sql.DriverManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DictionaryTest {
    /** A fixture pack (see src/test/resources/dictionary/README.md) read through JDBC, with the app's queries. */
    private fun pack(id: String): DictionaryPack {
        val connection = DriverManager.getConnection(
            "jdbc:sqlite:" + File("src/test/resources/dictionary/$id.sqlite").absolutePath,
        )
        return SqlDictionaryPack { sql, args ->
            connection.prepareStatement(sql).use { statement ->
                args.forEachIndexed { i, a -> statement.setString(i + 1, a) }
                statement.executeQuery().use { rs ->
                    val columns = (1..rs.metaData.columnCount).map { rs.metaData.getColumnLabel(it) }
                    buildList { while (rs.next()) add(columns.associateWith { rs.getString(it) }) }
                }
            }
        }
    }

    private val english by lazy { pack("en-en") }
    private val japanese by lazy { pack("ja-ja") }
    private val jmdict by lazy { pack("ja-en") }

    @Test
    fun aPackListsItsHeadwordsByKey() {
        val words = english.headwords()
        assertTrue(words.isNotEmpty())
        assertTrue(words.all { it == DictionaryPack.key(it) })
        assertEquals(words.size, words.toSet().size)
    }

    @Test
    fun packsDescribeThemselves() {
        val meta = english.meta()
        assertEquals("en-en", meta["id"])
        assertEquals("2", meta["schema"])
        assertTrue(meta.getValue("attribution").contains("CC BY-SA 4.0"))
        assertTrue(
            jmdict.meta().getValue("attribution").startsWith("This package uses the JMdict/EDICT dictionary files."),
        )
    }

    @Test
    fun englishWordsAreReducedToTheirDictionaryForm() {
        assertEquals(listOf("getting", "gett", "get", "gette"), Lemmatizer.english("Getting"))
        assertTrue(Lemmatizer.english("tried").contains("try"))
        assertTrue(Lemmatizer.english("boxes").contains("box"))
        assertTrue(Lemmatizer.english("happier").contains("happy"))
        assertTrue(Lemmatizer.english("happiest").contains("happy"))
        assertTrue(Lemmatizer.english("bigger").contains("big"))
        assertEquals("happy", DictionaryLookup.find(english, "happier", "en")?.headwordKey)
        assertTrue(Lemmatizer.english("running").contains("run"))
        assertTrue(Lemmatizer.english("hangs,").contains("hang"))
        assertEquals(listOf("box"), Lemmatizer.english("box"))
        assertTrue(Lemmatizer.english("...").isEmpty())
    }

    @Test
    fun idiomsComeBeforeTheirWords() {
        val hit = requireNotNull(DictionaryLookup.find(english, "got the hang of it", "en"))
        assertEquals("get the hang of", hit.headwordKey)
        assertEquals("got the hang of", hit.matched)
        assertTrue(hit.entries.single().senses.first().gloss.startsWith("To begin to understand"))
        assertEquals("get the hang of", DictionaryLookup.find(english, "Getting the hang of", "en")?.headwordKey)
        assertEquals("break the ice", DictionaryLookup.find(english, "broke the ice.", "en")?.headwordKey)
    }

    @Test
    fun singleWordsAreFoundInflected() {
        assertEquals("get", DictionaryLookup.find(english, "got", "en")?.headwordKey)
        assertEquals("run", DictionaryLookup.find(english, "Running", "en")?.headwordKey)
        assertEquals("try", DictionaryLookup.find(english, "tried", "en")?.headwordKey)
        assertEquals("box", DictionaryLookup.find(english, "boxes", "en")?.headwordKey)
        assertEquals("hang", DictionaryLookup.find(english, "the hang", "en")?.headwordKey)
        assertNull(DictionaryLookup.find(english, "xyzzy", "en"))
        val get = requireNotNull(DictionaryLookup.find(english, "get", "en"))
        assertTrue(get.entries.size > 1)
        assertTrue(get.entries.first().senses.isNotEmpty())
    }

    @Test
    fun japaneseIsFoundInItsDictionaryForm() {
        val forms = JapaneseWords.words("食べました").flatMap { it.forms }
        val hit = requireNotNull(DictionaryLookup.find(japanese, "食べました", "ja", forms))
        assertEquals("たべる", hit.headwordKey)
        assertTrue(hit.entries.first().senses.first().gloss.contains("口から"))
        assertEquals("行動", DictionaryLookup.find(japanese, "行動", "ja")?.entries?.first()?.headword)
        assertEquals("こうどう", DictionaryLookup.find(japanese, "行動", "ja")?.entries?.first()?.reading)
        val english = requireNotNull(DictionaryLookup.find(jmdict, "たべる", "ja"))
        assertEquals("食べる", english.entries.single().headword)
        assertEquals("to eat", english.entries.single().senses.first().gloss)
        assertEquals("食べる", DictionaryLookup.find(jmdict, "食べました", "ja", forms)?.headwordKey)
    }

    @Test
    fun candidatesTryLongerRunsFirst() {
        val english = DictionaryLookup.candidates("getting the hang", "en")
        assertEquals(listOf("getting the hang", "gett the hang", "get the hang"), english.take(3))
        assertTrue(english.indexOf("getting the") < english.indexOf("the hang"))
        assertTrue(english.indexOf("the hang") < english.indexOf("getting"))
        assertEquals("hang", english.last())
        val japanese = DictionaryLookup.candidates("食べました", "ja", JapaneseWords.words("食べました").flatMap { it.forms })
        assertEquals("食べました", japanese.first())
        assertTrue(japanese.toString(), "食べる" in japanese)
        assertEquals(listOf("行動"), DictionaryLookup.candidates("「行動」", "ja"))
    }

    @Test
    fun answersStayInTheLookupLanguage() {
        val all = setOf("en-en", "ja-ja", "ja-en")
        assertEquals(DictionaryRouting.Route("en-en", false), DictionaryRouting.route("en", "en", all))
        assertEquals(DictionaryRouting.Route("ja-ja", false), DictionaryRouting.route("ja", "ja", all))
        assertEquals(DictionaryRouting.Route("ja-en", false), DictionaryRouting.route("ja", "en", all))
        assertEquals(DictionaryRouting.Route("ja-ja", true), DictionaryRouting.route("ja", "en", setOf("ja-ja")))
        assertEquals(DictionaryRouting.Route("en-en", true), DictionaryRouting.route("en", "ja", all))
        assertNull(DictionaryRouting.route("en", "en", setOf("ja-ja")))
        assertNull(DictionaryRouting.route("ja", "ja", setOf("ja-en")))
    }

    @Test
    fun englishInJapaneseTriesTheEnglishJapanesePackThenTheTranslatedEntry() {
        assertEquals(
            listOf(DictionaryRouting.Route("en-ja", false), DictionaryRouting.Route("en-en", true)),
            DictionaryRouting.routes("en", "ja", setOf("en-en", "en-ja", "ja-ja")),
        )
        assertEquals(DictionaryRouting.Route("en-ja", false), DictionaryRouting.route("en", "ja", setOf("en-ja")))
        assertEquals(
            listOf(DictionaryRouting.Route("en-en", false)),
            DictionaryRouting.routes("en", "en", setOf("en-en", "en-ja")),
        )
    }

    /** A synthetic en-ja pack: a merged pack whose entries name their source. */
    private val englishJapanese by lazy {
        val connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        connection.createStatement().use {
            it.executeUpdate(
                "CREATE TABLE entries(id INTEGER PRIMARY KEY, key TEXT, headword TEXT, reading TEXT, pos TEXT, " +
                    "senses TEXT, pron TEXT, common INTEGER, source TEXT)",
            )
            it.executeUpdate(
                "INSERT INTO entries(key, headword, pos, senses, common, source) VALUES " +
                    """('easy as pie', 'easy as pie', 'phrase', '[{"g":"とても簡単。"}]', 0, 'ja.wiktionary'), """ +
                    """('easy as pie', 'easy as pie', 'adj', '[{"g":"〔very easy〕朝飯前"}]', 0, 'en.wiktionary'), """ +
                    """('easy as pie', 'easy as pie', NULL, '[{"g":"楽勝（らくしょう）"}]', 1, 'jmdict'), """ +
                    """('plain sailing', 'plain sailing', NULL, '[{"g":"順風満帆（じゅんぷうまんぱん）"}]', 1, 'jmdict')""",
            )
            it.executeUpdate("CREATE TABLE forms(form TEXT, lemma TEXT)")
        }
        SqlDictionaryPack { sql, args ->
            connection.prepareStatement(sql).use { statement ->
                args.forEachIndexed { i, a -> statement.setString(i + 1, a) }
                statement.executeQuery().use { rs ->
                    val columns = (1..rs.metaData.columnCount).map { rs.metaData.getColumnLabel(it) }
                    buildList { while (rs.next()) add(columns.associateWith { rs.getString(it) }) }
                }
            }
        }
    }

    @Test
    fun aMergedPacksEntriesComeInRankOrderAndAreCreditedBySource() {
        val hit = requireNotNull(DictionaryLookup.find(englishJapanese, "Easy as pie", "en"))
        assertEquals(listOf("ja.wiktionary", "en.wiktionary", "jmdict"), hit.entries.map { it.source })
        assertEquals(
            "two Wiktionary entries shown, credited once",
            DictionaryPacks.WIKTIONARY_ATTRIBUTION,
            io.github.igarashitm.shadowcast.lookup.DictionaryAnswer.attribution(hit, "pack"),
        )
        val jmdictOnly = requireNotNull(DictionaryLookup.find(englishJapanese, "plain sailing", "en"))
        assertEquals(
            DictionaryPacks.JMDICT_ATTRIBUTION,
            io.github.igarashitm.shadowcast.lookup.DictionaryAnswer.attribution(jmdictOnly, "pack"),
        )
        val single = requireNotNull(DictionaryLookup.find(english, "got", "en"))
        assertNull(single.entries.first().source)
        assertEquals("pack", io.github.igarashitm.shadowcast.lookup.DictionaryAnswer.attribution(single, "pack"))
        assertNull(DictionaryPacks.attributionOf("unknown"))
    }

    @Test
    fun aTranslationsEnglishSenseLabelIsMarked() {
        val gloss = "〔very easy〕朝飯前"
        assertEquals(0..10, io.github.igarashitm.shadowcast.lookup.DictionaryAnswer.senseLabel(gloss))
        assertEquals("〔very easy〕", gloss.substring(0..10))
        assertNull(io.github.igarashitm.shadowcast.lookup.DictionaryAnswer.senseLabel("朝飯前"))
        assertNull(io.github.igarashitm.shadowcast.lookup.DictionaryAnswer.senseLabel("〔unclosed"))
    }

    @Test
    fun keysIgnoreCaseWidthAndTypographicMarks() {
        assertEquals("don't stop", DictionaryPack.key("  Don’t   Stop "))
        assertEquals("abc", DictionaryPack.key("ＡＢＣ"))
        assertTrue(DictionaryPack.senses("not json").isEmpty())
        assertEquals(
            listOf(Sense("to eat", listOf("I eat."), listOf("informal"))),
            DictionaryPack.senses("""[{"g":"to eat","x":["I eat."],"t":["informal"]}]"""),
        )
    }

    @Test
    fun theCatalogueCarriesEveryPacksAttribution() {
        assertEquals(listOf("en-en", "ja-ja", "ja-en", "en-ja"), DictionaryPacks.ALL.map { it.id })
        assertEquals("ja", DictionaryPacks.of("en-ja")?.targetLanguage)
        assertTrue(DictionaryPacks.of("en-ja")?.attribution.orEmpty().contains(DictionaryPacks.JMDICT_ATTRIBUTION))
        assertEquals("ja", DictionaryPacks.of("ja-en")?.sourceLanguage)
        assertNull(DictionaryPacks.of("xx-yy"))
        assertTrue(
            DictionaryPacks.JMDICT_ATTRIBUTION.startsWith(
                "This package uses the JMdict/EDICT dictionary files. These files are the property of the " +
                    "Electronic Dictionary Research and Development Group, and are used in conformance with the Group's licence.",
            ),
        )
        assertTrue(DictionaryPacks.ALL.all { it.attribution.isNotBlank() })
        assertEquals(
            jmdict.meta().getValue("attribution").substringBefore(" https://"),
            DictionaryPacks.JMDICT_ATTRIBUTION.substringBefore(" https://"),
        )
    }

    @Test
    fun packsArePinnedToTheRelease() {
        for (pack in DictionaryPacks.ALL) {
            assertEquals(
                "https://github.com/igarashitm/dictpack/releases/download/${DictionaryPacks.RELEASE}/${pack.id}.sqlite.gz",
                pack.url,
            )
            assertTrue(pack.id, Regex("[0-9a-f]{64}").matches(pack.sha256.orEmpty()))
            assertTrue(pack.id, pack.bytes > 1_000_000)
        }
    }

    @Test
    fun schemaTwoBringsPronunciationsAndCommonWords() {
        val get = requireNotNull(DictionaryLookup.find(english, "got", "en")).entries.first()
        assertEquals("/ɡɛt/", get.pronunciations.first().ipa)
        assertTrue(get.pronunciations.first().tags.contains("General-American"))
        val kodo = requireNotNull(DictionaryLookup.find(jmdict, "行動", "ja")).entries.single()
        assertTrue(kodo.common)
        val accent = requireNotNull(DictionaryLookup.find(japanese, "行動", "ja")).entries.first().pronunciations.single()
        assertEquals("Heiban", accent.accent)
        assertEquals(
            listOf(
                io.github.igarashitm.shadowcast.lookup.PronunciationItem("/ɡɛt/", null, listOf("Canada", "US", "UK")),
                io.github.igarashitm.shadowcast.lookup.PronunciationItem("/ɡɪt/", null, emptyList()),
            ),
            io.github.igarashitm.shadowcast.lookup.DictionaryAnswer.pronunciation(get.pronunciations.take(2)),
        )
        assertEquals(
            listOf(io.github.igarashitm.shadowcast.lookup.PronunciationItem(null, "heiban", listOf("Kyoto", "Osaka"))),
            io.github.igarashitm.shadowcast.lookup.DictionaryAnswer.pronunciation(listOf(accent), pitchAccent = true),
        )
        assertNull(
            "pitch accent is hidden by default",
            io.github.igarashitm.shadowcast.lookup.DictionaryAnswer.pronunciation(listOf(accent)),
        )
        assertNull(io.github.igarashitm.shadowcast.lookup.DictionaryAnswer.pronunciation(emptyList()))
        assertTrue(DictionaryPack.pronunciations(null).isEmpty())
        assertTrue(DictionaryPack.pronunciations("oops").isEmpty())
    }

    @Test
    fun schemaOnePacksStillRead() {
        val connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        connection.createStatement().use {
            it.executeUpdate(
                "CREATE TABLE entries(id INTEGER PRIMARY KEY, key TEXT, headword TEXT, reading TEXT, pos TEXT, senses TEXT)",
            )
            it.executeUpdate(
                """INSERT INTO entries(key, headword, pos, senses) VALUES ('run', 'run', 'verb', '[{"g":"To move fast."}]')""",
            )
            it.executeUpdate("CREATE TABLE forms(form TEXT, lemma TEXT)")
        }
        val old = SqlDictionaryPack { sql, args ->
            connection.prepareStatement(sql).use { statement ->
                args.forEachIndexed { i, a -> statement.setString(i + 1, a) }
                statement.executeQuery().use { rs ->
                    val columns = (1..rs.metaData.columnCount).map { rs.metaData.getColumnLabel(it) }
                    buildList { while (rs.next()) add(columns.associateWith { rs.getString(it) }) }
                }
            }
        }
        val entry = old.entries("run").single()
        assertEquals("To move fast.", entry.senses.single().gloss)
        assertTrue(entry.pronunciations.isEmpty())
        assertTrue(!entry.common)
    }

    @Test
    fun aHitCoversASingleWordOrTheWholeIdiom() {
        assertTrue("a single word", DictionaryLookup.covers("run", "runs", "en"))
        assertTrue("an idiom as written", DictionaryLookup.covers("piece of cake", "a piece of cake", "en"))
        assertTrue("an idiom through its forms", DictionaryLookup.covers("got the hang of", "got the hang of it", "en"))
    }

    @Test
    fun aFirstWordFallbackDoesntCoverTheSelection() {
        assertFalse(DictionaryLookup.covers("critical", "critical condition", "en"))
        assertFalse(DictionaryLookup.covers("pick up", "pick up the phone", "en"))
    }

    @Test
    fun onlyAFunctionWordMayBeLeftOut() {
        assertFalse("a content word left out", DictionaryLookup.covers("the hang of it", "get the hang of it", "en"))
        assertTrue(DictionaryLookup.covers("get the hang of", "get the hang of it", "en"))
        assertTrue(DictionaryLookup.covers("a piece of cake", "piece of cake", "en"))
        assertTrue(DictionaryLookup.covers("piece of cake", "a piece of cake", "en"))
        assertFalse(DictionaryLookup.covers("pick up the", "pick up the phone", "en"))
    }

    @Test
    fun aJapaneseHitCoversTheWholeCompoundNotItsFirstMorpheme() {
        val forms = listOf(WordForm("日本語", "日本語", "ニホンゴ"), WordForm("教室", "教室", "キョウシツ"))
        assertTrue(DictionaryLookup.covers("日本語教室", "日本語教室", "ja", forms))
        assertFalse(DictionaryLookup.covers("日本語", "日本語教室", "ja", forms))
        val verb = listOf(WordForm("勉強", "勉強", "ベンキョウ"), WordForm("し", "する", "シ"))
        assertTrue("in dictionary form", DictionaryLookup.covers("勉強する", "勉強し", "ja", verb))
        assertFalse(DictionaryLookup.covers("勉強", "勉強し", "ja", verb))
        assertTrue("a single morpheme", DictionaryLookup.covers("前", "前", "ja", listOf(WordForm("前", "前", "マエ"))))
        val inflected = listOf(
            WordForm("食べ", "食べる", "タベ", "動詞"),
            WordForm("まし", "ます", "マシ", "助動詞"),
            WordForm("た", "た", "タ", "助動詞"),
        )
        assertTrue("an inflected verb in dictionary form", DictionaryLookup.covers("食べる", "食べました", "ja", inflected))
    }
}
