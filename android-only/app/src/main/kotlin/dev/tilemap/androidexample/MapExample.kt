package dev.tilemap.androidexample

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import dev.tilemap.MapBounds
import dev.tilemap.TileMapBehavior
import dev.tilemap.GeoPoint
import dev.tilemap.TileMap
import dev.tilemap.TileMapStyle
import dev.tilemap.rememberTileMapState
import dev.tilemap.xyzTileSource
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

private val ink = Color(0xFF172D40)
private val green = Color(0xFF126452)
private val paper = Color(0xFFFAF9F5)

private data class Place(val key: String, val title: String, val point: GeoPoint)
private val gate = Place("A", "Вход", GeoPoint(55.0, -88.0))
private val cafe = Place("B", "Кафе", GeoPoint(0.0, 0.0))
private val park = Place("C", "Парк", GeoPoint(-50.0, 80.0))
private val first = listOf(cafe, park)
private val filtered = listOf(
    park.copy(title = "Сад"),
    cafe.copy(title = "Кафе у реки", point = GeoPoint(35.0, 48.0)),
    Place("D", "Причал", GeoPoint(-36.0, -70.0))
)

@Composable
internal fun MapExample(read: (String) -> ByteArray, explore: () -> Unit, inspect: () -> Unit) {
    val state = rememberTileMapState(GeoPoint(0.0, 0.0), zoom = 2.0)
    val scope = rememberCoroutineScope()
    var gestures by rememberSaveable { mutableStateOf(true) }
    var selection by remember { mutableStateOf<GeoPoint?>(null) }
    var area by remember { mutableStateOf<MapBounds<GeoPoint>?>(null) }
    var palette by rememberSaveable { mutableStateOf("A") }
    var group by rememberSaveable { mutableIntStateOf(0) }
    var chosen by remember { mutableStateOf<Place?>(null) }
    var presses by remember { mutableIntStateOf(0) }
    val choose: (Place) -> Unit = {
        chosen = it
        presses++
        selection = it.point
    }
    var failed by remember { mutableStateOf(false) }
    val offline = remember { AtomicBoolean(false) }
    val prefix = if (palette == "A") "" else "B/"
    val source = xyzTileSource(id = palette, zoomRange = 0..2) { tile ->
        if (offline.get()) error("Simulated outage")
        read("$prefix${tile.z}/${tile.x}/${tile.y}.png")
    }

    val compact = LocalConfiguration.current.screenHeightDp < 500
    Column(
        Modifier.fillMaxSize().background(paper).safeDrawingPadding().padding(if (compact) 6.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 12.dp)
    ) {
        if (!compact) Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText("TileMap", Modifier.weight(1f), TextStyle(ink, 26.sp, FontWeight.Bold))
            Button("Маршрут", click = explore)
            Spacer(Modifier.width(8.dp))
            Button("Все тайлы", click = inspect)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (name in listOf("A", "B")) {
                Button("Сетка $name", selected = palette == name) {
                    palette = name
                }
            }
            Button("Жесты", selected = gestures) { gestures = !gestures }
            Button(when (group) { 1 -> "A B C"; 2 -> "C B D"; else -> "Метки" }, selected = group != 0) {
                group = (group + 1) % 3
                chosen = null
                selection = null
            }
            if (compact) Button("Маршрут", click = explore)
            if (compact) Button("Все тайлы", click = inspect)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(18.dp))) {
            val margin = ((maxHeight - 64.dp) / 4).coerceIn(0.dp, 12.dp)
            TileMap(
                tileSource = source,
                state = state,
                contentPadding = PaddingValues(bottom = 64.dp),
                behavior = TileMapBehavior(panEnabled = gestures, zoomEnabled = gestures),
                style = TileMapStyle(background = Color(0xFFE6ECE9)),
                onMapClick = { chosen = null; selection = it },
                onViewportIdle = { area = it.bounds },
                onTileError = { failed = true }
            ) {
                if (group == 1) {
                    marker(gate.key, gate.point, contentDescription = gate.title, onClick = { choose(gate) })
                }
                if (group != 0) {
                    markers(
                        items = if (group == 1) first else filtered,
                        key = { it.key },
                        position = { it.point },
                        anchor = Offset(.5f, .5f),
                        zIndex = { if (chosen?.key == it.key) 1f else 0f },
                        contentDescription = { it.title },
                        onClick = choose
                    ) { place ->
                        val active = chosen?.key == place.key
                        Box(Modifier.size(48.dp).padding(3.dp)
                            .background(if (active) ink else green, CircleShape)
                            .border(3.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                            BasicText(place.key, style = TextStyle(Color.White, 18.sp, FontWeight.Bold))
                        }
                    }
                }
            }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(paper.copy(alpha = 0.96f))
                .height(64.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                Button("−", enabled = state.isReady && state.zoom > 0) { scope.launch { state.zoomOut() } }
                Button("Обзор", enabled = state.isReady) {
                    scope.launch {
                        state.fitBounds(MapBounds(GeoPoint(85.0, -180.0), GeoPoint(-85.0, 180.0)), margin)
                    }
                }
                Button("+", enabled = state.isReady && state.zoom < 2) { scope.launch { state.zoomIn() } }
                Button("Центр", enabled = state.isReady) {
                    scope.launch { state.animateTo(selection ?: GeoPoint(0.0, 0.0), 2.0) }
                }
            }
        }
        BasicText(
            String.format(Locale.ROOT, "Центр  %.3f°, %.3f°     z  %.2f",
                state.center.latitude, state.center.longitude, state.zoom),
            style = TextStyle(ink, 15.sp, FontWeight.Medium)
        )
        BasicText(
            if (failed) "Сбой загрузки. Повторите запрос."
            else if (!state.isViewportSettled || area == null) "Обновляем границы карты…"
            else if (chosen != null) "${chosen?.title}  ·  Нажатий $presses"
            else if (group != 0 && selection == null) "Выберите метку. Кнопка со списком букв меняет набор точек."
            else selection?.let {
                String.format(Locale.ROOT, "Точка  %.3f°, %.3f°\nНажмите «Центр», чтобы перейти к ней.",
                    it.latitude, it.longitude)
            } ?: "Нажмите на карту, чтобы выбрать точку. «Обзор» покажет всю карту.",
            style = TextStyle(if (failed) Color(0xFFA4361A) else ink, 15.sp),
            minLines = if (compact) 1 else 2,
            maxLines = if (compact) 1 else 2
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button("Сбой загрузки", enabled = state.isReady && !failed) {
                offline.set(true)
                state.reloadTiles()
            }
            Button(if (failed) "Повторить" else "Обновить", selected = true, enabled = state.isReady) {
                offline.set(false)
                failed = false
                state.reloadTiles()
            }
        }
    }
}

@Composable
private fun Button(label: String, selected: Boolean = false, enabled: Boolean = true, click: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(12.dp))
            .background(if (selected) green else Color(0xFFE6ECE9))
            .clickable(enabled = enabled, role = Role.Button, onClick = click)
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp).padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        val color = if (selected) Color.White else ink
        BasicText(label, style = TextStyle(color.copy(alpha = if (enabled) 1f else 0.5f), 15.sp, FontWeight.SemiBold))
    }
}
