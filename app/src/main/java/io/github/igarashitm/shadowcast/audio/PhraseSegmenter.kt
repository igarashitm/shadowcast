package io.github.igarashitm.shadowcast.audio

import kotlin.math.log10
import kotlin.math.sqrt

/** A stretch of speech between pauses. Times are milliseconds from the start of the file. */
class Phrase(
    val startMs: Long,
    val endMs: Long,
    /** First and last frames judged to contain speech; tighter than [startMs]..[endMs]. */
    val voicedStartMs: Long,
    val voicedEndMs: Long,
    /** 16 kHz mono 16-bit PCM. */
    val samples: ShortArray,
)

/**
 * Splits a 16 kHz mono PCM stream into phrases at pauses, so each phrase's start time is exact
 * even though the recognizer used per phrase gives no timestamps.
 *
 * Voice activity is a simple energy gate against an adaptive noise floor, which copes with
 * background music beds. Phrases shorter than [minPhraseMs] keep growing past pauses (fewer,
 * longer recognizer calls); phrases reaching [maxPhraseMs] are cut at their quietest recent frame.
 */
class PhraseSegmenter(
    /** Position in the file of the first sample fed, for resuming part-way through. */
    startMs: Long = 0L,
    private val minPhraseMs: Int = 2_000,
    private val maxPhraseMs: Int = 15_000,
    private val minPauseMs: Int = 300,
    private val sampleRate: Int = LinearResampler.TARGET_SAMPLE_RATE,
) {
    private val frameMs = 20
    private val frameSize = sampleRate * frameMs / 1000
    private val maxFrames = maxPhraseMs / frameMs
    private val minFrames = minPhraseMs / frameMs
    private val minPauseFrames = minPauseMs / frameMs
    private val forcedCutSearchFrames = 3_000 / frameMs

    private val buf = ShortArray(maxFrames * frameSize)
    private var bufLen = 0
    private var bufStartSample = startMs * sampleRate / 1000

    private val frameDb = FloatArray(maxFrames)
    private val voiced = BooleanArray(maxFrames)
    private var frameCount = 0
    private var pauseFrames = 0

    private var noiseFloorDb = -70f
    private val out = ArrayList<Phrase>()

    /** Feeds PCM samples; returns phrases completed by this input. */
    fun feed(samples: ShortArray): List<Phrase> {
        for (s in samples) {
            buf[bufLen++] = s
            if (bufLen == (frameCount + 1) * frameSize) onFrame()
        }
        return drain()
    }

    /** Emits whatever speech remains at end of stream. */
    fun flush(): List<Phrase> {
        if (frameCount > 0) cut(frameCount)
        bufLen = 0
        return drain()
    }

    private fun drain(): List<Phrase> {
        if (out.isEmpty()) return emptyList()
        val result = ArrayList(out)
        out.clear()
        return result
    }

    private fun onFrame() {
        val start = frameCount * frameSize
        var sumSq = 0.0
        for (i in start until start + frameSize) {
            val v = buf[i] / 32768.0
            sumSq += v * v
        }
        val db = (20 * log10(sqrt(sumSq / frameSize) + 1e-9)).toFloat().coerceAtLeast(MIN_DB)

        // Noise floor drops instantly to quiet frames and creeps up slowly (~1 dB/s),
        // so it settles on the quiet gaps between words rather than on speech.
        noiseFloorDb = if (db < noiseFloorDb) db else noiseFloorDb + FLOOR_RISE_DB_PER_FRAME
        val isVoiced = db > maxOf(noiseFloorDb + VOICE_MARGIN_DB, MIN_VOICE_DB)

        frameDb[frameCount] = db
        voiced[frameCount] = isVoiced
        frameCount++
        pauseFrames = if (isVoiced) 0 else pauseFrames + 1

        when {
            frameCount >= minFrames && pauseFrames >= minPauseFrames ->
                cut(frameCount - pauseFrames / 2)

            // middle of the pause
            frameCount >= maxFrames -> cut(quietestRecentFrame())
        }
    }

    private fun quietestRecentFrame(): Int {
        var best = frameCount - 1
        for (f in (frameCount - forcedCutSearchFrames).coerceAtLeast(1) until frameCount) {
            if (frameDb[f] < frameDb[best]) best = f
        }
        return best.coerceAtLeast(1)
    }

    /** Emits frames [0, cutFrame) as a phrase (if it contains speech) and keeps the rest. */
    private fun cut(cutFrame: Int) {
        val firstVoiced = (0 until cutFrame).firstOrNull { voiced[it] }
        if (firstVoiced != null) {
            val lastVoiced = (cutFrame - 1 downTo 0).first { voiced[it] }
            val startSample = bufStartSample
            out += Phrase(
                startMs = samplesToMs(startSample),
                endMs = samplesToMs(startSample + cutFrame * frameSize),
                voicedStartMs = samplesToMs(startSample + firstVoiced * frameSize),
                voicedEndMs = samplesToMs(startSample + (lastVoiced + 1) * frameSize),
                samples = buf.copyOfRange(0, minOf(cutFrame * frameSize, bufLen)),
            )
        }

        val cutSample = cutFrame * frameSize
        val remaining = (bufLen - cutSample).coerceAtLeast(0)
        System.arraycopy(buf, cutSample.coerceAtMost(bufLen), buf, 0, remaining)
        bufLen = remaining
        bufStartSample += cutSample

        val keptFrames = frameCount - cutFrame
        System.arraycopy(frameDb, cutFrame, frameDb, 0, keptFrames)
        System.arraycopy(voiced, cutFrame, voiced, 0, keptFrames)
        frameCount = keptFrames
        pauseFrames = 0
        for (f in frameCount - 1 downTo 0) {
            if (voiced[f]) break
            pauseFrames++
        }
    }

    private fun samplesToMs(samples: Long): Long = samples * 1000 / sampleRate

    private companion object {
        const val MIN_DB = -70f
        const val FLOOR_RISE_DB_PER_FRAME = 0.02f
        const val VOICE_MARGIN_DB = 12f
        const val MIN_VOICE_DB = -50f
    }
}

/**
 * Splits a phrase in two at its quietest 20 ms frame within the middle third, for retrying a phrase
 * the recognizer rejected. Returns null if the phrase is too short to split usefully.
 */
fun Phrase.splitAtQuietest(
    sampleRate: Int = LinearResampler.TARGET_SAMPLE_RATE,
    minPartMs: Long = 1_500,
): Pair<Phrase, Phrase>? {
    if (endMs - startMs < 2 * minPartMs) return null
    val frame = sampleRate / 50
    val frames = samples.size / frame
    if (frames < 3) return null

    var best = frames / 3
    var bestEnergy = Double.MAX_VALUE
    for (f in frames / 3 until frames * 2 / 3) {
        var sum = 0.0
        for (i in f * frame until (f + 1) * frame) sum += samples[i].toDouble() * samples[i]
        if (sum < bestEnergy) {
            bestEnergy = sum
            best = f
        }
    }
    val cutSample = best * frame
    val cutMs = startMs + cutSample * 1000L / sampleRate
    val first = Phrase(
        startMs = startMs,
        endMs = cutMs,
        voicedStartMs = voicedStartMs.coerceAtMost(cutMs),
        voicedEndMs = voicedEndMs.coerceAtMost(cutMs),
        samples = samples.copyOfRange(0, cutSample),
    )
    val second = Phrase(
        startMs = cutMs,
        endMs = endMs,
        voicedStartMs = voicedStartMs.coerceAtLeast(cutMs),
        voicedEndMs = voicedEndMs.coerceAtLeast(cutMs),
        samples = samples.copyOfRange(cutSample, samples.size),
    )
    return first to second
}

/**
 * The part of this phrase between [fromMs] and [toMs] (clamped to the phrase), for recognizing a
 * piece of it again; the voiced span is clamped the same way.
 */
fun Phrase.slice(fromMs: Long, toMs: Long, sampleRate: Int = LinearResampler.TARGET_SAMPLE_RATE): Phrase {
    val start = fromMs.coerceIn(startMs, endMs)
    val end = toMs.coerceIn(start, endMs)
    val from = ((start - startMs) * sampleRate / 1000).toInt().coerceIn(0, samples.size)
    val to = ((end - startMs) * sampleRate / 1000).toInt().coerceIn(from, samples.size)
    return Phrase(
        startMs = start,
        endMs = end,
        voicedStartMs = voicedStartMs.coerceIn(start, end),
        voicedEndMs = voicedEndMs.coerceIn(start, end),
        samples = samples.copyOfRange(from, to),
    )
}
