@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import dev.tilemap.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.io.Buffer
import org.jetbrains.skia.Bitmap
import dev.tilemap.internal.engine.api.*
import dev.tilemap.internal.engine.core.TileStreamProvider
import dev.tilemap.internal.engine.ui.MapUI
import dev.tilemap.internal.engine.ui.layout.Forced
import dev.tilemap.internal.engine.ui.state.MapState

/** Direct engine probes. Production session ownership and error handling belong to PR 3. */
class PyramidTest {
    private fun png(path: String) =
        checkNotNull(javaClass.getResourceAsStream(path)).use { it.readBytes() }

    private suspend fun render(
        source: TileSource<*>,
        side: Int,
        zoom: Double,
        center: UnitPoint,
        behavior: TileMapBehavior = TileMapBehavior(),
        painted: (Bitmap) -> Boolean
    ) {
        val grid = source.space.grid
        val bounds = DisplayZoom(grid, behavior.minDisplayZoom)
        val map = MapState(grid.levelCount, grid.widthPx, grid.heightPx, grid.tileSize, 2) {
            minimumScaleMode(Forced(bounds.minScale))
            maxScale(1.0)
            scale(bounds.scaleFor(zoom))
            scroll(center.x, center.y)
        }
        map.disableFadeIn()
        map.addLayer(TileStreamProvider { row, column, level ->
            val tile = grid.tileIdOrNull(row, column, level) ?: return@TileStreamProvider null
            source.load(tile)?.let { bytes -> Buffer().apply { write(bytes) } }
        })
        val scene = ImageComposeScene(side, side, Density(1f), coroutineContext = Dispatchers.Main) {
            MapUI(Modifier.fillMaxSize(), map)
        }
        try {
            withTimeout(8000) {
                while (true) {
                    val ready = scene.render(System.nanoTime()).use { frame ->
                        Bitmap.makeFromImage(frame).use(painted)
                    }
                    if (ready) break
                    delay(16)
                }
            }
            assertEquals(zoom, bounds.zoomFor(map.scale), 1e-9)
        } finally {
            scene.close()
            map.shutdown()
        }
    }

    @Test fun absoluteAddressesAcrossRegionalPyramid() = runBlocking(Dispatchers.Main) {
        val bytes = png("/A/2/3/1.png")
        for (z in 10..19) {
            val seen = ConcurrentHashMap.newKeySet<TileId>()
            val source = xyzTileSource("local", 10..19) { tile -> seen.add(tile); bytes }
            val size = (1 shl z).toDouble()
            render(source, 256, z.toDouble(), UnitPoint(7.5 / size, 3.5 / size)) {
                it.getColor(70, 70) == 0xffcfdce0.toInt()
            }
            assertEquals(setOf(TileId(z, 7, 3)), seen.toSet())
        }
    }

    @Test fun t11ReopenFromSavedZoom() = runBlocking(Dispatchers.Main) {
        val behavior = TileMapBehavior(minDisplayZoom = -1.0)
        val space = PixelSpace("floor", 1024, 1024, 1)
        for (zoom in listOf(-1.0, 0.0, -1.0)) {
            val seen = ConcurrentHashMap.newKeySet<TileId>()
            val source = TileSource("warehouse", space) { tile ->
                seen.add(tile)
                png("/floor/${tile.z}/${tile.x}/${tile.y}.png")
            }
            val restored = assertNotNull(space.restoredZoom(space.id, space.grid, zoom, behavior.minDisplayZoom))
            val range = if (zoom == -1.0) 0..3 else 1..2
            val expected = range.flatMap { y -> range.map { x -> TileId(0, x, y) } }.toSet()
            render(source, 512, restored, UnitPoint(0.5, 0.5), behavior) { bmp ->
                val stride = 512 / range.count()
                expected.all { t ->
                    val x = (t.x - range.first) * stride + 5
                    val y = (t.y - range.first) * stride + 5
                    bmp.getColor(x, y) ushr 24 == 255
                }
            }
            assertEquals(expected, seen.toSet())
        }
    }
}
