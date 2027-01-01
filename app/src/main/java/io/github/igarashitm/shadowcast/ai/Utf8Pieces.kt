package io.github.igarashitm.shadowcast.ai

/** Puts UTF-8 text together from pieces that may end within a character, as a model's tokens do. */
class Utf8Pieces {
    private var open = ByteArray(0)

    /** The characters that [piece] completes; the bytes of an unfinished one wait for the next piece. */
    fun add(piece: ByteArray): String {
        val bytes = open + piece
        val end = bytes.size - unfinished(bytes)
        open = bytes.copyOfRange(end, bytes.size)
        return String(bytes, 0, end, Charsets.UTF_8)
    }

    /** How many bytes at the end belong to a character that isn't complete. */
    private fun unfinished(bytes: ByteArray): Int {
        for (back in 1..minOf(MAX_BYTES, bytes.size)) {
            val byte = bytes[bytes.size - back].toInt() and 0xFF
            val length = when {
                byte < 0x80 -> 1
                byte >= 0xF0 -> 4
                byte >= 0xE0 -> 3
                byte >= 0xC0 -> 2
                else -> continue
            }
            return if (length > back) back else 0
        }
        return 0
    }

    private companion object {
        const val MAX_BYTES = 4
    }
}
