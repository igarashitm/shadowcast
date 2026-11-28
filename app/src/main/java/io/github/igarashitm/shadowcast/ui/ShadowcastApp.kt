package io.github.igarashitm.shadowcast.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Screens: the library (podcasts and recent episodes), a podcast's page, the player once an episode is
 * open, and the debug log on top of any of them. Closing the player returns to where it was opened from.
 */
@Composable
fun ShadowcastApp(
    vm: ShadowcastViewModel = viewModel(),
    podcastsVm: PodcastsViewModel = viewModel(),
    settingsVm: SettingsViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val podcasts by podcastsVm.podcasts.collectAsStateWithLifecycle()
    val addPodcast by podcastsVm.add.collectAsStateWithLifecycle()
    val openPodcast by podcastsVm.openPodcast.collectAsStateWithLifecycle()
    val podcastId = openPodcast
    val refreshingPodcasts by podcastsVm.refreshingAll.collectAsStateWithLifecycle()
    val settings by settingsVm.settings.collectAsStateWithLifecycle()
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showDebug by rememberSaveable { mutableStateOf(false) }

    when {
        showDebug -> {
            BackHandler { showDebug = false }
            DebugScreen(
                onBack = { showDebug = false },
                hasTestPodcast = vm.hasTestPodcast,
                onOpenTestPodcast = {
                    showDebug = false
                    vm.openTestPodcast()
                },
                onTimingReport = vm::timingReport,
            )
        }

        showSettings -> {
            BackHandler { showSettings = false }
            SettingsScreen(settings = settings, onChange = settingsVm::update, onBack = { showSettings = false })
        }

        state.episode != null -> {
            BackHandler {
                when {
                    state.selection != null -> vm.clearSelection()
                    else -> vm.closePlayer()
                }
            }
            PlayerScreen(state = state, vm = vm, onShowDebug = { showDebug = true })
        }

        podcastId != null -> {
            val detail by remember(podcastId) { podcastsVm.detail(podcastId) }
                .collectAsStateWithLifecycle(PodcastDetail(null, emptyList(), refreshing = false, message = null))
            BackHandler { podcastsVm.closePodcast() }
            PodcastScreen(
                detail = detail,
                onBack = podcastsVm::closePodcast,
                onRefresh = { podcastsVm.refresh(podcastId) },
                onUnsubscribe = { podcastsVm.unsubscribe(podcastId) },
                onOpenEpisode = vm::openEpisode,
                onSetPlayed = podcastsVm::setPlayed,
                onDownload = podcastsVm::download,
                onCancelDownload = podcastsVm::cancelDownload,
                onDeleteDownload = podcastsVm::deleteDownload,
                onMarkAllPlayed = { podcastsVm.markOlderPlayed(podcastId, keep = 0) },
                onSetAutoDownload = { on, keep -> podcastsVm.setAutoDownload(podcastId, on, keep) },
                onMarkOlderPlayed = { podcastsVm.markOlderPlayed(podcastId) },
                onDismissMarkOlderPlayed = { podcastsVm.dismissMarkOlderPlayed(podcastId) },
                onDismissMessage = { podcastsVm.dismissMessage(podcastId) },
            )
        }

        else -> LibraryScreen(
            episodes = library,
            podcasts = podcasts,
            refreshingPodcasts = refreshingPodcasts,
            addPodcast = addPodcast,
            onOpenFile = vm::openFile,
            onOpenEpisode = vm::openEpisode,
            onDelete = vm::deleteEpisode,
            onOpenPodcast = podcastsVm::openPodcast,
            onSubscribe = podcastsVm::subscribe,
            onCancelAdd = podcastsVm::cancelAdd,
            onRefreshPodcasts = podcastsVm::refreshAll,
            onShowSettings = { showSettings = true },
            onShowDebug = { showDebug = true },
        )
    }
}
