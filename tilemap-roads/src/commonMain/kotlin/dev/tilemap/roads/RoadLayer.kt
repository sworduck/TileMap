package dev.tilemap.roads

import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tilemap.MapScope
import dev.tilemap.TileMapState
import dev.tilemap.spi.ExperimentalLineRendering
import dev.tilemap.spi.useLineRenderer
import dev.tilemap.spi.projectedLines
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A collection tied to one map state. Pass it to [roads] inside the matching map. */
@Stable
class RoadLayer<P : Any, T : Any> internal constructor(
    internal val selected: State<List<Road<P,T>>>,
    internal val index: RoadIndex<P,T>?,
    internal val width: Dp,
    internal val hitTolerance: Dp,
    internal val motion: RoadMotion?,
    internal val tint: TintStore?,
    internal val segments: SegmentGroups
) {
    /** Number of lines selected for rendering, including the extra area beyond the screen. */
    val selectedCount: Int get() = selected.value.size
}

private class InputMemory<P : Any,T : Any> {
    var committed: RoadInput<P,T>? = null
}

internal data class RoadWindow(val required: Bounds, val expanded: Bounds, val limit: Bounds) {
    // The inner bound prevents gaps on pan/zoom out. The outer bound evicts on zoom in.
    fun retain(previous: Bounds?): Bounds =
        if (previous != null && previous.contains(required) && limit.contains(previous)) previous
        else expanded
}

private fun TileMapState<*>.roadWindow(radius: Dp, extra: Dp): RoadWindow? {
    val required = projectedCanvasBounds(radius) ?: return null
    val expanded = projectedCanvasBounds(radius + extra) ?: return null
    val limit = projectedCanvasBounds(radius + extra * 2f) ?: return null
    return RoadWindow(required,expanded,limit)
}

/**
 * Keeps only roads intersecting the expanded map canvas in the rendering scene.
 * Keys and path references are read during composition. Keep them cheap and stable.
 * Projection and indexing run in the background. Replacing the data cancels obsolete builds.
 *
 * @param P Map coordinate type, for example GeoPoint or PixelPoint.
 * @param T Application model for a road or route.
 * @param state State passed to the map that draws this layer.
 * @param items Immutable snapshot of the roads. Replace the list on edits or use [RoadItems.updated].
 * @param key Stable, non-blank ID unique across the map, including other layers and markers.
 * @param points Ordered path for each item. Replace the list for edits. Fewer than two points hide the road.
 * @param width Stroke width in dp for this layer. Use separate layers for different widths.
 * @param hitTolerance Extra tap radius beyond the stroke, in dp.
 * @param overscan Additional space in dp retained beyond the stroke and tap radius while moving.
 */
@Composable
fun <P : Any,T : Any> rememberRoads(
    state: TileMapState<P>,
    items: List<T>,
    key: (T) -> String,
    points: (T) -> List<P>,
    width: Dp = 4.dp,
    hitTolerance: Dp = 12.dp,
    overscan: Dp = 32.dp
): RoadLayer<P,T> = rememberRoads(state, items, key, points, width, hitTolerance, overscan, grouping = null)

/**
 * Keeps only roads intersecting the expanded map canvas in the rendering scene.
 * Keys and path references are read during composition. Keep them cheap and stable.
 * Projection and indexing run in the background. Replacing the data cancels obsolete builds.
 *
 * @param P Map coordinate type, for example GeoPoint or PixelPoint.
 * @param T Application model for a road or route.
 * @param state State passed to the map that draws this layer.
 * @param items Immutable snapshot of the roads. Replace the list on edits or use [RoadItems.updated].
 * @param key Stable, non-blank ID unique across the map, including other layers and markers.
 * @param points Ordered path for each item. Replace the list for edits. Fewer than two points hide the road.
 * @param grouping Optional motion-only drawing optimization for dense networks. Null keeps individual
 *     paths throughout. Hit testing always uses the original segments.
 * @param width Stroke width in dp for this layer. Use separate layers for different widths.
 * @param hitTolerance Extra tap radius beyond the stroke, in dp.
 * @param overscan Additional space in dp retained beyond the stroke and tap radius while moving.
 */
@Composable
fun <P : Any,T : Any> rememberRoads(
    state: TileMapState<P>,
    items: List<T>,
    key: (T) -> String,
    points: (T) -> List<P>,
    width: Dp = 4.dp,
    hitTolerance: Dp = 12.dp,
    overscan: Dp = 32.dp,
    grouping: RoadGrouping?
): RoadLayer<P,T> = rememberRoads(state, items, key, points, width, hitTolerance, overscan, grouping, null)

/**
 * Keeps only roads intersecting the expanded map canvas in the rendering scene.
 * Keys and path references are read during composition. Keep them cheap and stable.
 * Projection and indexing run in the background. Replacing the data cancels obsolete builds.
 *
 * @param P Map coordinate type, for example GeoPoint or PixelPoint.
 * @param T Application model for a road or route.
 * @param state State passed to the map that draws this layer.
 * @param items Immutable snapshot of the roads. Replace the list on edits or use [RoadItems.updated].
 * @param key Stable, non-blank ID unique across the map, including other layers and markers.
 * @param points Ordered path for each item. Replace the list for edits. Fewer than two points hide the road.
 * @param grouping Optional batching when the pan cache is unavailable, including during zoom.
 *     Its quiet period also applies to the pan cache. Null uses 120 ms and individual fallback paths.
 * @param panCache Optional cache for translations at a fixed scale. Null disables the cache.
 *     Idle frames use vector paths. Hit testing always uses the original segments.
 * @param width Stroke width in dp for this layer. Use separate layers for different widths.
 * @param hitTolerance Extra tap radius beyond the stroke, in dp.
 * @param overscan Additional space in dp retained beyond the stroke and tap radius while moving.
 */
@Composable
fun <P : Any,T : Any> rememberRoads(
    state: TileMapState<P>,
    items: List<T>,
    key: (T) -> String,
    points: (T) -> List<P>,
    width: Dp = 4.dp,
    hitTolerance: Dp = 12.dp,
    overscan: Dp = 32.dp,
    grouping: RoadGrouping? = null,
    panCache: RoadPanCache?
): RoadLayer<P,T> = rememberRoads(
    state, items, key, points, width, hitTolerance, overscan, grouping, panCache, null
)

/**
 * Keeps only roads intersecting the expanded map canvas in the rendering scene.
 * Keys and path references are read during composition. Keep them cheap and stable.
 * Projection and indexing run in the background. Replacing the data cancels obsolete builds.
 *
 * @param P Map coordinate type, for example GeoPoint or PixelPoint.
 * @param T Application model for a road or route.
 * @param state State passed to the map that draws this layer.
 * @param items Immutable snapshot of the roads. Replace the list on edits or use [RoadItems.updated].
 * @param key Stable, non-blank ID unique across the map, including other layers and markers.
 * @param points Ordered path for each item. Replace the list for edits. Fewer than two points hide the road.
 * @param grouping Optional batching when the pan cache is unavailable, including during zoom.
 *     Its quiet period also applies to the pan cache. Null uses 120 ms and individual fallback paths.
 * @param panCache Optional cache for translations at a fixed scale. Null disables the cache.
 *     Idle frames use vector paths. Hit testing always uses the original segments.
 * @param simplification Optional display-only reduction for long opaque tracks without an onClick
 *     handler. Null disables it. A clickable layer always uses its original geometry.
 * @param width Stroke width in dp for this layer. Use separate layers for different widths.
 * @param hitTolerance Extra tap radius beyond the stroke, in dp.
 * @param overscan Additional space in dp retained beyond the stroke and tap radius while moving.
 */
@Composable
fun <P : Any,T : Any> rememberRoads(
    state: TileMapState<P>,
    items: List<T>,
    key: (T) -> String,
    points: (T) -> List<P>,
    width: Dp = 4.dp,
    hitTolerance: Dp = 12.dp,
    overscan: Dp = 32.dp,
    grouping: RoadGrouping? = null,
    panCache: RoadPanCache? = null,
    simplification: RoadSimplification?
): RoadLayer<P,T> = rememberRoadLayer(
    state, items, key, points, width, hitTolerance, overscan, grouping, panCache, simplification, null
)

@Composable
internal fun <P : Any, T : Any> rememberRoadLayer(
    state: TileMapState<P>, items: List<T>, key: (T) -> String, points: (T) -> List<P>,
    width: Dp, hitTolerance: Dp, overscan: Dp, grouping: RoadGrouping?, panCache: RoadPanCache?,
    simplification: RoadSimplification?, sourceIndices: IntArray?,
    bandSource: Any? = null, band: Int = 0, preparation: Preparation<T>? = null
): RoadLayer<P,T> {
    require(width.value.isFinite() && width.value > 0f) { "Invalid road width" }
    require(hitTolerance.value.isFinite() && hitTolerance.value >= 0f) { "Invalid hit tolerance" }
    require(overscan.value.isFinite() && overscan.value >= 0f) { "Invalid overscan" }
    val radius = width / 2f + hitTolerance + 1.dp
    require((radius + overscan * 2f).value.isFinite()) { "Road margin is too large" }
    val space by remember(state) { derivedStateOf { state.currentSpace } }
    val current = space
    val snapshot = if (items is SnapshotStateList<T>) items.toList() else items
    val memory = remember { InputMemory<P,T>() }
    // Source ordinals are reuse hints only. A fresh but equivalent visibility rule
    // must not schedule another index build when the eligible items are unchanged.
    val input by remember(snapshot,key,points) {
        derivedStateOf { RoadInput(snapshot, key, points, memory.committed, sourceIndices) }
    }
    val request = input
    SideEffect { memory.committed = request }
    var index by remember(state,current,snapshot.isEmpty()) { mutableStateOf<RoadIndex<P,T>?>(null) }
    val bands = remember(state,current,bandSource) {
        if (bandSource != null) RoadBandCache<P,T>() else null
    }
    val cached = remember(bands,band,request) { bands?.match(band,request) }
    LaunchedEffect(state,current,request,band,cached) {
        if (current == null || request.records.isEmpty()) return@LaunchedEffect
        if (cached != null) {
            index = cached
            return@LaunchedEffect
        }
        val prior = index
        val built = withContext(Dispatchers.Default) {
            val context = currentCoroutineContext()
            RoadIndex(current,request,prior) { context.ensureActive() }
        }
        currentCoroutineContext().ensureActive()
        index = built
    }

    // Keep the existing set while a size/tolerance change requests new bounds.
    val area = remember(state,current) { mutableStateOf<Bounds?>(null) }
    LaunchedEffect(area,radius,overscan) {
        snapshotFlow { state.roadWindow(radius,overscan) }.collect { window ->
            area.value = window?.retain(area.value)
        }
    }
    val active = cached ?: index
    if (bands != null && active != null && (active === cached || active.input === request)) {
        // Store committed indices only. Interrupted compositions cannot replace a valid band.
        SideEffect { bands.put(band, active) }
        if (preparation != null) PrepareRoadBand(state, preparation, bands, active, key, points)
    }
    val selected = remember(active,request,area,cached) {
        derivedStateOf(structuralEqualityPolicy()) {
            val bounds = area.value
            if (active == null || bounds == null) emptyList()
            else {
                val candidates = active.select(bounds)
                if (active === cached || active.input === request) candidates else request.surviving(candidates, active.input)
            }
        }
    }
    val pan = if (panCache != null) {
        val eligible by remember(selected, panCache) {
            derivedStateOf { selected.value.size >= panCache.minRoads }
        }
        if (eligible) rememberPanStore(state, panCache) else null
    } else null
    val tracks = if (simplification != null) rememberTrackStore(simplification) else null
    val motion = if (grouping != null || pan != null || tracks != null)
        rememberRoadMotion(state, grouping, pan, tracks) else null
    val segments = rememberSegmentGroups(motion, null)
    return remember(selected,active,width,hitTolerance,motion,segments) {
        RoadLayer(selected,active,width,hitTolerance,motion,null,segments)
    }
}

/**
 * Draws a virtualized [RoadLayer] on a shared Canvas. All road layers and ordinary polylines
 * on this map share one paint order. TileMap handles taps using the original projected points.
 * Android can batch independent segments and dense networks of polylines by default.
 * See [withSegmentBatching] and [withPolylineBatching] for per-layer overrides.
 *
 * @param P Map coordinate type.
 * @param T Road model type.
 * @param layer Collection prepared by [rememberRoads].
 * @param color Stroke color for each mounted road, defaulting to the map style.
 * @param zIndex Drawing and hit priority. Higher values appear above lower values.
 * @param onClick Receives the current item and the tap position. Omit for passive lines.
 *     Providing any handler disables track simplification for the whole layer.
 */
@OptIn(ExperimentalLineRendering::class)
fun <P : Any,T : Any> MapScope<P>.roads(
    layer: RoadLayer<P,T>,
    color: (T) -> Color = { style.lineColor },
    zIndex: (T) -> Float = { 0f },
    onClick: ((T, P) -> Unit)? = null
) {
    useLineRenderer(roadRenderer)
    val selected = layer.selected.value
    val index = layer.index ?: return
    if (selected.isEmpty()) return
    val owner = if (onClick == null) layer.motion else layer.motion?.interactive
    val group = owner?.takeIf {
        it.tracks != null || it.pan != null || selected.size >= (it.config?.minRoads ?: Int.MAX_VALUE)
    }
    val renderGroup = layer.segments.forLayer(group != null, onClick != null)
    projectedLines(
        selected, index.hits(selected), renderGroup, layer.width, layer.hitTolerance,
        key = { it.id }, points = { it.projected }, color = { color(it.item) },
        zIndex = { zIndex(it.item) },
        onClick = onClick?.let { click -> { road, point -> click(road.item, point) } }
    )
}
