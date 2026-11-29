package io.github.igarashitm.shadowcast.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mp3.Mp3Extractor
import io.github.igarashitm.shadowcast.audio.Mp3Index
import io.github.igarashitm.shadowcast.audio.Mp3Indexes
import io.github.igarashitm.shadowcast.audio.Mp3SampleClock
import io.github.igarashitm.shadowcast.debug.DebugLog

/**
 * Media3's MP3 extractor with exact seeking from an [Mp3Index] (#67, [LocalSeeking]).
 *
 * Up to Media3 1.8, `Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING` always indexed frames as it read. Since
 * 1.9 it is only a fallback: a Xing table of contents (100 points, seconds apart in an hour-long
 * episode) wins when present, and a file without VBR headers is assumed to be constant bitrate, so
 * seeks in VBR podcasts land seconds away again. Here Media3 still parses the frames, but the seek
 * map comes from the header scan the app already makes for transcription (cached by
 * [Mp3Indexes]), and each sample's time is read from the index by the byte offset it starts at,
 * because after a seek the extractor would date samples by its own, approximate, seeker
 * ([Mp3SampleClock]). The index is looked up once, on the loading thread, when Media3 first reports
 * the duration.
 *
 * When the file isn't layer III MP3 (no index), everything is Media3's own.
 */
@OptIn(UnstableApi::class)
class ExactMp3Extractor(private val delegate: Extractor, index: () -> Mp3Index?) : Extractor by delegate {
    private val index: Mp3Index? by lazy(LazyThreadSafetyMode.NONE, index)
    private val clock: Mp3SampleClock? by lazy(LazyThreadSafetyMode.NONE) { this.index?.let(::Mp3SampleClock) }
    private var input: ExtractorInput? = null

    override fun init(output: ExtractorOutput) {
        delegate.init(Output(output))
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        this.input = input
        return delegate.read(input, seekPosition)
    }

    private inner class Output(private val output: ExtractorOutput) : ExtractorOutput by output {
        override fun track(id: Int, type: Int): TrackOutput = Track(output.track(id, type))

        override fun seekMap(seekMap: SeekMap) {
            output.seekMap(index?.let(::IndexSeekMap) ?: seekMap)
        }
    }

    private inner class Track(private val track: TrackOutput) : TrackOutput by track {
        override fun durationUs(durationUs: Long) {
            track.durationUs(index?.durationUs ?: durationUs)
        }

        override fun sampleMetadata(
            timeUs: Long,
            flags: Int,
            size: Int,
            offset: Int,
            cryptoData: TrackOutput.CryptoData?,
        ) {
            val start = input?.position?.minus(size + offset)
            val exact = if (start == null) timeUs else clock?.timeUs(start, timeUs) ?: timeUs
            track.sampleMetadata(exact, flags, size, offset, cryptoData)
        }
    }

    private class IndexSeekMap(private val index: Mp3Index) : SeekMap {
        override fun isSeekable() = true

        override fun getDurationUs() = index.durationUs

        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val (offset, time) = index.locate(timeUs.coerceAtLeast(0), prerollUs = 0)
            return SeekMap.SeekPoints(SeekPoint(time, offset))
        }
    }

    /** [delegate]'s extractors, with each MP3 one made exact for the file at the item's URI. */
    class Factory(private val context: Context, private val delegate: ExtractorsFactory) :
        ExtractorsFactory by delegate {
        override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> {
            val extractors = delegate.createExtractors(uri, responseHeaders)
            return Array(extractors.size) { i ->
                val extractor = extractors[i]
                if (extractor is Mp3Extractor) ExactMp3Extractor(extractor) { indexOf(uri) } else extractor
            }
        }

        private fun indexOf(uri: Uri): Mp3Index? = try {
            Mp3Indexes.get(context, uri)
        } catch (e: Exception) {
            DebugLog.w("Playback", "No MP3 index for $uri; seeking is Media3's own", e)
            null
        }
    }
}
