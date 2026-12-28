package dev.tilemap.editor

import androidx.compose.ui.graphics.Color
import dev.tilemap.PolygonVertexPreview

/** Which polygon interior to display while dragging a handle or using the reticle. */
enum class PolygonFillPreview {
    /** Retain the accepted fill and preview only the changed edges. */
    Accepted,

    /** Follow a geometrically valid proposal. Fall back to the accepted fill on invalid edits. */
    Dynamic
}

// Read the proposed position in the shape's draw pass, outside the map scene builder.
internal fun <P : Any, A> PathEditorState<P, A>.previewFill(
    accepted: EditGeometry<P, A>, color: Color
): PolygonVertexPreview<P>? {
    val op = operation ?: return null
    if (editor.geometry !== accepted || !op.ready || previewIssue != null) return null
    val inserting = op.target.isMidpoint
    return PolygonVertexPreview(
        index = op.target.index + if (inserting) 1 else 0,
        position = if (op.picking) camera.center else op.candidate,
        ring = pathIndex,
        insert = inserting,
        fillColor = color
    )
}
