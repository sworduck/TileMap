package audit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.editor.*
import dev.tilemap.roads.*

private data class Segment(val id: String, val path: List<GeoPoint>)
private val route = listOf(GeoPoint(-12.0, -40.0), GeoPoint(10.0, 0.0), GeoPoint(-10.0, 40.0))
private val streets = listOf(Segment("road/open", route.map { it.copy(latitude = it.latitude + 27) }))
private val stations = listOf(GeoPoint(20.0, -33.0), GeoPoint(20.01, -33.01))

/** Keep the shared document above the loading branch so Android only supplies the current source. */
@Composable
fun Screen(source: TileSource<GeoPoint>?, toggle: () -> Unit) {
    val document = rememberLineEditor("route", route, remember { WebMercatorSpace(0..2) })
    if (source == null) return
    val camera = rememberTileMapState(GeoPoint(0.0, 0.0), 2.0)
    val editor = key(source.id, source.revision, source.space.grid) {
        rememberLineEditing(document, camera)
    }
    var feedback by remember { mutableStateOf("Ready") }
    val roads = rememberRoads(camera, streets, Segment::id, Segment::path,
        grouping = RoadGrouping(), panCache = RoadPanCache())
    val clusters = rememberMarkerClusters(camera, stations, key = { it.toString() }, position = { it },
        onItemClick = { feedback = "Stop" })
    val overlay = remember(source) { TileSource("empty", source.space) { null } }
    val status = rememberTileOverlayState()
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        TileMap(source, state = camera, modifier = Modifier.weight(1f),
            loading = TileLoading(parallelism = 2), onTileError = { feedback = it.kind.name }) {
            tileOverlay("zones", overlay, state = status)
            circle("radius", route[1], radiusMeters = 1500000.0, action = MapAction("Service area") { feedback = "Area" })
            roads(roads, color = { Color.Blue }, onClick = { road, _ -> feedback = road.id })
            clusteredMarkers(clusters)
            lineEditor(editor)
        }
        BasicText(feedback + " / " + camera.loadState.phase + " / " + editor.path.vertices.size)
        EditorToolbar(editor) { feedback = "Accepted" }
        Row {
            EditorButton("Switch", run = toggle)
            EditorButton("Retry", camera.isReady && camera.loadState.failed > 0) { camera.tryRetryFailedTiles() }
            EditorButton("Reload", status.isAttached) { status.tryReloadTiles() }
        }
    }
}

/** Compile the quick entry points and the more configurable path without contacting a service. */
@Composable
fun AdditionalScenarios(points: List<GeoPoint>, cache: TileDiskCache) {
    if (points.size < 3) return
    val source = rememberOsmTileSource()
    val labels = remember { object : MapStrings() {
        override fun marker(number: Int) = "Stop $number"
        override val zoomIn get() = "Increase zoom"
    } }
    TileMapTheme(settings = TileMapSettings(
        loading = TileLoading(parallelism = 2), contentPadding = PaddingValues(8.dp),
        gestureMode = TileGestureMode.TwoFinger
    ), strings = labels) {
        TileMap(source) {
            marker("place", points.first(), onClick = {})
            circle("area", points.first(), 25.0, onClick = {})
            polygon("parcel", points, onClick = {})
        }
        OsmMap(gestureMode = TileGestureMode.Standard)
    }
    val state = rememberTileMapState(points.first(), 12.0)
    val endpoint = "https://example.invalid/{z}/{x}/{y}.png"
    val signed = rememberUrlTileSource(endpoint, headers = { mapOf("X-Client" to "test") })
    val disk = rememberUrlTileSource(endpoint, diskCache = cache)
    OsmMap()
    TileMap(url = endpoint) { marker("place", points.first()) }
    TileMap(source, loading = TileLoading()) { polyline("path", points) }
    TileMap(signed, state = state) { locationPicker(onConfirm = {}) }
    PolygonEditorMap(disk, points, layer = { polygonEditor(it, fillPreview = PolygonFillPreview.Dynamic) }) { _, _ -> }
    CompositionLocalProvider(LocalEditorHandleSettings provides EditorHandleSettings(maxVertexHandles = 24)) {
        LineEditorMap(source, points) {}
    }
}

/** Typed overview with an optional overlay and two independent retry actions. */
@Composable
fun <P : Any> LayeredMap(base: TileSource<P>, overlay: TileSource<P>?) {
    val state = rememberTileMapState(base)
    val top = rememberTileOverlayState()
    Box(Modifier.fillMaxSize()) {
        TileMap(base, state = state) {
            if (overlay != null) tileOverlay("traffic", overlay, state = top)
        }
        Column {
            TileErrorBanner(state)
            TileErrorBanner(top)
        }
    }
}

/** A single camera for clusters, location and controls. The screen owns selection. */
@Composable
fun PlaceMap(stops: List<Pair<String, GeoPoint>>, fix: UserLocation?, select: (String) -> Unit) {
    val camera = rememberTileMapState()
    val pins = rememberMarkerClusters(camera, stops, key = { it.first }, position = { it.second },
        contentDescription = { it.first }, onItemClick = { select(it.first) })
    Box(Modifier.fillMaxSize()) {
        OsmMap(state = camera) {
            clusteredMarkers(pins)
            userLocation(fix)
        }
        TileMapControls(camera, status = { TileErrorBanner(camera) })
    }
}

/** Compiles as-is in both a normal Android project and commonMain. */
@Composable
fun PrivateMap(source: TileSource<GeoPoint>) {
    val checked = remember(source) { source.withImageLimits(maxBytes = 1024 * 1024, maxSide = 512) }
    val camera = rememberTileMapState(checked, saveCamera = false)
    TileMap(tileSource = checked, state = camera)
}
