package dev.tilemap.internal.scene

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.internal.camera.*
import kotlin.math.*
import kotlin.test.*

class ShapeGeometryTest {
    private val image = PixelSpace("plan", 512, 256, 2)
    private fun point(x: Int, y: Int) = PixelPoint(x.toDouble(), y.toDouble())
    private fun rect(l: Int, t: Int, r: Int, b: Int) =
        listOf(point(l,t), point(l,b), point(r,b), point(r,t))
    private fun view(scale: Double = 1.0, density: Float = 1f, grid: TileGrid = image.grid,
                     center: UnitPoint = UnitPoint(.5,.5), side: Int = 256) =
        Geometry(Window(IntSize(side,side), Insets(0,0,0,0,density)), Position(center.x,center.y,scale), grid)
    private fun shapes(content: MapScope<PixelPoint>.() -> Unit): List<ShapeSpec> {
        val layers = SceneLayers()
        buildScene(image, TileMapStyle(), layers = layers, content = content)
        return layers.shapes
    }

    @Test fun projectionRespectsSphericalDistanceAtDifferentLatitudesAndZooms() {
        val space = WebMercatorSpace(0..22)
        for (lat in listOf(-80.0, 0.0, 65.0)) {
            val center = GeoPoint(lat, 13.0)
            val disk = MeterCircle(center, 1234.0).project(space) as GeographicDisk
            val low = disk.rings(1000.0)
            assertSame(low, disk.rings(2000.0))
            val high = disk.rings(space.grid.widthPx.toDouble())
            assertTrue(high.coordinates.first().size > low.coordinates.first().size)
            val ring = high.coordinates.first()
            for (i in ring.indices step 2) {
                val p = space.unproject(UnitPoint(ring[i],ring[i+1]))
                val a = sin((p.latitude-lat)*PI/360).pow(2) +
                    cos(lat*PI/180)*cos(p.latitude*PI/180)*sin((p.longitude-13)*PI/360).pow(2)
                assertEquals(1234.0, 2*6378137.0*asin(sqrt(a)), 0.00001)
            }
            val layers = SceneLayers()
            buildScene(space, TileMapStyle(), layers = layers) {
                circle("region", center, radiusMeters = 1234.0, strokeWidth = 0.dp, contentDescription = "Region") {}
            }
            val g = view(1.0, grid = space.grid, center = space.project(center))
            fun north(m: Double) = space.project(GeoPoint(lat + m/6378137.0*180/PI,13.0))
            assertNotNull(layers.shapes.findShape(north(1233.0), g))
            assertNull(layers.shapes.findShape(north(1235.0), g))
        }
    }

    @Test fun circlesClipAtWorldEdgesWithoutReappearingOnOppositeSide() {
        val space = WebMercatorSpace()
        val center = GeoPoint(85.0,179.99)
        val layers = SceneLayers()
        buildScene(space, TileMapStyle(), layers = layers) {
            circle("border", center, 12000.0, contentDescription = "Edge") {}
        }
        val g = view(grid = space.grid, center = space.project(center))
        assertNotNull(layers.shapes.findShape(UnitPoint(1.0,0.0),g))
        assertNull(layers.shapes.findShape(UnitPoint(0.0,0.0),g))
        assertFailsWith<IllegalArgumentException> { MeterCircle(center, 600000.0).project(space) }
        assertFailsWith<IllegalArgumentException> { MeterCircle(GeoPoint(86.0,0.0), 1.0).project(space) }
    }

    @Test fun pixelRadiusAndOutlineToleranceRespectScaleDensityAndAspectRatio() {
        val spec = shapes {
            circle("c", point(256,128), radiusPx = 40.0, strokeWidth = 4.dp,
                hitArea = ShapeHitArea.Stroke, hitTolerance = 3.dp, contentDescription = "Edge") {}
        }.single()
        val g = view(.5,2f)
        fun hit(x: Int, y: Int) = spec.contains(image.project(point(256+x,128+y)),g)
        assertFalse(hit(0,0))
        assertFalse(hit(0,19))
        assertTrue(hit(20,0))
        assertTrue(hit(0,40))
        assertTrue(hit(60,0))
        assertFalse(hit(0,61))
        assertTrue(spec.contains(assertNotNull(spec.representative(g)),g))
        assertFalse(spec.contains(image.project(point(316,128)),view()))
    }

    @Test fun concavityHolesClosingSegmentAndTies() {
        val boundary = listOf(point(10,10),point(490,10),point(490,230),point(300,230),point(300,100),point(10,100))
        val shapes = shapes {
            polygon("front", boundary, listOf(rect(330,50,400,150)), strokeWidth = 2.dp,
                zIndex = 2f, contentDescription = "Front") {}
            polygon("base",rect(0,0,512,256), contentDescription = "Base") {}
            polygon("last",rect(0,0,512,256), contentDescription = "Last") {}
            polygon("passive",rect(0,0,512,256), zIndex = 3f)
        }
        fun hit(x: Int,y: Int) = shapes.findShape(image.project(point(x,y)),view())?.id
        assertEquals("front", hit(40,50))
        assertEquals("last", hit(100,150))
        assertEquals("last", hit(350,100))
        assertEquals("front", hit(330,100))
        assertEquals("front", hit(9,50))
        assertEquals("last", hit(8,50))
        val front = shapes.first { it.id == "front" }
        assertTrue(front.contains(assertNotNull(front.representative(view())),view()))
        assertNull(front.representative(view(center=image.project(point(350,100)),side=20)))
    }

    @Test fun invalidArgumentsDraftAndStableIds() {
        val p = point(10,10)
        for (value in listOf(0.0,-1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { shapes { circle("c",p,value) } }
            assertFailsWith<IllegalArgumentException> { MeterCircle(GeoPoint(0.0,0.0),value).project(WebMercatorSpace()) }
        }
        assertTrue(shapes { polygon("draft",listOf(p,point(20,20),p)) }.isEmpty())
        assertFailsWith<IllegalArgumentException> { shapes { polygon("draft",emptyList()); marker("draft",p) } }
        assertFailsWith<IllegalArgumentException> { shapes { circle("a",p,10.0); polyline("a",listOf(p,p)) } }
        assertEquals("Circle 1", shapes { circle("c",p,10.0) {} }.single().label)
        assertFailsWith<IllegalArgumentException> { shapes { circle("c",p,10.0, strokeWidth = (-1).dp) } }
        assertFailsWith<IllegalArgumentException> { shapes { circle("c",p,10.0, hitTolerance = (-1).dp) } }
        assertFailsWith<IllegalArgumentException> { shapes { polygon("a",rect(0,0,50,50),zIndex = Float.NaN) } }
        assertFailsWith<IllegalArgumentException> { shapes { polygon("a",rect(0,0,50,50),listOf(listOf(p))) } }
        assertFailsWith<IllegalArgumentException> {
            buildScene(WebMercatorSpace(), TileMapStyle()) {
                polygon("closing", listOf(GeoPoint(1.0,-170.0),GeoPoint(2.0,0.0),GeoPoint(1.0,170.0)))
            }
        }
    }

    @Test fun onlyGeometryChangesInvalidateProjectedShape() {
        val points = androidx.compose.runtime.mutableStateListOf<PixelPoint>().apply { addAll(rect(30,30,200,200)) }
        var last: ProjectionCache? = null
        fun update(color: Color): ShapeGeometry {
            val cache = ProjectionCache()
            val layers = SceneLayers()
            buildScene(image, TileMapStyle(), last, cache, layers) {
                polygon("p",points,fillColor=color,contentDescription="Area") {}
            }
            last = cache
            return layers.shapes.single().geometry
        }
        val first = update(Color.Red)
        assertSame(first, update(Color.Blue))
        points[0] = point(40,30)
        assertNotSame(first, update(Color.Blue))
    }

    @Test fun updatedBoundaryAndHoleUseNewHitAreaWithoutMutatingThePriorScene() {
        var last: ProjectionCache? = null
        fun update(outer: List<PixelPoint>, hole: List<PixelPoint>): List<ShapeSpec> {
            val cache = ProjectionCache()
            val layers = SceneLayers()
            buildScene(image, TileMapStyle(), last, cache, layers) {
                polygon("district", outer, listOf(hole), strokeWidth = 0.dp,
                    contentDescription = "District") {}
            }
            last = cache
            return layers.shapes
        }
        val outer = rect(40, 20, 300, 240)
        val hole = rect(100, 80, 180, 160)
        val original = update(outer, hole)
        val extended = outer.map { if (it == point(300, 20)) point(440, 20) else it }
        val expanded = update(extended, hole)
        val largerHole = update(extended, hole.map { if (it == point(180, 80)) point(260, 80) else it })
        val added = image.project(point(360, 60))
        val excluded = image.project(point(210, 95))
        val g = view()
        assertNull(original.findShape(added, g))
        assertNotNull(expanded.findShape(added, g))
        assertNotNull(expanded.findShape(excluded, g))
        assertNull(largerHole.findShape(excluded, g))
        assertNotNull(largerHole.findShape(added, g))
        assertNull(update(outer, hole).findShape(added, g))
    }

    @Test fun concentricTargetsGetSeparateVisiblePositionsWithoutSelectingAHole() {
        val group = shapes {
            polygon("district", rect(148,20,364,236), holes = listOf(rect(190,100,220,156)),
                contentDescription = "District") {}
            circle("store",point(256,128),80.0,contentDescription = "Store") {}
        }
        val positions = ShapeAnchors()
        val g = view()
        repeat(2) {
            positions.clear()
            val high = assertNotNull(positions.place(group.last(),g,48))
            val low = assertNotNull(positions.place(group.first(),g,48))
            assertEquals(UnitPoint(.5,.5), high)
            assertNotEquals(high,low)
            assertTrue(group.first().contains(low,g))
            assertTrue(low.x > high.x)
        }
    }
}
