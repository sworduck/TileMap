package dev.tilemap

import kotlin.random.Random
import kotlin.test.*

class TileGridTest {
    @Test fun offsetAndOrder() {
        val grid = WebMercatorSpace(10..19).grid
        assertEquals(134_217_728, grid.widthPx)
        assertEquals(10, grid.levelCount)
        repeat(grid.levelCount) { level ->
            val z = 10 + level
            val side = 1 shl z
            assertEquals(side, grid.rows(z))
            assertEquals(side, grid.columns(z))
            assertEquals(TileId(z, 7, 3), grid.tileIdOrNull(row = 3, column = 7, level = level))
            assertEquals(TileId(z, side - 1, side - 1), grid.tileAt(UnitPoint(1.0, 1.0), z))
            assertNull(grid.tileIdOrNull(0, side, level))
            assertNull(grid.tileIdOrNull(side, 0, level))
        }
        assertNull(grid.tileIdOrNull(-1, 0, 0))
        assertNull(grid.tileIdOrNull(0, -1, 0))
        assertNull(grid.tileIdOrNull(0, 0, -1))
        assertNull(grid.tileIdOrNull(0, 0, 10))
        assertNull(grid.tileIdOrNull(0, 0, Int.MAX_VALUE))
        assertFailsWith<IllegalArgumentException> { grid.columns(9) }
        assertFailsWith<IllegalArgumentException> { grid.tileAt(UnitPoint(0.0, 0.0), 20) }
        val regional = WebMercatorSpace(12..16).grid
        assertEquals(16_777_216, regional.widthPx)
        assertEquals(TileId(14, 7, 3), regional.tileIdOrNull(3, 7, 2))
    }

    @Test fun pixelPyramidAndPartialEdges() {
        val grid = PixelSpace("building", 8192, 4096, 6).grid
        assertEquals(1 to 1, grid.columns(0) to grid.rows(0))
        assertEquals(32 to 16, grid.columns(5) to grid.rows(5))
        val partial = PixelSpace("wall", 513, 257, 2)
        assertEquals(2 to 1, partial.grid.columns(0) to partial.grid.rows(0))
        assertEquals(3 to 2, partial.grid.columns(1) to partial.grid.rows(1))
        fun cell(x: Double, y: Double) = partial.grid.tileAt(partial.project(PixelPoint(x, y)), 1)
        assertEquals(TileId(1, 0, 0), cell(255.999, 255.999))
        assertEquals(TileId(1, 1, 1), cell(256.0, 256.0))
        assertEquals(TileId(1, 2, 1), cell(513.0, 257.0))
        assertEquals(TileId(0, 0, 0), PixelSpace("one", 1, 1, 1).grid.tileAt(UnitPoint(1.0, 1.0), 0))
    }

    @Test fun arithmeticLimits() {
        for ((size, last) in listOf(256 to 22, 512 to 21, 1 to 30)) {
            assertEquals(1 shl 30, WebMercatorSpace(0..last, size).grid.widthPx)
            assertFailsWith<IllegalArgumentException> { WebMercatorSpace(last..last + 1, size) }
        }
        val huge = TileGrid(Int.MAX_VALUE, Int.MAX_VALUE, 256, 0..0)
        assertEquals(8_388_608, huge.columns(0))
        val high = TileGrid(1, 1, 256, Int.MAX_VALUE..Int.MAX_VALUE)
        assertEquals(TileId(Int.MAX_VALUE, 0, 0), high.tileIdOrNull(0, 0, 0))
        assertNull(high.tileIdOrNull(0, 0, 1))
    }

    @Test fun pixelBoundarySurvivesProjectionRounding() {
        val image = PixelSpace("scan", 322, 322, 1)
        val corner = image.project(PixelPoint(256.0, 256.0))
        assertEquals(TileId(0, 1, 1), image.grid.tileAt(corner, 0))
        assertEquals(TileId(0, 0, 0), image.grid.tileAt(UnitPoint(corner.x - 1e-15, corner.y - 1e-15), 0))
    }

    @Test fun invalidPyramidsFailEarly() {
        for (range in listOf(1..0, -1..1, 0..Int.MAX_VALUE, Int.MIN_VALUE..Int.MAX_VALUE)) {
            assertFailsWith<IllegalArgumentException> { TileGrid(1, 1, 256, range) }
            assertFailsWith<IllegalArgumentException> { WebMercatorSpace(range) }
        }
        for (n in listOf(0, -1, Int.MIN_VALUE)) {
            assertFailsWith<IllegalArgumentException> { PixelSpace("a", 1, 1, n) }
            assertFailsWith<IllegalArgumentException> { PixelSpace("a", n, 1, 1) }
            assertFailsWith<IllegalArgumentException> { PixelSpace("a", 1, n, 1) }
            assertFailsWith<IllegalArgumentException> { WebMercatorSpace(0..0, n) }
        }
        assertFailsWith<IllegalArgumentException> { PixelSpace("a", 512, 1024, 24, 256) }
        assertFailsWith<IllegalArgumentException> { PixelSpace("a", 1, 1, Int.MAX_VALUE) }
        assertFailsWith<IllegalArgumentException> { TileId(-1, 0, 0) }
        assertFailsWith<IllegalArgumentException> { TileId(0, 0, -1) }
        assertFailsWith<IllegalArgumentException> { TileId(0, -1, 0) }
    }

    @Test fun randomizedCellCountsMatchLongArithmetic() {
        val rng = Random(5)
        repeat(10_000) {
            val tile = rng.nextInt(1, 1025)
            val level = rng.nextInt(0, 20)
            val grid = TileGrid(rng.nextInt(1, Int.MAX_VALUE), rng.nextInt(1, Int.MAX_VALUE), tile, 4..23)
            val span = tile.toLong() shl (19 - level)
            val cols = ((grid.widthPx + span - 1) / span).toInt()
            val rows = ((grid.heightPx + span - 1) / span).toInt()
            val last = TileId(4 + level, cols - 1, rows - 1)
            assertEquals(last, grid.tileIdOrNull(rows - 1, cols - 1, level))
            assertEquals(last, grid.tileAt(UnitPoint(1.0, 1.0), 4 + level))
        }
    }
}
