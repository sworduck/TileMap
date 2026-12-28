package dev.tilemap.editor

import dev.tilemap.MapSpace

internal const val OUTSIDE_MAP = "Point outside the map"
internal const val SPLIT_ROUTE = "Split the route at the antimeridian"

// Only projection domain errors are user input errors. Application rules run separately.
internal fun <P : Any> MapSpace<P>.acceptsPoint(point: P): Boolean = try {
    project(point)
    true
} catch (_: IllegalArgumentException) {
    false
}

/** Import, restore and persistence boundaries do not trust a previous incremental check. */
internal fun <P : Any> MapSpace<P>.routeIssue(points: List<P>): String? {
    for (i in points.indices) {
        if (!acceptsPoint(points[i])) return OUTSIDE_MAP
        if (i > 0 && !fitsSegment(points[i - 1], points[i])) return SPLIT_ROUTE
    }
    return null
}

// The accepted path is immutable and valid in this space. A deletion only joins two
// existing neighbours. A move or insertion adds one point and at most two edges.
internal fun <P : Any, A> MapSpace<P>.lineChangeIssue(
    path: VertexPath<P, A>, change: VertexChange<P, A>
): String? {
    val points = path.points
    val i = change.index
    val after = change.after
    if (after != null && !acceptsPoint(after.point)) return OUTSIDE_MAP
    if (i > 0 && i < points.size && !fitsSegment(points[i - 1], points[i])) return SPLIT_ROUTE
    if (after != null && i < points.lastIndex && !fitsSegment(points[i], points[i + 1])) return SPLIT_ROUTE
    return null
}
