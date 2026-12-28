package dev.tilemap.internal.engine.core

/** Quantized priority keeps the current queue intact while panning inside the same focus tile. */
internal data class TileFocus(val row: Int, val col: Int)

/**
 * Walk clipped square rings without sorting or allocating the entire request list. The bounded
 * resolver supplies a rectangular matrix with consecutive rows and one common column range.
 * Only emit the actual perimeter, never the clipped edge twice.
 */
internal inline fun TileMatrix.visitTiles(focus: TileFocus?, visit: (Int, Int) -> Unit) {
    if (focus == null) {
        for ((row, columns) in this) for (col in columns) visit(row, col)
        return
    }
    if (isEmpty()) return
    val top = keys.first()
    val bottom = top + size - 1
    val columns = getValue(top)
    if (columns.isEmpty()) return
    val left = columns.first
    val right = columns.last
    val y = focus.row.coerceIn(top, bottom)
    val x = focus.col.coerceIn(left, right)
    visit(y, x)
    val radius = maxOf(maxOf(x - left, right - x), maxOf(y - top, bottom - y))
    for (r in 1..radius) {
        // Check against available space before adding to avoid overflow on large grids.
        val first = x - minOf(r, x - left)
        val last = x + minOf(r, right - x)
        if (r <= y - top) for (col in first..last) visit(y - r, col)
        if (r <= bottom - y) for (col in first..last) visit(y + r, col)
        val from = y - minOf(r - 1, y - top)
        val to = y + minOf(r - 1, bottom - y)
        if (r <= x - left) for (row in from..to) visit(row, x - r)
        if (r <= right - x) for (row in from..to) visit(row, x + r)
    }
}
