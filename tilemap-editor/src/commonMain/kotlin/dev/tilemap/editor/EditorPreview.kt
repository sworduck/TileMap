package dev.tilemap.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import dev.tilemap.MapScope
import dev.tilemap.drawOverlay

/** Chooses how map paths are drawn independently of the moving-edge preview. */
enum class EditorLineRendering {
    /** Request one canvas for all polylines on this map. Explicit renderers take priority. */
    SharedCanvas,

    /** Leave renderer selection to the map, other editors and layers. */
    MapDefault
}

/** How to paint the adjacent edges during a handle drag. The reticle always uses map paths. */
enum class EditorPreviewMode {
    /** Draw above map paths and below handles, following the current candidate in the draw pass. */
    Overlay,

    /** Use a regular map path when the preview must respect other paths' zIndex. */
    Polyline
}

internal fun <P : Any, A> MapScope<P>.editorPreview(
    id: String, state: PathEditorState<P, A>, width: Dp, color: Color, errorColor: Color = color
) {
    drawOverlay("$id/preview") {
        val op = state.operation?.takeUnless { it.picking } ?: return@drawOverlay
        val issue = if (state.closed) state.previewIssue else null
        if (issue?.kind == PolygonIssue.Kind.OutOfBounds || issue?.kind == PolygonIssue.Kind.Antimeridian) {
            return@drawOverlay
        }
        val point = if (state.closed || op.allowed(op.candidate)) op.candidate else op.target.position
        val camera = state.camera
        val middle = camera.pointToScreen(point) ?: return@drawOverlay
        val left = op.left?.let { camera.pointToScreen(it) ?: return@drawOverlay }
        val right = op.right?.let { camera.pointToScreen(it) ?: return@drawOverlay }
        val edge = Path().apply {
            if (left == null) moveTo(middle.x, middle.y) else {
                moveTo(left.x, left.y)
                lineTo(middle.x, middle.y)
            }
            if (right != null) lineTo(right.x, right.y)
        }
        drawPath(edge, if (issue == null) color else errorColor,
            style = Stroke(width.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
