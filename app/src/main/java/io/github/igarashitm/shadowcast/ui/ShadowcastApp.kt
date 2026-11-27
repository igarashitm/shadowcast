package io.github.igarashitm.shadowcast.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

/** Two screens: the episode library, and the player once an episode is open. */
@Composable
fun ShadowcastApp(vm: ShadowcastViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()

    if (state.episode == null) {
        LibraryScreen(
            episodes = library,
            onOpenFile = vm::openFile,
            onOpenEpisode = vm::openEpisode,
            onDelete = vm::deleteEpisode,
        )
    } else {
        BackHandler {
            when {
                state.selection != null -> vm.clearSelection()
                else -> vm.closePlayer()
            }
        }
        PlayerScreen(state = state, vm = vm)
    }
}
