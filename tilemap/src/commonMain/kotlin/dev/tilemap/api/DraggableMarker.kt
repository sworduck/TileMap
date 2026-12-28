package dev.tilemap

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import dev.tilemap.internal.scene.DragHandlers
import dev.tilemap.internal.scene.DraggableMarkers

/** Determines when a [draggableMarker] takes ownership of a single pointer. */
enum class MarkerDragStart {
    /** Hold the marker for the system long-press timeout. Moving sooner pans the map. */
    LongPress,

    /** Start as soon as movement exceeds the system touch threshold. Useful for edit handles. */
    AfterSlop
}

/**
 * Displays a movable Compose marker. Import `dev.tilemap.draggableMarker` inside [TileMap].
 *
 * The map draws the preview. Keep [position] unchanged until [onDragEnd], then update it
 * synchronously to accept the drop. Ignoring the result restores the supplied position.
 * Use [onDrag] to preview connected geometry separately. Every started drag ends once with
 * [onDragEnd] or [onDragCancel]. A second pointer after capture, an out-of-bounds release,
 * changing the camera or committed point, disabling drag or removing the marker cancels it.
 *
 * @param P Coordinate type shared by the marker and the tile source.
 * @param id Stable, non-blank ID unique in this map.
 * @param position Committed coordinate of the icon's anchor.
 * @param contentDescription Localized label. A blank label uses [LocalMapStrings] while interactive. Use [onClick] to offer keyboard and
 *     accessibility users an alternative such as a position picker.
 * @param onDragEnd Receives the final accepted coordinate on release, including the last pointer movement.
 * @param anchor Fraction of the icon aligned with [position], measured from its top left.
 * @param zIndex Drawing and hit priority among markers. Higher values win.
 * @param dragEnabled Set to false for read-only mode. The click action remains available.
 * @param dragStart Gesture used to start dragging. Defaults to a long press.
 * @param constrainPosition Optional synchronous snap or clamp in source coordinates. Return null
 *     to keep the last accepted position. Called on the UI thread, including at drop.
 * @param onDragStart Called with the original position when the pointer is captured.
 * @param onDrag Called when the accepted preview position changes. Avoid expensive work here.
 * @param onDragCancel Called after the preview is discarded. Clear any application preview here.
 * @param onClick Optional short tap, keyboard or accessibility action. Never fired by a drag.
 * @param content Composable icon. Defaults to the current map's themed marker.
 */
fun <P : Any> MapScope<P>.draggableMarker(
    id: String,
    position: P,
    contentDescription: String,
    onDragEnd: (P) -> Unit,
    anchor: Offset = Offset(0.5f, 1f),
    zIndex: Float = 0f,
    dragEnabled: Boolean = true,
    dragStart: MarkerDragStart = MarkerDragStart.LongPress,
    constrainPosition: ((P) -> P?)? = null,
    onDragStart: ((P) -> Unit)? = null,
    onDrag: ((P) -> Unit)? = null,
    onDragCancel: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit = { ThemedMapMarker() }
) {
    if (!dragEnabled) {
        marker(id, position, anchor, zIndex, contentDescription, onClick, content)
        return
    }
    @Suppress("UNCHECKED_CAST")
    val host = this as? DraggableMarkers<P> ?: error("Use draggableMarker inside TileMap")
    host.addDraggable(id, position, anchor, zIndex, contentDescription, onClick, content,
        DragHandlers(dragStart, constrainPosition, onDragStart, onDrag, onDragEnd, onDragCancel))
}
