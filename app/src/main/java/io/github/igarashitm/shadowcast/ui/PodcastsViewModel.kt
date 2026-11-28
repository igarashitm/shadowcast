package io.github.igarashitm.shadowcast.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.igarashitm.shadowcast.container
import io.github.igarashitm.shadowcast.data.Episode
import io.github.igarashitm.shadowcast.data.db.PodcastEntity
import io.github.igarashitm.shadowcast.data.db.PodcastWithCount
import io.github.igarashitm.shadowcast.debug.DebugLog
import io.github.igarashitm.shadowcast.feed.FeedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface AddPodcastState {
    data object Idle : AddPodcastState
    data object Working : AddPodcastState
    data class Failed(val message: String) : AddPodcastState
}

data class PodcastDetail(
    val podcast: PodcastEntity?,
    val episodes: List<Episode>,
    val refreshing: Boolean,
    val message: String?,
)

/** Subscriptions: the podcast list, adding a feed, and each podcast's episodes. */
class PodcastsViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = app.container.podcasts

    val podcasts: StateFlow<List<PodcastWithCount>> =
        repository.observePodcasts().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _add = MutableStateFlow<AddPodcastState>(AddPodcastState.Idle)
    val add: StateFlow<AddPodcastState> = _add.asStateFlow()

    private val _openPodcast = MutableStateFlow<Long?>(null)

    /** The podcast whose page is showing, if any. Kept here so it survives rotation. */
    val openPodcast: StateFlow<Long?> = _openPodcast.asStateFlow()

    private val refreshing = MutableStateFlow<Set<Long>>(emptySet())
    private val messages = MutableStateFlow<Map<Long, String>>(emptyMap())
    private var addJob: Job? = null

    fun subscribe(address: String) {
        addJob?.cancel()
        _add.value = AddPodcastState.Working
        addJob = viewModelScope.launch {
            _add.value = try {
                _openPodcast.value = repository.subscribe(address)
                AddPodcastState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: FeedException) {
                DebugLog.w("Podcasts", "Subscribe failed for $address: ${e.message}")
                AddPodcastState.Failed(e.message ?: "Couldn't add this podcast.")
            } catch (e: Exception) {
                DebugLog.e("Podcasts", "Subscribe failed for $address", e)
                AddPodcastState.Failed(
                    "Couldn't add this podcast (${e.javaClass.simpleName}). Check the address and try again.",
                )
            }
        }
    }

    fun cancelAdd() {
        addJob?.cancel()
        _add.value = AddPodcastState.Idle
    }

    fun openPodcast(podcastId: Long) {
        _openPodcast.value = podcastId
    }

    fun closePodcast() {
        _openPodcast.value = null
    }

    fun detail(podcastId: Long): Flow<PodcastDetail> = combine(
        repository.observePodcast(podcastId),
        repository.observeEpisodes(podcastId),
        refreshing,
        messages,
    ) { podcast, episodes, busy, msgs ->
        PodcastDetail(podcast, episodes, podcastId in busy, msgs[podcastId])
    }

    fun refresh(podcastId: Long) {
        if (podcastId in refreshing.value) return
        refreshing.update { it + podcastId }
        messages.update { it - podcastId }
        viewModelScope.launch {
            val message = try {
                when (val added = repository.refresh(podcastId)) {
                    0 -> null
                    1 -> "1 new episode"
                    else -> "$added new episodes"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w("Podcasts", "Refresh failed for $podcastId: ${e.message}")
                (e as? FeedException)?.message ?: "Couldn't refresh (${e.javaClass.simpleName}). Try again later."
            }
            refreshing.update { it - podcastId }
            message?.let { m -> messages.update { it + (podcastId to m) } }
        }
    }

    fun dismissMessage(podcastId: Long) = messages.update { it - podcastId }

    fun unsubscribe(podcastId: Long) {
        if (_openPodcast.value == podcastId) _openPodcast.value = null
        viewModelScope.launch { repository.unsubscribe(podcastId) }
    }
}
