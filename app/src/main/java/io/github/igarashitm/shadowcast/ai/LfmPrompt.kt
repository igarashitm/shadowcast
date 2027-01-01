package io.github.igarashitm.shadowcast.ai

/**
 * What LFM2.5 1.2B JP is asked for a Japanese lookup of an English expression (#93): its meaning in
 * the passage, in one or two sentences, after two examples. Neither the episode's title and
 * description nor the dictionary's senses go in: the first didn't help, and with the second the model
 * often took a listed sense over the passage's. One user message in the model's chat template; the
 * tokenizer adds the token it starts with.
 */
object LfmPrompt {
    const val MAX_ANSWER_TOKENS = 140
    const val REPEAT_PENALTY = 1.05f

    private const val MESSAGE = """英語を学ぶ日本人のために、英文中の表現がその文脈でどういう意味かを、自然な日本語1〜2文で説明します。

英文: "He was under a lot of pressure, but he kept his cool during the interview."
表現: kept his cool
意味: 冷静さを保った、という意味。強いプレッシャーの中でも、面接中に慌てず落ち着いていたことを表している。

英文: "The bank is right by the river, so it floods every spring."
表現: bank
意味: ここでは銀行の建物のこと。川のすぐそばにあるため、毎年春に浸水すると言っている。

"""

    /** What every prompt starts with. */
    const val START = "<|im_start|>user\n$MESSAGE"

    fun of(expression: String, passage: String): String =
        START + "英文: \"${plain(passage)}\"\n表現: ${plain(expression)}\n意味:<|im_end|>\n<|im_start|>assistant\n"

    /** [text] on one line, without anything the tokenizer would take for the template's markers. */
    private fun plain(text: String) = text.replace("<|", "").replace(WHITESPACE, " ").trim()

    /**
     * The model's [answer] as shown: without a 意味 label of its own or an example it goes on to, and,
     * when [complete], without a sentence cut off at the token limit.
     */
    fun meaning(answer: String, complete: Boolean): String {
        val text = answer.trim().removePrefix("意味:").removePrefix("意味：")
            .substringBefore("\n英文").substringBefore("\n表現").trim()
        if (!complete || text.isEmpty() || text.last() in ENDS) return text
        val end = text.indexOfLast { it == '。' }
        return if (end > 0) text.substring(0, end + 1) else text
    }

    private val WHITESPACE = Regex("\\s+")
    private const val ENDS = "。！？!?.」』）)"
}
