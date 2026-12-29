package dev.tilemap.sources

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlinx.coroutines.launch

private val chamonix = GeoPoint(45.92, 6.87)
private const val initialZoom = 11.0

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { SourceMap() }
    }
}

@Composable
private fun SourceMap() {
    var base by rememberSaveable { mutableStateOf(Base.OSM) }
    var labels by rememberSaveable { mutableStateOf(false) }
    val camera = rememberTileMapState(chamonix, initialZoom)
    val source = rememberBase(base)
    val places = if (labels) rememberLabels() else null
    val overlay = rememberTileOverlayState()
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().background(Color.White).safeDrawingPadding()) {
        BaseSwitcher(base) { base = it }
        Box(Modifier.fillMaxWidth().weight(1f).background(Color(0xFFE2EBEE))) {
            // Remount the drawing surface to avoid mixing the old and new provider's imagery.
            // The camera belongs to the screen and survives both a switch and a rotation.
            key(base) {
                TileMap(
                    tileSource = source, state = camera,
                    modifier = Modifier.fillMaxSize(),
                    loading = TileLoading(parallelism = 2)
                ) {
                    if (places != null) tileOverlay("places", places, state = overlay)
                }
            }
            Canvas(Modifier.size(12.dp).align(Alignment.Center)) {
                drawCircle(Ink)
                drawCircle(Color.White, radius = 5.dp.toPx(), style = Stroke(2.dp.toPx()))
            }
            MapZoomButtons(camera, Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
                zoomInLabel = "Приблизить", zoomOutLabel = "Отдалить")
            Box(Modifier.align(Alignment.TopStart).padding(12.dp)) {
                LabelsToggle(labels) { labels = !labels }
            }
            ViewPosition(camera, Modifier.align(Alignment.BottomCenter).padding(10.dp)) {
                scope.launch { if (camera.isReady) camera.moveTo(chamonix, initialZoom) }
            }
        }
        InfoPanel(base, camera, if (labels) overlay else null)
    }
}
