// Compile the plan examples against the actual theme, map and URL APIs.
package example.tilemap.probe
import dev.tilemap.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import androidx.compose.foundation.layout.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect

data class Place(val name:String, val id:String,val location:GeoPoint)
val place: Place get() = TODO()
val places: List<Place> get() = TODO()
val selectedId:String? get()=null
val url="https://tiles.example.org/{z}/{x}/{y}.png"
val current:GeoPoint get()=TODO()
val trail:List<GeoPoint> get()=TODO()
val route:List<GeoPoint> get()=TODO()
val panelHeight=100.dp
val floorId=1
val state:TileMapState<GeoPoint> get()=TODO()
object repository { suspend fun read(z:Int,x:Int,y:Int):ByteArray?=TODO() }
val files=repository
object model {
    fun load(view:MapViewport<GeoPoint>) {}
    fun select(item:Place) {}
    fun attach(owner: Any) {}
    fun detach(owner: Any) {}
    fun load(owner: Any, view: MapViewport<GeoPoint>) {}
    fun invalidateViewport(owner: Any) {}
}
@Composable fun GateIcon() {}
@Composable fun PlacePin(place:Place) {}
@Composable fun PositionDot() {}
suspend fun auth(): Map<String,String> = TODO()
suspend fun offline(tile: TileId):ByteArray?=null
fun notifyIfCurrent(generation:Long,tile:TileId,kind:TileErrorKind) {}
fun classifyFailure(e:Exception)=TileErrorKind.PROVIDER
fun isCurrent(generation:Long)=true
fun MapScope<GeoPoint>.shop(place: Place) {
    marker("shop-${place.id}", place.location) { PlacePin(place) }
}

@Composable fun example0() {
TileMap(url = url)
}

@Composable fun example1() {
TileMap(url = url) {
    marker(id = place.id, position = place.location)
}
}

@Composable fun example2() {
val state = rememberTileMapState(GeoPoint(55.7512, 37.6184), zoom = 12.0)
TileMap(
    tileSource = rememberUrlTileSource(url, zoomRange = 10..19),
    modifier = Modifier.fillMaxSize(),
    state = state,
    onViewportIdle = model::load
) {
    markers(
        items = places,
        key = { it.id },
        position = { it.location },
        zIndex = { if (it.id == selectedId) 1f else 0f },
        contentDescription = { it.name },
        onClick = model::select
    ) { PlacePin(it) }
}
}

suspend fun example3() {
state.animateTo(place.location, zoom = 16.0)
}

@Composable fun example4() {
val source = xyzTileSource(id = "track-map", zoomRange = 0..17) { tile ->
    repository.read(tile.z, tile.x, tile.y)
}
TileMap(tileSource = source, state = state, modifier = Modifier.fillMaxSize()) {
    marker(id = "me", position = current) { PositionDot() }
    polyline(id = "trail", points = trail, width = 3.dp)
}
}

suspend fun example5() {
// Пример для участка маршрута без пересечения 180°.
fun routeBounds(points: List<GeoPoint>): MapBounds<GeoPoint>? {
    if (points.isEmpty()) return null
    return MapBounds(
        topLeft = GeoPoint(points.maxOf { it.latitude }, points.minOf { it.longitude }),
        bottomRight = GeoPoint(points.minOf { it.latitude }, points.maxOf { it.longitude })
    )
}

// В корутине обработчика кнопки, когда state.isReady
routeBounds(trail)?.let { state.fitBounds(it, padding = 16.dp) }
}

@Composable fun example6() {
val source = TileSource(
    id = "floor-$floorId",
    space = PixelSpace("building-a", widthPx = 8192, heightPx = 4096, levels = 6)
) { t -> files.read(t.z, t.x, t.y) }

val camera = rememberTileMapState(PixelPoint(4096.0, 2048.0), zoom = 2.0)
key(floorId) {
    TileMap(
        tileSource = source,
        state = camera,
        modifier = Modifier.fillMaxSize()
    ) {
        marker(id = "gate", position = PixelPoint(128.0, 3072.0)) { GateIcon() }
    }
}
}

@Composable fun example7() {
TileMap(
    url = url,
    contentPadding = PaddingValues(bottom = panelHeight),
    behavior = TileMapDefaults.behavior.copy(wheelZoomEnabled = false)
) {
    marker(
        id = place.id,
        position = place.location,
        anchor = Offset(0.5f, 0.5f)
    ) { PlacePin(place) }
}
}

@Composable fun example8() {
TileMapTheme(
    style = TileMapDefaults.style.copy(lineColor = Color.Red),
    marker = { PositionDot() }
) {
    TileMap(url = url) {
        marker(place.id, place.location)
        polyline(id = "route", points = route)
    }
}
}

@Composable fun example9() {
val remote = rememberUrlTileSource(
    template = url,
    http = TileHttpOptions(maxRetries = 0),
    headers = { auth() }
)
val source = remote.intercept { tile, next ->
    offline(tile) ?: next(tile)
}
TileMap(tileSource = source)
}

@Composable fun example11() {
TileMap(url = url) {
    shop(place)
}
}

@Composable fun example18() {
val owner = remember(state, model, floorId) { Any() }
DisposableEffect(model, owner) {
    model.attach(owner)
    onDispose { model.detach(owner) }
}
LaunchedEffect(state, model, owner) {
    var previous: MapViewport<GeoPoint>? = null
    snapshotFlow { state.viewport to state.isViewportSettled }
        .collect { (viewport, settled) ->
            if (viewport == null || !settled || viewport != previous) {
                model.invalidateViewport(owner)
            }
            previous = viewport
            if (viewport != null && settled) model.load(owner, viewport)
        }
}
}

suspend fun example19(tile:TileId,generation:Long,load:suspend(TileId)->ByteArray?):ByteArray? {
return run {
// Эскиз внешней границы одной загрузки
try {
    val bytes = load(tile)
    currentCoroutineContext().ensureActive()
    bytes?.takeIf { isCurrent(generation) }
} catch (e: CancellationException) {
    currentCoroutineContext().ensureActive()
    if (e is TimeoutCancellationException) {
        notifyIfCurrent(generation, tile, TileErrorKind.TIMEOUT)
    }
    null
} catch (e: Exception) {
    currentCoroutineContext().ensureActive()
    notifyIfCurrent(generation, tile, classifyFailure(e))
    null
}
}
}

@Composable fun staticExample(place: Place) {
    TileMap(
        url = url,
        behavior = TileMapDefaults.behavior.copy(panEnabled = false, zoomEnabled = false)
    ) {
        marker(
            id = place.id,
            position = place.location,
            contentDescription = place.name,
            onClick = { model.select(place) }
        )
    }
}
@Composable fun oneLevel() {
    val plan = TileSource(
        id = "floor",
        space = PixelSpace("building", 1024, 1024, levels = 1)
    ) { t -> files.read(t.z, t.x, t.y) }
    TileMap(
        tileSource = plan,
        behavior = TileMapDefaults.behavior.copy(minDisplayZoom = -1.0)
    )
}
