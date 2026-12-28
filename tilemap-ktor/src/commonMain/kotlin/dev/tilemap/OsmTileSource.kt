package dev.tilemap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalInspectionMode
import dev.tilemap.internal.http.diskClient

internal const val OSM_TEMPLATE = "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
internal val OSM_LEVELS = 0..19

internal class OsmPlatform(val userAgent: String, val cache: () -> TileDiskCache)

@Composable
internal expect fun rememberOsmPlatform(): OsmPlatform

/**
 * Remembers a public XYZ source with an application User-Agent and a shared on-disk HTTP cache.
 * Use [OsmMap] for built-in attribution. When using this source with [TileMap], display the
 * provider's credit yourself. Follow the [OSM tile policy](https://operations.osmfoundation.org/policies/tiles/).
 * Public OSM tiles are for interactive use. Never put credentials in a cached URL.
 *
 * @param template HTTPS URL with `{z}`, `{x}` and `{y}`. Defaults to the standard OSM tile server.
 * @param userAgent Stable, printable ASCII application identity. Defaults to the Android package
 *     or desktop launcher name. Override it for generic launchers or to add contact details.
 * @param diskCache Custom HTTP cache. Null selects a 64 MiB application cache in the osm namespace.
 * @param zoomRange Inclusive range of XYZ levels, 0..19 by default.
 * @param tileSize Edge length in physical pixels, 256 by default.
 * @param revision Dataset version used to isolate cache entries and replace the current layer.
 * @param http Per-source request, response size, timeout and retry limits.
 */
@Composable
fun rememberOsmTileSource(
    template: String = OSM_TEMPLATE,
    userAgent: String? = null,
    diskCache: TileDiskCache? = null,
    zoomRange: IntRange = OSM_LEVELS,
    tileSize: Int = 256,
    revision: String = "1",
    http: TileHttpOptions = TileHttpOptions()
): TileSource<GeoPoint> {
    if (LocalInspectionMode.current) {
        return remember(zoomRange, tileSize, revision) {
            xyzTileSource("osm-preview", zoomRange, tileSize, revision) { null }
        }
    }
    val platform = rememberOsmPlatform()
    val agent = userAgent ?: platform.userAgent
    require(agent.isNotBlank() && agent.all { it in ' '..'~' }) {
        "Use a non-empty, printable ASCII User-Agent identifying your application"
    }
    // Opening the cache and resolving the Android cache directory happen in the loader on IO.
    val factory = remember(platform, diskCache, revision) {
        { diskClient(diskCache ?: platform.cache(), revision) }
    }
    val headers = remember(agent) { mapOf("User-Agent" to agent) }
    return urlSource(template, zoomRange, tileSize, revision, http, factory) { headers }
}
