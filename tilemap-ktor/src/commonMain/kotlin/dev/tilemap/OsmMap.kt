package dev.tilemap

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler

/**
 * Displays a clickable credit for OpenStreetMap contributors.
 *
 * @param modifier Applied to the label. Position it in a visible part of the map.
 * @param text Localized credit for the data provider.
 * @param onClick Opens the OpenStreetMap copyright page by default. Supply a custom action
 *     to present the licensing information inside your app.
 */
@Composable
fun OsmAttribution(
    modifier: Modifier = Modifier,
    text: String = "© OpenStreetMap contributors",
    onClick: (() -> Unit)? = null
) {
    val handler = LocalUriHandler.current
    MapAttribution(text, modifier, onClick ?: {
        try {
            handler.openUri("https://www.openstreetmap.org/copyright")
        } catch (_: IllegalArgumentException) {
            // The device has no application registered for web links.
        }
    })
}

/**
 * Displays OpenStreetMap with an HTTP cache, app identity and visible attribution.
 * [OsmMap] without arguments fits the world. For programmatic movement hoist [state].
 * A supplied [state] owns the camera. Changing [center] or [zoom] after initialization does
 * not move it. Use [TileMapState.animateTo] in a coroutine when [TileMapState.isReady] is true.
 * A supplied [tileSource] owns all tile requests. Changing the source or URL leaves the default
 * OSM credit in place. Set [attribution] to the credit required by the actual provider.
 * The standard server is for interactive use under the
 * [OSM tile policy](https://operations.osmfoundation.org/policies/tiles/).
 *
 * @param modifier Applied to the bounded map and attribution container.
 * @param center Initial geographic center. When only zoom is supplied, defaults to (0, 0).
 * @param zoom Initial display zoom. When only center is supplied, defaults to 12.
 * @param state Hoisted state. When supplied it takes precedence over center and zoom.
 * @param tileSource Optional replacement for the default source. When supplied, the URL, identity,
 *     cache, source levels, tile size, revision and HTTP options below are ignored.
 * @param contentPadding Insets for camera positioning, viewport bounds and the attribution overlay.
 * @param style Appearance of tiles and default overlays. Inherits [TileMapTheme].
 * @param behavior Gesture settings, display zoom limits and idle delay. Inherits [TileMapTheme].
 * @param loading Tile queue priority and concurrency. Changing this setting recreates the engine.
 * @param placeholders Painters for pending, absent and failed tiles.
 * @param gestureMode How the map cooperates with a scrolling parent.
 * @param onMapClick Receives the coordinates of a tap on the map background.
 * @param onMapLongClick Receives the coordinates of a long press inside the map.
 * @param onGestureStart Called when the user starts a navigation gesture.
 * @param onViewportIdle Receives the initial and subsequent settled viewports after
 *     [TileMapBehavior.idleMillis] of stability. Tile loading can still be in progress.
 * @param onTileError Receives tile failures on the UI thread. Events may be coalesced.
 *     Use [TileMapState.loadState] to enable [TileMapState.retryFailedTiles] for visible errors.
 * @param url Public HTTPS XYZ template. The HTTP cache persists URLs, including their query strings.
 * @param userAgent Stable application identity. Null uses the Android package or desktop launcher.
 * @param diskCache Null selects the automatic 64 MiB application cache for the built-in source.
 *     The `TileMap(url = ...)` shortcut has no disk cache by default.
 * @param zoomRange Inclusive levels offered by the tile server.
 * @param tileSize Tile edge length in physical pixels.
 * @param revision Dataset version for layer replacement and cache isolation.
 * @param http Network limits and retries. Concurrency defaults to [TileLoading.parallelism].
 * @param attribution Credit overlay within the padded area. Preserve a visible credit and license
 *     link when replacing the default or providing attribution outside the map.
 * @param content Scene declarations with stable IDs in [MapScope]. Prepare [rememberMarkerClusters]
 *     and sources before this block. Use [MapScope.markers], [clusteredMarkers] or [tileOverlay]
 *     inside. Use [dev.tilemap.locationPicker] for a fixed reticle, or a Box for other controls.
 */
@Composable
fun OsmMap(
    modifier: Modifier = Modifier,
    center: GeoPoint? = null,
    zoom: Double? = null,
    state: TileMapState<GeoPoint>? = null,
    tileSource: TileSource<GeoPoint>? = null,
    contentPadding: PaddingValues = TileMapDefaults.settings.contentPadding,
    style: TileMapStyle = TileMapDefaults.style,
    behavior: TileMapBehavior = TileMapDefaults.behavior,
    loading: TileLoading = TileMapDefaults.settings.loading,
    placeholders: TilePlaceholders? = TileMapDefaults.settings.placeholders,
    gestureMode: TileGestureMode = TileMapDefaults.gestureMode,
    onMapClick: ((GeoPoint) -> Unit)? = null,
    onMapLongClick: ((GeoPoint) -> Unit)? = null,
    onGestureStart: (() -> Unit)? = null,
    onViewportIdle: ((MapViewport<GeoPoint>) -> Unit)? = null,
    onTileError: ((TileError) -> Unit)? = null,
    url: String = OSM_TEMPLATE,
    userAgent: String? = null,
    diskCache: TileDiskCache? = null,
    zoomRange: IntRange = OSM_LEVELS,
    tileSize: Int = 256,
    revision: String = "1",
    http: TileHttpOptions = TileHttpOptions(maxConcurrentRequests = loading.parallelism),
    attribution: @Composable BoxScope.() -> Unit = { OsmAttribution(Modifier.align(Alignment.BottomEnd).safeDrawingPadding()) },
    content: MapScope<GeoPoint>.() -> Unit = {}
) {
    val source = tileSource ?: rememberOsmTileSource(
        template = url, userAgent = userAgent, diskCache = diskCache, zoomRange = zoomRange,
        tileSize = tileSize, revision = revision, http = http
    )
    val camera = state ?: if (center != null || zoom != null) {
        rememberTileMapState(center ?: GeoPoint(0.0, 0.0), zoom ?: 12.0)
    } else null

    Box(modifier.fillMaxSize()) {
        TileMap(
            tileSource = source, state = camera, contentPadding = contentPadding,
            style = style, behavior = behavior, loading = loading, placeholders = placeholders,
            gestureMode = gestureMode, onMapClick = onMapClick, onMapLongClick = onMapLongClick,
            onGestureStart = onGestureStart, onViewportIdle = onViewportIdle,
            onTileError = onTileError, content = content
        )
        Box(Modifier.matchParentSize().padding(contentPadding), content = attribution)
    }
}
