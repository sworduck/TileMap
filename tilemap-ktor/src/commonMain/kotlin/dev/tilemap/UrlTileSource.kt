package dev.tilemap

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import dev.tilemap.internal.http.*
import io.ktor.client.HttpClient
import kotlin.uuid.Uuid

/**
 * Limits apply to one remembered source. The timeout covers one attempt, including its headers.
 *
 * @property timeoutMillis Positive time budget in milliseconds for one attempt.
 * @property maxResponseBytes Maximum number of encoded bytes accepted per tile.
 * @property maxConcurrentRequests Positive limit on simultaneous requests for this source.
 * @property maxRetries Additional attempts allowed after a retryable failure, including a connection
 *     closed by the server while idle. Defaults to one. Zero leaves recovery to the caller.
 *     HTTP 429 is never retried automatically.
 */
data class TileHttpOptions(
    val timeoutMillis: Long = 8_000,
    val maxResponseBytes: Int = 4 * 1024 * 1024,
    val maxConcurrentRequests: Int = 4,
    val maxRetries: Int = 1
) {
    init {
        require(timeoutMillis > 0) { "timeoutMillis must be positive" }
        require(maxResponseBytes > 0) { "maxResponseBytes must be positive" }
        require(maxConcurrentRequests > 0) { "maxConcurrentRequests must be positive" }
        require(maxRetries >= 0) { "maxRetries must not be negative" }
    }
}

/**
 * Displays a Web Mercator map from an HTTPS XYZ template.
 *
 * For source levels, tile size or request headers, create [rememberUrlTileSource] before the map
 * and pass it as `tileSource` to [TileMap]. The URL shortcut uses 256 px tiles at levels 0..18
 * and has no disk cache by default. For account or permission changes, wrap the whole screen,
 * state and overlays in `key(accessEpoch)`.
 *
 * @param url HTTPS XYZ template with a fixed host and `{z}`, `{x}`, `{y}` placeholders. Uses Web
 *     Mercator, zoom 0..18 and 256 px tiles.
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
 *     coalesced. Use [TileMapState.tileError] for persistent UI and [TileMapState.retryFailedTiles]
 *     once [TileMapState.loadState] reports visible failures.
 * @param content Scene declarations in [MapScope]. Prepare sources and [rememberMarkerClusters]
 *     before this block. Use [MapScope.markers], [clusteredMarkers] and [tileOverlay] here.
 *     Only icon slots accept composable UI. Use a surrounding Box for fixed controls.
 */
@Composable
fun TileMap(
    url: String,
    modifier: Modifier = Modifier,
    state: TileMapState<GeoPoint>? = null,
    contentPadding: PaddingValues = TileMapDefaults.settings.contentPadding,
    style: TileMapStyle = TileMapDefaults.style,
    behavior: TileMapBehavior = TileMapDefaults.behavior,
    onMapClick: ((GeoPoint) -> Unit)? = null,
    onViewportIdle: ((MapViewport<GeoPoint>) -> Unit)? = null,
    onTileError: ((TileError) -> Unit)? = null,
    content: MapScope<GeoPoint>.() -> Unit = {}
) = TileMap(
    url = url, loading = TileMapDefaults.settings.loading, diskCache = null,
    modifier = modifier, state = state, contentPadding = contentPadding,
    style = style, behavior = behavior, onMapClick = onMapClick,
    onViewportIdle = onViewportIdle, onTileError = onTileError, content = content
)

/**
 * Displays an HTTPS XYZ map with an explicit loading order and concurrency limit.
 *
 * For source levels, tile size or request headers, create [rememberUrlTileSource] before the map
 * and pass it as `tileSource` to [TileMap]. The URL shortcut uses 256 px tiles at levels 0..18
 * and has no disk cache by default. For account or permission changes, wrap the whole screen,
 * state and overlays in `key(accessEpoch)`.
 *
 * @param url HTTPS XYZ template with a fixed host and `{z}`, `{x}`, `{y}` placeholders. Uses Web
 *     Mercator, zoom 0..18 and 256 px tiles.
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
 *     coalesced. Use [TileMapState.tileError] for persistent UI and [TileMapState.retryFailedTiles]
 *     once [TileMapState.loadState] reports visible failures.
 * @param content Scene declarations in [MapScope]. Prepare sources and [rememberMarkerClusters]
 *     before this block. Use [MapScope.markers], [clusteredMarkers] and [tileOverlay] here.
 *     Only icon slots accept composable UI. Use a surrounding Box for fixed controls.
 */
@Composable
fun TileMap(
    url: String,
    loading: TileLoading,
    modifier: Modifier = Modifier,
    state: TileMapState<GeoPoint>? = null,
    contentPadding: PaddingValues = TileMapDefaults.settings.contentPadding,
    style: TileMapStyle = TileMapDefaults.style,
    behavior: TileMapBehavior = TileMapDefaults.behavior,
    onMapClick: ((GeoPoint) -> Unit)? = null,
    onViewportIdle: ((MapViewport<GeoPoint>) -> Unit)? = null,
    onTileError: ((TileError) -> Unit)? = null,
    content: MapScope<GeoPoint>.() -> Unit = {}
) = TileMap(
    url = url, loading = loading, diskCache = null,
    modifier = modifier, state = state, contentPadding = contentPadding,
    style = style, behavior = behavior, onMapClick = onMapClick,
    onViewportIdle = onViewportIdle, onTileError = onTileError, content = content
)

/**
 * Displays an HTTPS XYZ map with optional disk caching, placeholders and gesture controls.
 *
 * For source levels, tile size or request headers, create [rememberUrlTileSource] before the map
 * and pass it as `tileSource` to [TileMap]. The URL shortcut uses 256 px tiles at levels 0..18
 * and has no disk cache by default. For account or permission changes, wrap the whole screen,
 * state and overlays in `key(accessEpoch)`.
 *
 * @param url HTTPS XYZ template with a fixed host and `{z}`, `{x}`, `{y}` placeholders. Uses Web
 *     Mercator, zoom 0..18 and 256 px tiles.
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
 *     coalesced. Use [TileMapState.tileError] for persistent UI and [TileMapState.retryFailedTiles]
 *     once [TileMapState.loadState] reports visible failures.
 * @param loading Controls how many tiles load in parallel and which visible tiles are queued first.
 *     Defaults to four workers, center first. Changing this setting recreates the engine.
 * @param diskCache Optional HTTP cache for public URLs in app-private storage. The cache persists URLs
 *     including query strings. Leave it `null` to disable disk caching.
 * @param placeholders Optional painters for pending, missing and failed tiles. With `null`, no
 *     placeholder is drawn.
 * @param gestureMode Controls how the map shares touch input with a scrolling parent. Defaults to
 *     [TileGestureMode.Standard].
 * @param onMapLongClick Receives the map coordinate of a long press inside the map.
 * @param onGestureStart Called when a user starts a map navigation gesture. Use it to pause automatic
 *     camera following.
 * @param content Scene declarations in [MapScope]. Prepare sources and [rememberMarkerClusters]
 *     before this block. Use [MapScope.markers], [clusteredMarkers] and [tileOverlay] here.
 *     Only icon slots accept composable UI. Use a surrounding Box for fixed controls.
 */
@Composable
fun TileMap(
    url: String,
    modifier: Modifier = Modifier,
    state: TileMapState<GeoPoint>? = null,
    contentPadding: PaddingValues = TileMapDefaults.settings.contentPadding,
    style: TileMapStyle = TileMapDefaults.style,
    behavior: TileMapBehavior = TileMapDefaults.behavior,
    onMapClick: ((GeoPoint) -> Unit)? = null,
    onViewportIdle: ((MapViewport<GeoPoint>) -> Unit)? = null,
    onTileError: ((TileError) -> Unit)? = null,
    loading: TileLoading = TileMapDefaults.settings.loading,
    diskCache: TileDiskCache? = null,
    placeholders: TilePlaceholders? = TileMapDefaults.settings.placeholders,
    gestureMode: TileGestureMode = TileMapDefaults.gestureMode,
    onMapLongClick: ((GeoPoint) -> Unit)? = null,
    onGestureStart: (() -> Unit)? = null,
    content: MapScope<GeoPoint>.() -> Unit = {}
) = TileMap(
    tileSource = if (diskCache == null)
        rememberUrlTileSource(url, http = TileHttpOptions(maxConcurrentRequests = loading.parallelism))
    else
        rememberUrlTileSource(url, diskCache, http = TileHttpOptions(maxConcurrentRequests = loading.parallelism)),
    placeholders = placeholders, gestureMode = gestureMode,
    onMapLongClick = onMapLongClick, onGestureStart = onGestureStart,
    loading = loading, modifier = modifier, state = state, contentPadding = contentPadding,
    style = style, behavior = behavior, onMapClick = onMapClick,
    onViewportIdle = onViewportIdle, onTileError = onTileError, content = content
)

/**
 * Use this before accepting user input. It checks syntax only and never connects.
 *
 * @param template HTTPS tile template containing the XYZ placeholders.
 */
fun isValidTileUrlTemplate(template: String): Boolean = matchesTemplate(template)

internal val LocalTileClientFactory = staticCompositionLocalOf<() -> HttpClient> { ::platformClient }

/**
 * Creates a source without a disk cache. For public tiles with disk caching use the overload
 * that takes [TileDiskCache]. Prepare the source before [TileMap] and pass it as `tileSource`
 * or use [tileOverlay] inside the scene. Keep the source in its owning composition.
 * Wrap the entire screen in `key(accessEpoch)` when permissions change.
 *
 * @param template HTTPS XYZ template with a fixed host and `{z}`, `{x}`, `{y}` placeholders.
 * @param zoomRange Inclusive range of absolute XYZ levels served by the provider.
 * @param tileSize Expected tile edge length in physical pixels.
 * @param revision Dataset version. Change it when the tile contents change.
 * @param http Per-source request limits, deadline and retry policy.
 * @param headers Supplies request headers per tile. Calls may run concurrently. Keep credentials
 *     in headers and recreate the screen when the user's access changes.
 */
@OptIn(kotlin.uuid.ExperimentalUuidApi::class)
@Composable
fun rememberUrlTileSource(
    template: String,
    zoomRange: IntRange = 0..18,
    tileSize: Int = 256,
    revision: String = "1",
    http: TileHttpOptions = TileHttpOptions(),
    headers: suspend (TileId) -> Map<String, String> = { emptyMap() }
): TileSource<GeoPoint> {
    return urlSource(template,zoomRange,tileSize,revision,http,LocalTileClientFactory.current,headers)
}

@OptIn(kotlin.uuid.ExperimentalUuidApi::class)
@Composable
internal fun urlSource(
    template: String, zoomRange: IntRange, tileSize: Int, revision: String, http: TileHttpOptions,
    factory: () -> HttpClient, headers: suspend (TileId) -> Map<String, String>
): TileSource<GeoPoint> {
    val owner = remember(template, factory) { RemoteTiles(template, http, headers, factory) }
    val id = remember(owner) { "xyz-" + Uuid.random() }
    val source = remember(owner, zoomRange, tileSize, revision) {
        xyzTileSource(id, zoomRange, tileSize, revision) { owner.load(it, tileSize) }
    }
    DisposableEffect(owner) {
        owner.attach()
        onDispose { owner.close() }
    }
    SideEffect { owner.configure(http, headers) }
    return source
}
