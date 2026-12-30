package io.github.igarashitm.shadowcast.ui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first

/** Frames without movement after which a sheet that says it's animating isn't. */
private const val STILL_FRAMES = 5

/** The height a modal sheet can take and the height it has, as last measured. */
private class SheetHeights(var available: Int = 0, var sheet: Int = 0) {
    /** Whether a sheet resting at [offset] is above its half-height position, so on its way to being fully open. */
    fun isAboveHalf(offset: Float): Boolean = offset < available - minOf(available / 2f, sheet.toFloat()) - 1f
}

/**
 * The modifier for a bottom sheet with [state] whose content changes height, which keeps it
 * usable. When the height changes while the sheet settles after a drag (an answer streaming in, or
 * the status bar's padding as a tall sheet slides under it), Compose's AnchoredDraggableState, up
 * to at least foundation 1.14.0-alpha03, forgets to end its animation. The sheet then takes every
 * drag as one catching a moving sheet, so its content never scrolls, and it can stop where the old
 * height ended, with the rest below the screen.
 *
 * So once a sheet that claims to be animating hasn't moved for [STILL_FRAMES] frames, it's settled
 * again, which ends that state: fully open when it stopped above half height, else at half height.
 * Frames rather than time, so that a slow device doesn't cut a real animation short.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Modifier.settlingWhenStuck(state: SheetState): Modifier {
    val heights = remember { SheetHeights() }
    LaunchedEffect(state) {
        while (true) {
            snapshotFlow { state.isAnimationRunning }.first { it }
            var last = state.requireOffset()
            var still = 0
            while (state.isAnimationRunning) {
                withFrameNanos {}
                val offset = state.requireOffset()
                still = if (offset == last) still + 1 else 0
                last = offset
                if (still < STILL_FRAMES || !state.isVisible) continue
                still = 0
                try {
                    if (heights.isAboveHalf(offset)) state.expand() else state.partialExpand()
                } catch (e: CancellationException) {
                    // A finger on the sheet goes before settling it; go on unless this effect itself is over.
                    currentCoroutineContext().ensureActive()
                }
            }
        }
    }
    return layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        heights.available = constraints.maxHeight
        heights.sheet = placeable.height
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}
