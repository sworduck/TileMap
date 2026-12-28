package dev.tilemap.internal.scene

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import dev.tilemap.MapSpace
import dev.tilemap.MarkerDragStart
import dev.tilemap.UnitPoint
import dev.tilemap.internal.camera.Geometry

internal interface DraggableMarkers<P : Any> {
    fun addDraggable(
        id: String, position: P, anchor: Offset, z: Float, label: String, click: (() -> Unit)?,
        content: @Composable () -> Unit, handlers: DragHandlers<P>
    )
}

internal class DragHandlers<P : Any>(
    val mode: MarkerDragStart,
    val constrain: ((P) -> P?)?,
    val start: ((P) -> Unit)?,
    val move: ((P) -> Unit)?,
    val end: (P) -> Unit,
    val cancel: (() -> Unit)?
)

/** Keep the model type at the scene boundary. The gesture and placement use normalized points. */
internal class DragBinding<P : Any>(
    private val space: MapSpace<P>,
    private val original: P,
    private val handlers: DragHandlers<P>
) {
    val mode get() = handlers.mode
    val origin = space.project(original)
    private fun model(point: UnitPoint): P = if (point == origin) original else space.unproject(point)

    fun constrain(point: UnitPoint): UnitPoint? {
        val filter = handlers.constrain ?: return point
        return filter(model(point))?.let(space::project)
    }

    fun start() { handlers.start?.invoke(original) }
    fun move(point: UnitPoint) { handlers.move?.invoke(model(point)) }
    fun end(point: UnitPoint) = handlers.end(model(point))
    fun cancel() { handlers.cancel?.invoke() }
}

internal class DragPreview(val slot: MarkerSlot, val point: UnitPoint)

/** One capture per map. Never overwrite the reconciler's committed placement or rebuild its index. */
internal class MarkerDrag {
    var preview by mutableStateOf<DragPreview?>(null)
        private set
    private var capture: Capture? = null

    internal inner class Capture(
        val slot: MarkerSlot, val view: Geometry, private val down: Offset
    ) {
        val origin = slot.placement.point
        private var last = origin

        fun update(pointer: Offset, release: Boolean) {
            if (capture !== this) return
            val binding = slot.drag ?: return cancel()
            val delta = pointer - down
            // Work in the fixed map frame, retaining the grab offset and all pre-slop movement.
            // Adding in Double also preserves the exact original point for zero movement.
            val x = origin.x + delta.x / view.sx
            val y = origin.y + delta.y / view.sy
            val inside = pointer.x in 0f..view.frame.size.width.toFloat() &&
                pointer.y in 0f..view.frame.size.height.toFloat() && x in 0.0..1.0 && y in 0.0..1.0
            if (!inside) {
                if (release) cancel()
                return
            }
            val point = binding.constrain(UnitPoint(x, y))
            if (point != null && point != last) {
                last = point
                preview = DragPreview(slot, point)
                binding.move(point)
            }
            if (release && capture === this) {
                clear()
                binding.end(last)
            }
        }

        fun cancel() {
            if (capture !== this) return
            clear()
            slot.drag?.cancel()
        }
    }

    fun start(slot: MarkerSlot, view: Geometry, down: Offset): Capture? {
        val binding = slot.drag ?: return null
        if (!slot.active || capture != null || slot.placement.point != binding.origin) return null
        val next = Capture(slot, view, down)
        capture = next
        try {
            binding.start()
        } catch (failure: Throwable) {
            clear()
            throw failure
        }
        return next
    }

    fun changed(slot: MarkerSlot, next: DragBinding<*>?) {
        val current = capture ?: return
        if (current.slot === slot && (next == null || next.origin != current.origin ||
                next.mode != slot.drag?.mode)) current.cancel()
    }

    fun cameraChanged(view: Geometry?) {
        val current = capture ?: return
        if (current.view != view) current.cancel()
    }

    private fun clear() {
        capture = null
        preview = null
    }
}
