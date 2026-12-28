@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, dev.tilemap.spi.ExperimentalLineRendering::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.internal.scene.sharedLineRenderer
import dev.tilemap.spi.LineStroke
import dev.tilemap.spi.setProjectedLine
import kotlin.test.*

class SharedLineCanvasTest {
    @Test fun localProjectionRetainsSubpixelDetailAndClearsOldCoordinates() {
        val side = 1 shl 30
        val grid = TileGrid(side, side, 256, 0..22)
        val origin = side / 2.0
        val path = Path()
        val points = listOf(UnitPoint(.5, .5), UnitPoint(.5 + .25 / side, .5 + 1.5 / side))
        path.setProjectedLine(points, grid, origin, origin, 2.0, 32.0)
        assertEquals(.5f, path.getBounds().right)
        assertEquals(3f, path.getBounds().bottom)
        path.setProjectedLine(listOf(UnitPoint(0.0, .5), UnitPoint(1.0, .5)), grid, origin, origin, 1.0, 32.0)
        assertEquals(-32f, path.getBounds().left)
        assertEquals(32f, path.getBounds().right)
        path.setProjectedLine(points.take(1), grid, origin, origin, 1.0, 32.0)
        assertTrue(path.isEmpty)
    }

    @Test fun rebaseAndZoomKeepStrokeWidthAndDoNotJoinOffscreenLegs() {
        val world = 1 shl 30
        val grid = TileGrid(world, world, 256, 0..22)
        fun point(x: Int, y: Int) = UnitPoint(.5 + x.toDouble() / world, .5 + y.toDouble() / world)
        val line = LineStroke("track", listOf(
            point(-100000, -16), point(100000, -16), point(100000, 16), point(-100000, 16)
        ), Color.Red, 4.dp, 0f)
        val strokes = listOf(line)
        val renderer = sharedLineRenderer()
        for ((dx, zoom) in listOf(0 to 1.0, 64 to 2.0, 50000 to 1.0, 0 to .5)) {
            val pixels = ImageBitmap(128, 128)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(pixels), Size(128f, 128f)) {
                with(renderer) {
                    draw(strokes, grid, zoom, (world / 2.0 + dx) * zoom - 64, world / 2.0 * zoom - 64)
                }
            }
            val map = pixels.toPixelMap()
            for (x in listOf(0, 64, 127)) {
                val y = 64 + (16 * zoom).toInt()
                assertEquals(Color.Red, map[x, y + 1])
                assertEquals(0f, map[x, y + 2].alpha)
                assertEquals(0f, map[x, 64].alpha)
                assertEquals(Color.Red, map[x, 128 - y])
            }
        }
    }

    @Test fun allStrokesDrawInStableOrderEvenBeyondTheCacheAndCanBeRemoved() = ui {
        val space = PixelSpace("canvas", 256, 256, 1)
        val source = TileSource("canvas", space) { null }
        var enabled by mutableStateOf(true)
        var ready = false
        val across = listOf(PixelPoint(16.0, 128.0), PixelPoint(240.0, 128.0))
        val down = listOf(PixelPoint(128.0, 16.0), PixelPoint(128.0, 240.0))
        withScene(content = {
            val camera = rememberTileMapState(PixelPoint(128.0, 128.0), 0.0)
            val settled = camera.isViewportSettled
            SideEffect { ready = settled }
            TileMap(source, state = camera, style = flat) {
                if (enabled) polyline("top", down, Color.Green, 8.dp, 2f)
                useLineCanvas()
                if (enabled) {
                    repeat(513) { polyline("base-$it", across, Color.Red, 8.dp) }
                    polyline("tie", across, Color.Blue, 8.dp)
                } else polyline("new", down, Color.Magenta, 8.dp)
            }
        }) {
            until("settled") { ready }
            frames(3)
            frame {
                assertEquals(Color.Green.toArgb(), it.getColor(128, 128))
                assertEquals(Color.Blue.toArgb(), it.getColor(64, 128))
                assertEquals(WHITE, it.getColor(64, 135))
            }
            enabled = false
            frames(4)
            frame {
                assertEquals(Color.Magenta.toArgb(), it.getColor(128, 128))
                assertEquals(WHITE, it.getColor(64, 128))
            }
        }
    }
}
