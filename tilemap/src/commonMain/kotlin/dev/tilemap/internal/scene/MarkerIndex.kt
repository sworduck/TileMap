package dev.tilemap.internal.scene

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import dev.tilemap.internal.camera.Geometry
import kotlin.math.roundToInt

internal class InputEntry(
    val slot: MarkerSlot,
    val placement: Placement,
    val size: IntSize,
    val child: Int
)

/**
 * Sort by normalized X only when children are measured. A camera movement or tap queries
 * this snapshot without sorting, indexing pixels of the whole world or reading marker state.
 * The widest left/right overhang keeps edge hits and arbitrary anchors eligible.
 */
internal class MarkerIndex(entries: List<InputEntry>, sortByX: Boolean = true) {
    private val sorted = sortByX && entries.size >= 128
    private val items = if (sorted) entries.sortedBy { it.placement.point.x } else entries
    private val left = entries.maxOfOrNull { it.size.width * it.placement.anchor.x } ?: 0f
    private val right = entries.maxOfOrNull { it.size.width * (1f - it.placement.anchor.x) } ?: 0f

    inline fun visit(view: Geometry, from: Float, to: Float, block: (InputEntry) -> Unit) {
        if (!sorted) {
            items.forEach(block)
            return
        }
        val center = view.frame.size.width / 2.0
        val minX = view.position.x + (from - right - 1.0 - center) / view.sx
        val maxX = view.position.x + (to + left + 1.0 - center) / view.sx
        var first = 0
        var end = items.size
        while (first < end) {
            val mid = (first + end) ushr 1
            if (items[mid].placement.point.x < minX) first = mid + 1 else end = mid
        }
        while (first < items.size) {
            val entry = items[first++]
            if (entry.placement.point.x > maxX) break
            block(entry)
        }
    }
}

/** Pointer hits use the last presented positions, independent of queued changes. */
internal class MarkerHits {
    private var index = MarkerIndex(emptyList())
    private var geometry: Geometry? = null

    fun present(next: MarkerIndex, view: Geometry?) {
        index = next
        geometry = view
    }

    fun at(tap: Offset): MarkerSlot? {
        val view = geometry ?: return null
        var best: MarkerSlot? = null
        var z = Float.NEGATIVE_INFINITY
        var order = Long.MIN_VALUE
        index.visit(view, tap.x, tap.x) { entry ->
            val slot = entry.slot
            val p = entry.placement
            if (!slot.active || (slot.action == null && slot.drag == null) || p.z < z) return@visit
            val w = entry.size.width
            val h = entry.size.height
            val pixel = view.project(p.point)
            val dx = tap.x - (pixel.x - w * p.anchor.x).roundToInt()
            val dy = tap.y - (pixel.y - h * p.anchor.y).roundToInt()
            if (dx < 0f || dy < 0f || dx >= w || dy >= h) return@visit
            // A remounted slot has a fresh token but retains its logical paint order.
            // X-index traversal order and distance from the centre do not determine paint order.
            if (p.z > z || slot.order > order) {
                z = p.z
                order = slot.order
                best = slot
            }
        }
        return best
    }
}
