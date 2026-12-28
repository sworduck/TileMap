package example

import androidx.compose.runtime.Composable
import dev.tilemap.MbTilesError
import dev.tilemap.MbTilesState
import dev.tilemap.TileMap
import dev.tilemap.rememberMbTiles
import dev.tilemap.rememberTileMapState
import java.io.File

@Composable
fun OfflineMap(
    file: File,
    loading: @Composable () -> Unit,
    error: @Composable (MbTilesError, retry: () -> Unit) -> Unit
) {
    when (val map = rememberMbTiles(file)) {
        MbTilesState.Loading -> loading()
        is MbTilesState.Failed -> error(map.reason, map.retry)
        is MbTilesState.Ready -> with(map.archive) {
            TileMap(
                tileSource = source,
                state = rememberTileMapState(initialCenter, initialZoom)
            )
        }
    }
}
