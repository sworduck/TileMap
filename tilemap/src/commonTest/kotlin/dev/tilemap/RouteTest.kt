package dev.tilemap

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.internal.scene.*
import kotlin.test.*

class RouteTest {
    private val space = PixelSpace("plan", 512, 256, 1)
    private val a = PixelPoint(64.0, 200.0)
    private val b = PixelPoint(300.0, 40.0)
    private val style = TileMapStyle(lineWidth = 7.dp, lineColor = Color.Blue)

    @Test fun projectedExtremaAndEmptyRoute() {
        assertNull(space.routeBounds(emptyList()))
        assertEquals(MapBounds(a, a), space.routeBounds(listOf(a)))
        assertEquals(MapBounds(PixelPoint(64.0, 40.0), PixelPoint(300.0, 200.0)),
            space.routeBounds(listOf(a, b, a)))
        val earth = WebMercatorSpace()
        val bounds = earth.routeBounds(listOf(GeoPoint(53.0, 40.0), GeoPoint(-34.0, -12.0)))!!
        assertEquals(53.0, bounds.topLeft.latitude, 1e-8)
        assertEquals(-12.0, bounds.topLeft.longitude, 1e-8)
        assertEquals(-34.0, bounds.bottomRight.latitude, 1e-8)
        assertEquals(40.0, bounds.bottomRight.longitude, 1e-8)
        val split = listOf(GeoPoint(0.0, 179.0), GeoPoint(0.0, -179.0))
        assertFailsWith<IllegalArgumentException> { earth.routeBounds(split) }
        assertFailsWith<IllegalArgumentException> { buildScene(earth, style) { polyline("r", split) } }
    }

    @Test fun hiddenAndInvalidLines() {
        fun invalid(block: MapScope<PixelPoint>.() -> Unit) {
            assertFailsWith<IllegalArgumentException> { buildScene(space, style, content = block) }
        }
        assertTrue(buildScene(space, style) { polyline("r", listOf(a)) }.isEmpty())
        invalid { polyline("r", emptyList()); marker("r", a) }
        invalid { marker("r", a); polyline("r", listOf(a, b)) }
        invalid { polyline(" ", emptyList()) }
        invalid { polyline("r", listOf(a), width = 0.dp) }
        invalid { polyline("r", listOf(a), width = Float.NaN.dp) }
        invalid { polyline("r", listOf(a), zIndex = Float.POSITIVE_INFINITY) }
        invalid { polyline("r", listOf(PixelPoint(600.0, 50.0))) }
    }

    @Test fun unchangedListsReuseProjectionButSnapshotEditsAreSeen() {
        var calls = 0
        val counting = object : MapSpace<PixelPoint> by space {
            override fun project(point: PixelPoint): UnitPoint { calls++; return space.project(point) }
        }
        val list = mutableStateListOf(a, b)
        val cache = ProjectionCache()
        val first = buildScene(counting, style, cache = cache) { polyline("r", list) }["r"] as LineSpec
        assertEquals(Color.Blue, first.color)
        assertEquals(7.dp, first.width)
        val copy = buildScene(counting, style, cache) { polyline("r", listOf(a,b), Color.Red) }["r"] as LineSpec
        assertSame(first.points, copy.points)
        assertEquals(2, calls)
        list.add(a)
        val next = buildScene(counting, style, cache) { polyline("r", list) }["r"] as LineSpec
        assertEquals(5, calls)
        assertEquals(2, first.points.size)
        assertEquals(3, next.points.size)
    }
}
