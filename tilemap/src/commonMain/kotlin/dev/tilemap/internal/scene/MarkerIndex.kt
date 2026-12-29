package dev.tilemap.internal.scene

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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

    // Match Compose touch bounds without enlarging the painted icon or moving its anchor.
    // A real hit always wins. For padding only, prefer the closest box, then paint order.
    fun at(tap: Offset, minimum: Size): MarkerSlot? {
        val view = geometry ?: return null
        var best: MarkerSlot? = null
        var distance = Float.POSITIVE_INFINITY
        var z = Float.NEGATIVE_INFINITY
        var order = Long.MIN_VALUE
        val reach = minimum.width / 2f
        index.visit(view, tap.x - reach, tap.x + reach) { entry ->
            val slot = entry.slot
            val p = entry.placement
            if (!slot.active || (slot.action == null && slot.drag == null)) return@visit
            val w = entry.size.width
            val h = entry.size.height
            val pixel = view.project(p.point)
            val x = (pixel.x - w * p.anchor.x).roundToInt()
            val y = (pixel.y - h * p.anchor.y).roundToInt()
            val dx = tap.x - x
            val dy = tap.y - y
            val d = if (dx >= 0f && dy >= 0f && dx < w && dy < h) {
                -1f
            } else {
                if (distance < 0f || x >= view.frame.size.width || y >= view.frame.size.height ||
                    x <= -w || y <= -h) return@visit
                val padX = ((minimum.width - w) / 2f).coerceAtLeast(0f)
                val padY = ((minimum.height - h) / 2f).coerceAtLeast(0f)
                if (dx < -padX || dy < -padY || dx >= w + padX || dy >= h + padY) return@visit
                val gapX = maxOf(-dx, dx - w, 0f)
                val gapY = maxOf(-dy, dy - h, 0f)
                gapX * gapX + gapY * gapY
            }
            if (d < distance || d == distance && (p.z > z || p.z == z && slot.order > order)) {
                best = slot
                distance = d
                z = p.z
                order = slot.order
            }
        }
        return best
    }
}
