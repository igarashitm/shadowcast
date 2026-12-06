package io.github.igarashitm.shadowcast.ui

import android.app.Activity
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.lookup.GeminiStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast

/** How "Ask Gemini" (#89) opens the Gemini app in each style, and what it logs. */
@RunWith(AndroidJUnit4::class)
class GeminiHandoffTest {
    private val question = "What does \"piece of cake\" mean in this context?"

    @Before
    fun clearLog() = DebugLog.clear()

    private fun installGemini(vararg actions: String) {
        val pm = shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>().packageManager)
        val component = ComponentName(GeminiHandoff.PACKAGE, "$PACKAGE_PREFIX.ShareActivity")
        pm.addActivityIfNotPresent(component)
        for (action in actions) {
            pm.addIntentFilterForActivity(
                component,
                IntentFilter(action).apply {
                    addCategory(Intent.CATEGORY_DEFAULT)
                    addDataType("text/plain")
                },
            )
        }
    }

    @Test
    fun eachStyleSendsTheQuestionToGeminiWithItsFlags() {
        for (style in GeminiStyle.entries.filter { !it.copies }) {
            val intent = GeminiHandoff.intent(style, question)
            assertEquals(GeminiHandoff.PACKAGE, intent.`package`)
            assertEquals("text/plain", intent.type)
            assertEquals(GeminiHandoff.flags(style), intent.flags)
        }
        val send = GeminiHandoff.intent(GeminiStyle.PLAIN, question)
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals(question, send.getStringExtra(Intent.EXTRA_TEXT))
        val process = GeminiHandoff.intent(GeminiStyle.PROCESS_TEXT, question)
        assertEquals(Intent.ACTION_PROCESS_TEXT, process.action)
        assertEquals(question, process.getStringExtra(Intent.EXTRA_PROCESS_TEXT))
        assertTrue(process.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false))
    }

    @Test
    fun theWindowStylesAskForTheirOwnTask() {
        val separate = GeminiHandoff.flags(GeminiStyle.SEPARATE_WINDOW)
        for (flag in listOf(
            Intent.FLAG_ACTIVITY_NEW_TASK,
            Intent.FLAG_ACTIVITY_NEW_DOCUMENT,
            Intent.FLAG_ACTIVITY_MULTIPLE_TASK,
        )) {
            assertEquals(flag, separate and flag)
        }
        val adjacent = GeminiHandoff.flags(GeminiStyle.SIDE_BY_SIDE)
        assertEquals(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT, adjacent and Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, adjacent and Intent.FLAG_ACTIVITY_NEW_TASK)
        assertEquals(0, GeminiHandoff.flags(GeminiStyle.PLAIN))
    }

    @Test
    fun withoutGeminiNothingResolvesAndThatIsLogged() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        assertNull(GeminiHandoff.resolve(context, GeminiStyle.SIDE_BY_SIDE))
        assertTrue(DebugLog.text(), DebugLog.text().contains("Side by side: not available"))
    }

    @Test
    fun geminiResolvesOnlyTheActionsItHandles() {
        installGemini(Intent.ACTION_SEND)
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        assertNotNull(GeminiHandoff.resolve(context, GeminiStyle.PLAIN))
        assertNull(GeminiHandoff.resolve(context, GeminiStyle.PROCESS_TEXT))
    }

    @Test
    fun askingStartsGeminiFromTheActivityAndLogsTheTimeAwayButNoText() {
        installGemini(Intent.ACTION_SEND)
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        GeminiHandoff.launch(activity, GeminiStyle.SEPARATE_WINDOW, question)
        val started = shadowOf(activity).nextStartedActivity
        assertEquals(GeminiHandoff.PACKAGE, started.`package`)
        assertEquals(question, started.getStringExtra(Intent.EXTRA_TEXT))

        GeminiHandoff.onResume(activity)
        GeminiHandoff.onResume(activity)
        val log = DebugLog.text()
        assertTrue(log, log.contains("Asking in style Separate window"))
        assertTrue(log, log.contains("$PACKAGE_PREFIX.ShareActivity"))
        assertEquals(log, 1, Regex("Back after Separate window in").findAll(log).count())
        assertFalse(log, log.contains("piece of cake"))
    }

    private fun installActivity(component: ComponentName, action: String, category: String) {
        val pm = shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>().packageManager)
        pm.addActivityIfNotPresent(component)
        pm.addIntentFilterForActivity(component, IntentFilter(action).apply { addCategory(category) })
    }

    private fun clipboard() = ApplicationProvider.getApplicationContext<android.app.Application>().getSystemService(
        ClipboardManager::class.java,
    )

    @Test
    fun theAssistantOverlayCopiesTheQuestionThenAsksTheAssistant() {
        installActivity(ComponentName("com.example.assistant", "Assist"), Intent.ACTION_ASSIST, Intent.CATEGORY_DEFAULT)
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        assertNotNull(GeminiHandoff.resolve(activity, GeminiStyle.ASSISTANT_OVERLAY))
        GeminiHandoff.launch(activity, GeminiStyle.ASSISTANT_OVERLAY, question)

        assertEquals(Intent.ACTION_ASSIST, shadowOf(activity).nextStartedActivity.action)
        val clip = clipboard().primaryClip!!
        assertEquals(question, clip.getItemAt(0).text)
        assertEquals(GeminiHandoff.CLIP_LABEL, clip.description.label)
        assertTrue(clip.description.extras!!.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        assertEquals("Question copied — paste it into Gemini", ShadowToast.getTextOfLatestToast())
        val log = DebugLog.text()
        assertTrue(log, log.contains("Asking in style Assistant overlay (android.intent.action.ASSIST)"))
        assertTrue(log, log.contains("question copied"))
        assertFalse(log, log.contains("piece of cake"))
    }

    @Test
    fun withoutAnAssistantVoiceCommandIsAskedInstead() {
        installActivity(
            ComponentName("com.example.voice", "Voice"),
            Intent.ACTION_VOICE_COMMAND,
            Intent.CATEGORY_DEFAULT,
        )
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        GeminiHandoff.launch(activity, GeminiStyle.ASSISTANT_OVERLAY, question)
        assertEquals(Intent.ACTION_VOICE_COMMAND, shadowOf(activity).nextStartedActivity.action)
    }

    @Test
    fun copyThenOpenStartsGeminisMainScreenWithoutTheQuestion() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        assertNull(GeminiHandoff.resolve(activity, GeminiStyle.COPY_AND_OPEN))
        installActivity(
            ComponentName(GeminiHandoff.PACKAGE, "$PACKAGE_PREFIX.Main"),
            Intent.ACTION_MAIN,
            Intent.CATEGORY_LAUNCHER,
        )
        assertNotNull(GeminiHandoff.resolve(activity, GeminiStyle.COPY_AND_OPEN))
        GeminiHandoff.launch(activity, GeminiStyle.COPY_AND_OPEN, question)

        val started = shadowOf(activity).nextStartedActivity
        assertEquals(GeminiHandoff.PACKAGE, started.component?.packageName)
        assertNull(started.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals(question, clipboard().primaryClip!!.getItemAt(0).text)
    }

    @Test
    fun aShareStyleLeavesTheClipboardAlone() {
        installGemini(Intent.ACTION_SEND)
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        GeminiHandoff.launch(activity, GeminiStyle.PLAIN, question)
        assertFalse(clipboard().hasPrimaryClip())
    }

    private companion object {
        const val PACKAGE_PREFIX = "com.google.android.apps.bard"
    }
}
