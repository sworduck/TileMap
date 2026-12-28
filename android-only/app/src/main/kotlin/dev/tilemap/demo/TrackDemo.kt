package dev.tilemap.demo

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import dev.tilemap.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.*

private val ink = Color(0xFF172D40)
private val pine = Color(0xFF126452)
private val paper = Color(0xFFFAF9F5)
private val curved = RoundedCornerShape(16.dp)
private const val X = 19760
private const val Y = 10240
private val earth = WebMercatorSpace(15..18)

private fun location(x: Double, y: Double) =
    earth.unproject(UnitPoint((X + x/1024) / 32768, (Y + y/1024) / 32768))

// A local replay. Each sample is independent of the current camera.
private val samples = buildList {
    val bends = listOf(222 to 855, 222 to 711, 392 to 711, 392 to 444,
        560 to 390, 725 to 390, 725 to 194, 560 to 194, 560 to 390, 725 to 390, 881 to 563)
    for ((a, b) in bends.zipWithNext()) {
        for (i in 0 until 10) add(location(a.first + (b.first - a.first)*i/10.0,
            a.second + (b.second - a.second)*i/10.0))
    }
    add(location(881.0, 563.0))
}

/** Local Web Mercator scale at the fix. Intended for small accuracy distances. */
internal fun radiusPixels(latitude: Double, zoom: Double, meters: Double, tileSize: Int = 256): Float {
    require(meters.isFinite() && meters >= 0 && tileSize > 0)
    val parallel = cos(latitude.coerceIn(-85.05112878, 85.05112878) * PI / 180)
    return (meters * tileSize * 2.0.pow(zoom) / (2 * PI * 6378137 * parallel)).toFloat()
}

@Composable
internal fun AccuracyOverlay(
    state: TileMapState<GeoPoint>, fix: GeoPoint?, meters: Double, color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier.clipToBounds()) {
        val center = state.pointToScreen(fix ?: return@Canvas) ?: return@Canvas
        val r = radiusPixels(fix.latitude, state.zoom, meters)
        if (r <= 0 || !r.isFinite()) return@Canvas
        val edge = 1.5.dp.toPx()
        val dx = maxOf(abs(center.x), abs(center.x - size.width))
        val dy = maxOf(abs(center.y), abs(center.y - size.height))
        val fill = color.copy(alpha = .16f)
        if (r - edge > hypot(dx, dy)) drawRect(fill)
        else {
            drawCircle(fill, r, center)
            drawCircle(color.copy(alpha = .75f), r, center, style = Stroke(edge))
        }
    }
}

@Composable
private fun Control(text: String, enabled: Boolean = true, active: Boolean = true, action: () -> Unit) {
    Box(Modifier.clip(curved).background(if (active && enabled) pine else Color(0xFFE5ECE8))
        .clickable(enabled = enabled, role = Role.Button, onClick = action)
        .defaultMinSize(48.dp,48.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        BasicText(text, style = TextStyle(when {
            !enabled -> Color(0xFF657770)
            active -> Color.White
            else -> ink
        }, 15.sp, FontWeight.SemiBold), maxLines = 1)
    }
}

@Composable
internal fun TrackDemo(read: (String) -> ByteArray, modifier: Modifier = Modifier) {
    val source = remember(read) {
        TileSource("replay", earth) { tile ->
            val level = tile.z - 15
            val x = tile.x - (X shl level)
            val y = tile.y - (Y shl level)
            if (x in 0 until (1 shl level) && y in 0 until (1 shl level))
                read("city/$level/$x/$y.png") else null
        }
    }
    val camera = rememberTileMapState(location(512.0,512.0), 16.85)
    val scope = rememberCoroutineScope()
    var count by rememberSaveable { mutableIntStateOf(1) }
    var playing by remember { mutableStateOf(false) }
    var alternate by rememberSaveable { mutableStateOf(false) }
    val points = remember(count) { samples.take(count) }
    val current = points.lastOrNull()
    val bounds = remember(points) { earth.routeBounds(points) }
    LaunchedEffect(playing) {
        if (playing) {
            while (count < samples.size) {
                delay(140)
                if (!playing) break
                count++
            }
            playing = false
        }
    }
    val accent = if (alternate) Color(0xFF7538B4) else Color(0xFF0766BF)
    val line = if (alternate) Color(0xFF7839B7) else Color(0xFFAC3820)
    val style = TileMapDefaults.style.copy(markerColor = accent, lineColor = line,
        background = Color(0xFFE5ECE8), lineWidth = if (alternate) 7.dp else 4.dp)
    TileMapTheme(style, marker = {
        val shape = if (alternate) RoundedCornerShape(6.dp) else CircleShape
        Box(Modifier.size(25.dp).background(TileMapDefaults.style.markerColor, shape)
            .border(3.dp, Color.White, shape))
    }) {
        BoxWithConstraints(modifier.fillMaxWidth().clip(curved)) {
            val compact = maxHeight < 380.dp
            val panel = if (compact) 64.dp else 140.dp
            val margin = (minOf(maxHeight - panel, maxWidth) / 6).coerceIn(0.dp, 26.dp)
            TileMap(source, state = camera, contentPadding = PaddingValues(bottom = panel)) {
                polyline("trail", points)
                if (current != null) marker("fix", current, anchor = Offset(.5f,.5f),
                    contentDescription = "Текущая позиция")
            }
            AccuracyOverlay(camera, current, 42.0, accent, Modifier.matchParentSize())
            Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Control("−", camera.isReady && camera.zoom > 15) { scope.launch { camera.zoomOut() } }
                Control("+", camera.isReady && camera.zoom < 18) { scope.launch { camera.zoomIn() } }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(panel)
                .background(paper.copy(alpha = .96f)).pointerInput(Unit) {
                    awaitPointerEventScope { while (true) awaitPointerEvent() }
                }.padding(vertical = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
                if (!compact) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                        BasicText("Трек  ·  $count / ${samples.size}", Modifier.weight(1f),
                            style = TextStyle(ink, 16.sp, FontWeight.Bold))
                        BasicText("Точность ±42 м", style = TextStyle(pine, 14.sp))
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Control(if (playing) "Пауза" else if (count == samples.size) "Заново" else "Старт") {
                        if (!playing && count == samples.size) count = 1
                        playing = !playing
                    }
                    Control("Показать маршрут", bounds != null && camera.isReady) {
                        if (bounds != null) scope.launch { if (camera.isReady) camera.fitBounds(bounds, margin) }
                    }
                    Control("Стиль", active = alternate) { alternate = !alternate }
                    Control("Сброс", active = false) { playing = false; count = 0 }
                    if (compact) BasicText("$count / ${samples.size}", style = TextStyle(ink, 14.sp))
                }
                if (!compact) BasicText("Локальная запись  ·  Масштаб меняете вы",
                    Modifier.padding(start = 8.dp), style = TextStyle(ink, 13.sp))
            }
        }
    }
}
