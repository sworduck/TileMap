package dev.tilemap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.Modifier
import dev.tilemap.internal.mapcompose.MapHost
import dev.tilemap.internal.scene.buildScene
import dev.tilemap.internal.scene.SceneMemory
import dev.tilemap.internal.scene.SceneLayers
import dev.tilemap.internal.scene.ProjectionCache
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import dev.tilemap.internal.LocalMapMetrics
import kotlin.time.TimeSource

/**
 * Displays a finite tile pyramid and its overlays.
 *
 * When a layer changes, previous tiles may remain visible while the new layer loads. For account or
 * permission changes, wrap the whole screen, state and overlays in `key(accessEpoch)`.
 *
 * @param P Coordinate type used by the source, camera and map objects.
 * @param tileSource Supplies the coordinate space, tile grid and image bytes. Change its ID or
 *     revision to replace the layer.
 * @param modifier Applied to the map container. Give the map a bounded width and height.
 * @param state Camera and loading state for this map. Pass a separate [rememberTileMapState] per
 *     visible map. With `null`, the map remembers its own state and starts with an overview.
 * @param contentPadding Insets used for camera positioning, fitting and viewport bounds. Tiles still
 *     draw behind the insets.
 * @param style Tile appearance and default marker and line styling. Inherits [TileMapTheme] by
 *     default.
 * @param behavior Gesture settings, zoom limits and idle delay. Inherits [TileMapTheme] by default.
 * @param onMapClick Receives the map coordinate of a tap on the map background.
 * @param onViewportIdle Receives the first settled viewport and subsequent changes after
 *     [TileMapBehavior.idleMillis] of stability (300 ms by default). Use its bounds to query visible
 *     items. Tiles may still be loading.
 * @param onTileError Reports failures of the current layer on the UI thread. Repeated errors may be
 *     coalesced. Use [TileMapState.tileError] for persistent UI and [TileMapState.retryFailedTiles] to
 *     retry visible failures once [TileMapState.loadState] reports them.
 * @param content Scene declarations in [MapScope]. Prepare sources and [rememberMarkerClusters]
 *     before this block. Use [MapScope.markers], [clusteredMarkers] and [tileOverlay] here.
 *     Use [visibleAtZoom] for groups with zoom limits, [locationPicker] for fixed point selection or a surrounding Box for custom controls.
 */
@Composable
fun <P : Any> TileMap(
    tileSource: TileSource<P>,
    modifier: Modifier = Modifier,
    state: TileMapState<P>? = null,
    contentPadding: PaddingValues = TileMapDefaults.settings.contentPadding,
    style: TileMapStyle = TileMapDefaults.style,
    behavior: TileMapBehavior = TileMapDefaults.behavior,
    onMapClick: ((P) -> Unit)? = null,
    onViewportIdle: ((MapViewport<P>) -> Unit)? = null,
    onTileError: ((TileError) -> Unit)? = null,
    content: MapScope<P>.() -> Unit = {}
) = TileMap(tileSource, TileMapDefaults.settings.loading, modifier, state,
    contentPadding, style, behavior, onMapClick, onViewportIdle, onTileError, content)

/**
 * Displays a tile source with an explicit loading order and concurrency limit.
 *
 * When a layer changes, previous tiles may remain visible while the new layer loads. For account or
 * permission changes, wrap the whole screen, state and overlays in `key(accessEpoch)`.
 *
 * @param P Coordinate type used by the source, camera and map objects.
 * @param tileSource Supplies the coordinate space, tile grid and image bytes. Change its ID or
 *     revision to replace the layer.
 * @param loading Controls how many tiles load in parallel and which visible tiles are queued first.
 *     Defaults to four workers, center first. Changing this setting recreates the engine.
 * @param modifier Applied to the map container. Give the map a bounded width and height.
 * @param state Camera and loading state for this map. Pass a separate [rememberTileMapState] per
 *     visible map. With `null`, the map remembers its own state and starts with an overview.
 * @param contentPadding Insets used for camera positioning, fitting and viewport bounds. Tiles still
 *     draw behind the insets.
 * @param style Tile appearance and default marker and line styling. Inherits [TileMapTheme] by
 *     default.
 * @param behavior Gesture settings, zoom limits and idle delay. Inherits [TileMapTheme] by default.
 * @param onMapClick Receives the map coordinate of a tap on the map background.
 * @param onViewportIdle Receives the first settled viewport and subsequent changes after
 *     [TileMapBehavior.idleMillis] of stability (300 ms by default). Use its bounds to query visible
 *     items. Tiles may still be loading.
 * @param onTileError Reports failures of the current layer on the UI thread. Repeated errors may be
 *     coalesced. Use [TileMapState.tileError] for persistent UI and [TileMapState.retryFailedTiles] to
 *     retry visible failures once [TileMapState.loadState] reports them.
 * @param content Scene declarations in [MapScope]. Prepare sources and [rememberMarkerClusters]
 *     before this block. Use [MapScope.markers], [clusteredMarkers] and [tileOverlay] here.
 *     Use [visibleAtZoom] for groups with zoom limits, [locationPicker] for fixed point selection or a surrounding Box for custom controls.
 */
@Composable
fun <P : Any> TileMap(
    tileSource: TileSource<P>,
    loading: TileLoading,
    modifier: Modifier = Modifier,
    state: TileMapState<P>? = null,
    contentPadding: PaddingValues = TileMapDefaults.settings.contentPadding,
    style: TileMapStyle = TileMapDefaults.style,
    behavior: TileMapBehavior = TileMapDefaults.behavior,
    onMapClick: ((P) -> Unit)? = null,
    onViewportIdle: ((MapViewport<P>) -> Unit)? = null,
    onTileError: ((TileError) -> Unit)? = null,
    content: MapScope<P>.() -> Unit = {}
) = TileMap(tileSource, modifier, state, contentPadding, style, behavior, onMapClick, onViewportIdle,
    onTileError, loading, content = content)

/**
 * Displays a tile source with configurable gestures, placeholders and loading.
 *
 * When a layer changes, previous tiles may remain visible while the new layer loads. For account or
 * permission changes, wrap the whole screen, state and overlays in `key(accessEpoch)`.
 *
 * @param P Coordinate type used by the source, camera and map objects.
 * @param tileSource Supplies the coordinate space, tile grid and image bytes. Change its ID or
 *     revision to replace the layer.
 * @param modifier Applied to the map container. Give the map a bounded width and height.
 * @param state Camera and loading state for this map. Pass a separate [rememberTileMapState] per
 *     visible map. With `null`, the map remembers its own state and starts with an overview.
 * @param contentPadding Insets used for camera positioning, fitting and viewport bounds. Tiles still
 *     draw behind the insets.
 * @param style Tile appearance and default marker and line styling. Inherits [TileMapTheme] by
 *     default.
 * @param behavior Gesture settings, zoom limits and idle delay. Inherits [TileMapTheme] by default.
 * @param onMapClick Receives the map coordinate of a tap on the map background.
 * @param onViewportIdle Receives the first settled viewport and subsequent changes after
 *     [TileMapBehavior.idleMillis] of stability (300 ms by default). Use its bounds to query visible
 *     items. Tiles may still be loading.
 * @param onTileError Reports failures of the current layer on the UI thread. Repeated errors may be
 *     coalesced. Use [TileMapState.tileError] for persistent UI and [TileMapState.retryFailedTiles] to
 *     retry visible failures once [TileMapState.loadState] reports them.
 * @param loading Controls how many tiles load in parallel and which visible tiles are queued first.
 *     Defaults to four workers, center first. Changing this setting recreates the engine.
 * @param placeholders Optional painters for pending, missing and failed tiles. With `null`, no
 *     placeholder is drawn.
 * @param gestureMode Controls how the map shares touch input with a scrolling parent. Defaults to
 *     [TileGestureMode.Standard].
 * @param onMapLongClick Receives the map coordinate of a long press inside the map.
 * @param onGestureStart Called when a user starts a map navigation gesture. Use it to pause automatic
 *     camera following.
 * @param content Scene declarations in [MapScope]. Prepare sources and [rememberMarkerClusters]
 *     before this block. Use [MapScope.markers], [clusteredMarkers] and [tileOverlay] here.
 *     Use [visibleAtZoom] for groups with zoom limits, [locationPicker] for fixed point selection or a surrounding Box for custom controls.
 */
@Composable
fun <P : Any> TileMap(
    tileSource: TileSource<P>,
    modifier: Modifier = Modifier,
    state: TileMapState<P>? = null,
    contentPadding: PaddingValues = TileMapDefaults.settings.contentPadding,
    style: TileMapStyle = TileMapDefaults.style,
    behavior: TileMapBehavior = TileMapDefaults.behavior,
    onMapClick: ((P) -> Unit)? = null,
    onViewportIdle: ((MapViewport<P>) -> Unit)? = null,
    onTileError: ((TileError) -> Unit)? = null,
    loading: TileLoading = TileMapDefaults.settings.loading,
    placeholders: TilePlaceholders? = TileMapDefaults.settings.placeholders,
    gestureMode: TileGestureMode = TileMapDefaults.gestureMode,
    onMapLongClick: ((P) -> Unit)? = null,
    onGestureStart: (() -> Unit)? = null,
    content: MapScope<P>.() -> Unit = {}
) {
    val space = tileSource.space
    val image = space.singleImageSize
    val display = remember(space.grid, behavior.minDisplayZoom, image) {
        DisplayZoom(space.grid, behavior.minDisplayZoom, image != null)
    }
    val camera = state ?: key(space.id) {
        rememberCamera(space.unproject(UnitPoint(0.5, 0.5)), display.min, overview = true)
    }
    val projectionKey = when (space) {
        is PixelSpace, is WebMercatorSpace -> space::class to space.grid
        else -> space
    }
    val memory = remember(projectionKey) { SceneMemory() }
    val cache = ProjectionCache()
    val metrics = LocalMapMetrics.current
    val start = metrics?.let { TimeSource.Monotonic.markNow() }
    val layers = SceneLayers(camera, LocalMapStrings.current)
    val scene = buildScene(space, style, memory.committed, cache, layers, content)
    val elapsed = start?.elapsedNow()?.inWholeNanoseconds ?: 0L
    SideEffect {
        memory.committed = cache
        if (metrics != null) metrics.dslNs += elapsed
    }
    MapHost(tileSource, loading, modifier, camera, display, contentPadding, style, behavior, onMapClick, onViewportIdle, onTileError, scene,
        placeholders, gestureMode, onMapLongClick, onGestureStart, layers.rasters.sortedBy { it.zIndex }, layers.batch, layers.shapes, layers.picker, layers.drawings)
}
