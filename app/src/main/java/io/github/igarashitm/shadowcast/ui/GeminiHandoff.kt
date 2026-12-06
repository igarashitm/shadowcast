package io.github.igarashitm.shadowcast.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ResolveInfo
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.lookup.AwayClock
import io.github.igarashitm.shadowcast.lookup.GeminiQuestion
import io.github.igarashitm.shadowcast.lookup.GeminiStyle
import io.github.igarashitm.shadowcast.lookup.LookupRequest

/** The Debug settings of the "Ask Gemini" test (#89): how Gemini opens, and whether playback pauses first. */
data class AskGeminiSetup(val style: GeminiStyle, val pause: Boolean)

/**
 * What the lookup sheet's "Ask Gemini (test)" button does with [setup], or null when the Gemini
 * app can't be opened in its style, which hides the button.
 */
@Composable
internal fun rememberAskGemini(setup: AskGeminiSetup, pause: () -> Unit): ((LookupRequest) -> Unit)? {
    val context = LocalContext.current
    val available = remember(setup.style) { GeminiHandoff.resolve(context, setup.style) != null }
    if (!available) return null
    return { request ->
        if (setup.pause) pause()
        GeminiHandoff.launch(context, setup.style, GeminiQuestion.of(request))
    }
}

/**
 * Opens the Gemini app with a lookup's question (#89, step 1: Debug builds only). Shadowcast sends
 * the text only when the user taps the button, like any share; it makes no network call itself.
 *
 * The intent is targeted at [PACKAGE], which the manifest's `<queries>` makes visible, so the
 * button can be hidden where Gemini isn't installed or doesn't handle the style's action. The
 * styles that copy ([GeminiStyle.copies]) put the question on the clipboard, marked sensitive, and
 * open the default assistant or Gemini's main screen through public intents only. The log records
 * the style, what the intent resolved to and, from [onResume], the time away; never the text.
 */
object GeminiHandoff {
    /** The Gemini app. */
    const val PACKAGE = "com.google.android.apps.bard"

    private const val TAG = "AskGemini"

    /** The clipboard label of a copied question. */
    const val CLIP_LABEL = "Shadowcast question"

    private val away = AwayClock(System::currentTimeMillis)

    private val logged = mutableSetOf<GeminiStyle>()

    /** The share intent of a style that hands [text] over in the intent itself. */
    fun intent(style: GeminiStyle, text: String): Intent = when (style) {
        GeminiStyle.PROCESS_TEXT -> Intent(Intent.ACTION_PROCESS_TEXT)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
            .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)

        else -> Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    }.setPackage(PACKAGE).addFlags(flags(style))

    fun flags(style: GeminiStyle): Int = when (style) {
        GeminiStyle.PLAIN, GeminiStyle.PROCESS_TEXT, GeminiStyle.ASSISTANT_OVERLAY, GeminiStyle.COPY_AND_OPEN -> 0

        GeminiStyle.SEPARATE_WINDOW ->
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK

        GeminiStyle.SIDE_BY_SIDE -> Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_NEW_TASK
    }

    /**
     * The intent [style] starts, without the question for the styles that copy it: the default
     * assistant (or voice command where no assistant answers), or the Gemini app's launch intent.
     * Null where nothing can open it.
     */
    fun target(context: Context, style: GeminiStyle, text: String): Intent? {
        val pm = context.packageManager
        return when (style) {
            GeminiStyle.ASSISTANT_OVERLAY ->
                listOf(Intent.ACTION_ASSIST, Intent.ACTION_VOICE_COMMAND).map(::Intent)
                    .firstOrNull { pm.resolveActivity(it, 0) != null }

            GeminiStyle.COPY_AND_OPEN -> pm.getLaunchIntentForPackage(PACKAGE)

            else -> intent(style, text)
        }
    }

    /** What [style]'s intent resolves to, or null where it can't be opened that way. */
    fun resolve(context: Context, style: GeminiStyle): ResolveInfo? {
        val found = target(context, style, "")?.let { context.packageManager.resolveActivity(it, 0) }
        if (logged.add(style)) {
            DebugLog.i(TAG, "${style.label}: " + (found?.let { "resolves to ${it.describe()}" } ?: "not available"))
        }
        return found
    }

    /** Opens Gemini with [text] in [style], from the activity behind [context]. */
    fun launch(context: Context, style: GeminiStyle, text: String) {
        val activity = context.activity()
        val intent = target(context, style, text) ?: run {
            DebugLog.w(TAG, "Nothing opens ${style.label}")
            return
        }
        val target = context.packageManager.resolveActivity(intent, 0)?.describe() ?: "nothing"
        val from = if (activity != null) "the activity" else "a context"
        DebugLog.i(
            TAG,
            "Asking in style ${style.label} (${intent.action}), flags 0x${Integer.toHexString(intent.flags)}, " +
                "resolved to $target, from $from" + if (style.copies) ", question copied" else "",
        )
        if (style.copies) copy(context, text)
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

    /**
     * Puts [text] on the clipboard, marked sensitive so Android 13+ doesn't preview it, and says so:
     * the user has to paste it into Gemini.
     */
    private fun copy(context: Context, text: String) {
        val clip = ClipData.newPlainText(CLIP_LABEL, text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        Toast.makeText(context, R.string.player_gemini_question_copied, Toast.LENGTH_LONG).show()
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
