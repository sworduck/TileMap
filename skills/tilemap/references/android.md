# Android adapters

Use a normal Compose application module or an Android source set. Neither adapter requires the other or the network module. Keep the adapters outside shared source sets.

## Offline raster MBTiles

Use `tilemap-mbtiles` and a local readable `File`. When starting with assets or a document URI, copy into an app-owned file off the UI thread with a size limit, and expose it only after a successful copy. Avoid overwriting an archive in use. Reject unsupported vector data. Preserve the dataset's license and required credits. The archive provides an initial camera and its own tile source.

~~~kotlin
// LocalArchive.kt
import androidx.compose.runtime.Composable
import dev.tilemap.*
import java.io.File

@Composable
fun LocalArchive(
    file: File,
    loading: @Composable () -> Unit,
    failure: @Composable (MbTilesError, () -> Unit) -> Unit
) {
    when (val opened = rememberMbTiles(file)) {
        MbTilesState.Loading -> loading()
        is MbTilesState.Failed -> failure(opened.reason, opened.retry)
        is MbTilesState.Ready -> with(opened.archive) {
            TileMap(source, state = rememberTileMapState(initialCenter, initialZoom))
        }
    }
}
~~~

Keep the archive in its owning composition. Distinguish open failures from individual missing or corrupt tiles. Check the first launch offline and replacement with a different archive.

## My location

A host that already has positions can pass `UserLocation?` to `userLocation` using core only. For Android system updates add `tilemap-location`. The app declares the requested foreground permission and owns the runtime request. An interactive base map alone needs no location permission.

- For approximate access, add `<uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />` under `manifest` in the app, before `application`. Launch `ActivityResultContracts.RequestPermission()` from an explicit UI action and enable collection only with consent. For precise access request both coarse and fine together, handle approximate-only access, and follow [Android runtime permission guidance](https://developer.android.com/develop/sensors-and-location/location/permissions/runtime).
- Expose retry or settings when appropriate. If denied, leave the map usable without a dot. Keep this flow foreground-only. The adapter rechecks on resume and clears its current fix on pause or disable.
- Separate the dot from camera follow. Center after an explicit action using `camera.animateTo(fix.position, 12.0)` in a coroutine when ready. Moving a network map can disclose the area to the tile provider. Consider `saveCamera = false` for sensitive views.

~~~kotlin
// Position.kt
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.tilemap.*
import dev.tilemap.location.*

@Composable
fun PositionMap(
    source: TileSource<GeoPoint>,
    enabled: Boolean,
    controls: @Composable (LocationStatus, UserLocation?) -> Unit
) {
    val reading = rememberAndroidLocation(enabled = enabled)
    val camera = rememberTileMapState(source, saveCamera = false)
    Column {
        TileMap(source, state = camera, modifier = Modifier.fillMaxWidth().weight(1f)) {
            userLocation(reading.location)
        }
        controls(reading.status, reading.location)
    }
}
~~~

`controls` belongs to the app. Show different feedback for `PermissionRequired`, `Disabled`, `Unavailable`, `Stale` and a pending fix. Approximate updates can arrive less frequently than the default 30-second age limit. For overview use an explicit `AndroidLocationOptions(maxAgeMillis = …)` suited to the feature and show the age. Never silently present a stale fix as fresh.
