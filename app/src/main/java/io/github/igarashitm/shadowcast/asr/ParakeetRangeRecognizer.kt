package io.github.igarashitm.shadowcast.asr

import android.content.Context
import android.net.Uri
import io.github.igarashitm.shadowcast.audio.AudioDecoder
import io.github.igarashitm.shadowcast.audio.Phrase
import io.github.igarashitm.shadowcast.audio.PhraseSegmenter
import io.github.igarashitm.shadowcast.audio.Resampler
import io.github.igarashitm.shadowcast.lookup.Heard
import io.github.igarashitm.shadowcast.lookup.RangeRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.withContext

/**
 * Recognizes a short stretch of [audio] with [model] for "As said here", cut at pauses like a
 * transcription. The audio is decoded before the engine is asked for, so it's held only briefly,
 * and a busy engine is given up on ([ParakeetEngine.acquireSoon]). Glue only.
 */
class ParakeetRangeRecognizer(
    private val context: Context,
    private val engine: ParakeetEngine,
    private val model: AsrModel,
    private val audio: Uri,
) : RangeRecognizer {
    override suspend fun hear(fromMs: Long, toMs: Long): Heard = withContext(Dispatchers.IO) {
        val phrases = decode(fromMs, toMs)
        val asked = System.currentTimeMillis()
        val recognizer = engine.acquireSoon(model, ENGINE_WAIT_MS)
            ?: return@withContext Heard.Failed("Parakeet is busy")
        try {
            val loadMs = System.currentTimeMillis() - asked
            val words = phrases.flatMap { phrase ->
                ensureActive()
                val heard = recognizer.recognize(phrase.samples)
                TokenWords.words(heard.tokens, heard.timestampsSec, heard.durationsSec, phrase.startMs, phrase.endMs)
                    ?: return@withContext Heard.Failed("no word times")
            }
            Heard.Words(words, loadMs)
        } finally {
            withContext(NonCancellable) { engine.release() }
        }
    }

    private suspend fun decode(fromMs: Long, toMs: Long): List<Phrase> {
        val segmenter = PhraseSegmenter(startMs = fromMs)
        val phrases = mutableListOf<Phrase>()
        var left = ((toMs - fromMs) * Resampler.TARGET_SAMPLE_RATE / 1000).toInt()
        AudioDecoder.decode(context, audio, fromMs).transformWhile { pcm ->
            emit(if (pcm.size > left) pcm.copyOf(left) else pcm)
            left -= pcm.size
            left > 0
        }.collect { phrases += segmenter.feed(it) }
        return phrases + segmenter.flush()
    }

    private companion object {
        /** Long enough for a transcription to finish its phrase, too short for a model's whole answer. */
        const val ENGINE_WAIT_MS = 3_000L
    }
}
