package dev.tilemap

import dev.tilemap.internal.scene.*
import kotlin.test.*

class ZoomVisibilityTest {
    private val space = PixelSpace("plan", 512, 512, 2)
    private val point = PixelPoint(256.0, 256.0)

    @Test fun fractionalIntervalsAreHalfOpen() {
        val band = ZoomRange(13.0, 13.5)
        assertFalse(12.99 in band)
        assertTrue(13.0 in band)
        assertTrue(13.01 in band)
        assertFalse(13.5 in band)
        assertTrue(-0.75 in ZoomRange(maxZoom = -0.5))
        assertTrue(32.0 in ZoomRange(13.5))
        assertFalse(Double.NEGATIVE_INFINITY in ZoomRange())
        assertFalse(Double.NaN in band)
        for ((a, b) in listOf(1.0 to 1.0, 2.0 to 1.0, Double.NaN to 2.0, 1.0 to Double.NaN)) {
            assertFailsWith<IllegalArgumentException> { ZoomRange(a, b) }
        }
    }

    @Test fun nestedGroupsReplaceTheSameIdAndDropHiddenWork() {
        for (zoom in listOf(0.49, 0.5, 0.75, 0.99, 1.0, 0.5, 0.49)) {
            val layers = SceneLayers(TileMapState(point, zoom))
            val entries = buildScene(space, TileMapStyle(), layers = layers) {
                visibleAtZoom(maxZoom = 0.5) { marker("place", point) }
                visibleAtZoom(minZoom = 0.5) {
                    polyline("place", listOf(point, PixelPoint(300.0, 280.0)))
                    visibleAtZoom(maxZoom = 0.75) { marker("detail", point) }
                    visibleAtZoom(maxZoom = 0.5) { error("Disjoint intervals") }
                }
                visibleAtZoom(minZoom = 1.0) { tileOverlay("labels", TileSource("a", space) { null }) }
            }
            assertEquals(zoom < 0.5, entries["place"] is MarkerSpec)
            assertEquals(zoom >= 0.5, entries["place"] is LineSpec)
            assertEquals(zoom >= 0.5 && zoom < 0.75, "detail" in entries)
            assertEquals(zoom >= 1.0, layers.rasters.isNotEmpty())
        }
    }

    @Test fun rejectOverlappingDuplicatesAndEscapedScope() {
        val layers = SceneLayers(TileMapState(point, 0.75))
        assertFailsWith<IllegalArgumentException> {
            buildScene(space, TileMapStyle(), layers = layers) {
                visibleAtZoom(0.5) { marker("same", point) }
                visibleAtZoom(maxZoom = 1.0) { marker("same", point) }
            }
        }
        lateinit var scope: MapScope<PixelPoint>
        buildScene(space, TileMapStyle(), layers = layers) { scope = this }
        assertFailsWith<IllegalStateException> { scope.visibleAtZoom(1.0) {} }
    }
}
