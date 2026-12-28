package dev.tilemap.internal.scene

import dev.tilemap.*
import kotlin.math.*

internal sealed interface ShapeInput<P : Any> {
    fun project(space: MapSpace<P>): ShapeGeometry?
}

internal data class ImageCircle(val center: PixelPoint, val radius: Double) : ShapeInput<PixelPoint> {
    override fun project(space: MapSpace<PixelPoint>): ShapeGeometry {
        require(space is PixelSpace) { "radiusPx requires PixelSpace" }
        require(radius.isFinite() && radius > 0.0 && radius <= Float.MAX_VALUE) {
            "radiusPx must be finite, positive and drawable"
        }
        return PixelDisk(space.project(center), radius, space.grid)
    }
}

internal data class MeterCircle(val center: GeoPoint, val meters: Double) : ShapeInput<GeoPoint> {
    override fun project(space: MapSpace<GeoPoint>): ShapeGeometry {
        require(space is WebMercatorSpace) { "radiusMeters requires WebMercatorSpace" }
        require(abs(center.latitude) <= MAX_LATITUDE) { "Circle center is outside Web Mercator" }
        val angle = meters / 6378137.0
        val latitude = center.latitude * PI / 180.0
        require(angle > 0.0 && angle + abs(latitude) < PI / 2) {
            "radiusMeters must be positive and the circle must not reach a pole"
        }
        return GeographicDisk(space.project(center), latitude, angle)
    }
}

internal data class PolygonInput<P : Any>(val outer: List<P>, val holes: List<List<P>>) : ShapeInput<P> {
    override fun project(space: MapSpace<P>): ShapeGeometry? = projectPolygon(space, null, null)
}

// Shapes are expressed in fractions of the source image. Bounds can extend beyond a world
// edge. Clip the result on screen instead of flattening individual vertices against that edge.
internal class Extent(val left: Double, val top: Double, val right: Double, val bottom: Double)

internal sealed class ShapeGeometry(val bounds: Extent)
internal class PixelDisk(val center: UnitPoint, val radius: Double, grid: TileGrid) : ShapeGeometry(
    Extent(center.x - radius / grid.widthPx, center.y - radius / grid.heightPx,
        center.x + radius / grid.widthPx, center.y + radius / grid.heightPx)
)

internal class Rings(val coordinates: List<DoubleArray>) {
    fun bounds(): Extent {
        var l = Double.POSITIVE_INFINITY
        var r = Double.NEGATIVE_INFINITY
        var t = l
        var b = r
        for (ring in coordinates) for (i in ring.indices step 2) {
            l = min(l, ring[i])
            r = max(r, ring[i])
            t = min(t, ring[i + 1])
            b = max(b, ring[i + 1])
        }
        return Extent(l, t, r, b)
    }
}

internal sealed class PathRegion(bounds: Extent) : ShapeGeometry(bounds) {
    abstract fun rings(worldPx: Double): Rings
}

internal class PolygonRegion(val path: Rings) : PathRegion(path.bounds()) {
    val vertexCount = path.coordinates.sumOf { it.size / 2 }
    override fun rings(worldPx: Double) = path
}

private fun mercatorY(latitude: Double) = 0.5 - asinh(tan(latitude)) / (2 * PI)

private fun circleExtent(center: UnitPoint, latitude: Double, angle: Double): Extent {
    val span = asin((sin(angle) / cos(latitude)).coerceIn(0.0, 1.0)) / (2 * PI)
    return Extent(center.x - span, mercatorY(latitude + angle),
        center.x + span, mercatorY(latitude - angle))
}

// Project destinations at equal bearings on the sphere. Cache one level of detail per
// circle on the UI thread. Pan, changes to callbacks and most fractional zooms reuse it.
internal class GeographicDisk(
    val center: UnitPoint, private val latitude: Double, private val angle: Double
) : PathRegion(circleExtent(center, latitude, angle)) {
    private var cached: Rings? = null

    override fun rings(worldPx: Double): Rings {
        val span = max(bounds.right - bounds.left, bounds.bottom - bounds.top) * worldPx
        // On a locally round projection target a chord error under a quarter pixel.
        var count = 32
        while (count < 4096 && count * count < PI * PI * span) count *= 2
        cached?.let { if (it.coordinates.first().size == count * 2) return it }
        val points = DoubleArray(count * 2)
        val cosLat = cos(latitude)
        val sinLat = sin(latitude)
        val sinRadius = sin(angle)
        val cosRadius = cos(angle)
        for (i in 0 until count) {
            val bearing = 2 * PI * i / count
            val north = cos(bearing) * sinRadius
            val east = sin(bearing) * sinRadius
            val x = cosLat * cosRadius - sinLat * north
            val z = sinLat * cosRadius + cosLat * north
            points[2 * i] = center.x + atan2(east, x) / (2 * PI)
            points[2 * i + 1] = mercatorY(atan2(z, hypot(x, east)))
        }
        return Rings(listOf(points)).also { cached = it }
    }
}
