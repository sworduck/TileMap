package dev.tilemap

import kotlin.random.Random
import kotlin.test.*

class ProjectionTest {
    private val mercator = WebMercatorSpace()

    @Test fun knownLocationsAndEdges() {
        assertEquals(UnitPoint(0.5, 0.5), mercator.project(GeoPoint(0.0, 0.0)))
        assertEquals(UnitPoint(0.0, 0.0), mercator.project(GeoPoint(90.0, -180.0)))
        assertEquals(UnitPoint(1.0, 1.0), mercator.project(GeoPoint(-90.0, 180.0)))
        assertEquals(UnitPoint(0.0, 0.5), mercator.project(GeoPoint(0.0, -180.0)))
        assertEquals(UnitPoint(1.0, 0.5), mercator.project(GeoPoint(0.0, 180.0)))
        val p = mercator.project(GeoPoint(66.51326044311186, 90.0))
        assertEquals(0.75, p.x, 1e-12)
        assertEquals(0.25, p.y, 1e-12)
    }

    @Test fun geographicRoundTrips() {
        val random = Random(17)
        repeat(10_000) {
            val lat = random.nextDouble(-90.0, 90.0)
            val lon = random.nextDouble(-180.0, 180.0)
            val back = mercator.unproject(mercator.project(GeoPoint(lat, lon)))
            assertEquals(lat.coerceIn(-85.0511287798066, 85.0511287798066), back.latitude, 1e-9)
            assertEquals(lon, back.longitude, 1e-9)
        }
    }

    @Test fun rectangularImage() {
        val pixels = PixelSpace("floor", 8192, 4096, 6)
        val point = PixelPoint(128.0, 3072.0)
        assertEquals(UnitPoint(0.015625, 0.75), pixels.project(point))
        assertEquals(point, pixels.unproject(pixels.project(point)))
        assertEquals(UnitPoint(1.0, 1.0), pixels.project(PixelPoint(8192.0, 4096.0)))
        assertFailsWith<IllegalArgumentException> { pixels.project(PixelPoint(8192.1, 0.0)) }
        assertFailsWith<IllegalArgumentException> { pixels.project(PixelPoint(0.0, 4096.1)) }
    }

    @Test fun invalidCoordinates() {
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { GeoPoint(bad, 0.0) }
            assertFailsWith<IllegalArgumentException> { GeoPoint(0.0, bad) }
            assertFailsWith<IllegalArgumentException> { PixelPoint(bad, 0.0) }
            assertFailsWith<IllegalArgumentException> { PixelPoint(0.0, bad) }
            assertFailsWith<IllegalArgumentException> { UnitPoint(0.0, bad) }
            assertFailsWith<IllegalArgumentException> { UnitPoint(bad, 0.0) }
        }
        assertFailsWith<IllegalArgumentException> { GeoPoint(-90.01, 0.0) }
        assertFailsWith<IllegalArgumentException> { GeoPoint(0.0, 180.01) }
        assertFailsWith<IllegalArgumentException> { PixelPoint(-0.1, 1.0) }
        assertFailsWith<IllegalArgumentException> { UnitPoint(-0.01, 1.0) }
        assertFailsWith<IllegalArgumentException> { UnitPoint(0.0, 1.01) }
    }
}
