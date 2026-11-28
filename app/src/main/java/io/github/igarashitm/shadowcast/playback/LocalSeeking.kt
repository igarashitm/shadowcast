package io.github.igarashitm.shadowcast.playback

/**
 * Which media items get exact seeking in VBR MP3s (`Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING`).
 *
 * Without it, Media3 maps a seek through the file's table of contents or a constant-bitrate guess
 * and lands seconds away from the target while reporting the target, so the word highlight stays
 * off until the next seek. Index seeking records exact frame positions while reading and scans
 * forward to targets not yet indexed. Media3 recommends it for local storage only: over the
 * network a far seek would have to download everything up to it, so streamed episodes keep the
 * approximate default.
 */
object LocalSeeking {
    private val LOCAL_SCHEMES = setOf("file", "content", "android.resource")

    fun appliesTo(scheme: String?): Boolean = scheme?.lowercase() in LOCAL_SCHEMES
}
