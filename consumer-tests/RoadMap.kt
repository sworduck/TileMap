import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.*

data class Road(val id: String, val points: List<GeoPoint>, val closed: Boolean)

fun MapScope<GeoPoint>.roads(
    items: List<Road>,
    selectedId: String?,
    select: (Road) -> Unit
) {
    for (road in items) {
        val chosen = road.id == selectedId
        val color = when {
            chosen -> Color(0xFF1554CE)
            road.closed -> Color(0xFFC63829)
            else -> Color(0xFF13745D)
        }
        polyline(
            id = "roads/${road.id}",
            points = road.points,
            color = color,
            width = if (chosen) 7.dp else 4.dp,
            zIndex = if (chosen) 2f else 1f,
            hitTolerance = 10.dp,
            onClick = { select(road) }
        )
    }
}

@Composable
fun RoadMap(items: List<Road>, visible: Boolean, selectedId: String?, select: (Road) -> Unit) {
    OsmMap(center = GeoPoint(55.7550, 37.6230), zoom = 15.0) {
        if (visible) roads(items, selectedId, select)
    }
}
