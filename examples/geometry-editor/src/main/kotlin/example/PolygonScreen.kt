package example

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.editor.*
import dev.tilemap.editor.PolygonIssue.Kind
import kotlin.math.roundToInt

private fun rectangle(x: Double, y: Double, w: Double, h: Double) = listOf(
    PixelPoint(x,y), PixelPoint(x+w,y), PixelPoint(x+w,y+h), PixelPoint(x,y+h)
)

private val parcel = rectangle(684.0, 614.0, 680.0, 820.0)
private val cutouts = listOf(
    rectangle(844.0, 734.0, 360.0, 212.0),
    rectangle(844.0, 1102.0, 360.0, 212.0)
)

private fun ringName(index: Int) = if (index == 0) "Контур" else "Вырез $index"

private fun message(issue: PolygonIssue) = when (issue.kind) {
    Kind.TooShort -> "Оставьте хотя бы три вершины."
    Kind.OutOfBounds -> "Точка за пределами карты."
    Kind.Antimeridian -> "Ребро пересекает границу карты."
    Kind.Duplicate -> "Две вершины совпали. Разведите точки."
    Kind.Degenerate -> "У контура нет площади. Сдвиньте точку в сторону."
    Kind.Backtrack -> "Соседние рёбра наложились друг на друга."
    Kind.SelfContact -> "Контур пересекает или касается сам себя."
    Kind.RingContact -> "Границы не должны касаться или пересекаться."
    Kind.Outside -> "Вырез должен оставаться внутри участка."
    Kind.Nested -> "Один вырез оказался внутри другого."
}

val parcelSpace = PixelSpace("plan", 2048, 2048, 4)
val initialParcel = EditGeometry.polygon(parcel, cutouts)

/** A parcel with two holes. The host owns persistence and navigation. */
@Composable
fun PolygonScreen(
    read: (String) -> ByteArray,
    session: EditorSession<PixelPoint, Unit>,
    backHandler: @Composable (Boolean, () -> Unit) -> Unit,
    onSwitch: () -> Unit,
    onReload: () -> Unit
) {
    val source = remember(read) {
        TileSource("city", parcelSpace) { t -> read("${t.z}/${t.x}/${t.y}.png") }
    }
    val camera = rememberTileMapState(PixelPoint(1024.0,1024.0), 3.0)
    val editor = session.editor
    val editing = rememberPolygonEditing(editor, camera)
    val issue = if (editing.inProgress) editing.previewIssue else editor.polygonIssue
    var dynamicFill by rememberSaveable { mutableStateOf(false) }
    var initiallyFitted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(camera.isReady) {
        if (camera.isReady && !initiallyFitted) {
            camera.fitBounds(MapBounds(parcel[0], parcel[2]), padding = 32.dp)
            initiallyFitted = true
        }
    }
    EditorFrame("Редактор участка", session, editing, backHandler, onSwitch, onReload,
        pointText = { "${it.x.roundToInt()}, ${it.y.roundToInt()} px" },
        ringName = ::ringName, feedback = issue?.let(::message), ringActions = {
            EditorButton("Заливка", editing.canAct, chosen = dynamicFill, accessibleName = "Динамическая заливка") {
                dynamicFill = !dynamicFill
            }
        }) { modifier ->
        TileMap(source, state = camera, modifier = modifier,
            onMapClick = { if (editing.canAct) editing.selectPath(editing.path.id) }) {
            val fill = if (dynamicFill) PolygonFillPreview.Dynamic else PolygonFillPreview.Accepted
            polygonEditor(editing, fillPreview = fill, label = {
                if (it.isMidpoint) "Вставить после точки ${it.index + 1}" else "Вершина ${it.index + 1}"
            }, picker = { action ->
                locationPicker(confirmLabel = "Применить", cancelLabel = "Отмена", enabled = action.enabled,
                    isAllowed = action.isAllowed, onCancel = action.cancel, onConfirm = action.confirm)
            })
        }
    }
}
