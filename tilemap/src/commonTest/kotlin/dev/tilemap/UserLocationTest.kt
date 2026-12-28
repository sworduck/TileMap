package dev.tilemap

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.internal.scene.*
import kotlin.math.PI
import kotlin.test.*

class UserLocationTest {
    private val center = GeoPoint(0.0, 0.0)
    private val space = WebMercatorSpace()

    @Test fun optionalMeasurementsAreNotZeroAndInvalidValuesFailEarly() {
        val fix = UserLocation(center)
        assertNull(fix.accuracyMeters)
        assertNull(fix.bearingDegrees)
        for (angle in listOf(Double.NaN, -0.1, 360.0, Double.POSITIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { fix.copy(bearingDegrees = angle) }
        }
        for (radius in listOf(-0.1, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { fix.copy(accuracyMeters = radius) }
        }
        assertFailsWith<IllegalArgumentException> { UserLocationStyle(accuracyStrokeWidth = (-1).dp) }
        assertFailsWith<IllegalArgumentException> { UserLocationStyle(color = Color.Unspecified) }
    }

    @Test fun markerAndAccuracyAreIndependentOfOrdinaryPins() {
        val fix = UserLocation(center, 25.5, 359.0, 1024)
        val layers = SceneLayers()
        var tapped: UserLocation? = null
        val entries = buildScene(space, TileMapStyle(), layers = layers) {
            marker("station", center)
            userLocation(fix, id = "me", zIndex = 9f, contentDescription = "Meine Position",
                onClick = { tapped = it })
        }
        assertEquals(setOf("station", "me"), entries.keys)
        val pin = entries.getValue("me") as MarkerSpec
        assertEquals("Meine Position", pin.description)
        assertEquals(Offset(0.5f, 0.5f), pin.placement.anchor)
        assertEquals(9f, pin.placement.z)
        assertNull(pin.clusterZoom)
        assertNotNull(pin.click).invoke()
        assertSame(fix, tapped)
        assertEquals("me/accuracy", layers.shapes.single().id)
        assertNull(layers.shapes.single().click)
        assertFailsWith<IllegalArgumentException> {
            buildScene(space, TileMapStyle()) { userLocation(fix, "me"); marker("me/accuracy", center) }
        }
        val unnamed = buildScene(space, TileMapStyle()) {
            userLocation(fix, contentDescription = null, onClick = {})
        }
        assertEquals("My location", (unnamed.values.single() as MarkerSpec).description)
    }

    @Test fun missingUnsupportedAndExtremeRadiiDoNotCreateMisleadingDisks() {
        for (fix in listOf(null, UserLocation(center), UserLocation(center, 0.0),
            UserLocation(GeoPoint(89.0, 10.0), 200.0), UserLocation(center, 20_000_000.0))) {
            val layers = SceneLayers()
            val scene = buildScene(space, TileMapStyle(), layers = layers) { userLocation(fix) }
            assertTrue(layers.shapes.isEmpty())
            assertEquals(fix == null, scene.isEmpty())
        }
        val custom = object : MapSpace<GeoPoint> by space {}
        for (source in listOf(space, custom)) {
            val layers = SceneLayers()
            buildScene(source, TileMapStyle(), layers = layers) {
                userLocation(UserLocation(center, 10.0), style = UserLocationStyle(showAccuracy = source !== space))
            }
            assertTrue(layers.shapes.isEmpty())
        }
    }

    @Test fun accuracyIsGeographicAtDifferentLatitudesAndZooms() {
        fun width(latitude: Double, zoom: Int): Double {
            val layers = SceneLayers()
            buildScene(space, TileMapStyle(), layers = layers) {
                userLocation(UserLocation(GeoPoint(latitude, 0.0), 100.0))
            }
            val disk = layers.shapes.single().geometry as GeographicDisk
            val world = 256.0 * (1 shl zoom)
            val xs = disk.rings(world).coordinates.single().filterIndexed { i, _ -> i % 2 == 0 }
            return (xs.max() - xs.min()) * world
        }
        val base = width(0.0, 15)
        assertEquals(200.0 * 256 * (1 shl 15) / (2 * PI * 6378137.0), base, 0.05)
        assertEquals(base * 2, width(60.0, 15), 0.1)
        assertEquals(base * 2, width(0.0, 16), 0.1)
    }
}
