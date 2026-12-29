package dev.tilemap.internal.engine.core

import dev.tilemap.TileError
import dev.tilemap.TileLoadState

/**
 * The scheduler compares tiles by address. Compose needs to distinguish a new decoded
 * tile from an earlier error at that address, even if both updates arrive between frames.
 * Rebuilding a list of the same instances in the same order still skips redundant draws.
 */
internal class TileDrawList(val cells: List<Tile>) : Iterable<Tile> by cells {
    override fun equals(other: Any?): Boolean = this === other ||
        (other is TileDrawList && cells.size == other.cells.size &&
            cells.indices.all { cells[it] === other.cells[it] })

    override fun hashCode(): Int = cells.hashCode()
}

internal data class TileFrame(
    val layer: String?,
    val state: TileLoadState,
    val window: VisibleTiles? = null,
    val failures: List<TileError> = emptyList()
)

// Called by the single-threaded render task, never once per network callback.
internal fun VisibleTiles.progress(tiles: List<Tile>, layer: String?): TileFrame {
    val matrix = (visibleWindow as? VisibleWindow.BoundsConstrained)?.tileMatrix
    if (matrix == null || matrix.isEmpty() || layer == null) return TileFrame(layer, TileLoadState())
    val top = matrix.keys.first()
    val cols = matrix.getValue(top)
    val width = cols.last - cols.first + 1
    if (width <= 0) return TileFrame(layer, TileLoadState())
    val count = width * matrix.size
    val covered = BooleanArray(count)
    var ready = 0
    val failures = mutableListOf<TileError>()
    var missing = 0
    for (t in tiles) {
        if (t.markedForSweep) continue
        if (t.zoom == level && t.subSample == subSample && t.layerIds.singleOrNull() == layer) {
            if (t.row !in matrix || t.col !in cols) continue
            when {
                t.bitmap != null -> ready++
                t.failed -> failures.add(checkNotNull(t.error))
                else -> missing++
            }
        } else if (t.bitmap != null) {
            // Intersect the temporary tile's footprint with the visible rectangle.
            val up = (level - t.zoom).coerceAtLeast(0)
            val down = (t.zoom - level).coerceAtLeast(0)
            val y0 = ((t.row shr down) shl up) - top
            val x0 = ((t.col shr down) shl up) - cols.first
            val extent = 1 shl up
            for (y in maxOf(0,y0) until minOf(matrix.size,y0 + extent)) {
                for (x in maxOf(0,x0) until minOf(width,x0 + extent)) covered[y * width + x] = true
            }
        }
    }
    for (t in tiles) {
        if (t.zoom == level && t.subSample == subSample && t.layerIds.singleOrNull() == layer &&
            t.bitmap != null && t.row in matrix && t.col in cols && !t.markedForSweep) {
            covered[(t.row - top) * width + t.col - cols.first] = false
        }
    }
    return TileFrame(layer, TileLoadState(count, ready, missing, failures.size, covered.count { it }), this, failures)
}
