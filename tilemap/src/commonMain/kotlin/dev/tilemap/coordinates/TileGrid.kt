package dev.tilemap

/** Tile footprint in full-resolution pixels. Check before shifting or allocating levels. */
internal fun checkedTileSpan(tileSize: Int, shifts: Int): Int {
    require(tileSize > 0) { "tileSize must be positive" }
    require(shifts in 0..30 && tileSize <= (Int.MAX_VALUE shr shifts)) {
        "Tile span must fit in Int pixels (tileSize=$tileSize, doublings=$shifts)"
    }
    return tileSize shl shifts
}

/**
 * A finite pyramid of square tiles. Width and height refer to zoomRange.last.
 *
 * @property widthPx Width at the finest level, in pixels.
 * @property heightPx Height at the finest level, in pixels.
 * @property tileSize Square tile edge in pixels.
 * @property zoomRange Inclusive range of absolute source levels.
 */
data class TileGrid(
    val widthPx: Int,
    val heightPx: Int,
    val tileSize: Int,
    val zoomRange: IntRange
) {
    init {
        require(widthPx > 0 && heightPx > 0) { "Map dimensions must be positive" }
        require(!zoomRange.isEmpty() && zoomRange.first >= 0) {
            "zoomRange must be non-empty and non-negative"
        }
        // MapComposeMP also stores the coarsest tile's footprint in an Int.
        checkedTileSpan(tileSize, zoomRange.last - zoomRange.first)
    }

    internal val levelCount: Int get() = zoomRange.last - zoomRange.first + 1

    private fun span(z: Int): Int {
        require(z in zoomRange) { "Zoom outside the source range" }
        return tileSize shl (zoomRange.last - z)
    }

    // Integer ceil division without adding (span - 1) to an Int-sized image dimension.
    internal fun columns(z: Int): Int = 1 + (widthPx - 1) / span(z)
    internal fun rows(z: Int): Int = 1 + (heightPx - 1) / span(z)

    /** The engine supplies a relative level, while the provider consumes absolute XYZ. */
    internal fun tileIdOrNull(row: Int, column: Int, level: Int): TileId? {
        if (level !in 0 until levelCount) return null
        val z = zoomRange.first + level
        if (column !in 0 until columns(z) || row !in 0 until rows(z)) return null
        return TileId(z, column, row)
    }

    /** Partial last tiles still occupy a full tile span, with the excess outside the image. */
    internal fun tileAt(point: UnitPoint, z: Int): TileId {
        val size = span(z)
        fun index(value: Double, extent: Int): Int {
            val last = (extent - 1) / size
            val i = (value * extent / size).toInt().coerceAtMost(last)
            // Compare in the projected domain. (256 / 322.0) * 322 rounds below 256.
            return when {
                i < last && value >= (i + 1) * size / extent.toDouble() -> i + 1
                i > 0 && value < i * size / extent.toDouble() -> i - 1
                else -> i
            }
        }
        return TileId(z, index(point.x, widthPx), index(point.y, heightPx))
    }
}
