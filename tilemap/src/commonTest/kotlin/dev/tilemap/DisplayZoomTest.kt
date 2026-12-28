package dev.tilemap

import kotlin.test.*

class DisplayZoomTest {
    @Test fun fractionalAndClampedZoom() {
        val grid = WebMercatorSpace(12..16).grid
        val display = DisplayZoom(grid)
        assertEquals(0.3535533905932738, display.scaleFor(14.5), 1e-12)
        assertEquals(14.5, display.zoomFor(display.scaleFor(14.5)), 1e-12)
        assertEquals(1.0, display.scaleFor(21.0))
        assertEquals(0.0625, display.scaleFor(11.0))
        assertEquals(0.0625, display.overviewScale(1024, 1024))
        assertEquals(12.0, display.zoomFor(0.0001))
        assertEquals(16.0, display.zoomFor(2.0))
        assertEquals(11.25, DisplayZoom(grid, 11.25).zoomFor(0.001))
        assertEquals(15.0, DisplayZoom(grid, 15.0).zoomFor(0.01))
    }

    @Test fun t11SingleLevelAndRestore() {
        val plan = PixelSpace("floor", 1024, 1024, 1)
        val grid = plan.grid
        assertEquals(1.0, DisplayZoom(grid).overviewScale(512, 512))
        val behavior = TileMapBehavior(minDisplayZoom = -1.0)
        val display = DisplayZoom(grid, behavior.minDisplayZoom)
        assertEquals(0.5, display.overviewScale(512, 512))
        for (zoom in listOf(-1.0, 0.0, -1.0)) {
            val saved = display.zoomFor(display.scaleFor(zoom))
            assertEquals(zoom, plan.restoredZoom("floor", grid, saved, behavior.minDisplayZoom))
            assertEquals(0.0, plan.restoredZoom("floor", grid, saved))
            val addresses = buildSet {
                repeat(4) { y -> repeat(4) { x -> add(assertNotNull(grid.tileIdOrNull(y, x, 0))) } }
            }
            assertEquals(16, addresses.size)
            assertTrue(addresses.all { it.z == 0 })
            assertNull(grid.tileIdOrNull(0, 0, -1))
        }
    }

    @Test fun compatibleGridChangesPreserveCoverage() {
        val a = WebMercatorSpace(0..18, 256)
        val b = WebMercatorSpace(10..19, 512)
        assertEquals(11.0, b.restoredZoom(a.id, a.grid, 12.0))
        assertEquals(12.75, a.restoredZoom(b.id, b.grid, 11.75))
        assertEquals(10.0, b.restoredZoom(a.id, a.grid, 8.0))
        val old = PixelSpace("building", 8192, 4096, 6)
        val new = PixelSpace("building", 8192, 4096, 8, 512)
        val scale = DisplayZoom(old.grid).overviewScale(1024, 512)
        assertEquals(0.125, scale)
        assertEquals(2.0, DisplayZoom(old.grid).zoomFor(scale))
        assertEquals(4.0, new.restoredZoom(old.id, old.grid, 2.0))
        assertEquals(scale, DisplayZoom(new.grid).scaleFor(4.0))
        assertNull(new.restoredZoom("other", old.grid, 2.0))
        assertNull(new.restoredZoom(old.id, old.grid.copy(widthPx = 4096), 2.0))
        assertNull(new.restoredZoom(old.id, old.grid, 6.0))
        assertNull(new.restoredZoom(old.id, old.grid, Double.NaN))
        val custom = object : MapSpace<PixelPoint> by old {}
        assertEquals(2.0, custom.restoredZoom(old.id, old.grid, 2.0))
        assertNull(custom.restoredZoom(old.id, new.grid, 2.0))
    }

    @Test fun invalidDisplayBounds() {
        val grid = WebMercatorSpace(10..19).grid
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { TileMapBehavior(minDisplayZoom = bad) }
            assertFailsWith<IllegalArgumentException> { DisplayZoom(grid).scaleFor(bad) }
            assertFailsWith<IllegalArgumentException> { DisplayZoom(grid).zoomFor(bad) }
        }
        assertFailsWith<IllegalArgumentException> { DisplayZoom(grid, 8.999) }
        assertFailsWith<IllegalArgumentException> { DisplayZoom(grid, 19.001) }
        assertFailsWith<IllegalArgumentException> { DisplayZoom(grid).zoomFor(0.0) }
        assertFailsWith<IllegalArgumentException> { DisplayZoom(grid).overviewScale(0, 512) }
        assertFailsWith<IllegalArgumentException> { DisplayZoom(grid).overviewScale(512, 0) }
        assertFailsWith<IllegalArgumentException> { TileMapBehavior(zoomStep = 0.0) }
        assertFailsWith<IllegalArgumentException> { TileMapBehavior(idleMillis = -1) }
    }
}
