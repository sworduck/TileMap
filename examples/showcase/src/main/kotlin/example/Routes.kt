package example

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.roads.*
import kotlinx.coroutines.launch
import kotlin.math.*

// Design pixels of the 1024 x 1024 fictional XYZ world, not real places.
internal fun town(x: Int, y: Int) = GeoPoint(
    Math.toDegrees(atan(sinh(PI * (1 - 2 * y / 1024.0)))), x / 1024.0 * 360 - 180
)

internal val overview = town(520, 485)
internal val route = listOf(town(345, 353), town(392, 392), town(392, 444),
    town(560, 390), town(560, 611), town(700, 611))
private val stops = listOf("Cedar Park" to route.first(), "North Bridge" to route[3],
    "Willow Park" to route.last())
private data class Leg(val id: String, val points: List<GeoPoint>, val destination: Int)
private val legs = listOf(Leg("north", route.take(4), 1), Leg("south", route.drop(3), 2))

@Composable
internal fun rememberTown(): TileSource<GeoPoint> {
    val assets = LocalContext.current.assets
    return remember(assets) {
        xyzTileSource("river-walk", zoomRange = 0..3) { tile ->
            assets.open("city/${tile.z}/${tile.x}/${tile.y}.png").use { it.readBytes() }
        }
    }
}

@Composable
internal fun Panel(caption: String, title: String, actions: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Label(caption, 12, Violet, true)
            Spacer(Modifier.height(4.dp))
            Label(title, 21, Ink, true)
        }
        actions()
    }
}

@Composable
internal fun RouteScreen() {
    val source = rememberTown()
    val camera = rememberTileMapState(overview, 2.35)
    val streets = rememberRoads(camera, legs, key = Leg::id,
        points = Leg::points, width = 5.dp)
    var current by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    fun select(index: Int) {
        current = index
        if (camera.isReady) scope.launch {
            if (index == 0) camera.animateTo(overview, 2.35)
            else camera.animateTo(stops[index].second, 2.9)
        }
    }
    Column {
        TileMap(source, Modifier.weight(1f).fillMaxWidth(), state = camera) {
            polyline("outline", route, Color.White, 9.dp, zIndex = -2f)
            roads(streets, color = { Violet }, onClick = { leg, _ -> select(leg.destination) })
            userLocation(UserLocation(town(480, 418)), contentDescription = "Sample position")
            stops.forEachIndexed { index, (name, point) ->
                val selected = current == index
                marker("stop-$index", point, anchor = Offset(.5f, .5f),
                    contentDescription = name, onClick = { select(index) }) {
                    Box(Modifier.size(if (selected) 42.dp else 33.dp).shadow(4.dp, CircleShape)
                        .background(if (selected) Ink else Violet, CircleShape)
                        .border(3.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                        Label("${index + 1}", 16, Color.White, true)
                    }
                }
            }
        }
        Panel("RIVER WALK   /   ${current + 1} OF 3", stops[current].first) {
            Chip(if (current == 2) "Overview" else "Next stop") { select((current + 1) % 3) }
        }
    }
}
