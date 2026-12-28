@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.sample

import kotlin.test.*
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO
import ovh.plrapps.mapcompose.api.*

class GridTest {
    @Test fun pngFiles() {
        Fixture.entries.forEach { fixture ->
            repeat(fixture.levels) { z ->
                val side = if (fixture == Fixture.Warehouse) 4 else 1 shl z
                repeat(side) { x -> repeat(side) { y ->
                    val png = readFixture(fixture.path(y, x, z))
                    val img = ImageIO.read(png.inputStream())
                    assertEquals(256, img.width)
                    assertEquals(256, img.height)
                } }
            }
        }
    }

    @Test fun fullGridAndPan() = onUi {
        for (fixture in listOf(Fixture.Mint, Fixture.Apricot)) {
            val requested = ConcurrentHashMap.newKeySet<String>()
            val map = fixture.map { requested.add(it); readFixture(it) }
            withMap(map, 1024) {
                val expected = buildMap {
                    repeat(4) { x -> repeat(4) { y ->
                        val path = "${fixture.directory}/2/$x/$y.png"
                        put(path, ImageIO.read(readFixture(path).inputStream()).getRGB(70, 70))
                    } }
                }
                assertEquals(16, expected.values.distinct().size)
                until("16 painted cells") {
                    frame { bmp -> expected.values.withIndex().all { (i, color) ->
                        bmp.getColor(i / 4 * 256 + 70, i % 4 * 256 + 70) == color
                    } }
                }
                assertEquals(expected.keys, requested.toSet())
                frame("grid-${fixture.directory}") {}
            }
        }
        withMap(Fixture.Mint.map(::readFixture)) { map ->
            map.snapScrollTo(0.25, 0.25)
            until("top left") { pixel(70, 70) == 0xffabe9e0.toInt() }
            map.snapScrollTo(0.75, 0.25)
            until("2/3/1") { pixel(326, 326) == 0xffcfdce0.toInt() }
            assertEquals(0.75, map.centroidX, 1e-4)
            frame("pan") {}
        }
    }

    @Test fun t11SingleLevel() = onUi {
        val paths = ConcurrentHashMap.newKeySet<String>()
        val map = Fixture.Warehouse.map { paths.add(it); readFixture(it) }
        withMap(map) {
            for (scale in listOf(0.5, 1.0, 0.5)) {
                map.scale = scale
                map.snapScrollTo(0.5, 0.5)
                val overview = scale == 0.5
                val stride = if (overview) 128 else 256
                val n = 512 / stride
                val offset = if (overview) 0 else 1
                val colors = List(n * n) { i ->
                    val file = "floor/0/${i % n + offset}/${i / n + offset}.png"
                    ImageIO.read(readFixture(file).inputStream()).getRGB(76, 112)
                }
                until("warehouse $scale") {
                    frame { bmp -> colors.withIndex().all { (i, color) ->
                        // Sample flat regions away from text and antialiased edges.
                        bmp.getColor(i % n * stride + (76 * scale).toInt(), i / n * stride + (112 * scale).toInt()) == color
                    } }
                }
                assertEquals(scale, map.scale)
                frame("warehouse-$scale") {}
            }
            assertEquals(16, paths.size)
            assertTrue(paths.all { it.startsWith("floor/0/") })
        }
    }
}

