package dev.tilemap.internal.scene

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import dev.tilemap.spi.projectLegs

/**
 * A clipped edge can start or end outside the plane. Retain both local endpoints
 * and the continuity flags so replacing an edge never changes a neighbour's data.
 * Visible joins remain part of one contour, including translucent and thin strokes.
 */
internal class LocalLineEdges {
    private var xy = FloatArray(0)
    private var flags = ByteArray(0)
    private var contour: ContourBlocks? = null
    private var version: Any? = null
    private var plane: Plane? = null

    // Return the number of unchanged leading edges. An intervening commit may
    // have skipped drawing, so a delta is valid only for the exact base version.
    fun update(route: ProjectedRoute, local: Plane): Int {
        if (local === plane && version === route.version) return flags.size
        val count = route.lastIndex
        val delta = route.change?.takeIf { it.base === version && local === plane }
        val left = ((delta?.prefix ?: 0) - 1).coerceAtLeast(0)
        val right = ((delta?.suffix ?: 0) - 1).coerceAtLeast(0)
        val close = if (delta?.closingCopy == true) 1 else 0
        val end = count - right - close

        if (flags.size != count) {
            val newFlags = ByteArray(count)
            val newXY = FloatArray(count * 4)
            if (left > 0) {
                flags.copyInto(newFlags, endIndex = left)
                xy.copyInto(newXY, endIndex = left * 4)
            }
            if (right > 0) {
                val from = flags.size - right - close
                flags.copyInto(newFlags, end, from, from + right)
                xy.copyInto(newXY, end * 4, from * 4, (from + right) * 4)
            }
            contour = null
            flags = newFlags
            xy = newXY
        }
        rebuild(route, local, left, end)
        if (close != 0) rebuild(route, local, count - 1, count)
        version = route.version
        plane = local
        return left
    }

    private fun rebuild(route: ProjectedRoute, local: Plane, first: Int, end: Int) {
        flags.fill(0, first, end)
        projectLegs(route, local.grid, local.x, local.y, local.scale, local.edge, first, end) {
                i, ax, ay, bx, by, startInside, endInside ->
            val p = i * 4
            xy[p] = ax
            xy[p + 1] = ay
            xy[p + 2] = bx
            xy[p + 3] = by
            flags[i] = (Visible + (if (startInside) Start else 0) + (if (endInside) End else 0)).toByte()
        }
        contour?.refresh(first, end)
    }

    // Continue only an exact prefix. A hidden range or an excursion outside the
    // clipping plane must begin a new contour at the next visible edge.
    fun append(path: Path, first: Int, end: Int, continuePrefix: Boolean = false) {
        var connected = continuePrefix && first > 0 && flags[first - 1].toInt() and End != 0
        for (i in first until end) {
            val bits = flags[i].toInt()
            if (bits != 0) {
                val p = i * 4
                if (!connected || bits and Start == 0) path.moveTo(xy[p], xy[p + 1])
                path.lineTo(xy[p + 2], xy[p + 3])
            }
            connected = bits and End != 0
        }
    }

    // For a continuous block wholly on one side of the padded viewport,
    // its chord stays on that same side. Keep one contour and the exact two
    // endpoints: opening new subpaths can alter anti-aliasing even far from a cut.
    // Blocks crossing the local projection boundary keep their original commands.
    fun appendContour(path: Path, window: Rect): Boolean {
        val blocks = contour ?: ContourBlocks(flags.size).also {
            it.refresh(0, flags.size)
            contour = it
        }
        if (blocks.visible < LongRouteSize) return false
        var start = 0
        for (block in blocks.counts.indices) {
            if (!blocks.continuous[block] || blocks.overlaps(block, window)) continue
            val first = block * BlockSize
            if (start < first) append(path, start, first, start > 0)
            if (first == 0 || flags[first - 1].toInt() and End == 0) {
                path.moveTo(xy[first * 4], xy[first * 4 + 1])
            }
            start = minOf(first + BlockSize, flags.size)
            path.lineTo(xy[start * 4 - 2], xy[start * 4 - 1])
        }
        // One call for the entire path when the whole outline is on screen.
        if (start < flags.size) append(path, start, flags.size, start > 0)
        return true
    }

    // Created only for closed long routes. The plane may have clipped most
    // edges already. Keep sparse paths whole to preserve their rasterization.
    private inner class ContourBlocks(size: Int) {
        val counts = IntArray((size + BlockSize - 1) / BlockSize)
        val continuous = BooleanArray(counts.size)
        private val bounds = FloatArray(4 * counts.size)
        var visible = 0

        fun refresh(first: Int, end: Int) {
            if (first >= end) return
            for (block in first / BlockSize..(end - 1) / BlockSize) {
                var left = Float.POSITIVE_INFINITY
                var top = Float.POSITIVE_INFINITY
                var right = Float.NEGATIVE_INFINITY
                var bottom = Float.NEGATIVE_INFINITY
                var count = 0
                var whole = true
                val start = block * BlockSize
                for (i in start until minOf(flags.size, start + BlockSize)) {
                    val bits = flags[i].toInt()
                    if (bits != Visible + Start + End) whole = false
                    if (bits == 0) continue
                    val p = i * 4
                    left = minOf(left, xy[p], xy[p + 2])
                    top = minOf(top, xy[p + 1], xy[p + 3])
                    right = maxOf(right, xy[p], xy[p + 2])
                    bottom = maxOf(bottom, xy[p + 1], xy[p + 3])
                    count++
                }
                visible += count - counts[block]
                counts[block] = count
                continuous[block] = whole
                val p = block * 4
                bounds[p] = left
                bounds[p + 1] = top
                bounds[p + 2] = right
                bounds[p + 3] = bottom
            }
        }

        fun overlaps(block: Int, window: Rect): Boolean {
            val p = block * 4
            return bounds[p] <= window.right && bounds[p + 2] >= window.left &&
                bounds[p + 1] <= window.bottom && bounds[p + 3] >= window.top
        }
    }

    private companion object {
        const val BlockSize = 64
        const val Visible = 1
        const val Start = 2
        const val End = 4
    }
}
