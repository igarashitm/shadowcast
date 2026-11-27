package io.github.igarashitm.shadowcast.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import io.github.igarashitm.shadowcast.transcript.MlKitTranscriber
import io.github.igarashitm.shadowcast.transcript.Transcriber
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import io.github.igarashitm.shadowcast.transcript.TranscriptWord
import io.github.igarashitm.shadowcast.transcript.TranscriptionUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface TranscriptStatus {
    data object Idle : TranscriptStatus
    data object Preparing : TranscriptStatus
    data object DownloadingModel : TranscriptStatus
    data class Transcribing(val processedMs: Long, val totalMs: Long) : TranscriptStatus
    data object Done : TranscriptStatus
    data class Failed(val message: String) : TranscriptStatus
}

data class ShadowingUiState(
    val segments: List<TranscriptSegment> = emptyList(),
    val words: List<TranscriptWord> = emptyList(),
    val status: TranscriptStatus = TranscriptStatus.Idle,
    val isPlaying: Boolean = false,
    val speed: Float = 1.0f,
)

/** Owns the player and the transcription job so both survive rotation. */
class ShadowingViewModel(app: Application) : AndroidViewModel(app) {
    private val transcriber: Transcriber = MlKitTranscriber(app)

    val player: ExoPlayer = ExoPlayer.Builder(app).build()

    private val _state = MutableStateFlow(ShadowingUiState())
    val state: StateFlow<ShadowingUiState> = _state.asStateFlow()

    private var transcription: Job? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
            }
        })
    }

    /** Starts playback right away and transcribes in the background, phrase by phrase. */
    fun open(uri: Uri) {
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.play()

        transcription?.cancel()
        _state.update { it.copy(segments = emptyList(), words = emptyList(), status = TranscriptStatus.Preparing) }
        transcription = viewModelScope.launch {
            var totalMs = 0L
            try {
                transcriber.transcribe(uri).collect { update ->
                    when (update) {
                        TranscriptionUpdate.DownloadingModel ->
                            _state.update { it.copy(status = TranscriptStatus.DownloadingModel) }
                        is TranscriptionUpdate.Started -> {
                            totalMs = update.totalMs
                            _state.update { it.copy(status = TranscriptStatus.Transcribing(0, totalMs)) }
                        }
                        is TranscriptionUpdate.Segment -> _state.update {
                            it.copy(
                                segments = it.segments + update.segment,
                                words = it.words + update.segment.words,
                                status = TranscriptStatus.Transcribing(update.processedMs, totalMs),
                            )
                        }
                        TranscriptionUpdate.Finished ->
                            _state.update { it.copy(status = TranscriptStatus.Done) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(status = TranscriptStatus.Failed(e.message ?: e.javaClass.simpleName)) }
            }
        }
    }

    fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun rewind(ms: Long) {
        player.seekTo((player.currentPosition - ms).coerceAtLeast(0L))
    }

    fun seekAndPlay(positionMs: Long) {
        player.seekTo(positionMs)
        player.play()
    }

    fun setSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
        _state.update { it.copy(speed = speed) }
    }

    override fun onCleared() {
        transcription?.cancel()
        player.release()
    }
}
