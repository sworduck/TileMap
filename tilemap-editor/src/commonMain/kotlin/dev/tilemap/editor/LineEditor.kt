package dev.tilemap.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tilemap.*

/** Pass these arguments into locationPicker when customizing its buttons or reticle. */
class LinePlacement<P : Any> internal constructor(
    val enabled: Boolean,
    val isAllowed: (P) -> Boolean,
    val confirm: (P) -> Unit,
    val cancel: () -> Unit
)

/**
 * Render one editable line inside TileMap. Pass the map's camera to [rememberLineEditing].
 * During precise placement the picker owns the map and all line handles are hidden.
 *
 * @param state Shared editing state, also available to an external toolbar.
 * @param id Unique key prefix for this editor's lines and handles.
 * @param color Main stroke and default handle color.
 * @param width Width of all path segments.
 * @param previewColor Stroke for the one or two edges currently changing.
 * @param dragStart How to capture a vertex or a midpoint.
 * @param showMidpoints Enable direct insertion by tapping or dragging a midpoint.
 * @param maxVertexHandles Upper bound for vertex handles on the active path. Midpoints are additional.
 * @param minEdgeLength Minimum projected length of an original edge for an insertion handle.
 * @param minHandleSpacing Minimum on-screen distance between handle centers, including midpoints.
 *     Visible selected vertices take priority. Set 0.dp for the previous consecutive window
 *     around the nearest vertex, or combine 0.dp with Int.MAX_VALUE to declare all vertices.
 *     Changes to the handle set take effect after an active drag ends.
 * @param lineRendering Request the shared map canvas or leave renderer selection to the map.
 * @param previewMode Draw moving edges directly or use ordinary map paths for z-order control.
 * @param label Accessible handle label, including its position in the path.
 * @param handle Custom drawing inside a centered touch target. Do not consume gestures here.
 * @param picker Optional replacement for the default locationPicker declaration.
 */
fun <P : Any, A> MapScope<P>.lineEditor(
    state: LineEditorState<P, A>,
    id: String = "line-editor",
    color: Color = Color(0xFF164696),
    width: Dp = 4.dp,
    previewColor: Color = Color(0xFFC34115),
    dragStart: MarkerDragStart = MarkerDragStart.AfterSlop,
    showMidpoints: Boolean = state.handleSettings.value.showMidpoints,
    maxVertexHandles: Int = state.handleSettings.value.maxVertexHandles,
    minEdgeLength: Dp = state.handleSettings.value.minEdgeLength,
    minHandleSpacing: Dp = state.handleSettings.value.minHandleSpacing,
    previewMode: EditorPreviewMode = EditorPreviewMode.Overlay,
    lineRendering: EditorLineRendering = EditorLineRendering.SharedCanvas,
    label: (LineHandle<P, A>) -> String = {
        if (it.isMidpoint) state.strings.value.insertAfter(it.index + 1) else state.strings.value.vertex(it.index + 1)
    },
    handle: @Composable (LineHandle<P, A>, Boolean) -> Unit = { info, active ->
        DefaultLineHandle(info.index, info.isMidpoint, if (active) previewColor else color)
    },
    picker: MapScope<P>.(LinePlacement<P>) -> Unit = { action ->
        val strings = state.strings.value
        locationPicker(enabled = action.enabled, isAllowed = action.isAllowed,
            confirmLabel = strings.confirmTarget, cancelLabel = strings.cancel,
            onCancel = action.cancel, onConfirm = action.confirm)
    }
) {
    require(id.isNotBlank())
    val settings = EditorHandleSettings(maxVertexHandles, showMidpoints, minEdgeLength, minHandleSpacing)
    val editor = state.editor
    require(!state.closed) { "Use polygonEditor for closed paths" }
    if (lineRendering == EditorLineRendering.SharedCanvas) useLineCanvas()
    val path = editor.geometry.main
    val op = state.operation
    val overlay = previewMode == EditorPreviewMode.Overlay && op?.picking != true
    if (overlay && editor.canEdit) editorPreview(id, state, width, previewColor)
    if (op == null) {
        polyline("$id/line", path.points, color, width)
    } else {
        val firstHidden = (op.before.size - 1).coerceAtLeast(0)
        val lastHidden = op.target.index.coerceAtMost(op.path.points.lastIndex - 1)
        if (lastHidden >= firstHidden) {
            polylineWithGap("$id/line", op.path.points, firstHidden..lastHidden, color, width)
        }
        if (!overlay) {
            val point = if (op.picking && op.ready) state.camera.center else op.candidate
            // Never pass an edge crossing the antimeridian to the renderer.
            val preview = if (op.allowed(point)) point else op.target.position
            polyline("$id/preview", listOfNotNull(op.left, preview, op.right), previewColor, width)
        }
        if (op.picking) {
            picker(LinePlacement(op.ready, op::allowed, { state.finish(op, it) }, {
                if (state.operation === op) state.cancel()
            }))
            return
        }
    }
    editHandles(state, id, dragStart, settings, label, handle)
}

internal fun <P : Any, A> MapScope<P>.editHandles(
    state: PathEditorState<P, A>, id: String, dragStart: MarkerDragStart,
    settings: EditorHandleSettings, label: (LineHandle<P, A>) -> String,
    handle: @Composable (LineHandle<P, A>, Boolean) -> Unit
) {
    val editor = state.editor
    if (!editor.canEdit || !state.camera.isReady) return
    val handles = state.handles(settings)
    val version = editor.version
    val highlighted = state.highlightedKey
    for (info in handles) {
        val active = highlighted == info.key
        draggableMarker(
            id = "$id/${info.key}", position = info.position, contentDescription = label(info),
            anchor = Offset(.5f, .5f), dragStart = dragStart,
            zIndex = if (active) 3f else if (info.isMidpoint) 1f else 2f,
            onClick = { state.click(info, version) },
            onDragStart = { state.start(info, version, handles) },
            onDrag = { point -> state.drag(info.key)?.candidate = point },
            onDragCancel = { if (state.drag(info.key) != null) state.cancel() },
            onDragEnd = { point -> state.drag(info.key)?.let { state.finish(it, point) } }
        ) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { handle(info, active) }
        }
    }
}

@Composable
internal fun DefaultLineHandle(index: Int, middle: Boolean, color: Color) {
    val number = (index + 1).toString()
    val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    val diameter = if (middle) 24.dp else ((if (number.length < 3) 32 else 40) * scale).dp.coerceAtMost(48.dp)
    Box(
        Modifier.size(diameter)
            .background(if (middle) color else Color.White, CircleShape)
            .padding(if (middle) 2.dp else 3.dp)
            .background(if (middle) Color.White else color, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (middle) {
            Canvas(Modifier.size(12.dp)) {
                drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx())
                drawLine(color, Offset(center.x, 0f), Offset(center.x, size.height), 2.dp.toPx())
            }
        } else {
            // Fit the actual font metrics within the handle, retaining the full spoken label.
            BasicText(number, Modifier.padding(horizontal = 2.dp),
                style = TextStyle(Color.White, 13.sp, FontWeight.Bold),
                autoSize = TextAutoSize.StepBased(minFontSize = 2.sp, maxFontSize = 13.sp, stepSize = .5.sp),
                maxLines = 1, softWrap = false)
        }
    }
}
