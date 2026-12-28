package dev.tilemap

import kotlin.math.abs

/**
 * Import `dev.tilemap.routeBounds` and call this on [TileSource.space] or the active
 * [TileMapState.currentSpace]. Pass the result to [TileMapState.fitBounds] in a coroutine.
 * This measures existing geometry. Route planning belongs to the application.
 *
 * @param P Coordinate type of the source.
 * @param points Ordered coordinates used to draw the line.
 * @return Bounds in projection order, or null when [points] is empty.
 * @throws IllegalArgumentException If a Web Mercator segment crosses the antimeridian.
 *     Split it at the two edges of the world and handle each part separately.
 */
fun <P : Any> MapSpace<P>.routeBounds(points: List<P>): MapBounds<P>? {
    if (points.isEmpty()) return null
    var left = 1.0
    var top = 1.0
    var right = 0.0
    var bottom = 0.0
    forEachRoutePoint(points) {
        left = minOf(left, it.x)
        top = minOf(top, it.y)
        right = maxOf(right, it.x)
        bottom = maxOf(bottom, it.y)
    }
    return MapBounds(unproject(UnitPoint(left, top)), unproject(UnitPoint(right, bottom)))
}

internal inline fun <P : Any> MapSpace<P>.forEachRoutePoint(points: List<P>, visit: (UnitPoint) -> Unit) {
    var previous: Double? = null
    for (point in points) {
        if (this is WebMercatorSpace && point is GeoPoint) {
            val longitude = point.longitude
            if (previous != null) checkRouteEdge(previous, longitude)
            previous = longitude
        }
        visit(project(point))
    }
}

internal fun checkRouteEdge(a: Double, b: Double) {
    require(abs(b - a) <= 180.0) {
        "Split routes crossing the antimeridian into two polylines at ±180 degrees"
    }
}
