package io.github.igarashitm.shadowcast.ui

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.lookup.GeminiStyle
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.LookupRequest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** The Debug "Ask Gemini" settings at work (#89): pausing only when asked to, and no button without Gemini. */
@RunWith(AndroidJUnit4::class)
class AskGeminiSetupTest {
    @get:Rule
    val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val request =
        LookupRequest("piece of cake", "It was a piece of cake.", null, LookupLanguage.ENGLISH, LookupLanguage.ENGLISH)
    private var pauses = 0

    private fun installGemini() {
        val pm = shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>().packageManager)
        val component = ComponentName(GeminiHandoff.PACKAGE, "${GeminiHandoff.PACKAGE}.Share")
        pm.addActivityIfNotPresent(component)
        pm.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_SEND).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataType("text/plain")
            },
        )
    }

    private var handOff: (() -> Unit)? = null

    private fun show(setup: AskGeminiSetup, freeFirst: Boolean = false) {
        compose.setContent {
            val ask = if (freeFirst) {
                rememberAskGemini(setup, { pauses++ }) { then -> handOff = then }
            } else {
                rememberAskGemini(setup, { pauses++ })
            }
            if (ask != null) TextButton(onClick = { ask(request) }) { Text("Ask") } else Text("Hidden")
        }
    }

    @Test
    fun playbackPausesOnlyWhenTheSwitchIsOn() {
        installGemini()
        show(AskGeminiSetup(GeminiStyle.PLAIN, pause = true))
        compose.onNodeWithText("Ask").performClick()
        assertEquals(1, pauses)
        assertEquals(GeminiHandoff.PACKAGE, shadowOf(compose.activity).nextStartedActivity.`package`)
    }

    @Test
    fun playbackKeepsGoingByDefault() {
        installGemini()
        show(AskGeminiSetup(GeminiStyle.SEPARATE_WINDOW, pause = false))
        compose.onNodeWithText("Ask").performClick()
        assertEquals(0, pauses)
    }

    @Test
    fun withoutGeminiThereIsNothingToTap() {
        show(AskGeminiSetup(GeminiStyle.PLAIN, pause = true))
        compose.onNodeWithText("Hidden").assertExists()
    }

    @Test
    fun geminiOpensOnlyOnceTheLookupHasFreedItsMemory() {
        installGemini()
        show(AskGeminiSetup(GeminiStyle.PLAIN, pause = false), freeFirst = true)
        compose.onNodeWithText("Ask").performClick()
        assertEquals(null, shadowOf(compose.activity).nextStartedActivity)
        checkNotNull(handOff).invoke()
        assertEquals(GeminiHandoff.PACKAGE, shadowOf(compose.activity).nextStartedActivity.`package`)
    }
}
