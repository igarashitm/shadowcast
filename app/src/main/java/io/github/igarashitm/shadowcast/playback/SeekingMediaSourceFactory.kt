package io.github.igarashitm.shadowcast.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor

/** Builds local items with index seeking for MP3 and streamed ones with the defaults ([LocalSeeking]). */
@OptIn(UnstableApi::class)
class SeekingMediaSourceFactory(context: Context) : MediaSource.Factory {
    private val local = DefaultMediaSourceFactory(
        context,
        DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING),
    )
    private val streamed = DefaultMediaSourceFactory(context)

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory = apply {
        local.setDrmSessionManagerProvider(provider)
        streamed.setDrmSessionManagerProvider(provider)
    }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory = apply {
        local.setLoadErrorHandlingPolicy(policy)
        streamed.setLoadErrorHandlingPolicy(policy)
    }

    override fun getSupportedTypes(): IntArray = streamed.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val scheme = mediaItem.localConfiguration?.uri?.scheme
        return (if (LocalSeeking.appliesTo(scheme)) local else streamed).createMediaSource(mediaItem)
    }
}
