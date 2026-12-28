@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import java.io.File
import kotlin.math.roundToInt
import kotlin.test.*

class RouteUiTest {
    private val source = TileSource("t9", PixelSpace("t9", 512, 512, 2)) { null }
    private val middle = PixelPoint(256.0, 256.0)
    private val red = 0xffff0000.toInt()

    @Test fun reversalUpdateHideReturnAndZoom() = ui {
        val state = TileMapState(middle, 1.0)
        fun route(y: Double) = listOf(128.0, 448.0, 192.0).map { PixelPoint(it, y) }
        var points by mutableStateOf(route(256.0))
        var mapHits = 0
        var markerHits = 0
        withScene(512, content = {
            TileMap(source, state = state, style = flat, onMapClick = { mapHits++ }) {
                polyline("r", points, Color.Red, 8.dp)
                marker("m", middle, anchor = Offset(.5f, .5f), contentDescription = "Marker",
                    onClick = { markerHits++ })
            }
        }) {
            suspend fun leg(tag: String, y: Int = 256, x1: Int = 160, x2: Int = 384, color: Int = red) {
                until(tag) { frame { it.getColor(x1, y) == color && it.getColor(x2, y) == color } }
                frame(tag) {
                    assertEquals(color, it.getColor(x1, y))
                    assertEquals(color, it.getColor(x2, y))
                }
            }
            leg("t9-create")
            touch(160, 256)
            touch(256, 256)
            assertEquals(1, mapHits)
            assertEquals(1, markerHits)
            points = route(206.0)
            leg("t9-move", 206)
            leg("t9-clear-old", color = WHITE)
            points = route(256.0)
            leg("t9-update")
            points = points.take(1)
            leg("t9-hide", color = WHITE)
            points = route(256.0)
            leg("t9-return")
            state.moveTo(middle, 0.0)
            leg("t9-zoom", x1 = 208, x2 = 320)
        }
    }

    @Test fun trackTenThousand() = ui {
        val file = System.getProperty("tilemap.track")
        val track = if (file != null) File(file).readLines().map { line ->
            val (x, y) = line.split(',')
            PixelPoint(x.toDouble(), y.toDouble())
        } else List(10000) { i ->
            PixelPoint(36.0 + 440.0 * i / 9999, 256.0 + 145.0 * kotlin.math.sin(i / 400.0))
        }
        assertEquals(10000, track.size)
        val tag = if (file != null) "t9-dg200" else "t9-sine"
        val state = TileMapState(middle, 1.0)
        var points by mutableStateOf(track)
        withScene(512, content = {
            TileMap(source, state = state, style = flat) { polyline("long", points, Color.Red, 7.dp) }
        }) {
            suspend fun verify(label: String, expected: List<PixelPoint>, scale: Double = 1.0, color: Int = red) {
                fun px(v: Double) = (256.0 + (v - 256.0) * scale).roundToInt()
                val samples = expected.filterIndexed { i, _ -> i % 101 == 0 }
                until(label) { frame { bmp -> samples.all { bmp.getColor(px(it.x), px(it.y)) == color } } }
                frame("$tag-$label") { bmp ->
                    for (p in samples) assertEquals(color, bmp.getColor(px(p.x), px(p.y)))
                }
            }
            verify("create", track)
            points = track.map { PixelPoint(it.y, 512.0 - it.x) }
            verify("rotate", points)
            val rotated = points
            points = emptyList()
            verify("hide", rotated, color = WHITE)
            points = track
            verify("show", track)
            state.moveTo(middle, 0.0)
            verify("zoom", track, .5)
        }
    }
}
