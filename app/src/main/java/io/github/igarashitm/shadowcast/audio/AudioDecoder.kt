package io.github.igarashitm.shadowcast.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import io.github.igarashitm.shadowcast.debug.DebugLog
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/** Decodes any audio file Android can read (MP3, M4A/AAC, OGG, ...) into 16 kHz mono 16-bit PCM. */
object AudioDecoder {
    private const val TIMEOUT_US = 10_000L

    /** Duration of the first audio track in milliseconds, or 0 if unknown. */
    fun durationMs(context: Context, uri: Uri): Long {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            val format = audioTrack(extractor)?.second ?: return 0L
            if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000 else 0L
        } catch (e: Exception) {
            0L
        } finally {
            extractor.release()
        }
    }

    /**
     * Emits PCM chunks in playback order, starting exactly at [fromMs].
     * Cancellation stops decoding promptly.
     */
    fun decode(context: Context, uri: Uri, fromMs: Long = 0L): Flow<ShortArray> = flow {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val (track, format) = audioTrack(extractor)
                ?: throw IllegalArgumentException("No audio track found in this file")
            extractor.selectTrack(track)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            if (fromMs > 0) resumeAt(extractor, mime, fromMs)

            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            DebugLog.i(
                "AudioDecoder",
                "Track $track: $mime, $sampleRate Hz, $channels ch, decoder ${decoder.name}, from $fromMs ms",
            )
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            var resampler = LinearResampler(sampleRate)

            val info = MediaCodec.BufferInfo()
            // Seeking lands on a sync frame at or before fromMs; drop output until fromMs.
            var samplesToSkip = -1L
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                currentCoroutineContext().ensureActive()

                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        val inBuf = decoder.getInputBuffer(inIndex)!!
                        val size = extractor.readSampleData(inBuf, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIndex = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val out = decoder.outputFormat
                        val newRate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (out.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            encoding = out.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                        DebugLog.i("AudioDecoder", "Output format: $newRate Hz, $channels ch, encoding $encoding")
                        if (newRate != sampleRate) {
                            sampleRate = newRate
                            resampler = LinearResampler(sampleRate)
                        }
                    }

                    outIndex >= 0 -> {
                        if (info.size > 0) {
                            val buf = decoder.getOutputBuffer(outIndex)!!
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            val mono = toMonoFloat(buf.slice().order(ByteOrder.nativeOrder()), channels, encoding)
                            if (samplesToSkip < 0) {
                                val leadMs = (fromMs - info.presentationTimeUs / 1000).coerceAtLeast(0)
                                samplesToSkip = leadMs * LinearResampler.TARGET_SAMPLE_RATE / 1000
                            }
                            var pcm = resampler.process(mono)
                            decoder.releaseOutputBuffer(outIndex, false)
                            if (samplesToSkip > 0) {
                                val skip = minOf(samplesToSkip, pcm.size.toLong()).toInt()
                                samplesToSkip -= skip
                                pcm = pcm.copyOfRange(skip, pcm.size)
                            }
                            if (pcm.isNotEmpty()) emit(pcm)
                        } else {
                            decoder.releaseOutputBuffer(outIndex, false)
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
        } finally {
            codec?.let {
                runCatching { it.stop() }
                it.release()
            }
            extractor.release()
        }
    }.flowOn(Dispatchers.IO)

    /** Moves [extractor] to just before [fromMs], exactly also in VBR MP3s ([DecodeResume]). */
    private suspend fun resumeAt(extractor: MediaExtractor, mime: String, fromMs: Long) {
        if (DecodeResume.seeksExactly(mime)) {
            extractor.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            return
        }
        val started = System.currentTimeMillis()
        val context = currentCoroutineContext()
        val skipped = DecodeResume.skipTo(fromMs, { extractor.sampleTime }) {
            context.ensureActive()
            extractor.advance()
        }
        DebugLog.i(
            "AudioDecoder",
            "Skipped $skipped frames to ${extractor.sampleTime / 1000} ms (resume at $fromMs ms) " +
                "in ${System.currentTimeMillis() - started} ms",
        )
    }

    private fun audioTrack(extractor: MediaExtractor): Pair<Int, MediaFormat>? {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            if (format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) return i to format
        }
        return null
    }

    private fun toMonoFloat(buf: java.nio.ByteBuffer, channels: Int, encoding: Int): FloatArray {
        val ch = channels.coerceAtLeast(1)
        return if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val fb = buf.asFloatBuffer()
            val frames = fb.remaining() / ch
            FloatArray(frames) { f ->
                var sum = 0f
                for (c in 0 until ch) sum += fb.get(f * ch + c)
                sum / ch
            }
        } else {
            val sb = buf.asShortBuffer()
            val frames = sb.remaining() / ch
            FloatArray(frames) { f ->
                var sum = 0f
                for (c in 0 until ch) sum += sb.get(f * ch + c)
                sum / ch / 32768f
            }
        }
    }
}
