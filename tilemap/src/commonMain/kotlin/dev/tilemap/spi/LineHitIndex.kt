package dev.tilemap.spi

import dev.tilemap.MapBounds
import dev.tilemap.MapScope
import dev.tilemap.MapSpace
import dev.tilemap.UnitPoint
import dev.tilemap.forEachRoutePoint
import dev.tilemap.internal.scene.LineRendererHost

/** Receives candidate segments for exact distance checks in the current scene. */
fun interface LineCandidates {
    /**
     * @param line Zero-based position among non-empty lines in this group, in declaration order.
     * @param firstSegment Inclusive start. Segment i connects vertices i and i + 1.
     * @param endSegment Exclusive end, at most the vertex count minus one.
     */
    fun visit(line: Int, firstSegment: Int, endSegment: Int)
}

/** Immutable spatial lookup attached to one group of lines in a batch. */
fun interface LineHitIndex {
    /**
     * @param window Inclusive projected search area, expanded for density, stroke and tolerance.
     * @param candidates Report all possible matches once in declaration and segment order.
     *     Only call during this query. TileMap checks exact distances and dispatches the winner.
     * @return True if the query is complete, including a miss. Return false without reporting
     *     candidates to request a full scan of this group.
     */
    fun query(window: MapBounds<UnitPoint>, candidates: LineCandidates): Boolean
}

/**
 * Associates a lookup with consecutive lines after [useLineRenderer]. Groups cannot nest.
 * @param index Lookup for the lines declared in this block.
 * @param content Lines in the same order as the lookup. Lines with fewer than two vertices are skipped.
 */
@ExperimentalLineRendering
fun <P : Any> MapScope<P>.withLineHitIndex(index: LineHitIndex, content: MapScope<P>.() -> Unit) {
    withLineHitIndex(index, null, content)
}

/**
 * Associates a lookup and optional renderer metadata with a contiguous set of lines.
 * The metadata follows each stroke through paint sorting. It does not affect hit testing.
 * @param index Spatial lookup in declaration order.
 * @param renderGroup Stable layer identity for the batch renderer, or null for untagged strokes.
 * @param content Lines in the same order as the lookup.
 */
@ExperimentalLineRendering
fun <P : Any> MapScope<P>.withLineHitIndex(
    index: LineHitIndex, renderGroup: LineRenderGroup?, content: MapScope<P>.() -> Unit
) {
    val host = this as? LineRendererHost ?: error("Use a line index inside TileMap")
    host.indexLines(index, renderGroup) { content() }
}

/**
 * Projects each vertex exactly as the line renderer does, including route validation.
 * @param points Immutable vertices in the source space.
 * @param visit Receives each normalized vertex once in path order.
 */
@ExperimentalLineRendering
fun <P : Any> MapSpace<P>.visitLinePoints(points: List<P>, visit: (UnitPoint) -> Unit) {
    forEachRoutePoint(points) { visit(it) }
}
