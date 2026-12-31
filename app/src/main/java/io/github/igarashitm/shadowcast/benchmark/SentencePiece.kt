package io.github.igarashitm.shadowcast.benchmark

import java.io.ByteArrayOutputStream
import java.text.Normalizer

/**
 * A SentencePiece tokenizer in plain Kotlin, for the translation benchmark's models (#88): Marian
 * (ElanMT) ships unigram models, M2M100 a BPE one. It reads the `.model` file (a protobuf) itself,
 * so no tokenizer library is needed.
 *
 * Normalization is approximated: NFKC, extra whitespace removed, a "▁" prefix and "▁" for each
 * space. The models' own normalizer ("nmt_nfkc") is a precompiled character map that also drops
 * control characters; for the benchmark's plain sentences the two agree. A [verbatim] model
 * (CAT-Translate, #93) has no normalizer and keeps line breaks and repeated spaces.
 */
class SentencePiece(
    val pieces: List<Piece>,
    val type: ModelType,
    private val addDummyPrefix: Boolean = true,
    private val verbatim: Boolean = false,
) {
    enum class ModelType { UNIGRAM, BPE }

    enum class PieceType { NORMAL, UNKNOWN, CONTROL, USER_DEFINED, UNUSED, BYTE }

    data class Piece(val text: String, val score: Float, val type: PieceType = PieceType.NORMAL)

    private val index: Map<String, Int> = HashMap<String, Int>().also { map ->
        pieces.forEachIndexed { i, p ->
            if (p.type == PieceType.NORMAL || p.type == PieceType.USER_DEFINED) map.putIfAbsent(p.text, i)
        }
    }
    private val bytes: Map<Int, Int> = pieces.withIndex().filter { it.value.type == PieceType.BYTE }
        .associate { (id, piece) -> byteOf(piece.text) to id }
    private val unknown = pieces.indexOfFirst { it.type == PieceType.UNKNOWN }.coerceAtLeast(0)
    private val longest = pieces.maxOfOrNull { it.text.length } ?: 1
    private val unknownScore = (pieces.minOfOrNull { it.score } ?: 0f) - UNKNOWN_PENALTY

    /** The pieces [text] is split into, as strings (unknown characters as themselves). */
    fun encode(text: String): List<String> {
        val normalized = normalize(text)
        if (normalized.isEmpty()) return emptyList()
        return when (type) {
            ModelType.UNIGRAM -> viterbi(normalized)
            ModelType.BPE -> bpe(normalized)
        }
    }

    /** Whether [piece] is in the model; [encode] can return characters that aren't. */
    fun contains(piece: String): Boolean = piece in index

    /** The id of [piece], control pieces such as `</s>` included. */
    fun id(piece: String): Int = pieces.indexOfFirst { it.text == piece }.also {
        require(it >= 0) { "The tokenizer has no $piece" }
    }

    /** The ids of [text]'s pieces; a character without one becomes the pieces of its UTF-8 bytes. */
    fun ids(text: String): IntArray = encode(text).flatMap { piece ->
        index[piece]?.let(::listOf) ?: piece.toByteArray().map { bytes[it.toInt() and 0xff] ?: unknown }
    }.toIntArray()

    /** The text of [ids], without control pieces. */
    fun decode(ids: IntArray): String {
        val out = ByteArrayOutputStream()
        for (id in ids) {
            val piece = pieces.getOrNull(id) ?: continue
            when (piece.type) {
                PieceType.BYTE -> out.write(byteOf(piece.text))
                PieceType.CONTROL, PieceType.UNKNOWN, PieceType.UNUSED -> Unit
                else -> out.write(piece.text.replace(SPACE, " ").toByteArray())
            }
        }
        return out.toByteArray().decodeToString()
    }

    fun normalize(text: String): String {
        if (verbatim) return (if (addDummyPrefix) SPACE else "") + text.replace(" ", SPACE)
        val collapsed = Normalizer.normalize(text, Normalizer.Form.NFKC).trim().replace(Regex("\\s+"), " ")
        if (collapsed.isEmpty()) return ""
        return (if (addDummyPrefix) SPACE else "") + collapsed.replace(" ", SPACE)
    }

    /** The best-scoring split into pieces; a character no piece covers becomes an unknown piece. */
    private fun viterbi(text: String): List<String> {
        val n = text.length
        val best = DoubleArray(n + 1) { Double.NEGATIVE_INFINITY }
        val from = IntArray(n + 1) { -1 }
        best[0] = 0.0
        for (start in 0 until n) {
            if (best[start] == Double.NEGATIVE_INFINITY) continue
            var covered = false
            for (end in start + 1..minOf(n, start + longest)) {
                val id = index[text.substring(start, end)] ?: continue
                covered = covered || end == start + Character.charCount(text.codePointAt(start))
                val score = best[start] + pieces[id].score
                if (score > best[end]) {
                    best[end] = score
                    from[end] = start
                }
            }
            if (!covered) {
                val end = start + Character.charCount(text.codePointAt(start))
                val score = best[start] + unknownScore
                if (score > best[end]) {
                    best[end] = score
                    from[end] = start
                }
            }
        }
        val out = ArrayList<String>()
        var end = n
        while (end > 0) {
            val start = from[end]
            out += text.substring(start, end)
            end = start
        }
        return out.asReversed()
    }

    /** SentencePiece BPE: merge the adjacent pair whose union is the best-scoring piece, until none is. */
    private fun bpe(text: String): List<String> {
        val symbols = ArrayList<String>()
        var i = 0
        while (i < text.length) {
            val next = i + Character.charCount(text.codePointAt(i))
            symbols += text.substring(i, next)
            i = next
        }
        while (true) {
            var bestAt = -1
            var bestScore = Float.NEGATIVE_INFINITY
            for (k in 0 until symbols.size - 1) {
                val id = index[symbols[k] + symbols[k + 1]] ?: continue
                if (pieces[id].score > bestScore) {
                    bestScore = pieces[id].score
                    bestAt = k
                }
            }
            if (bestAt < 0) break
            symbols[bestAt] = symbols[bestAt] + symbols[bestAt + 1]
            symbols.removeAt(bestAt + 1)
        }
        return symbols
    }

    companion object {
        const val SPACE = "▁"
        private const val UNKNOWN_PENALTY = 10f

        /** The byte of a byte piece, which is written `<0x0A>`. */
        private fun byteOf(piece: String): Int = piece.removeSurrounding("<0x", ">").toInt(16)

        /** Joins output pieces into text: "▁" is a space, and the leading one is dropped. */
        fun detokenize(pieces: List<String>): String = pieces.joinToString("").replace(SPACE, " ").trim()

        /** Reads a SentencePiece `.model` file: its pieces, the model type and whether it adds a "▁" prefix. */
        fun parse(bytes: ByteArray): SentencePiece {
            val pieces = ArrayList<Piece>()
            var type = ModelType.UNIGRAM
            var dummyPrefix = true
            var normalizer = ""
            var trims = true
            Proto(bytes).fields { field, value ->
                when (field) {
                    1 -> pieces += piece(value as ByteArray)

                    2 -> Proto(value as ByteArray).fields { f, v ->
                        if (f == 3) type = if (v as Long == 2L) ModelType.BPE else ModelType.UNIGRAM
                    }

                    3 -> Proto(value as ByteArray).fields { f, v ->
                        when (f) {
                            1 -> normalizer = String(v as ByteArray, Charsets.UTF_8)
                            3 -> dummyPrefix = v as Long != 0L
                            4 -> trims = v as Long != 0L
                        }
                    }
                }
            }
            return SentencePiece(pieces, type, dummyPrefix, verbatim = normalizer == "identity" && !trims)
        }

        private fun piece(bytes: ByteArray): Piece {
            var text = ""
            var score = 0f
            var type = PieceType.NORMAL
            Proto(bytes).fields { field, value ->
                when (field) {
                    1 -> text = String(value as ByteArray, Charsets.UTF_8)
                    2 -> score = Float.fromBits((value as Long).toInt())
                    3 -> type = PieceType.entries.getOrElse((value as Long).toInt() - 1) { PieceType.NORMAL }
                }
            }
            return Piece(text, score, type)
        }
    }
}

/**
 * Just enough of the protobuf wire format to read a SentencePiece model: varints and 32-bit values
 * as [Long], length-delimited fields as [ByteArray]; 64-bit fields are skipped.
 */
internal class Proto(private val bytes: ByteArray) {
    private var at = 0

    fun fields(each: (field: Int, value: Any) -> Unit) {
        while (at < bytes.size) {
            val key = varint()
            val field = (key ushr 3).toInt()
            when ((key and 7).toInt()) {
                0 -> each(field, varint())

                1 -> at += 8

                2 -> {
                    val length = varint().toInt()
                    each(field, bytes.copyOfRange(at, at + length))
                    at += length
                }

                5 -> {
                    var v = 0L
                    for (i in 0 until 4) v = v or ((bytes[at + i].toLong() and 0xff) shl (8 * i))
                    at += 4
                    each(field, v)
                }

                else -> throw IllegalArgumentException("Not a SentencePiece model (wire type ${key and 7})")
            }
        }
    }

    private fun varint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            val b = bytes[at++].toLong()
            result = result or ((b and 0x7f) shl shift)
            if (b and 0x80 == 0L) return result
            shift += 7
        }
    }
}
