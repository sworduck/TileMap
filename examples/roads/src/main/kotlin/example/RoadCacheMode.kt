package example

import androidx.compose.ui.unit.dp
import dev.tilemap.roads.RoadPanCache

internal enum class RoadCacheMode(val title: String, val policy: RoadPanCache?) {
    Standard("48 dp", RoadPanCache(minRoads = 2_000)),
    Adaptive("авто 8–48 dp", RoadPanCache(minRoads = 2_000, padding = 48.dp, minPadding = 8.dp)),
    Compact("12 dp", RoadPanCache(minRoads = 2_000, padding = 12.dp)),
    Off("выкл", null)
}
