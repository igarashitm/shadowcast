package io.github.igarashitm.shadowcast.lookup

import android.content.Context
import android.speech.tts.TextToSpeech
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.language.Languages
import kotlinx.coroutines.CompletableDeferred

/**
 * Speaks a looked-up word in a standard voice (#65) with Android's text-to-speech, in the word's
 * own language, entirely on the device. Glue: the engine is started on first use and kept.
 */
class StandardVoice(private val context: Context) {
    enum class Result { SPOKEN, NO_VOICE, NO_ENGINE }

    private var tts: TextToSpeech? = null
    private var ready: CompletableDeferred<Boolean>? = null

    suspend fun speak(text: String, language: String): Result {
        val engine = engine() ?: return Result.NO_ENGINE
        val locale = Languages.recognizerLocale(language)
        val available = engine.isLanguageAvailable(locale)
        if (available < TextToSpeech.LANG_AVAILABLE) {
            DebugLog.i(TAG, "No text-to-speech voice for $locale ($available)")
            return Result.NO_VOICE
        }
        engine.language = locale
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "lookup")
        return Result.SPOKEN
    }

    fun shutdown() {
        tts?.shutdown()
        tts = null
        ready = null
    }

    private suspend fun engine(): TextToSpeech? {
        val started = ready ?: CompletableDeferred<Boolean>().also { deferred ->
            ready = deferred
            tts = TextToSpeech(context) { status -> deferred.complete(status == TextToSpeech.SUCCESS) }
        }
        return tts.takeIf { started.await() }
    }

    private companion object {
        const val TAG = "Lookup"
    }
}
