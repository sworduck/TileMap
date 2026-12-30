package example

import androidx.compose.runtime.*
import dev.tilemap.*
import dev.tilemap.editor.*
import kotlin.math.roundToInt

val initialTrack = EditGeometry.line(listOf(
    GeoPoint(-19.0, -64.0), GeoPoint(22.0, -27.0),
    GeoPoint(-19.0, 14.0), GeoPoint(18.0, 60.0)
))

/** The host owns persistence and navigation. One camera and gesture binding per visible map. */
@Composable
fun MapScreen(
    read: (String) -> ByteArray,
    session: EditorSession<GeoPoint, Unit>,
    backHandler: @Composable (Boolean, () -> Unit) -> Unit,
    onSwitch: () -> Unit,
    onReload: () -> Unit
) {
    val source = remember(read) { xyzTileSource("city", 0..3) { t -> read("${t.z}/${t.x}/${t.y}.png") } }
    val camera = rememberTileMapState(GeoPoint(0.0,0.0),3.0)
    val editor = session.editor
    var warning by remember(editor, editor.version, editor.selection) { mutableStateOf<String?>(null) }
    val editing = rememberLineEditing(editor, camera, onResult = { result ->
        warning = when (result) {
            EditResult.DuplicatePoint -> "Соседние точки совпадают"
            EditResult.Rejected -> editor.errorMessage ?: "Выберите другое положение точки"
            else -> null
        }
    })
    EditorFrame("Редактор трека", session, editing, backHandler, onSwitch, onReload,
        pointText = { "${degrees(it.latitude)}, ${degrees(it.longitude)}" },
        feedback = warning.takeUnless { editing.inProgress }) { modifier ->
        TileMap(source, state = camera, modifier = modifier, onMapClick = {
            if (editing.canAct) {
                warning = null
                editor.select(null)
            }
        }) {
            lineEditor(editing, label = {
                if (it.isMidpoint) "Вставить после точки ${it.index + 1}" else "Вершина ${it.index + 1}"
            }, picker = { action ->
                locationPicker(confirmLabel = "Применить", cancelLabel = "Отмена", enabled = action.enabled,
                    isAllowed = action.isAllowed, onCancel = action.cancel, onConfirm = action.confirm)
            })
        }
    }
}

private fun degrees(value: Double) = ((value * 100000).roundToInt() / 100000.0).toString() + "°"
