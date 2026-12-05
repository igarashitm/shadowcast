package io.github.igarashitm.shadowcast.transcript

import kotlin.math.abs

/**
 * Tells Pause to repeat's own pause, play and seek apart from the user's (#66). Player events
 * arrive after the call that caused them, so the controller says what it is about to do, and
 * the next matching event is taken as its own. Any other event is the user's, which cancels a
 * pending gap.
 */
class OwnPlayerActions(private val seekToleranceMs: Long = SEEK_TOLERANCE_MS) {
    private var pause = false
    private var play = false
    private var seekTo: Long? = null

    fun pausing() {
        pause = true
    }

    fun playing() {
        play = true
    }

    fun seeking(toMs: Long) {
        seekTo = toMs
    }

    /** Whether a change of play-when-ready to [playWhenReady] is the one the controller expected. */
    fun isOwnPlayWhenReady(playWhenReady: Boolean): Boolean = when {
        !playWhenReady && pause -> {
            pause = false
            true
        }

        playWhenReady && play -> {
            play = false
            true
        }

        else -> false
    }

    /** Whether a seek that landed at [positionMs] is the controller's replay, within the tolerance. */
    fun isOwnSeek(positionMs: Long): Boolean {
        val expected = seekTo ?: return false
        if (abs(positionMs - expected) >= seekToleranceMs) return false
        seekTo = null
        return true
    }

    private companion object {
        const val SEEK_TOLERANCE_MS = 50L
    }
}

/**
 * What Pause to repeat has to pause between: the playing episode, its number of phrases and where
 * they came from. The debug log gets a line each time it changes ([changeLine]), which is how a
 * missing pause gets explained in a device report.
 */
data class PhrasesSeen(val episodeId: String?, val count: Int, val source: String) {
    /** The log line for going from [previous] to this, or null when nothing changed. */
    fun changeLine(previous: PhrasesSeen?): String? = when {
        this == previous -> null
        count == 0 -> "Episode $episodeId: no transcript yet: no pauses"
        previous?.episodeId != episodeId -> "Episode $episodeId: $count phrases from $source"
        else -> "Episode $episodeId: now $count phrases from $source"
    }
}
