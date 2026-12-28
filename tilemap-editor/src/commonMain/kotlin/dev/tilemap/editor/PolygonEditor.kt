package dev.tilemap.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tilemap.*

/**
 * Display the last accepted polygon with editable handles on the selected ring.
 * Observe [PathEditorState.previewIssue] and [GeometryEditor.polygonIssue] for localized feedback.
 *
 * @param state State returned by [rememberPolygonEditing] for this camera.
 * @param id Unique prefix for the fill, paths and handles in the map scene.
 * @param fillColor Accepted fill, retained on rejection and during deferred validation.
 * @param strokeColor Outline of inactive rings.
 * @param activeColor Color of the active ring and its vertex handles.
 * @param width Outline width in density-independent pixels.
 * @param previewColor Color of the proposed edges and selected handle.
 * @param errorColor Color of invalid preview edges, when drawable.
 * @param dragStart Gesture used to capture handles.
 * @param showMidpoints Enable insertion handles, including the closing edge.
 * @param maxVertexHandles Upper bound for vertex handles on the active path. Midpoints are additional.
 * @param minEdgeLength Minimum projected length of an original edge for an insertion handle.
 * @param minHandleSpacing Minimum on-screen distance between handle centers, including midpoints.
 *     Visible selected vertices take priority. Set 0.dp for the previous consecutive window
 *     around the nearest vertex, or combine 0.dp with Int.MAX_VALUE to declare all vertices.
 *     Changes to the handle set take effect after an active drag ends.
 * @param lineRendering Request the shared map canvas or leave renderer selection to the map.
 * @param previewMode Draw moving edges directly or use ordinary map paths for z-order control.
 * @param fillPreview Keep the accepted fill by default, or follow valid drags and reticle edits.
 * @param previewFillColor Optional color of a valid dynamic fill. Defaults to [fillColor].
 * @param label Localized accessible name for each vertex or midpoint on the active ring.
 * @param handle Visual content of each touch target and whether it is selected or being dragged.
 * @param picker Optional replacement for the fixed reticle and its controls.
 */
fun <P : Any, A> MapScope<P>.polygonEditor(
    state: PathEditorState<P, A>,
    id: String = "polygon-editor",
    fillColor: Color = Color(0x401C6AE0),
    strokeColor: Color = Color(0xFF486580),
    activeColor: Color = Color(0xFF164696),
    width: Dp = 3.dp,
    previewColor: Color = Color(0xFF006F56),
    errorColor: Color = Color(0xFFBC1835),
    dragStart: MarkerDragStart = MarkerDragStart.AfterSlop,
    showMidpoints: Boolean = state.handleSettings.value.showMidpoints,
    maxVertexHandles: Int = state.handleSettings.value.maxVertexHandles,
    minEdgeLength: Dp = state.handleSettings.value.minEdgeLength,
    minHandleSpacing: Dp = state.handleSettings.value.minHandleSpacing,
    previewMode: EditorPreviewMode = EditorPreviewMode.Overlay,
    fillPreview: PolygonFillPreview = PolygonFillPreview.Accepted,
    previewFillColor: Color = fillColor,
    lineRendering: EditorLineRendering = EditorLineRendering.SharedCanvas,
    label: (LineHandle<P, A>) -> String = {
        if (it.isMidpoint) state.strings.value.insertAfter(it.index + 1) else state.strings.value.vertex(it.index + 1)
    },
    handle: @Composable (LineHandle<P, A>, Boolean) -> Unit = { info, active ->
        DefaultLineHandle(info.index, info.isMidpoint, if (active) previewColor else activeColor)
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
    val model = state.editor
    val space = requireNotNull(model.polygonSpace) { "Use rememberPolygonEditing with a validated polygon" }
    if (lineRendering == EditorLineRendering.SharedCanvas) useLineCanvas()
    val actual = state.camera.currentSpace ?: return
    require(space.supportsDocument(actual)) { "Use the tile source's space for editing" }

    val geometry = model.geometry
    val holes = geometry.holes.map { it.points }
    if (fillPreview == PolygonFillPreview.Dynamic && model.canEdit) {
        require(previewFillColor.isSpecified) { "Use Color.Transparent to hide the preview fill" }
        polygonWithPreview("$id/fill", geometry.main.points, holes, fillColor, strokeColor, width) {
            state.previewFill(geometry, previewFillColor)
        }
    } else {
        polygon("$id/fill", geometry.main.points, holes, fillColor, strokeColor, width)
    }
    if (model.isReadOnly || model.conflictingRevision != null) return
    polyline("$id/active", state.closedOutline, activeColor, width, zIndex = 1f)
    val overlay = previewMode == EditorPreviewMode.Overlay && state.placement == null
    if (overlay) editorPreview(id, state, width, previewColor, errorColor)
    val op = if (overlay) null else state.operation
    if (op != null) {
        val point = if (op.picking && op.ready) state.camera.center else op.candidate
        val issue = state.previewIssue
        if (issue?.kind != PolygonIssue.Kind.OutOfBounds && issue?.kind != PolygonIssue.Kind.Antimeridian) {
            val color = if (issue == null) previewColor else errorColor
            polyline("$id/preview", listOfNotNull(op.left, point, op.right), color, width, zIndex = 2f)
        }
        if (op.picking) {
            picker(LinePlacement(op.ready, { p ->
                state.operation === op && (if (p == point) issue else state.issueAt(op, p)) == null
            }, { state.finish(op, it) }, { if (state.operation === op) state.cancel() }))
            return
        }
    }
    editHandles(state, id, dragStart, settings, label, handle)
}
