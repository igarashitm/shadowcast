package io.github.igarashitm.shadowcast.ui

import io.github.igarashitm.shadowcast.R
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.w3c.dom.Element

/**
 * The app's string resources as the JVM tests see them: each string's format arguments in every
 * translation (a translation that leaves a string out falls back to the default), so a test can check that a [UiText] gives a message exactly the arguments it shows.
 * A missing argument throws when the text is shown; an extra one is silently dropped.
 */
object StringResources {
    private val locales = listOf("values", "values-ja")

    private val names: Map<Int, String> by lazy {
        R.string::class.java.fields.associate { it.getInt(null) to it.name }
    }

    private val arguments: Map<String, Map<String, Int>> by lazy {
        locales.associateWith { folder ->
            File(resDir(), folder).listFiles { file -> file.name.startsWith("strings") }.orEmpty()
                .map(::read)
                .fold(emptyMap()) { all, file -> all + file }
        }
    }

    private fun resDir(): File = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private fun read(file: File): Map<String, Int> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val strings = document.getElementsByTagName("string")
        return (0 until strings.length).associate { i ->
            val element = strings.item(i) as Element
            element.getAttribute("name") to argumentCount(element.textContent)
        }
    }

    /** Every string's text in [folder] ("values" or "values-ja"), by name. */
    fun texts(folder: String): Map<String, String> =
        File(resDir(), folder).listFiles { file -> file.name.startsWith("strings") }.orEmpty().flatMap { file ->
            val strings = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(
                file,
            ).getElementsByTagName("string")
            (0 until strings.length).map { i ->
                val element = strings.item(i) as Element
                element.getAttribute("name") to element.textContent
            }
        }.toMap()

    private val POSITIONAL = Regex("%(\\d+)\\$")
    private val PLAIN = Regex("%[sdf]")

    /** How many arguments a format string takes: its highest %n$, or its plain %s/%d/%f. */
    fun argumentCount(format: String): Int {
        val text = format.replace("%%", "")
        val positional = POSITIONAL.findAll(text).maxOfOrNull { it.groupValues[1].toInt() }
        return positional ?: PLAIN.findAll(text).count()
    }

    fun name(id: Int): String = names[id] ?: error("no string resource $id")

    /** Asserts that [text], and every [UiText] among its arguments, fits its strings in every translation. */
    fun assertFits(text: UiText) {
        when (text) {
            is UiText.Raw -> Unit

            is UiText.Plural -> text.args.filterIsInstance<UiText>().forEach(::assertFits)

            is UiText.Res -> {
                val name = name(text.id)
                assertTrue("$name has no default string", arguments.getValue("values").containsKey(name))
                for ((folder, counts) in arguments) {
                    val expected = counts[name] ?: continue
                    assertEquals("arguments of $name in $folder", expected, text.args.size)
                }
                text.args.filterIsInstance<UiText>().forEach(::assertFits)
            }
        }
    }
}
