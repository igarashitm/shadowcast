package io.github.igarashitm.shadowcast.benchmark

import io.github.igarashitm.shadowcast.ai.SentencePiece
import org.json.JSONObject

/**
 * An encoder-decoder translation model as the benchmark drives it (#88): [start] encodes the
 * source ids and returns a session that gives the next token's logits for each token fed to it.
 * The runtime glue keeps the decoder's cache inside the session.
 */
fun interface Seq2SeqModel {
    fun start(source: IntArray): Seq2SeqSession
}

interface Seq2SeqSession : AutoCloseable {
    /** Feeds [token] to the decoder and returns the logits over the vocabulary for the next one. */
    fun next(token: Int): FloatArray
}

/** The token ids a Hugging Face translation model's config.json names, and its length limit. */
data class Seq2SeqConfig(val decoderStart: Int, val eos: Int, val pad: Int, val maxLength: Int) {
    companion object {
        fun parse(json: String): Seq2SeqConfig {
            val o = JSONObject(json)
            val eos = o.getInt("eos_token_id")
            return Seq2SeqConfig(
                decoderStart = o.optInt("decoder_start_token_id", eos),
                eos = eos,
                pad = o.optInt("pad_token_id", eos),
                maxLength = o.optInt("max_length", DEFAULT_MAX_LENGTH).takeIf { it > 0 } ?: DEFAULT_MAX_LENGTH,
            )
        }

        private const val DEFAULT_MAX_LENGTH = 256
    }
}

/**
 * How a model family frames a sentence. Marian (ElanMT) is one language pair: the source ends with
 * `</s>`. M2M100 is many-to-many: the source starts with its language token (`__en__`), and the
 * target language token is forced as the first generated one.
 */
sealed interface Framing {
    fun source(pieces: IntArray, eos: Int): IntArray

    /** The token the decoder must produce first, after the start token, or null. */
    val forcedFirst: Int?

    data object Marian : Framing {
        override fun source(pieces: IntArray, eos: Int) = pieces + eos
        override val forcedFirst: Int? = null
    }

    data class M2M100(val sourceLanguage: Int, val targetLanguage: Int) : Framing {
        override fun source(pieces: IntArray, eos: Int) = intArrayOf(sourceLanguage) + pieces + eos
        override val forcedFirst: Int = targetLanguage
    }
}

/**
 * Text to and from a model's ids: [spm] splits it into pieces, [vocab] (the model's vocab.json)
 * numbers them, and a piece the vocabulary lacks becomes `<unk>`.
 */
class Seq2SeqTokenizer(private val spm: SentencePiece, private val vocab: Map<String, Int>) {
    private val unknown = vocab["<unk>"] ?: 0
    private val pieces: Map<Int, String> = vocab.entries.associate { (k, v) -> v to k }

    fun ids(text: String): IntArray = spm.encode(text).map { vocab[it] ?: unknown }.toIntArray()

    /** The text of output [ids], leaving out special tokens such as `</s>` and language tokens. */
    fun text(ids: IntArray): String =
        SentencePiece.detokenize(ids.toList().mapNotNull { id -> pieces[id]?.takeUnless(::special) })

    private fun special(piece: String) =
        (piece.startsWith("<") && piece.endsWith(">")) || (piece.startsWith("__") && piece.endsWith("__"))

    companion object {
        /** A vocab.json: piece to id. */
        fun vocab(json: String): Map<String, Int> {
            val o = JSONObject(json)
            return o.keys().asSequence().associateWith { o.getInt(it) }
        }

        /** The added tokens of a tokenizer.json (M2M100's language tokens), content to id. */
        fun addedTokens(json: String): Map<String, Int> {
            val array = JSONObject(json).optJSONArray("added_tokens") ?: return emptyMap()
            return (0 until array.length()).associate { i ->
                array.getJSONObject(i).let { it.getString("content") to it.getInt("id") }
            }
        }
    }
}

/**
 * Greedy decoding: at each step the most likely token, until `</s>` or the length limit. Beam search
 * (the models' own generation configs ask for a few beams) would translate a little better and
 * several times slower; the benchmark compares runtimes and inputs, so greedy is fair to all.
 */
object GreedyDecoder {
    /** The ids generated for [source], without the start, forced and end tokens. */
    fun decode(model: Seq2SeqModel, source: IntArray, config: Seq2SeqConfig, framing: Framing): IntArray {
        val limit = minOf(config.maxLength, source.size * LENGTH_FACTOR + LENGTH_SLACK)
        val out = ArrayList<Int>()
        model.start(source).use { session ->
            var token = config.decoderStart
            var logits = session.next(token)
            framing.forcedFirst?.let {
                token = it
                logits = session.next(token)
            }
            while (out.size < limit) {
                token = argmax(logits, banned = config.pad)
                if (token == config.eos) break
                out += token
                logits = session.next(token)
            }
        }
        return out.toIntArray()
    }

    fun argmax(logits: FloatArray, banned: Int): Int {
        var best = -1
        for (i in logits.indices) {
            if (i != banned && (best < 0 || logits[i] > logits[best])) best = i
        }
        return best
    }

    private const val LENGTH_FACTOR = 3
    private const val LENGTH_SLACK = 16
}

/** A loaded translation model: text in, text out, through [tokenizer], [model] and [GreedyDecoder]. */
class Seq2SeqTranslator(
    private val tokenizer: Seq2SeqTokenizer,
    private val model: Seq2SeqModel,
    private val config: Seq2SeqConfig,
    private val framing: Framing,
) {
    fun translate(text: String): String {
        val pieces = tokenizer.ids(text)
        if (pieces.isEmpty()) return ""
        return tokenizer.text(GreedyDecoder.decode(model, framing.source(pieces, config.eos), config, framing))
    }
}
