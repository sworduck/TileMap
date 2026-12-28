import dev.tilemap.GeoPoint
import dev.tilemap.PixelPoint
import dev.tilemap.MapScope
import dev.tilemap.PixelSpace
import dev.tilemap.circle
import dev.tilemap.polygon

// Compiling this file must fail because only PixelPoint is valid here.
fun wrongProjection() = PixelSpace("floor", 512, 512, 1).project(GeoPoint(0.0, 0.0))
fun wrongCoordinates(map: MapScope<PixelPoint>) = map.marker("gate", GeoPoint(0.0, 0.0))

fun metersOnImage(map: MapScope<PixelPoint>) = map.circle("gate", PixelPoint(3.0, 4.0), radiusMeters = 10.0)
fun pixelsOnWorld(map: MapScope<GeoPoint>) = map.circle("city", GeoPoint(0.0, 0.0), radiusPx = 10.0)
fun wrongRing(map: MapScope<PixelPoint>) = map.polygon("lot", listOf(GeoPoint(1.0, 2.0)))
