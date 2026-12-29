package dev.tilemap.sources

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.tilemap.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class Base(val title: String, val provider: String) {
    OSM("Карта", "OpenStreetMap"),
    SATELLITE("Спутник", "Esri World Imagery"),
    TERRAIN("Рельеф", "Terrarium · высота, м")
}

// All four datasets use XYZ in Web Mercator. ArcGIS places row before column.
private const val SATELLITE = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
private const val LABELS = "https://services.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/{z}/{y}/{x}"
private const val HEIGHTS = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"

// A shared zoom range keeps the same camera even when switching to terrain at maximum zoom.
private val levels = 0..15
private val options = TileHttpOptions(maxConcurrentRequests = 2)
private const val AGENT = "TileMapSources/1.0 (dev.tilemap.sources; Android)"

@Composable
private fun remote(url: String, name: String): TileSource<GeoPoint> {
    val cache = TileDiskCache(LocalContext.current.cacheDir.absolutePath, name, 32L * 1024 * 1024)
    return rememberUrlTileSource(
        template = url, diskCache = cache, zoomRange = levels, userAgent = AGENT, http = options
    )
}

@Composable
internal fun rememberBase(base: Base): TileSource<GeoPoint> = when (base) {
    Base.OSM -> rememberOsmTileSource(zoomRange = levels, http = options, userAgent = AGENT)
    Base.SATELLITE -> remote(SATELLITE, "esri-imagery")
    Base.TERRAIN -> {
        val raw = remote(HEIGHTS, "terrarium")
        remember(raw) {
            raw.intercept { tile, next ->
                next(tile)?.let { png -> withContext(Dispatchers.Default) { relief(png, tile) } }
            }
        }
    }
}

@Composable
internal fun rememberLabels() = remote(LABELS, "esri-places")
