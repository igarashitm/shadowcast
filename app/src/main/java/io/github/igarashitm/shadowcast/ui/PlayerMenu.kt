package io.github.igarashitm.shadowcast.ui

import io.github.igarashitm.shadowcast.transcript.TranscriptSource

/**
 * What the player's ⋮ menu offers for the open episode, besides Pause to repeat and Translate,
 * which are always there: the language of an opened file (podcasts have theirs in the podcast's
 * page), a switch to the other transcript when the feed has a publisher one and the device can make
 * its own, and re-transcribing the on-device transcript.
 */
internal data class PlayerMenu(val language: Boolean, val sourceSwitch: SourceSwitch?, val retranscribe: Boolean) {
    /** Switching to [to]: showing the publisher's, the device's saved one, or starting one on the device. */
    data class SourceSwitch(val to: TranscriptSource, val label: Label)

    enum class Label { ShowPublisher, ShowDevice, TranscribeOnDevice }

    companion object {
        fun of(state: PlayerState): PlayerMenu {
            val transcribed = (state.episode?.transcribedMs ?: 0) > 0
            val nothingOnDevice = state.noRecognizer && !transcribed
            val switch = if (TranscriptSource.PUBLISHER in state.sources && !nothingOnDevice) {
                val to = if (state.source ==
                    TranscriptSource.PUBLISHER
                ) {
                    TranscriptSource.DEVICE
                } else {
                    TranscriptSource.PUBLISHER
                }
                val label = when {
                    to == TranscriptSource.PUBLISHER -> Label.ShowPublisher
                    transcribed -> Label.ShowDevice
                    else -> Label.TranscribeOnDevice
                }
                SourceSwitch(to, label)
            } else {
                null
            }
            return PlayerMenu(state.isFile, switch, state.source == TranscriptSource.DEVICE)
        }
    }
}
