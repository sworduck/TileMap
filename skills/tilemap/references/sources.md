# Raster sources and recovery

## Select the source

- For standard OpenStreetMap use `OsmMap()`. It provides an app-specific identity, HTTP disk cache and credit. Keep the credit visible. Give a generic launcher an identifying `userAgent`. Respect the [OSM tile policy](https://operations.osmfoundation.org/policies/tiles/). Use interactive requests only. Choose an authorized offline dataset for bulk, prefetch or performance testing. Previews in inspection mode can intentionally return empty OSM tiles.
- With `rememberOsmTileSource()` and `TileMap`, provide credit and the license link yourself. Overriding `OsmMap(tileSource = …)` bypasses its network settings and keeps the default credit. Set credit for the actual provider.
- For public HTTPS XYZ, `TileMap(url = template)` has no disk cache by default. Templates use a fixed host and `{z}`, `{x}`, `{y}`. `isValidTileUrlTemplate` checks syntax only. For remote configuration allow only approved services. Supply the required provider attribution.
- For public cached tiles use `rememberUrlTileSource(template, diskCache = cache)` with a dedicated `TileDiskCache` namespace and a non-secret URL. Query parameters can persist. Change `revision` when the dataset changes. Avoid persisting private tiles in a public cache.
- For authenticated requests use the headers overload and an approved fixed origin. Supply credentials at request time. No credential in a template, cache key, log, example or prompt. Keep certificate and hostname checks enabled. Use an access epoch to discard in-memory state when user access changes. The headers overload has no disk cache.

~~~kotlin
// SignedTiles.kt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import dev.tilemap.TileMap
import dev.tilemap.rememberUrlTileSource

@Composable
fun AccountMap(accessEpoch: Long, authorization: suspend () -> String) {
    key(accessEpoch) {
        val source = rememberUrlTileSource(
            template = "https://tiles.example.invalid/{z}/{x}/{y}.png",
            headers = { mapOf("Authorization" to authorization()) }
        )
        TileMap(tileSource = source)
    }
}
~~~

The host above is deliberately unreachable. Replace it only with the app's trusted endpoint. The callback supplies the complete header value and can run concurrently.

## App-supplied bytes and overlays

Use `tilemap` alone for a custom loader. Match the configured zoom range, tile size and coordinate space to the data. Use `xyzTileSource` for Web Mercator. Treat a missing tile as `null`, propagate real errors and cancellation, and bound untrusted input. Keep source identity stable and revision meaningful. A raster overlay needs compatible coordinates and tile grid. Keep its ID distinct and its retry state separate.

~~~kotlin
// Districts.kt
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.tilemap.*

@Composable
fun Districts(
    base: TileSource<GeoPoint>, revision: String,
    read: suspend (TileId) -> ByteArray?
) {
    val camera = rememberTileMapState(base)
    val layer = remember(revision, read) {
        xyzTileSource("districts", zoomRange = 0..18, revision = revision, load = read)
    }
    val status = rememberTileOverlayState()
    Box {
        TileMap(base, state = camera) {
            tileOverlay("districts", layer, opacity = 0.7f, state = status)
        }
        TileErrorBanner(status)
    }
}
~~~

Assumes a compatible XYZ base and stable reader. `camera.loadState` tracks the base. Use `onTileError` to observe failures, which can be coalesced, and `camera.tryRetryFailedTiles { it.retryable }` for an explicit base retry. For a separate retry button, check `camera.isReady && camera.loadState.failed > 0` or `status.isAttached && status.loadState.failed > 0`. The last `tileError` can be dismissed while failures remain. An unfiltered `tryRetryFailedTiles()` includes invalid images. Reserve `tryReloadTiles()` for a full refresh. Avoid retry loops inside callbacks or recompositions. Adjust `TileLoading` and `TileHttpOptions` only within provider limits. A settled viewport need not have finished downloading.
