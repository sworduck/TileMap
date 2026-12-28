package example

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.editor.*

/** A real GPS sample may have elevation. An inserted waypoint has no measured elevation. */
data class Sample(val elevationMeters: Double?)

/** Keep the returned model in the application. Preserve IDs from the GPX import or database. */
fun trackModel(points: List<Vertex<GeoPoint, Sample>>, revision: Long, space: MapSpace<GeoPoint>) =
    GeometryEditor(EditGeometry.line(VertexPath("route", points)), lineSpace = space, baseRevision = revision) { draft ->
        if (draft.main.vertices.size > 5000) "Route limit reached" else null
    }

/** Optional replacement for MapScreen. The original app still launches the full lifecycle example. */
@Composable
fun CustomTrack(
    source: TileSource<GeoPoint>,
    camera: TileMapState<GeoPoint>,
    session: EditorSession<GeoPoint, Sample>
) {
    val model = session.editor
    val state = rememberLineEditing(model, camera, createVertex = { _, _, position ->
        Vertex(model.newVertexId(), position, Sample(null))
    })
    Column(Modifier.fillMaxSize()) {
        TileMap(source, state = camera, modifier = Modifier.weight(1f)) {
            lineEditor(state, color = Color(0xFF006D62), width = 5.dp,
                label = { if (it.isMidpoint) "Add waypoint" else "Waypoint " + (it.index + 1) },
                handle = { handle, selected ->
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        val color = if (selected) Color(0xFFA93300) else Color(0xFF006D62)
                        Box(Modifier.size(if (handle.isMidpoint) 14.dp else 26.dp).background(color, CircleShape))
                    }
                })
        }
        val error = if (model.conflictingRevision != null) "Reload the new route before saving"
            else session.saveError ?: model.errorMessage
        if (error != null) BasicText(error)
        Row {
            EditorButton("Undo", state.canUndo) { state.undo() }
            EditorButton("Redo", state.canRedo) { state.redo() }
            EditorButton("Save", state.canSave, primary = true) { if (state.canSave) session.save() }
        }
    }
}
