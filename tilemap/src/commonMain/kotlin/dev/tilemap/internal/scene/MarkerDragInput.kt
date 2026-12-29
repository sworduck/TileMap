package dev.tilemap.internal.scene

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.*
import dev.tilemap.MarkerDragStart
import dev.tilemap.internal.camera.Geometry

/**
 * Reserve DOWN from tap detection, but leave motion to the transform detector until capture.
 * MapUI deliberately observes consumed downs and stops when a later change is consumed.
 */
internal suspend fun AwaitPointerEventScope.handleMarkerDrag(
    down: PointerInputChange,
    slot: MarkerSlot,
    hits: MarkerHits,
    minimum: Size,
    router: EventRouter,
    geometry: () -> Geometry?
) {
    val mode = slot.drag?.mode ?: return
    val view = geometry() ?: return
    val original = slot.placement.point
    down.consume()
    val timeout = viewConfiguration.longPressTimeoutMillis
    val slop = viewConfiguration.touchSlop
    var trigger: PointerInputChange? = null
    val stopped = withTimeoutOrNull(if (mode == MarkerDragStart.LongPress) timeout else Long.MAX_VALUE / 2) {
        while (true) {
            val change = awaitPointerEvent().changes.singleOrNull() ?: break
            if (change.id != down.id || change.isConsumed) break
            val moved = (change.position - down.position).getDistance() > slop
            if (!change.pressed) {
                change.consume()
                if (!moved && change.uptimeMillis - down.uptimeMillis < timeout &&
                    hits.at(change.position, minimum) === slot) router.activate(slot)
                break
            }
            if (moved) {
                if (mode == MarkerDragStart.AfterSlop) trigger = change
                break
            }
            if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed }) break
        }
        trigger == null
    }
    // Timeout starts LongPress. Movement before that timeout goes to the camera or scroll parent.
    if (stopped == true || slot.drag?.mode != mode || slot.placement.point != original ||
        view != geometry() || !router.isCurrent(slot)) return
    val capture = router.drag.start(slot, view, down.position) ?: return
    try {
        trigger?.let {
            it.consume()
            capture.update(it.position, release = false)
        }
        while (true) {
            val changes = awaitPointerEvent().changes
            val change = changes.singleOrNull()
            if (change == null || change.id != down.id || change.isConsumed || view != geometry()) {
                capture.cancel()
                changes.forEach { it.consume() }
                if (changes.any { it.pressed }) consumeRemainder()
                return
            }
            change.consume()
            capture.update(change.position, release = !change.pressed)
            if (!change.pressed) return
        }
    } finally {
        // Includes Android ACTION_CANCEL, pointer-input restart and disposal.
        capture.cancel()
    }
}

private suspend fun AwaitPointerEventScope.consumeRemainder() {
    do {
        val changes = awaitPointerEvent().changes
        changes.forEach { it.consume() }
    } while (changes.any { it.pressed })
}
