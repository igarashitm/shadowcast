package io.github.igarashitm.shadowcast.speaker

/**
 * Cuts the samples of [windows] (start and end in ms, sorted by start) out of 16 kHz audio fed in
 * chunks from [fromMs], for embedding phrases after transcription (#41) without keeping the
 * whole episode in memory.
 */
class WindowCollector(fromMs: Long, windows: List<Pair<Long, Long>>) {
    private val pending = ArrayDeque(windows.sortedBy { it.first })
    private var position = fromMs * SAMPLES_PER_MS
    private val open = ArrayList<Pair<Pair<Long, Long>, ShortArray>>()
    private val filled = HashMap<Pair<Long, Long>, Int>()

    val done: Boolean get() = pending.isEmpty() && open.isEmpty()

    /** The windows completed by [chunk], with their samples. */
    fun feed(chunk: ShortArray): List<Pair<Pair<Long, Long>, ShortArray>> {
        val chunkStart = position
        val chunkEnd = position + chunk.size
        while (pending.isNotEmpty() && pending.first().first * SAMPLES_PER_MS < chunkEnd) {
            val w = pending.removeFirst()
            open += w to ShortArray(((w.second - w.first) * SAMPLES_PER_MS).toInt().coerceAtLeast(0))
            filled[w] = 0
        }
        val completed = mutableListOf<Pair<Pair<Long, Long>, ShortArray>>()
        val iterator = open.iterator()
        while (iterator.hasNext()) {
            val (w, samples) = iterator.next()
            val wStart = w.first * SAMPLES_PER_MS
            val from = maxOf(wStart, chunkStart)
            val to = minOf(wStart + samples.size, chunkEnd)
            if (to > from) {
                chunk.copyInto(samples, (from - wStart).toInt(), (from - chunkStart).toInt(), (to - chunkStart).toInt())
            }
            if (wStart + samples.size <= chunkEnd) {
                completed += w to samples
                iterator.remove()
                filled.remove(w)
            }
        }
        position = chunkEnd
        return completed
    }

    private companion object {
        const val SAMPLES_PER_MS = 16L
    }
}
