package io.github.igarashitm.shadowcast.ui

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The device's languages for the second "Ask Gemini" button (#89), not the app's own. */
@RunWith(AndroidJUnit4::class)
class DeviceLanguagesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    @Config(qualifiers = "ja-rJP")
    fun aPerAppLanguageDoesNotHideTheDevicesLanguages() {
        val manager = context.getSystemService(LocaleManager::class.java)
        manager.applicationLocales = LocaleList.forLanguageTags("fr-FR")
        assertEquals(listOf("ja-JP"), DeviceLanguages.preferred(context))
    }

    @Test
    @Config(sdk = [31], qualifiers = "ja-rJP")
    fun android12HasNoLocaleManager() {
        assertEquals("ja-JP", DeviceLanguages.preferred(context).first())
    }
}
