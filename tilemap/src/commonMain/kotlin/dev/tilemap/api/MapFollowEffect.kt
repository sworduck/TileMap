package dev.tilemap

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.flow.collectLatest

/** Whether camera updates are currently accepted. [initiallyEnabled] sets the initial mode. */
@Stable
class MapFollowState(initiallyEnabled: Boolean = true) {
    /** Whether a follow effect may move the camera. Use [resume] and [pause] to change it. */
    var enabled by mutableStateOf(initiallyEnabled)
        private set
    /** Allow follow updates to move the camera again. */
    fun resume() { enabled = true }
    /** Suspend automatic movement until [resume]. */
    fun pause() { enabled = false }
}

/**
 * Remembers whether the camera should follow the latest position.
 *
 * @param initiallyEnabled Initial value used when no saved state is available.
 */
@Composable
fun rememberMapFollowState(initiallyEnabled: Boolean = true): MapFollowState =
    rememberSaveable(saver = Saver(save = { it.enabled }, restore = { MapFollowState(it) })) {
        MapFollowState(initiallyEnabled)
    }

/**
 * Moves the camera to positions supplied by the app. The app owns location permissions.
 *
 * @param P Coordinate type of the map.
 * @param state Camera that follows the target.
 * @param position Latest target position. Null pauses updates.
 * @param follow Controls whether following is active.
 * @param zoom Target zoom, or null to keep the current zoom.
 * @param animated Animate camera moves when true, jump immediately otherwise.
 * @param pauseOnGesture Pause following on user navigation until [MapFollowState.resume] is called.
 */
@Composable
fun <P : Any> MapFollowEffect(
    state: TileMapState<P>,
    position: P?,
    follow: MapFollowState,
    zoom: Double? = null,
    animated: Boolean = true,
    pauseOnGesture: Boolean = true
) {
    val point by rememberUpdatedState(position)
    if (!follow.enabled || !state.isReady) return
    LaunchedEffect(state,follow,zoom,animated,pauseOnGesture) {
        val initial = state.gestureSerial
        snapshotFlow { point to (if (pauseOnGesture) state.gestureSerial else initial) }.collectLatest { (target, serial) ->
            if (pauseOnGesture && serial != initial) {
                follow.pause()
            } else if (target != null && state.isReady && follow.enabled) {
                if (animated) state.animateTo(target,zoom ?: state.zoom)
                else state.moveTo(target,zoom ?: state.zoom)
            }
        }
    }
}
