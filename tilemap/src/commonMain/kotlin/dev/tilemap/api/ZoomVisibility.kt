package dev.tilemap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy
import dev.tilemap.internal.scene.SceneBuilder

/**
 * A non-empty interval of fractional display zooms. An omitted end is unbounded.
 * Two adjacent intervals can replace one another without a gap or overlap.
 * This does not change the source levels in [TileGrid.zoomRange].
 *
 * @param minZoom First visible zoom, inclusive. Negative values are allowed for overview maps.
 * @param maxZoom First hidden zoom, exclusive. Must be greater than [minZoom].
 */
@Immutable
data class ZoomRange(
    val minZoom: Double = Double.NEGATIVE_INFINITY,
    val maxZoom: Double = Double.POSITIVE_INFINITY
) {
    init {
        require(minZoom < maxZoom) { "Expected minZoom < maxZoom" }
    }

    /**
     * Tests a display zoom without snapping it to a tile level.
     * @param zoom A finite display zoom, typically [TileMapState.zoom].
     */
    operator fun contains(zoom: Double): Boolean = zoom.isFinite() && zoom >= minZoom && zoom < maxZoom
}

internal fun TileMapState<*>.visibility(range: ZoomRange): State<Boolean> =
    derivedStateOf(structuralEqualityPolicy()) { zoom in range }

/**
 * Observes whether the display zoom is inside a range. Reading the result in composition
 * only invalidates its readers when visibility changes. Before layout it uses the initial
 * zoom. Check [TileMapState.isReady] too if work must wait for the restored viewport.
 *
 * Use the result outside TileMap to skip expensive preparation such as [rememberMarkerClusters].
 * Keep selection, drafts and other persistent state outside the conditional content.
 *
 * @param state Camera shared with the map.
 * @param minZoom Inclusive lower bound, unbounded by default.
 * @param maxZoom Exclusive upper bound, unbounded by default.
 */
@Composable
fun rememberZoomVisibility(
    state: TileMapState<*>,
    minZoom: Double = Double.NEGATIVE_INFINITY,
    maxZoom: Double = Double.POSITIVE_INFINITY
): State<Boolean> = remember(state, minZoom, maxZoom) {
    state.visibility(ZoomRange(minZoom, maxZoom))
}

/**
 * Includes a group of scene declarations while the map's fractional display zoom is in range.
 * Works with the implicit map camera too. Nested groups intersect. A hidden group has no
 * scene entries, click targets or accessibility actions. Leaving the range removes its
 * overlays and cancels their requests. Work started outside the block is unaffected.
 * Use [rememberZoomVisibility] to conditionally prepare a layer before composing the map.
 *
 * @param P Coordinate type of the map.
 * @param minZoom Inclusive lower bound, unbounded by default.
 * @param maxZoom Exclusive upper bound, unbounded by default.
 * @param content Map objects to declare when visible. IDs must be unique in the visible scene.
 */
fun <P : Any> MapScope<P>.visibleAtZoom(
    minZoom: Double = Double.NEGATIVE_INFINITY,
    maxZoom: Double = Double.POSITIVE_INFINITY,
    content: MapScope<P>.() -> Unit
) {
    val builder = this as? SceneBuilder<P> ?: error("Use visibleAtZoom inside TileMap")
    if (builder.isVisible(ZoomRange(minZoom, maxZoom))) content()
}
