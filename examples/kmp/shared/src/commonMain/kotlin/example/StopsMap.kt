package example

import androidx.compose.runtime.Composable
import dev.tilemap.GeoPoint
import dev.tilemap.OsmMap
import dev.tilemap.clusteredMarkers
import dev.tilemap.rememberMarkerClusters
import dev.tilemap.rememberTileMapState

data class Stop(val id: Long, val name: String, val point: GeoPoint)

@Composable
fun StopsMap(stops: List<Stop>, onSelect: (Stop) -> Unit) {
    val state = rememberTileMapState(GeoPoint(55.7512, 37.6184), 12.0)
    val groups = rememberMarkerClusters(
        state = state,
        items = stops,
        key = { "stop:" + it.id },
        position = { it.point },
        contentDescription = { it.name },
        onItemClick = onSelect
    )
    OsmMap(state = state) {
        clusteredMarkers(
            groups,
            clusterDescription = { "Остановок в группе — ${it.items.size}" }
        )
    }
}
