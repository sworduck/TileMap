package dev.tilemap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
internal actual fun rememberOsmPlatform(): OsmPlatform {
    val context = LocalContext.current
    val app = context.applicationContext ?: context
    return remember(app) {
        OsmPlatform("${app.packageName} (TileMap)") {
            TileDiskCache(app.cacheDir.absolutePath, "osm")
        }
    }
}
