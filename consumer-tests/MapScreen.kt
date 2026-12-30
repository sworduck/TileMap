package example

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tilemap.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private data class Stop(val id: String, val name: String, val point: GeoPoint)
private val start = GeoPoint(34.0, -48.0)
private val center = GeoPoint(0.0, 0.0)
private val stops = listOf(Stop("park", "Парк", GeoPoint(8.0, 27.0)), Stop("garden", "Сад", GeoPoint(8.0, 30.0)))
private val ink = Color(0xFF142E35)
private val accent = Color(0xFF006E66)

@Composable
fun MapScreen(read: (String) -> ByteArray) {
    val source = remember(read) { xyzTileSource("local", 0..2) { t -> read("${t.z}/${t.x}/${t.y}.png") } }
    val state = rememberTileMapState(center, 2.0)
    val scope = rememberCoroutineScope()
    var choice by rememberSaveable { mutableStateOf("Выберите метку") }
    var visible by rememberSaveable { mutableStateOf(true) }
    val groups = rememberMarkerClusters(state, stops, Stop::id, Stop::point,
        contentDescription = Stop::name, onItemClick = { choice = it.name },
        onClusterClick = { choice = it.items.joinToString(" и ") { place -> place.name } })
    val side = with(LocalDensity.current) { 922.toDp() }
    Column(Modifier.fillMaxSize().background(Color(0xFFF2F6F5)).safeDrawingPadding().padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Column(Modifier.widthIn(max = side).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BasicText("TileMap    /    Локальная карта", style = TextStyle(accent, 14.sp, FontWeight.SemiBold))
            BasicText(choice, style = TextStyle(ink, 23.sp, FontWeight.Bold))
            Box(Modifier.fillMaxWidth().aspectRatio(1.12f).clip(RoundedCornerShape(18.dp)).background(Color.White)) {
                if (visible) {
                    TileMap(source, state = state,
                        onMapClick = { choice = "Точка на карте" }) {
                        polyline("walk", listOf(start, center, stops.first().point), color = accent)
                        marker("station", start, contentDescription = "Вокзал", onClick = { choice = "Выбран вокзал" }) {
                            // Match keyboard focus to the touch target and keep the pin tip anchored.
                            Box(Modifier.size(48.dp), contentAlignment = Alignment.BottomCenter) {
                                DefaultMapMarker(color = accent)
                            }
                        }
                        clusteredMarkers(groups, clusterDescription = { "Остановок в группе — ${it.items.size}" })
                    }
                } else BasicText("Карта закрыта", Modifier.align(Alignment.Center), TextStyle(ink, 16.sp))
            }
            val info = if (!visible) "Нет активной карты"
                else when (state.loadState.phase) {
                    TileLoadPhase.Incomplete -> if (state.loadState.failed > 0) "Ошибка загрузки карты"
                        else "Нет части карты. Измените масштаб"
                    TileLoadPhase.Complete -> "Готово · z${(state.zoom * 100).roundToInt()}"
                    else -> "Загрузка"
                }
            BasicText(info, style = TextStyle(ink, 15.sp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Action(if (visible) "Закрыть" else "Вернуть") { visible = !visible }
                if (visible) Action("Масштаб") {
                    scope.launch { if (state.isReady) state.moveTo(center, if (state.zoom > 1.8) 1.75 else 2.0) }
                }
            }
        }
    }
}

@Composable
private fun Action(label: String, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(12.dp)).background(accent).clickable(onClick = onClick)
        .heightIn(min = 48.dp).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
        BasicText(label, style = TextStyle(Color.White, 15.sp, FontWeight.SemiBold))
    }
}
