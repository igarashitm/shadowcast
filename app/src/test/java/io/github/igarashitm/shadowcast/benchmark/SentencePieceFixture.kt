package io.github.igarashitm.shadowcast.benchmark

import java.io.ByteArrayOutputStream

/** Writes small synthetic SentencePiece model files for tests (#88): no third-party model is needed. */
object SentencePieceFixture {
    /** A SentencePiece ModelProto: pieces (text, score, type), trainer spec's model type, normalizer's dummy prefix. */
    fun model(pieces: List<Triple<String, Float, Int>>, modelType: Int, dummyPrefix: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        for ((text, score, type) in pieces) {
            val piece = ByteArrayOutputStream()
            piece.bytesField(1, text.toByteArray())
            piece.write(2 shl 3 or 5)
            val bits = score.toRawBits()
            for (i in 0 until 4) piece.write((bits ushr (8 * i)) and 0xff)
            piece.varintField(3, type.toLong())
            out.bytesField(1, piece.toByteArray())
        }
        out.bytesField(2, ByteArrayOutputStream().apply { varintField(3, modelType.toLong()) }.toByteArray())
        out.bytesField(
            3,
            ByteArrayOutputStream().apply {
                bytesField(1, "nmt_nfkc".toByteArray())
                varintField(3, if (dummyPrefix) 1 else 0)
            }.toByteArray(),
        )
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.varint(value: Long) {
        var v = value
        while (v >= 0x80) {
            write(((v and 0x7f) or 0x80).toInt())
            v = v ushr 7
        }
        write(v.toInt())
    }

    private fun ByteArrayOutputStream.varintField(field: Int, value: Long) {
        varint((field shl 3).toLong())
        varint(value)
    }

    private fun ByteArrayOutputStream.bytesField(field: Int, bytes: ByteArray) {
        varint((field shl 3 or 2).toLong())
        varint(bytes.size.toLong())
        write(bytes)
    }
}
