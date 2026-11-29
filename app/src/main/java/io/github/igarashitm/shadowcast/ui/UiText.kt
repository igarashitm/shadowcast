package io.github.igarashitm.shadowcast.ui

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/**
 * Text a view model holds for the UI (#64): a string resource with its arguments, resolved in the
 * device's language when shown, so a message keeps following the locale after it was made. [Raw]
 * is for text that isn't the app's own (feed titles, model output, a system error's message).
 * Arguments may be [UiText] themselves; they are resolved first.
 */
sealed interface UiText {
    data class Res(@param:StringRes val id: Int, val args: List<Any> = emptyList()) : UiText

    data class Plural(@param:PluralsRes val id: Int, val count: Int, val args: List<Any> = listOf(count)) : UiText

    data class Raw(val text: String) : UiText

    fun resolve(context: Context): String = when (this) {
        is Raw -> text
        is Res -> context.getString(id, *resolved(context, args))
        is Plural -> context.resources.getQuantityString(id, count, *resolved(context, args))
    }

    companion object {
        fun of(@StringRes id: Int, vararg args: Any): UiText = Res(id, args.toList())

        fun plural(@PluralsRes id: Int, count: Int, vararg args: Any): UiText =
            Plural(id, count, if (args.isEmpty()) listOf(count) else args.toList())

        private fun resolved(context: Context, args: List<Any>): Array<Any> =
            args.map { if (it is UiText) it.resolve(context) else it }.toTypedArray()
    }
}

/** [UiText] in the current configuration's language; recomposes when the locale changes. */
@Composable
fun UiText.asString(): String {
    LocalConfiguration.current
    return resolve(LocalContext.current)
}
