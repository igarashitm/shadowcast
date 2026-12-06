package io.github.igarashitm.shadowcast.benchmark

import java.io.File
import java.io.InputStream

/**
 * Google's FLEURS speech set (CC BY 4.0), the Japanese benchmark reference (#60): read sentences,
 * each a clip with its transcript. Its test split comes as a TSV of transcripts and one tar.gz of
 * 16 kHz WAV clips, both pinned to a dataset revision on Hugging Face and checked by size and
 * SHA-256, downloaded only in debug builds when the benchmark asks for them.
 */
object Fleurs {
    const val REVISION = "70bb2e84b976b7e960aa89f1c648e09c59f894dd"
    private const val BASE = "https://huggingface.co/datasets/google/fleurs/resolve/$REVISION/data/ja_jp"

    const val TSV_URL = "$BASE/test.tsv"
    const val TSV_BYTES = 361_174L
    const val TSV_SHA256 = "5dd9643511437414681ad3f23508596c621cdf78978724a09f1f06fefe9d300b"

    /** The English test transcripts, for the translation benchmark's FLEURS pairs (#88). */
    const val EN_TSV_URL = "https://huggingface.co/datasets/google/fleurs/resolve/$REVISION/data/en_us/test.tsv"
    const val EN_TSV_BYTES = 367_864L
    const val EN_TSV_SHA256 = "74c046239374deeb60fa63f258f907388093a32bcaa3140965f70ef05c79f7ca"

    const val AUDIO_URL = "$BASE/audio/test.tar.gz"
    const val AUDIO_BYTES = 448_762_391L
    const val AUDIO_SHA256 = "5de465fa7aaafc4e2c13aba44771550b8cd2dd29bb9b265daeb6d92ca8e0c136"

    /** Clips the benchmark can run; the test split has 650. */
    val CLIP_COUNTS = listOf(25, 100, 650)

    data class Clip(val id: String, val file: String, val text: String)

    /**
     * The clips in FLEURS's TSV: id, file name, raw transcription, … The raw transcription keeps
     * the punctuation and digits as written, which the CER normalization handles. A sentence read
     * by several speakers appears once per recording.
     */
    fun parseTsv(text: String): List<Clip> = text.lineSequence().mapNotNull { line ->
        val fields = line.split('\t')
        if (fields.size < 3 ||
            !fields[1].endsWith(".wav")
        ) {
            null
        } else {
            Clip("${fields[0]}-${fields[1].removeSuffix(".wav").takeLast(4)}", fields[1], fields[2])
        }
    }.toList()

    /**
     * Copies the files of an uncompressed tar stream whose base names are in [names] into [dir],
     * stopping once all are found, and returns how many were written. Only regular files are
     * written, under their base name, so no path in the archive can reach outside [dir].
     */
    fun extract(tar: InputStream, names: Set<String>, dir: File): Int {
        dir.mkdirs()
        val header = ByteArray(BLOCK)
        var found = 0
        while (found < names.size) {
            if (!readFully(tar, header)) break
            if (header.all { it.toInt() == 0 }) break
            val name = String(header, 0, NAME_LENGTH, Charsets.US_ASCII).trimEnd('\u0000')
            val size =
                String(header, SIZE_OFFSET, SIZE_LENGTH, Charsets.US_ASCII).trim('\u0000', ' ').toLongOrNull(OCTAL)
                    ?: 0L
            val type = header[TYPE_OFFSET].toInt().toChar()
            val base = name.substringAfterLast('/')
            val wanted = (type == '0' || type == '\u0000') && base in names
            if (wanted) {
                File(dir, base).outputStream().use { out -> copy(tar, out, size) }
                found++
            } else {
                skip(tar, size)
            }
            skip(tar, (BLOCK - size % BLOCK) % BLOCK)
        }
        return found
    }

    private fun readFully(input: InputStream, buffer: ByteArray): Boolean {
        var read = 0
        while (read < buffer.size) {
            val n = input.read(buffer, read, buffer.size - read)
            if (n < 0) return false
            read += n
        }
        return true
    }

    private fun copy(input: InputStream, out: java.io.OutputStream, size: Long) {
        val buffer = ByteArray(COPY_BUFFER)
        var left = size
        while (left > 0) {
            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
            if (n < 0) break
            out.write(buffer, 0, n)
            left -= n
        }
    }

    private fun skip(input: InputStream, size: Long) {
        var left = size
        val buffer = ByteArray(COPY_BUFFER)
        while (left > 0) {
            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
            if (n < 0) break
            left -= n
        }
    }

    private const val BLOCK = 512
    private const val NAME_LENGTH = 100
    private const val SIZE_OFFSET = 124
    private const val SIZE_LENGTH = 12
    private const val TYPE_OFFSET = 156
    private const val OCTAL = 8
    private const val COPY_BUFFER = 64 * 1024
}
