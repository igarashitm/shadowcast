package io.github.igarashitm.shadowcast.playback

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import io.github.igarashitm.shadowcast.transcript.PhraseNavigation
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment

/**
 * Turns "previous" and "next" into phrase navigation, so the notification's buttons, Bluetooth
 * headsets and car controls repeat or skip a phrase, which is what shadowing needs, instead of
 * restarting the episode. Without a transcript, previous rewinds by the seek-back increment.
 * Play also starts an episode that is in the session but not prepared yet.
 */
@OptIn(UnstableApi::class)
class PhrasePlayer(player: Player, private val segments: () -> List<TranscriptSegment>) : ForwardingPlayer(player) {
    override fun seekToPrevious() {
        val target = PhraseNavigation.previous(segments(), currentPosition)
        if (target == null) seekBack() else seekTo(segments()[target].startMs)
    }

    override fun seekToNext() {
        PhraseNavigation.next(segments(), currentPosition)?.let { seekTo(segments()[it].startMs) }
    }

    /**
     * Plays, preparing first when the episode was put into the session without loading its audio
     * (following another device, #70), so a play from anywhere starts it.
     */
    override fun play() {
        if (playbackState == STATE_IDLE && mediaItemCount > 0) prepare()
        super.play()
    }

    override fun seekToPreviousMediaItem() = seekToPrevious()

    override fun seekToNextMediaItem() = seekToNext()

    override fun isCommandAvailable(command: Int): Boolean =
        command in phraseCommands || super.isCommandAvailable(command)

    override fun getAvailableCommands(): Player.Commands =
        super.getAvailableCommands().buildUpon().addAll(*phraseCommands.toIntArray()).build()

    private companion object {
        val phraseCommands = setOf(
            COMMAND_SEEK_TO_PREVIOUS,
            COMMAND_SEEK_TO_NEXT,
            COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
        )
    }
}
