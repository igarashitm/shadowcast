package io.github.igarashitm.shadowcast.lookup

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build

/** An installed app that takes selected text, e.g. a translator, as listed under "Open with". */
data class TextApp(val label: String, val packageName: String, val activityName: String)

/**
 * Apps that handle [Intent.ACTION_PROCESS_TEXT], the intent behind the text selection menu's
 * "Translate" and similar entries. Handing an expression to one is the user's choice per tap:
 * Shadowcast itself makes no network call, and the other app follows its own privacy terms.
 * Listing them needs the `<queries>` entry in the manifest (package visibility, Android 11+).
 */
object TextApps {
    fun installed(context: Context): List<TextApp> {
        val pm = context.packageManager
        return resolve(pm)
            .map { TextApp(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.activityInfo.name) }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName to it.activityName }
            .sortedBy { it.label.lowercase() }
    }

    /** Sends [text] read-only, so the app shows its result rather than offering to replace the text. */
    fun intent(app: TextApp, text: String): Intent = query()
        .setClassName(app.packageName, app.activityName)
        .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
        .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)

    private fun resolve(pm: PackageManager): List<ResolveInfo> = if (Build.VERSION.SDK_INT >=
        Build.VERSION_CODES.TIRAMISU
    ) {
        pm.queryIntentActivities(query(), PackageManager.ResolveInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION") // The only form before Android 13.
        pm.queryIntentActivities(query(), 0)
    }

    private fun query() = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
}
