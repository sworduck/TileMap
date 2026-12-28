package dev.tilemap

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import dev.tilemap.internal.camera.*
import kotlin.test.*

class CameraGeometryTest {
    private val frame = Window(IntSize(1000, 800), Insets(0, 0, 0, 200, 1f))
    private val grid = TileGrid(4096, 4096, 256, 0..4)

    @Test fun surfaceAndPaddingHaveDifferentCenters() {
        val view = Geometry(frame, Position(0.5, 0.5, 1.0), grid)
        assertEquals(Offset(500f, 300f), view.project(view.center))
        assertEquals(Offset(500f, 400f), view.project(UnitPoint(0.5, 0.5)))
        assertEquals(view.center, view.unproject(Offset(500f, 300f)))
        assertNull(view.unproject(Offset(-1f, 20f)))
        assertNull(view.unproject(Offset.Unspecified))
        assertTrue(view.project(UnitPoint(0.0, 0.0)).x < 0)
        assertEquals(600.0, (view.end.y - view.start.y) * view.sy)
        val tiny = Geometry(frame, Position(0.5, 0.5, 0.0625), grid)
        assertNull(tiny.unproject(Offset.Zero))
        assertEquals(UnitPoint(0.0, 0.0), tiny.start)
        assertEquals(UnitPoint(1.0, 1.0), tiny.end)
        assertFalse(Geometry(frame, Position(2.0, 0.5, 1.0), grid).visible)
    }

    @Test fun rectanglePointLineMinimumAndInvalidBounds() {
        val a = UnitPoint(0.25, 0.25)
        val display = DisplayZoom(grid)
        fun fit(b: UnitPoint, p: Double = 20.0) = frame.fit(a, b, p, display)
        assertEquals(1.0, fit(a).scale)
        assertEquals(560.0 / 2048, fit(UnitPoint(0.25, 0.75)).scale)
        assertEquals(960.0 / 2048, fit(UnitPoint(0.75, 0.25)).scale)
        assertEquals(560.0 / 2048, fit(UnitPoint(0.75, 0.75)).scale)
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0, 300.0)) {
            assertFailsWith<IllegalArgumentException> { fit(a, bad) }
        }
        assertFailsWith<IllegalArgumentException> { fit(UnitPoint(0.0, 0.75)) }
        assertFailsWith<IllegalArgumentException> { fit(UnitPoint(0.75, 0.0)) }
        val world = WebMercatorSpace(12..22)
        val all = frame.fit(UnitPoint(0.0, 0.0), UnitPoint(1.0, 1.0), 20.0, DisplayZoom(world.grid))
        assertEquals(1.0 / 1024, all.scale)
        val geometry = Geometry(frame, Position(0.5, 0.5, 1.0), world.grid)
        assertEquals(1000.0, (geometry.end.x - geometry.start.x) * geometry.sx, 1e-5)
    }

    @Test fun saverRejectsCorruptOrUnknownData() {
        val saved = SavedCamera("a", grid, UnitPoint(0.25, 0.5), 2.375)
        assertEquals(saved, SavedCamera.decode(saved.encode()))
        assertNull(SavedCamera.decode(emptyList<Any>()))
        for ((index, bad) in listOf(0 to 2, 1 to "", 2 to -1, 3 to 0, 4 to "x", 5 to 8, 6 to 31,
            7 to Double.NaN, 8 to 1.1, 9 to Double.POSITIVE_INFINITY, 9 to -1.5)) {
            assertNull(SavedCamera.decode(saved.encode().toMutableList().apply { set(index, bad) }))
        }
    }
}
