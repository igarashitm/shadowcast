package io.github.igarashitm.shadowcast.language

import java.text.Normalizer

/**
 * Readings compared for names (#63). The same name is often read with and without voicing
 * (rendaku): Kuromoji reads 宮川 みやがわ but 宮側 みやかわ, and families spell their own name
 * either way. Comparing readings without the voicing marks (が and か, ぱ and は) treats those as
 * one name.
 */
object JapaneseSound {
    fun unvoiced(reading: String): String = Normalizer.normalize(JapaneseReading.hiragana(reading), Normalizer.Form.NFD)
        .filter { it != '゙' && it != '゚' }
        .let { Normalizer.normalize(it, Normalizer.Form.NFC) }
}
