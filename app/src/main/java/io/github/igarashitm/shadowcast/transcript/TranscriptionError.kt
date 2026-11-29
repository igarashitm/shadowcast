package io.github.igarashitm.shadowcast.transcript

/**
 * Why a transcription stopped, as a reason the player words in the device's language (#64); the
 * engines have no Android resources. Details such as [RecognizerUnavailable.statuses] come from
 * ML Kit or the model and are shown as they are.
 */
sealed interface TranscriptionError {
    /** No ML Kit recognition mode is available on this device; [statuses] lists what each reported. */
    data class RecognizerUnavailable(val statuses: String) : TranscriptionError

    data class SpeechModelDownloadFailed(val mode: String, val detail: String) : TranscriptionError

    data class RecognizerLost(val mode: String, val status: String) : TranscriptionError

    /** Several phrases in a row failed, which points at something systematic, e.g. a permission. */
    data class KeepsFailing(val error: String) : TranscriptionError

    /** A downloaded Parakeet model couldn't be loaded. */
    data class ModelLoadFailed(val model: String, val detail: String) : TranscriptionError

    /** No on-device engine transcribes [language] (a code) yet. */
    data class NoEngine(val language: String) : TranscriptionError
}

/** A transcription failure with its [error] for the user; the message stays English, for the debug log. */
class TranscriptionException(val error: TranscriptionError, message: String, cause: Throwable? = null) :
    Exception(message, cause)
