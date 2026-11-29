package io.github.igarashitm.shadowcast.audio

/**
 * Where each MP3 frame starts in the file and when it plays, read from the frame headers without
 * decoding (#56 sync cost). [DecodeResume] has to walk frames from the start because
 * `MediaExtractor.seekTo` is inexact for VBR MP3, so each resume cost O(position): 3.7 s to reach
 * 48:54 on the TB336FU, for every sync sample. Scanning the headers once gives the exact time of
 * every frame (frames have a fixed number of samples whatever their bitrate), and a resume then
 * starts reading at the right byte offset.
 *
 * Only MPEG audio layer III is indexed (what podcasts use); anything else gives no index and
 * decoding falls back to walking. A leading ID3v2 tag and the Xing/Info frame (which holds no
 * audio) are skipped, and junk between frames is skipped by searching for the next frame header.
 */
class Mp3Index private constructor(
    private val offsets: LongArray,
    private val timesUs: LongArray,
    /** When the last frame ends: the exact duration. */
    val durationUs: Long,
) {
    val frames: Int get() = offsets.size

    /** When the frame starting exactly at byte [offset] plays, or null when no frame starts there. */
    fun timeAt(offset: Long): Long? {
        val i = offsets.binarySearch(offset)
        return if (i >= 0) timesUs[i] else null
    }

    /** The byte offset and time of the last frame starting at least [prerollUs] before [timeUs]. */
    fun locate(timeUs: Long, prerollUs: Long = DecodeResume.PREROLL_US): Pair<Long, Long> {
        val target = timeUs - prerollUs
        var lo = 0
        var hi = timesUs.lastIndex
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (timesUs[mid] <= target) lo = mid else hi = mid - 1
        }
        return offsets[lo] to timesUs[lo]
    }

    /** Random-access reads of the file: up to [length] bytes at [position] into [buffer], the count read (-1 at the end). */
    fun interface Source {
        fun read(position: Long, buffer: ByteArray, length: Int): Int
    }

    companion object {
        private const val WINDOW = 256 * 1024
        private const val HEADER = 4
        private const val ID3_HEADER = 10
        private const val MAX_RESYNC = 64 * 1024
        private const val MIN_FRAMES = 2

        private val BITRATES_V1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
        private val BITRATES_V2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
        private val RATES_V1 = intArrayOf(44_100, 48_000, 32_000)

        /** The index of the MP3 in [source] of [size] bytes, or null when it isn't layer III MP3. */
        fun scan(source: Source, size: Long): Mp3Index? {
            val reader = Reader(source, size)
            var position = id3Size(reader)
            val offsets = ArrayList<Long>()
            val times = ArrayList<Long>()
            var samples = 0L
            var durationUs = 0L
            var first = true
            while (position + HEADER <= size) {
                val frame = frameAt(reader, position)
                if (frame == null) {
                    position = resync(reader, position + 1) ?: break
                    continue
                }
                if (!(first && isInfoFrame(reader, position, frame))) {
                    offsets += position
                    times += samples * 1_000_000L / frame.sampleRate
                    samples += frame.samples
                    durationUs = samples * 1_000_000L / frame.sampleRate
                }
                first = false
                position += frame.length
            }
            if (offsets.size < MIN_FRAMES) return null
            return Mp3Index(offsets.toLongArray(), times.toLongArray(), durationUs)
        }

        private class Frame(val length: Int, val samples: Int, val sampleRate: Int, val sideInfo: Int)

        private fun frameAt(reader: Reader, position: Long): Frame? {
            val b0 = reader.byte(position)
            val b1 = reader.byte(position + 1)
            val b2 = reader.byte(position + 2)
            val b3 = reader.byte(position + 3)
            if (b0 != 0xFF || (b1 and 0xE0) != 0xE0) return null
            val version = (b1 shr 3) and 0x3
            val layer = (b1 shr 1) and 0x3
            if (version == 1 || layer != 1) return null
            val bitrateIndex = (b2 shr 4) and 0xF
            val rateIndex = (b2 shr 2) and 0x3
            if (bitrateIndex == 0 || bitrateIndex == 15 || rateIndex == 3) return null
            val mpeg1 = version == 3
            val bitrate = (if (mpeg1) BITRATES_V1 else BITRATES_V2)[bitrateIndex] * 1_000
            val rate = RATES_V1[rateIndex] / when (version) {
                3 -> 1
                2 -> 2
                else -> 4
            }
            val padding = (b2 shr 1) and 0x1
            val mono = ((b3 shr 6) and 0x3) == 3
            val length = (if (mpeg1) 144 else 72) * bitrate / rate + padding
            val sideInfo = if (mpeg1) (if (mono) 17 else 32) else (if (mono) 9 else 17)
            return Frame(length, if (mpeg1) 1_152 else 576, rate, sideInfo).takeIf { length > HEADER }
        }

        /** The first frame is often a Xing or Info header with the stream's table of contents, not audio. */
        private fun isInfoFrame(reader: Reader, position: Long, frame: Frame): Boolean {
            val at = position + HEADER + frame.sideInfo
            val tag = (0 until 4).map { reader.byte(at + it).toChar() }.joinToString("")
            return tag == "Xing" || tag == "Info"
        }

        /** The next position from [from] where two consecutive frames start, or null when none is near. */
        private fun resync(reader: Reader, from: Long): Long? {
            var p = from
            while (p + HEADER <= reader.size && p - from < MAX_RESYNC) {
                val frame = frameAt(reader, p)
                if (frame != null && frameAt(reader, p + frame.length) != null) return p
                p++
            }
            return null
        }

        private fun id3Size(reader: Reader): Long {
            if (reader.byte(0) != 'I'.code || reader.byte(1) != 'D'.code || reader.byte(2) != '3'.code) return 0
            val footer = if ((reader.byte(5) and 0x10) != 0) ID3_HEADER else 0
            val size = (6..9).fold(0L) { acc, i -> (acc shl 7) or (reader.byte(i.toLong()).toLong() and 0x7F) }
            return ID3_HEADER + size + footer
        }
    }

    /** Reads [Source] through one window, so a scan reads the file once in large blocks. */
    private class Reader(private val source: Source, val size: Long) {
        private val window = ByteArray(WINDOW)
        private var start = -1L
        private var length = 0

        fun byte(position: Long): Int {
            if (position < 0 || position >= size) return -1
            if (start < 0 || position < start || position >= start + length) {
                start = position
                length = source.read(position, window, window.size).coerceAtLeast(0)
                if (length == 0) return -1
            }
            return window[(position - start).toInt()].toInt() and 0xFF
        }
    }
}
