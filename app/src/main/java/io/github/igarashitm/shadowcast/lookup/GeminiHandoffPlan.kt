package io.github.igarashitm.shadowcast.lookup

/**
 * What handing a lookup to Gemini frees first (#89). On the TB336FU, Gemini side by side next to a
 * lookup the on-device model was still answering got Shadowcast killed for memory: Shadowcast stays
 * visible there, so the usual release when it leaves the screen never came.
 *
 * - [stopAnswer]: an answer still coming is stopped, and its card says "Asked Gemini"
 *   ([LookupStack.handOff]); a finished one stays.
 * - [releaseOnDeviceModel]: always, as it may still be loaded from this or an earlier lookup
 *   (it stays a minute for the next one). Gemini Nano runs in AICore, out of process, so there's
 *   nothing of it to free here.
 * - [releaseIdleParakeet]: always, but only if no transcription uses it, as when the app leaves
 *   the screen; transcription for the player goes on.
 */
data class GeminiHandoffPlan(
    val stopAnswer: Boolean,
    val releaseOnDeviceModel: Boolean,
    val releaseIdleParakeet: Boolean,
) {
    /** The debug log's line for this plan once carried out: [released] is the model unloaded, if any. No podcast text. */
    fun describe(released: String?): String = "Ask Gemini: " + when {
        stopAnswer && released != null -> "stopped the $released answer and unloaded it"
        stopAnswer -> "stopped the answer; no on-device model was loaded"
        released != null -> "unloaded $released"
        else -> "no on-device model to unload"
    }

    companion object {
        fun of(status: LookupStatus?): GeminiHandoffPlan = GeminiHandoffPlan(
            stopAnswer = when (status) {
                LookupStatus.Loading, is LookupStatus.DownloadingTranslation -> true
                is LookupStatus.Answer -> !status.done
                else -> false
            },
            releaseOnDeviceModel = true,
            releaseIdleParakeet = true,
        )
    }
}
