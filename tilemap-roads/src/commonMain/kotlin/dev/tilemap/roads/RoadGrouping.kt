package dev.tilemap.roads

import androidx.compose.runtime.*
import dev.tilemap.MapViewport
import dev.tilemap.TileMapState
import dev.tilemap.spi.LineRenderGroup
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * Opt-in batching of compatible opaque strokes while the camera moves. It can change
 * antialiasing during motion. Stationary frames and hit testing retain individual roads.
 * Pass null to [rememberRoads] to keep exact drawing at all times (the default).
 *
 * @property minRoads Minimum number of selected roads including overscan, at least 2.
 *     A layer with too few compatible strokes still uses individual paths.
 * @property maxGroupSize Maximum roads per path, from 8 to 32. Larger batches can
 *     reduce draw calls at the cost of greater raster differences during motion.
 * @property settleMillis Maximum quiet period in milliseconds before restoring individual
 *     strokes. The map's own viewport idle event can restore them earlier.
 */
@Immutable
data class RoadGrouping(
    val minRoads: Int = 5_000,
    val maxGroupSize: Int = 32,
    val settleMillis: Long = 120
) {
    init {
        require(minRoads >= 2) { "minRoads must be at least 2" }
        require(maxGroupSize in 8..32) { "maxGroupSize must be in 8..32" }
        require(settleMillis > 0) { "settleMillis must be positive" }
    }
}

// One token per layer. Only the draw phase observes moving, so changes do not rebuild
// the map DSL, replace callbacks or trigger projection and spatial index updates.
internal class RoadMotion(
    val config: RoadGrouping?, val pan: PanStore? = null, val tracks: TrackStore? = null,
    private val movement: MutableState<Boolean> = mutableStateOf(false)
) : LineRenderGroup {
    var moving by movement

    // Switching on a callback must invalidate even a previously cached passive frame.
    val interactive: RoadMotion = if (tracks == null) this else RoadMotion(config, pan, null, movement)
}

@Composable
internal fun <P : Any> rememberRoadMotion(
    state: TileMapState<P>, config: RoadGrouping?, pan: PanStore?, tracks: TrackStore?
): RoadMotion {
    val motion = remember(state, config, pan, tracks) { RoadMotion(config, pan, tracks) }
    LaunchedEffect(motion) {
        var previous: MapViewport<P>? = null
        try {
            snapshotFlow { state.viewport to state.isViewportSettled }.collectLatest { (view, idle) ->
                val change = !idle && view != null && previous != null && previous != view
                previous = view
                motion.moving = change
                if (change) {
                    delay(config?.settleMillis ?: 120L)
                    motion.moving = false
                }
            }
        } finally {
            motion.moving = false
        }
    }
    return motion
}
