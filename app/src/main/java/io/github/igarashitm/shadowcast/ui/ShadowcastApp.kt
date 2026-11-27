package io.github.igarashitm.shadowcast.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

/** Screens: the episode library, the player once an episode is open, and the debug log on top of either. */
@Composable
fun ShadowcastApp(vm: ShadowcastViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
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

        state.episode == null -> LibraryScreen(
            episodes = library,
            onOpenFile = vm::openFile,
            onOpenEpisode = vm::openEpisode,
            onDelete = vm::deleteEpisode,
            onShowDebug = { showDebug = true },
        )

        else -> {
            BackHandler {
                when {
                    state.selection != null -> vm.clearSelection()
                    else -> vm.closePlayer()
                }
            }
            PlayerScreen(state = state, vm = vm, onShowDebug = { showDebug = true })
        }
    }
}
