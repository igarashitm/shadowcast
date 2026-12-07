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
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import io.github.igarashitm.shadowcast.MainActivity
import io.github.igarashitm.shadowcast.R
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.data.MiniPlayerPick
import io.github.igarashitm.shadowcast.data.PlayedRules
import io.github.igarashitm.shadowcast.data.SessionFollowsPick
import io.github.igarashitm.shadowcast.data.SessionFollowsPosition
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.sync.PlaybackChange
import io.github.igarashitm.shadowcast.sync.SyncTriggers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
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
@OptIn(UnstableApi::class, ExperimentalCoroutinesApi::class)
class PlaybackService : MediaLibraryService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var session: MediaLibrarySession? = null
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

        session = MediaLibrarySession.Builder(this, player, LibraryCallback(this, application.container, scope))
            .setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .setMediaButtonPreferences(buttons(settings.current.shadowing))
            .build()
        scope.launch {
            settings.settings.map { it.shadowing }.distinctUntilChanged().collect { on ->
                session?.setMediaButtonPreferences(buttons(on))
            }
        }

        followPick(player)
        followPosition(player)

        scope.launch {
            while (true) {
                delay(SAVE_INTERVAL_MS)
                if (player.isPlaying) save(player)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    /**
     * Puts the episode the mini player offers from another device into the session while the loaded
     * one is paused ([SessionFollowsPick]), computed here from the store with the bar's own rule
     * ([MiniPlayerPick]), so it works with no screen: the notification and car show it, and play
     * starts it at its synced position. Its audio isn't loaded until then.
     */
    private fun followPick(player: Player) {
        val container = application.container
        val nowPlaying = container.nowPlaying
        val store = container.episodes
        val playerState = MutableStateFlow(player.isPlaying to (player.playbackState == Player.STATE_ENDED))
        player.addListener(
            object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    playerState.value = player.isPlaying to (player.playbackState == Player.STATE_ENDED)
                }
            },
        )
        val loaded = nowPlaying.loadedId.flatMapLatest { id -> id?.let(store::observe) ?: flowOf(null) }
        val picks =
            combine(loaded, store.observeLastOpened(), store.observeQueue(), nowPlaying.playingChangedAt, playerState) {
                    episode,
                    last,
                    queue,
                    activeAt,
                    (isPlaying, ended),
                ->
                val pick = MiniPlayerPick.of(episode, ended, player.currentPosition, isPlaying, last, queue, activeAt) {
                    it.uri != null
                }
                SessionFollowsPick.of(pick, episode?.id, isPlaying, playerOnScreen = false)
            }
        scope.launch {
            combine(picks, nowPlaying.playerOnScreen) { follow, onScreen -> follow.takeIf { !onScreen } }
                .distinctUntilChanged()
                .collect { follow ->
                    follow ?: return@collect
                    if (player.isPlaying || player.currentMediaItem?.mediaId == follow.episode.id) return@collect
                    val item = PlaybackItems.of(follow.episode) ?: return@collect
                    DebugLog.i(
                        "Playback",
                        "Following another device: \"${follow.episode.title}\" at ${follow.positionMs} ms, paused",
                    )
                    player.setMediaItem(item, follow.positionMs)
                }
        }
    }

    /**
     * Moves the paused player to the position a sync brought for its episode
     * ([SessionFollowsPosition]), so play, the car and the notification start where the user left
     * off on another device.
     */
    private fun followPosition(player: Player) {
        scope.launch {
            application.container.nowPlaying.syncedPosition.collect { synced ->
                val id = player.currentMediaItem?.mediaId
                val target = SessionFollowsPosition.of(synced, id, player.isPlaying, player.currentPosition)
                    ?: return@collect
                DebugLog.i("Playback", "Following another device: $id paused, moved to $target ms")
                player.seekTo(target)
            }
        }
    }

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
        application.container.nowPlaying.loadedId.value = null
        application.container.nowPlaying.isPlaying.value = false
        scope.cancel()
        super.onDestroy()
    }

    /**
     * The notification's, Android Auto's and Wear OS's buttons (#48): phrase back and forward, repeat
     * the phrase, Pause to repeat (#66) on or off, and 3 s back; custom ones are session
     * commands, so they work without the app.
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
        CommandButton.Builder(CommandButton.ICON_REPEAT_ONE)
            .setDisplayName(getString(R.string.player_repeat_phrase))
            .setSessionCommand(REPEAT_PHRASE)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build(),
        CommandButton.Builder(
            if (shadowingOn) CommandButton.ICON_CHECK_CIRCLE_FILLED else CommandButton.ICON_CHECK_CIRCLE_UNFILLED,
        )
            .setDisplayName(
                getString(if (shadowingOn) R.string.player_pause_to_repeat_on else R.string.player_pause_to_repeat_off),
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
     * exact seeking ([LocalSeeking]) makes far seeks in long local files slow. Where the audio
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
                    if (LocalSeeking.appliesTo(scheme)) " (exact seeking)" else " (streamed: approximate in VBR MP3)",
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

        /**
         * A pause saves the position. Playback starting, from whatever (play button, a transcript
         * word, the mini player, a media button, continuing with Up Next), makes the episode the top
         * of Up Next (#78); for the episode already on top that changes nothing.
         */
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            application.container.nowPlaying.playingChangedAt.value = System.currentTimeMillis()
            application.container.nowPlaying.isPlaying.value = isPlaying
            if (!isPlaying) {
                save(player)
                requestSync(PlaybackChange.Paused)
                return
            }
            val id = current?.mediaId?.ifEmpty { null } ?: return
            val container = application.container
            container.appScope.launch { container.episodes.playNow(id) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            current = mediaItem
            application.container.nowPlaying.loadedId.value = mediaItem?.mediaId?.ifEmpty { null }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState != Player.STATE_ENDED) return
            val id = current?.mediaId?.ifEmpty { null } ?: return
            DebugLog.i("Playback", "Finished episode $id")
            val container = application.container
            container.appScope.launch { container.episodes.markPlayedIfNot(id) }
            requestSync(PlaybackChange.Ended)
            if (container.settings.current.continueWithQueue) scope.launch { playNext(player, id) }
        }
    }

    /**
     * Asks for the sync [change] calls for ([SyncTriggers]). It's requested here, where every pause
     * and end arrives (the app, the notification, a car, a headset or a watch), not by the screen,
     * which may not exist then.
     */
    private fun requestSync(change: PlaybackChange) {
        SyncTriggers.of(change)?.let(application.container.deviceSync::request)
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
        /** Toggles Pause to repeat (#66); controllers send it, the service flips the setting. */
        val TOGGLE_SHADOWING = SessionCommand("io.github.igarashitm.shadowcast.TOGGLE_SHADOWING", Bundle.EMPTY)

        /** Plays the current phrase again from its start (#48), for car and watch screens. */
        val REPEAT_PHRASE = SessionCommand("io.github.igarashitm.shadowcast.REPEAT_PHRASE", Bundle.EMPTY)

        private const val REWIND_MS = 3_000L
        private const val FORWARD_MS = 10_000L
        private const val SAVE_INTERVAL_MS = 5_000L
    }
}
