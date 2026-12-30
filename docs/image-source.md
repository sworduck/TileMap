# Single-image plans

Use `rememberImageTileSource` from the core module in TileMap 0.2.0 or later. Try it in the [offline Android example](../examples/floor-plan/README.md) and compare it with a [tile grid](examples.md#floor-plans).

~~~kotlin
package example

import androidx.compose.runtime.Composable
import dev.tilemap.TileMap
import dev.tilemap.rememberImageTileSource

@Composable
fun ImagePlan(readPng: suspend () -> ByteArray?) {
    val plan = rememberImageTileSource("hall", widthPx = 1024, heightPx = 640) {
        readPng()
    }
    TileMap(tileSource = plan)
}
~~~

The same code works in an Android Compose screen and in commonMain. The loader runs on demand. Pass a stable array already in memory or move blocking file I/O to an appropriate dispatcher. For a square plan the height defaults to the width. A 1024 × 640 image keeps its aspect ratio, with the center at PixelPoint(512.0, 320.0).

- Supply the encoded pixel dimensions. Android drawable density conversion can change dimensions. Assets or raw resources preserve the original bytes.
- Use a stable id and change revision when replacing the file. Distinct spaceId values keep unrelated floors separate. Recomposition updates the callback for future reads. It does not reload displayed bytes by itself.
- The only valid address is 0/0/0. Changing decode resolution or retrying can request it more than once. Returning null means missing. Mismatched dimensions, truncated PNG chunks and PNG checksum errors surface as INVALID_IMAGE. After replacing a broken file, call `state.retryFailedTiles { it.kind == TileErrorKind.INVALID_IMAGE }`. Other formats use the platform decoder. Limit the read itself, too. The encoded size limit defaults to 4 MiB and maxBytes can override it.
- At first open, the camera fits the image down to 1/16 size. For a stricter lower bound set TileMapBehavior(minDisplayZoom = -1.0). The supported range for a single image is −4 through 0. Explicit camera positions and restored state take precedence.
- For inputs above 4096 px per side or 4,194,304 pixels total, prepare a [tile pyramid](examples.md#floor-plans). Padding the last partial tile with transparent pixels remains necessary for ordinary grids.
