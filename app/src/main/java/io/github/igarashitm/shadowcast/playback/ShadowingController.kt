package io.github.igarashitm.shadowcast.playback

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.media3.common.Player
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.settings.AppSettings
import io.github.igarashitm.shadowcast.transcript.OwnPlayerActions
import io.github.igarashitm.shadowcast.transcript.PhrasesSeen
import io.github.igarashitm.shadowcast.transcript.Shadowing
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Pause to repeat in the playback service (#66), so it goes on with the screen off: while the
 * setting is on and playing, ticks [Shadowing.Tracker] with the position and pauses, replays or
 * resumes as it says. The gap's timer lives in the service's [scope].
 *
 * A seek, pause or play the user makes (in the app, the notification or a headset) cancels a
 * pending gap and starts counting from there; the controller's own pause, seek and play are told
 * apart by expecting them, as player events arrive after the call that caused them. Phrases come
 * from [NowPlaying] for the playing episode, with or without the player screen.
 */
class ShadowingController(
    private val player: Player,
    private val nowPlaying: NowPlaying,
    private val settings: AppSettings,
    private val scope: CoroutineScope,
) : Player.Listener {
    private val tracker = Shadowing.Tracker(
        settings = { settings.current.let { Shadowing.Settings(it.shadowingGap, it.shadowingTwice) } },
        onSkip = { phrase, skip -> DebugLog.i(TAG, "No pause after phrase $phrase: ${skip.why}") },
    )

    /** What the last tick saw of the phrases, logged when it changes. */
    private var seen: PhrasesSeen? = null
    private var ticker: Job? = null

    /** The pause after a phrase while it lasts; the player screen tells it from an ordinary one. */
    private var gap: Job? = null
        set(value) {
            field = value
            nowPlaying.repeatGap.value = value != null
        }
    private val own = OwnPlayerActions()
    private var tone: ToneGenerator? = null

    fun start() {
        player.addListener(this)
        scope.launch {
            settings.settings.map {
                it.shadowing
            }.distinctUntilChanged().collect { on -> if (on) turnOn() else turnOff() }
        }
    }

    fun release() {
        turnOff()
        tone?.release()
        tone = null
    }

    private fun turnOn() {
        DebugLog.i(TAG, "Pause to repeat on")
        seen = null
        logPhrases()
        tracker.reset(segments(), player.currentPosition)
        ticker?.cancel()
        ticker = scope.launch {
            while (true) {
                delay(TICK_MS)
                if (player.isPlaying && gap == null) step()
            }
        }
    }

    private fun turnOff() {
        if (ticker != null) DebugLog.i(TAG, "Pause to repeat off")
        ticker?.cancel()
        ticker = null
        cancelGap(resume = true)
    }

    /**
     * Logs how many phrases the service has for the playing episode and where they came from,
     * once per change: when the mode is turned on, the episode changes, or transcription brings more.
     */
    private fun logPhrases() {
        val id = player.currentMediaItem?.mediaId?.ifEmpty { null }
        val phrases = nowPlaying.phrases(id)
        val source = when {
            phrases == null -> "none"
            phrases == nowPlaying.view.value -> "the player screen"
            else -> "the store"
        }
        val now = PhrasesSeen(id, phrases?.segments?.size ?: 0, source)
        val line = now.changeLine(seen) ?: return
        seen = now
        DebugLog.i(TAG, line)
    }

    private fun step() {
        logPhrases()
        val phrases = nowPlaying.phrases(player.currentMediaItem?.mediaId)
        val looping = nowPlaying.looping.value && phrases?.episodeId == nowPlaying.view.value?.episodeId
        when (
            val step = tracker.tick(
                phrases?.segments.orEmpty(),
                phrases?.ads.orEmpty(),
                looping,
                player.currentPosition,
            )
        ) {
            Shadowing.Step.Continue -> Unit

            is Shadowing.Step.Replay -> {
                DebugLog.i(TAG, "Replay phrase ${tracker.phrase}")
                own.seeking(step.startMs)
                player.seekTo(step.startMs)
            }

            is Shadowing.Step.Pause -> {
                DebugLog.i(
                    TAG,
                    "Pause ${"%.1f".format(Locale.ROOT, step.ms / 1000.0)} s after phrase ${tracker.phrase}",
                )
                own.pausing()
                player.pause()
                if (settings.current.shadowingTone) beep()
                gap = scope.launch {
                    delay(step.ms)
                    gap = null
                    own.playing()
                    player.play()
                }
            }
        }
    }

    private fun cancelGap(resume: Boolean = false) {
        val pending = gap ?: return
        pending.cancel()
        gap = null
        if (resume && !player.playWhenReady) {
            own.playing()
            player.play()
        }
    }

    private fun segments(): List<TranscriptSegment> =
        nowPlaying.phrases(player.currentMediaItem?.mediaId)?.segments.orEmpty()

    private fun beep() {
        val generator =
            tone
                ?: runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, TONE_VOLUME) }.getOrNull()?.also { tone = it }
        generator?.startTone(ToneGenerator.TONE_PROP_BEEP, TONE_MS)
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (own.isOwnPlayWhenReady(playWhenReady)) return
        cancelGap()
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (reason != Player.DISCONTINUITY_REASON_SEEK) return
        if (own.isOwnSeek(newPosition.positionMs)) return
        cancelGap()
        tracker.reset(segments(), newPosition.positionMs)
    }

    override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
        cancelGap()
        tracker.reset(emptyList(), 0)
        if (ticker != null) logPhrases()
    }

    private companion object {
        const val TAG = "Shadowing"
        const val TICK_MS = 50L
        const val TONE_VOLUME = 30
        const val TONE_MS = 120
    }
}
