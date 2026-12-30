package example

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import dev.tilemap.PixelPoint
import dev.tilemap.PixelSpace
import dev.tilemap.TileMap
import dev.tilemap.TileMapDefaults
import dev.tilemap.TileMapState
import dev.tilemap.TileSource
import dev.tilemap.rememberImageTileSource

/** A single trusted 1024 × 1024 PNG. Supply immutable bytes and change revision when replacing them. */
@Composable
fun rememberSinglePngFloor(
    png: ByteArray,
    spaceId: String = "floor-single",
    revision: String = "1"
): TileSource<PixelPoint> =
    rememberImageTileSource(spaceId, widthPx = 1024, revision = revision) { png }

/** A 4 × 4 grid stored under floor/0/x/y.png. Each file is 256 × 256. */
@Composable
fun rememberTiledFloor(
    read: suspend (String) -> ByteArray,
    spaceId: String = "floor-grid",
    revision: String = "1"
): TileSource<PixelPoint> =
    remember(read, spaceId, revision) {
        val space = PixelSpace(spaceId, 1024, 1024, levels = 1)
        TileSource(space.id, space, revision) { tile ->
            read("floor/${tile.z}/${tile.x}/${tile.y}.png")
        }
    }

/** Keep automatic image fitting. Allow an extra overview step for tiled floors. */
@Composable
fun FloorMap(
    source: TileSource<PixelPoint>,
    modifier: Modifier = Modifier,
    state: TileMapState<PixelPoint>? = null,
    singleImage: Boolean = false
) {
    TileMap(
        tileSource = source,
        modifier = modifier,
        state = state,
        behavior = if (singleImage) TileMapDefaults.behavior else TileMapDefaults.behavior.copy(minDisplayZoom = -1.0)
    )
}
