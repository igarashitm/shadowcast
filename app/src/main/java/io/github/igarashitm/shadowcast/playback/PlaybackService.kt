package io.github.igarashitm.shadowcast.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.igarashitm.shadowcast.MainActivity
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.data.PlayedRules
import io.github.igarashitm.shadowcast.debug.DebugLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Hosts the player so episodes keep playing with the screen off or the app in the background, with
 * the media notification, lock screen and headset controls. The player screen talks to it through a
 * `MediaController`.
 *
 * The service also saves the position (on pause, every few seconds while playing, and when an
 * episode is replaced) and marks episodes played near the end, so this works even when the player
 * screen is gone. Each media item's id is the episode id.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var session: MediaSession? = null
    private var shadowing: ShadowingController? = null

    override fun onCreate() {
        super.onCreate()
        val exo = ExoPlayer.Builder(this)
            .setMediaSourceFactory(SeekingMediaSourceFactory(this))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(REWIND_MS)
            .setSeekForwardIncrementMs(FORWARD_MS)
            .build()
        val nowPlaying = application.container.nowPlaying
        val player = PhrasePlayer(exo) { nowPlaying.phrases(exo.currentMediaItem?.mediaId)?.segments.orEmpty() }
        player.addListener(Persistence(player))
        player.addListener(SeekLog(player))
        val settings = application.container.settings
        shadowing = ShadowingController(player, nowPlaying, settings, scope).also { it.start() }
        val stored = StoredPhrases(this, application.container.episodes, nowPlaying, scope)
        player.addListener(stored)
        stored.watch(player.currentMediaItem?.mediaId)

        session = MediaSession.Builder(this, player)
            .setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .setCallback(SessionCallback())
            .setMediaButtonPreferences(buttons(settings.current.shadowing))
            .build()
        scope.launch {
            settings.settings.map { it.shadowing }.distinctUntilChanged().collect { on ->
                session?.setMediaButtonPreferences(buttons(on))
            }
        }

        scope.launch {
            while (true) {
                delay(SAVE_INTERVAL_MS)
                if (player.isPlaying) save(player)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Swiping the app away keeps playback going, but a paused or empty player shouldn't linger. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        shadowing?.release()
        shadowing = null
        session?.let { s ->
            save(s.player)
            s.player.release()
            s.release()
        }
        session = null
        scope.cancel()
        super.onDestroy()
    }

    /**
     * The notification's (and Auto's or Wear's, #48) buttons: phrase back and forward, 3 s back,
     * and hands-free shadowing (#66) on or off, a session command so it works without the app.
     */
    private fun buttons(shadowingOn: Boolean): List<CommandButton> = listOf(
        button(
            CommandButton.ICON_PREVIOUS,
            getString(R.string.player_previous_phrase),
            Player.COMMAND_SEEK_TO_PREVIOUS,
            CommandButton.SLOT_BACK,
        ),
        button(
            CommandButton.ICON_NEXT,
            getString(R.string.player_next_phrase),
            Player.COMMAND_SEEK_TO_NEXT,
            CommandButton.SLOT_FORWARD,
        ),
        CommandButton.Builder(if (shadowingOn) CommandButton.ICON_REPEAT_ONE else CommandButton.ICON_REPEAT_OFF)
            .setDisplayName(
                getString(if (shadowingOn) R.string.player_hands_free_on else R.string.player_hands_free_off),
            )
            .setSessionCommand(TOGGLE_SHADOWING)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build(),
        button(
            CommandButton.ICON_SKIP_BACK,
            getString(R.string.player_back_3_seconds),
            Player.COMMAND_SEEK_BACK,
            CommandButton.SLOT_OVERFLOW,
        ),
    )

    /** Lets controllers (the notification, the app, later Auto and Wear) toggle hands-free shadowing. */
    private inner class SessionCallback : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult = MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(
                MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(TOGGLE_SHADOWING).build(),
            )
            .build()

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != TOGGLE_SHADOWING.customAction) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            application.container.settings.update { it.copy(shadowing = !it.shadowing) }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private fun button(icon: Int, name: String, command: Int, slot: Int) = CommandButton.Builder(icon)
        .setDisplayName(name)
        .setPlayerCommand(command)
        .setSlots(slot)
        .build()

    private fun save(player: Player, item: MediaItem? = player.currentMediaItem) {
        val id = item?.mediaId?.ifEmpty { null } ?: return
        val position = player.currentPosition
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
        val container = application.container
        container.appScope.launch {
            container.episodes.update(id) { it.copy(positionMs = position) }
            if (PlayedRules.isNearEnd(position, duration)) container.episodes.markPlayedIfNot(id)
        }
    }

    /**
     * Logs each seek and how long the player took to be ready at the target, which shows whether
     * index seeking ([LocalSeeking]) makes far seeks in long local files slow. Where the audio
     * really landed can't be read back: the player reports the requested position either way.
     */
    private class SeekLog(private val player: Player) : Player.Listener {
        private var seekStartedAt = 0L
        private var targetMs = 0L

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason != Player.DISCONTINUITY_REASON_SEEK) return
            seekStartedAt = System.currentTimeMillis()
            targetMs = newPosition.positionMs
            val scheme = player.currentMediaItem?.localConfiguration?.uri?.scheme
            DebugLog.i(
                "Playback",
                "Seek ${oldPosition.positionMs} → $targetMs ms" +
                    if (LocalSeeking.appliesTo(scheme)) " (index seeking)" else " (streamed: approximate in VBR MP3)",
            )
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState != Player.STATE_READY || seekStartedAt == 0L) return
            DebugLog.i("Playback", "Seek to $targetMs ms ready in ${System.currentTimeMillis() - seekStartedAt} ms")
            seekStartedAt = 0L
        }
    }

    private inner class Persistence(private val player: Player) : Player.Listener {
        private var current: MediaItem? = null

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) save(player)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            current = mediaItem
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState != Player.STATE_ENDED) return
            val id = current?.mediaId?.ifEmpty { null } ?: return
            DebugLog.i("Playback", "Finished episode $id")
            val container = application.container
            container.appScope.launch { container.episodes.markPlayedIfNot(id) }
            if (container.settings.current.continueWithQueue) scope.launch { playNext(player, id) }
        }
    }

    /** Continues with the first downloaded episode in Up Next, if any. */
    private suspend fun playNext(player: Player, finishedId: String) {
        val episodes = application.container.episodes
        val next = episodes.nextInQueue(finishedId) ?: return
        val item = PlaybackItems.of(next) ?: return
        DebugLog.i("Playback", "Up Next: \"${next.title}\"")
        episodes.markOpened(next.id)
        player.setMediaItem(item, PlayedRules.startPosition(next.positionMs, next.durationMs, next.playedAt != null))
        player.prepare()
        player.play()
    }

    companion object {
        /** Toggles hands-free shadowing (#66); controllers send it, the service flips the setting. */
        val TOGGLE_SHADOWING = SessionCommand("io.github.igarashitm.shadowcast.TOGGLE_SHADOWING", Bundle.EMPTY)

        private const val REWIND_MS = 3_000L
        private const val FORWARD_MS = 10_000L
        private const val SAVE_INTERVAL_MS = 5_000L
    }
}
