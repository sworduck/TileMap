package dev.tilemap

/**
 * Scheduling for one map. Loader and HTTP limits still apply. Changing settings remounts the engine.
 *
 * @property parallelism Maximum concurrent source requests across the base and all [tileOverlay] layers,
 *     from 1 to 64. One slot is reserved for base requests when parallel. With 1, overlays
 *     wait until the current base window has finished (including absent or failed tiles).
 *     A base retry lets an active, still-visible overlay request finish first.
 * @property order Priority used when enqueuing visible tiles. The default starts at the center.
 */
data class TileLoading(
    val parallelism: Int = 4,
    val order: TileLoadOrder = TileLoadOrder.CenterFirst
) {
    init { require(parallelism in 1..64) { "parallelism must be in 1..64" } }
}

/** Queue order for visible tiles. Parallel loads may start and finish in a different order. */
sealed interface TileLoadOrder {
    /** Schedule visible tiles outward from the viewport center. */
    data object CenterFirst : TileLoadOrder
    /** Schedule rows from top to bottom and columns from left to right. */
    data object RowMajor : TileLoadOrder

    /**
     * Expand outwards from a fraction of the map window measured from its physical top left.
     *
     * @property xFraction Horizontal origin from 0 (left) to 1 (right).
     * @property yFraction Vertical origin from 0 (top) to 1 (bottom).
     */
    data class From(val xFraction: Float, val yFraction: Float) : TileLoadOrder {
        init {
            require(xFraction in 0f..1f && yFraction in 0f..1f) { "Fractions must be in 0..1" }
        }
    }
}
