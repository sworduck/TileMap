package consumer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicInteger

// Reserved loopback endpoint. No credentials or external tile traffic in this smoke test.
private const val url = "https://127.0.0.1:1/{z}/{x}/{y}.png"
private data class Place(val id: String, val name: String, val location: GeoPoint)
private val place = Place("cafe", "Cafe", GeoPoint(55.7512, 37.6184))

@Composable
private fun PlacePin(item: Place) {
    Box(Modifier.size(if (item.id == "cafe") 16.dp else 12.dp).background(Color.Red))
}

private fun MapScope<GeoPoint>.shop(item: Place) {
    marker("shop-${item.id}", item.location) { PlacePin(item) }
}

fun main() = runBlocking(Dispatchers.Main) {
    check(isValidTileUrlTemplate(url))
    for (example in listOf("url", "marker", "panel", "theme", "extension")) {
        var composed = false
        show(example, { composed }) {
            when (example) {
                "url" -> TileMap(url = url)
                "marker" -> TileMap(url = url) { marker(place.id, place.location) }
                "panel" -> TileMap(url = url, contentPadding = PaddingValues(bottom = 48.dp),
                    behavior = TileMapDefaults.behavior.copy(wheelZoomEnabled = false)) {
                    marker(place.id, place.location, anchor = Offset(.5f, .5f)) { PlacePin(place) }
                }
                "theme" -> TileMapTheme(style = TileMapDefaults.style.copy(lineColor = Color.Red),
                    marker = { PlacePin(place) }) {
                    TileMap(url = url) {
                        marker(place.id, place.location)
                        polyline("route", listOf(place.location, GeoPoint(0.0, 0.0)))
                    }
                }
                else -> TileMap(url = url) { shop(place) }
            }
            SideEffect { composed = true }
        }
    }
    var idle = false
    var moved = false
    show("search", { idle && moved }) {
        var selectedId by remember { mutableStateOf<String?>(null) }
        val state = rememberTileMapState(place.location, zoom = 12.0)
        TileMap(tileSource = rememberUrlTileSource(url, zoomRange = 10..19),
            state = state, onViewportIdle = { idle = true }) {
            markers(items = listOf(place), key = { it.id }, position = { it.location },
                zIndex = { if (it.id == selectedId) 1f else 0f },
                contentDescription = { it.name }, onClick = { selectedId = it.id }) { PlacePin(it) }
        }
        LaunchedEffect(state.isReady) {
            if (state.isReady) {
                state.animateTo(place.location, zoom = 16.0)
                moved = true
            }
        }
    }
    val hits = AtomicInteger()
    val auth = AtomicInteger()
    show("cache", { hits.get() > 0 }) {
        val remote = rememberUrlTileSource(url, http = TileHttpOptions(maxRetries = 0),
            headers = { auth.incrementAndGet(); emptyMap() })
        val source = remote.intercept { tile, next ->
            val offline: ByteArray? = if (tile.z == 0) png else null
            hits.incrementAndGet()
            offline ?: next(tile)
        }
        TileMap(tileSource = source)
    }
    check(auth.get() == 0)

    // This standalone JVM owns all clients. A timed-out dispatcher can keep an otherwise
    // finished desktop application alive for the entire idle timeout.
    fun liveWorkers() = Thread.getAllStackTraces().keys.filter {
        !it.isDaemon && it.isAlive && it.name.startsWith("OkHttp ")
    }
    check(withTimeoutOrNull(5_000) {
        while (liveWorkers().isNotEmpty()) delay(50)
        true
    } == true) { "HTTP workers still alive after all map windows closed: ${liveWorkers().size}" }
}
