package dev.tilemap.roads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tilemap.TileMapState
import dev.tilemap.ZoomRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

/**
 * Also prepares one requested zoom band after the current viewport has settled.
 * Use this opt-in overload for large immutable collections with cheap, pure selectors.
 * Omit [prepareAtZoom] to keep the usual visible-only behaviour.
 *
 * The key and path selectors can run on the composition dispatcher for hidden items
 * in the requested band. Return stable immutable path lists and unique, non-blank IDs.
 * Projection and spatial indexing run on a worker, as for visible roads. Preparing
 * a band does not draw roads, enable taps, request tiles, or move the camera.
 * A missed or cancelled preparation falls back to the usual visible index build.
 *
 * @param P Map coordinate type.
 * @param T Application road model.
 * @param state Camera passed to the map.
 * @param items Immutable road snapshot in paint order.
 * @param key Unique ID within the visible scene at either zoom level.
 * @param points Immutable ordered path. Fewer than two points hide a road.
 * @param prepareAtZoom Finite display zoom of a likely next band. Preparation is best
 * effort and limited to the existing band cache budget. A target in the active band is ignored.
 * @param width Stroke width in dp.
 * @param hitTolerance Extra tap radius beyond the stroke in dp.
 * @param overscan Extra area retained around the viewport in dp.
 * @param grouping Optional grouping of dense roads during camera movement.
 * @param panCache Optional translation preview at constant scale.
 * @param simplification Optional reduction of non-interactive opaque tracks.
 * @param visibleAt Inclusive minimum and exclusive maximum zoom per item.
 */
@Composable
fun <P : Any, T : Any> rememberRoads(
    state: TileMapState<P>,
    items: List<T>,
    key: (T) -> String,
    points: (T) -> List<P>,
    prepareAtZoom: Double,
    width: Dp = 4.dp,
    hitTolerance: Dp = 12.dp,
    overscan: Dp = 32.dp,
    grouping: RoadGrouping? = null,
    panCache: RoadPanCache? = null,
    simplification: RoadSimplification? = null,
    visibleAt: (T) -> ZoomRange
): RoadLayer<P, T> {
    require(prepareAtZoom.isFinite()) { "Expected a finite preparation zoom" }
    return rememberVisibleRoads(state, items, key, points, width, hitTolerance, overscan,
        grouping, panCache, simplification, visibleAt, prepareAtZoom)
}

internal class Preparation<T : Any>(
    val items: List<T>, val bands: RoadBands, val target: Int
)

@Composable
internal fun <P : Any, T : Any> PrepareRoadBand(
    state: TileMapState<P>, plan: Preparation<T>, cache: RoadBandCache<P, T>,
    active: RoadIndex<P, T>, key: (T) -> String, points: (T) -> List<P>
) {
    val space = state.currentSpace ?: return
    LaunchedEffect(state, space, plan, cache, active, key, points) {
        if (!cache.canPrepare(plan.target)) return@LaunchedEffect
        snapshotFlow { state.viewport }.collectLatest { viewport ->
            if (viewport == null || !cache.canPrepare(plan.target)) return@collectLatest
            delay(120)
            // Keep selectors on the composition dispatcher. Recheck every model, ID
            // and path through RoadBandCache.match when the target actually becomes visible.
            val prepared = try {
                val selection = plan.bands.select(plan.items, plan.target, null)
                if (!cache.fits(selection.items.size)) return@collectLatest
                val input = RoadInput(selection.items, key, points, active.input, selection.sourceIndices)
                if (!cache.accepts(input)) return@collectLatest
                withContext(Dispatchers.Default) {
                    val context = currentCoroutineContext()
                    RoadIndex(space, input, active) { context.ensureActive() }
                }
            } catch (_: IllegalArgumentException) {
                // A bad ID or point in a future band must not break the visible one.
                // The regular path still validates it if the band becomes visible.
                return@collectLatest
            }
            currentCoroutineContext().ensureActive()
            if (state.viewport == viewport && state.currentSpace === space && cache.canPrepare(plan.target)) {
                cache.put(plan.target, prepared)
            }
        }
    }
}
