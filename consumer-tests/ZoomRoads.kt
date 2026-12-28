package study.zoom

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import dev.tilemap.*
import dev.tilemap.roads.*

/** Application data from a single collection. Zoom thresholds belong to the application. */
data class Street(
    val id: String,
    val path: List<GeoPoint>,
    val minZoom: Double,
    val color: Color,
    val priority: Float
)

/**
 * One ordered road collection and an optional transparent raster. Use a few shared thresholds, for example 0, 12 and 15.
 * The optional overlay is a separate transparent raster. It may be missing entirely.
 */
@Composable
fun ZoomRoads(
    base: TileSource<GeoPoint>,
    state: TileMapState<GeoPoint>,
    streets: List<Street>,
    overlay: TileSource<GeoPoint>? = null,
    onStreet: (Street) -> Unit
) {
    val layer = rememberRoads(
        state, streets, Street::id, Street::path,
        visibleAt = { ZoomRange(minZoom = it.minZoom) }
    )
    TileMap(base, state = state) {
        visibleAtZoom(minZoom = 15.0) {
            if (overlay != null) tileOverlay("details", overlay)
        }
        roads(layer, color = { it.color }, zIndex = { it.priority }) { street, _ ->
            onStreet(street)
        }
    }
}
