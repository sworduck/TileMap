package example

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.editor.*

private fun box(x: Double, y: Double, w: Double, h: Double) = listOf(
    PixelPoint(x, y), PixelPoint(x + w, y), PixelPoint(x + w, y + h), PixelPoint(x, y + h)
)

/** Offline example. The host keeps results in memory for this screen only. */
@Composable
fun SimpleScreen(openParcel: Boolean, read: (String) -> ByteArray) {
    val plan = remember { PixelSpace("plan", 2048, 2048, 4) }
    var showPlan by remember { mutableStateOf(true) }
    val source = remember(showPlan) {
        if (!showPlan) TileSource("geometry-only", plan) { null }
        else TileSource("city", plan) { t ->
            read(t.z.toString() + "/" + t.x + "/" + t.y + ".png")
        }
    }
    var track by remember { mutableStateOf(box(760.0, 740.0, 520.0, 568.0)) }
    var outer by remember { mutableStateOf(box(684.0, 614.0, 680.0, 820.0)) }
    var holes by remember { mutableStateOf(listOf(box(844.0, 734.0, 360.0, 212.0), box(844.0, 1102.0, 360.0, 212.0))) }
    var polygon by remember { mutableStateOf(openParcel) }
    var create by remember { mutableStateOf(false) }
    var summary by remember { mutableStateOf<String?>(null) }
    fun open(parcel: Boolean, new: Boolean) {
        polygon = parcel
        create = new
        summary = null
    }
    val cancel = { summary = "Canceled" }
    Column(Modifier.fillMaxSize().background(Color.White).windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (summary == null) {
            Row(Modifier.fillMaxWidth().padding(6.dp)) {
                EditorButton(if (showPlan) "Hide plan" else "Show plan") { showPlan = !showPlan }
            }
        }
        // A base layer can change while the document and its undo/redo history stay open.
        when {
            summary != null -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText(summary.orEmpty())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditorButton("Edit line") { open(false, false) }
                    EditorButton("Edit parcel") { open(true, false) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditorButton("Draw line") { open(false, true) }
                    EditorButton("Draw parcel") { open(true, true) }
                }
            }
            polygon -> PolygonEditorMap(source, if (create) emptyList() else outer,
                if (create) emptyList() else holes, sessionKey = "parcel", onCancel = cancel) { shell, cutouts ->
                outer = shell
                holes = cutouts
                summary = "Parcel · " + shell.size + " points · holes " + cutouts.map { it.size }
            }
            else -> LineEditorMap(source, if (create) emptyList() else track, sessionKey = "track", onCancel = cancel) {
                track = it
                summary = "Line · " + it.size + " points"
            }
        }
    }
}
