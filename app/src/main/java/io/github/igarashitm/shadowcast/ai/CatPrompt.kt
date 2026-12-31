package io.github.igarashitm.shadowcast.ai

/** What CAT-Translate is asked, as text and as the token ids of its chat template. */
class CatPrompt(private val tokenizer: SentencePiece) {
    /** The id that ends a turn, the question's and the answer's. */
    val end = tokenizer.id("</s>")
    private val user = tokenizer.id("<|user|>")
    private val assistant = tokenizer.id("<|assistant|>")

    fun ids(text: String): IntArray = intArrayOf(user, *tokenizer.ids(INSTRUCTION + text), end, assistant)

    companion object {
        /** The fast cores of the TB336FU, where more threads didn't help (#93). */
        const val THREADS = 2

        /** The model card's instruction, before the text. */
        const val INSTRUCTION = "Translate the following English text into Japanese.\n\n"
    }
}
