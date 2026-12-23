package io.github.igarashitm.shadowcast.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ResolveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.lookup.AwayClock
import io.github.igarashitm.shadowcast.lookup.GeminiQuestion
import io.github.igarashitm.shadowcast.lookup.GeminiStyle
import io.github.igarashitm.shadowcast.lookup.LookupLanguage
import io.github.igarashitm.shadowcast.lookup.LookupRequest
import io.github.igarashitm.shadowcast.lookup.QuestionStyle
import io.github.igarashitm.shadowcast.lookup.SecondLanguage

/** The Debug settings of the "Ask Gemini" test (#89): how Gemini opens, whether playback pauses first, and what is asked. */
data class AskGeminiSetup(
    val style: GeminiStyle,
    val pause: Boolean,
    val question: QuestionStyle = QuestionStyle.PLAIN,
)

/**
 * What the lookup sheet's "Ask Gemini (test)" button does with [setup], or null when the Gemini
 * app can't be opened in its style, which hides the button. [handOff] frees memory first and then
 * runs what it's given, which opens Gemini (ShadowcastViewModel.handOffLookup).
 */
@Composable
internal fun rememberAskGemini(
    setup: AskGeminiSetup,
    pause: () -> Unit,
    handOff: (then: () -> Unit) -> Unit = { it() },
): ((LookupRequest) -> Unit)? {
    val context = LocalContext.current
    val available = remember(setup.style) { GeminiHandoff.resolve(context, setup.style) != null }
    if (!available) return null
    return { request ->
        if (setup.pause) pause()
        val question = GeminiQuestion.of(request, setup.question)
        handOff { GeminiHandoff.launch(context, setup.style, question) }
    }
}

/**
 * The language a lookup's second "Ask Gemini" button asks in ([SecondLanguage]), for an episode in
 * [episode]. The device's languages are read, and logged, once each time the lookup sheet opens.
 */
@Composable
internal fun rememberSecondLanguage(episode: String): (LookupRequest) -> LookupLanguage? {
    val context = LocalContext.current
    val preferred = remember {
        DeviceLanguages.preferred(context).also { DebugLog.i("AskGemini", "Android's languages: ${it.joinToString()}") }
    }
    return { request -> SecondLanguage.of(preferred, request.answer.code, episode) }
}

/**
 * Opens the Gemini app with a lookup's question (#89, step 1: Debug builds only). Shadowcast sends
 * the text only when the user taps the button, like any share; it makes no network call itself.
 *
 * The intent is targeted at [PACKAGE], which the manifest's `<queries>` makes visible, so the
 * button can be hidden where Gemini isn't installed or doesn't handle the style's action. The log
 * records the style, what the intent resolved to and, from [onResume], the time away; never the text.
 */
object GeminiHandoff {
    /** The Gemini app. */
    const val PACKAGE = "com.google.android.apps.bard"

    private const val TAG = "AskGemini"

    private val away = AwayClock(System::currentTimeMillis)

    private val logged = mutableSetOf<GeminiStyle>()

    fun intent(style: GeminiStyle, text: String): Intent = when (style) {
        GeminiStyle.PROCESS_TEXT -> Intent(Intent.ACTION_PROCESS_TEXT)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
            .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)

        else -> Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    }.setPackage(PACKAGE).addFlags(flags(style))

    fun flags(style: GeminiStyle): Int = when (style) {
        GeminiStyle.PLAIN, GeminiStyle.PROCESS_TEXT -> 0

        GeminiStyle.SEPARATE_WINDOW ->
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK

        GeminiStyle.SIDE_BY_SIDE -> Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_NEW_TASK
    }

    /** What [style]'s intent resolves to in the Gemini app, or null where it can't be opened that way. */
    fun resolve(context: Context, style: GeminiStyle): ResolveInfo? {
        val found = context.packageManager.resolveActivity(intent(style, ""), 0)
        if (logged.add(style)) {
            DebugLog.i(TAG, "${style.label}: " + (found?.let { "resolves to ${it.describe()}" } ?: "not available"))
        }
        return found
    }

    /** Opens Gemini with [text] in [style], from the activity behind [context]. */
    fun launch(context: Context, style: GeminiStyle, text: String) {
        val activity = context.activity()
        val intent = intent(style, text)
        val target = context.packageManager.resolveActivity(intent, 0)
        DebugLog.i(
            TAG,
            "Asking in style ${style.label}, flags 0x${Integer.toHexString(intent.flags)}, " +
                "resolved to ${target?.describe() ?: "nothing"}, from ${if (activity != null) "the activity" else "a context"}",
        )
        try {
            if (activity != null) {
                activity.startActivity(intent)
            } else {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            away.left(style)
        } catch (e: ActivityNotFoundException) {
            DebugLog.w(TAG, "Gemini didn't open (${style.label})", e)
        } catch (e: SecurityException) {
            DebugLog.w(TAG, "Gemini didn't open (${style.label})", e)
        }
    }

    /** Logs the time away when Shadowcast comes back after a hand-off; called from the activity's onResume. */
    fun onResume(activity: Activity) {
        away.back()?.let { (style, ms) ->
            DebugLog.i(
                TAG,
                "Back after ${style.label} in ${ms / 1000.0} s" +
                    if (activity.isInMultiWindowMode) ", in multi-window mode" else "",
            )
        }
    }

    private fun ResolveInfo.describe(): String = activityInfo?.let { "${it.packageName}/${it.name}" } ?: toString()

    private tailrec fun Context.activity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.activity()
        else -> null
    }
}
