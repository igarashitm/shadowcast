package io.github.igarashitm.shadowcast.ui

import android.app.LocaleManager
import android.content.Context
import android.content.res.Resources
import android.os.Build

/** The languages set in Android's settings, whatever language the app itself is shown in. */
object DeviceLanguages {
    /**
     * The preferred languages as BCP-47 tags, in order. With a per-app language set (Android 13+),
     * the app's own configuration and `LocaleList.getDefault()` put that language first, so this asks
     * [LocaleManager.getSystemLocales], which ignores it. Android 12 has no per-app languages, and
     * the system's resources have the device's list.
     */
    fun preferred(context: Context): List<String> {
        val locales = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java).systemLocales
        } else {
            Resources.getSystem().configuration.locales
        }
        return (0 until locales.size()).map { locales[it].toLanguageTag() }
    }
}
