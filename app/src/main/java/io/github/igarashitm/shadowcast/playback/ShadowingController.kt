package io.github.igarashitm.shadowcast.playback

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.media3.common.Player
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.settings.AppSettings
import io.github.igarashitm.shadowcast.transcript.Shadowing
import io.github.igarashitm.shadowcast.transcript.TranscriptSegment
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Hands-free shadowing in the playback service (#66), so it goes on with the screen off: while the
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

    /** What the last tick saw of the phrases: episode, count and source, logged when it changes. */
    private var seen: Triple<String?, Int, String>? = null
    private var ticker: Job? = null
    private var gap: Job? = null
    private var expectPause = false
    private var expectPlay = false
    private var expectSeekTo: Long? = null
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
        val now = Triple(id, phrases?.segments?.size ?: 0, source)
        if (now == seen) return
        val first = seen?.first != id
        seen = now
        when {
            phrases == null || phrases.segments.isEmpty() -> DebugLog.i(
                TAG,
                "Episode $id: no transcript yet: no pauses",
            )

            first -> DebugLog.i(TAG, "Episode $id: ${phrases.segments.size} phrases from $source")

            else -> DebugLog.i(TAG, "Episode $id: now ${phrases.segments.size} phrases from $source")
        }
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
                expectSeekTo = step.startMs
                player.seekTo(step.startMs)
            }

            is Shadowing.Step.Pause -> {
                DebugLog.i(
                    TAG,
                    "Pause ${"%.1f".format(Locale.ROOT, step.ms / 1000.0)} s after phrase ${tracker.phrase}",
                )
                expectPause = true
                player.pause()
                if (settings.current.shadowingTone) beep()
                gap = scope.launch {
                    delay(step.ms)
                    gap = null
                    expectPlay = true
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
            expectPlay = true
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
        if (!playWhenReady && expectPause) {
            expectPause = false
            return
        }
        if (playWhenReady && expectPlay) {
            expectPlay = false
            return
        }
        cancelGap()
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (reason != Player.DISCONTINUITY_REASON_SEEK) return
        val expected = expectSeekTo
        if (expected != null && abs(newPosition.positionMs - expected) < SEEK_TOLERANCE_MS) {
            expectSeekTo = null
            return
        }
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
        const val SEEK_TOLERANCE_MS = 50L
        const val TONE_VOLUME = 30
        const val TONE_MS = 120
    }
}
