package io.github.igarashitm.shadowcast.playback

/**
 * Which media items get exact seeking in VBR MP3s ([ExactMp3Extractor]).
 *
 * Without it, Media3 maps a seek through the file's table of contents or a constant-bitrate guess
 * and lands seconds away from the target while reporting the target, so the word highlight stays
 * off until the next seek. Exact seeking needs an index of every frame, made by scanning the whole
 * file's headers, so it's for local storage only: over the network that would download the
 * episode first, so streamed episodes keep the approximate default.
 */
object LocalSeeking {
    private val LOCAL_SCHEMES = setOf("file", "content", "android.resource")

    fun appliesTo(scheme: String?): Boolean = scheme?.lowercase() in LOCAL_SCHEMES
}
