package io.github.igarashitm.shadowcast.ui

import android.content.res.XmlResourceParser
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.R
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Per-app language (#64): the locale config Android 13+ offers under Settings › Apps › Shadowcast ›
 * Language lists every language the app has strings for, English first as the default.
 */
@RunWith(AndroidJUnit4::class)
class AppLanguagesTest {
    private fun declared(): List<String> {
        val parser = ApplicationProvider.getApplicationContext<android.app.Application>()
            .resources.getXml(R.xml._generated_res_locale_config)
        val locales = ArrayList<String>()
        while (parser.next() != XmlResourceParser.END_DOCUMENT) {
            if (parser.eventType == XmlResourceParser.START_TAG && parser.name == "locale") {
                locales += parser.getAttributeValue(ANDROID, "name")
            }
        }
        return locales
    }

    @Test
    fun englishAndJapaneseAreOffered() {
        assertEquals(listOf("en", "ja"), declared())
    }

    @Test
    fun everyTranslatedFolderIsOffered() {
        val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
        val translated = res.listFiles { f -> f.isDirectory && f.name.startsWith("values-") }.orEmpty()
            .filter { folder -> folder.listFiles().orEmpty().any { it.name.startsWith("strings") } }
            .map { it.name.removePrefix("values-") }
        assertEquals(declared().drop(1).sorted(), translated.sorted())
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
