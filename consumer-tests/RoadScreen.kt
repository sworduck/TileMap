package example

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.roads.RoadGrouping
import dev.tilemap.roads.RoadSimplification
import dev.tilemap.roads.rememberRoads
import dev.tilemap.roads.roads
import kotlinx.coroutines.launch
import kotlin.math.sin

private data class Street(val id: String, val path: List<PixelPoint>)

@Composable
fun MapScreen(read: (String) -> ByteArray) {
    val source = remember(read) {
        // Intentional repeating test background. Real floor plans must read distinct z/x/y files.
        TileSource("local", PixelSpace("plan",16384,16384,7)) { read("0/0/0.png") }
    }
    val center = PixelPoint(8192.0,8192.0)
    val state = rememberTileMapState(center,6.0)
    val scope = rememberCoroutineScope()
    val streets = remember {
        List(5000) { ordinal ->
            // Spread consecutive demo streets across the city, as in an unsorted road dataset.
            val i = ordinal * 137 % 5000
            val x = (i%50)*320.0
            val y = (i/50)*160.0+32
            Street("road-$i", listOf(PixelPoint(x,y),PixelPoint(x+160,y+36),PixelPoint(x+300,y)))
        }
    }
    // This passive trace has its own layer. The streets keep their click handlers.
    val trace = remember {
        listOf(Street("trace", List(10_001) { i ->
            val t = i / 10_000.0 - .5
            PixelPoint(8192 + 14000 * t, 8192 + 2500 * sin(17*t) + 480 * sin(62*t) + 2 * sin(2500*t))
        }))
    }
    var traceMode by rememberSaveable { mutableIntStateOf(1) }
    val track = rememberRoads(state,trace,Street::id,Street::path,width=2.dp,
        simplification = when (traceMode) {
            1 -> RoadSimplification()
            2 -> RoadSimplification(onlyWhileMoving = false)
            else -> null
        })
    var adaptive by rememberSaveable { mutableStateOf(true) }
    var cacheMode by rememberSaveable { mutableStateOf(RoadCacheMode.Standard) }
    val layer = rememberRoads(state,streets,Street::id,Street::path,width=1.5.dp,
        grouping = if (adaptive) RoadGrouping(minRoads = 2_000) else null,
        panCache = cacheMode.policy)
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var mode by rememberSaveable { mutableStateOf(TileTapMode.Confirmed) }
    val preview = state.pendingTap?.lineId
    var panel by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Action("Список дорог") { panel = "list" }
            Action("Меню") { panel = "menu" }
        }
        BasicText(selected ?: "Выберите дорогу", Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        TileMap(source, state=state, modifier=Modifier.fillMaxSize(), onMapClick={ selected=null },
            behavior = TileMapDefaults.behavior.copy(tapMode = mode)) {
            roads(track, color = { Color(0xff813099) }, zIndex = { -1f })
            roads(layer, color={
                when (it.id) {
                    preview -> Color(0xffed8a15)
                    selected -> Color.Red
                    else -> Color(0xff195097)
                }
            }, zIndex={ if (it.id == selected) 1f else 0f }) { road,_ -> selected=road.id }
        }
    }
    if (panel == "menu") Dialog(onDismissRequest = { panel = null }) {
        Column(Modifier.fillMaxWidth().background(Color.White).verticalScroll(rememberScrollState())) {
            Action("Настройки") { panel = "settings" }
            Action("Весь город", state.isReady) {
                panel = null
                scope.launch { if (state.isReady) state.fitBounds(MapBounds(PixelPoint(0.0,0.0),PixelPoint(16384.0,16384.0))) }
            }
            Action("Район", state.isReady) {
                panel = null
                scope.launch { if (state.isReady) state.moveTo(center,6.0) }
            }
            Action("Закрыть") { panel = null }
        }
    }
    if (panel == "list") {
        StreetList(streets, state.viewport?.bounds, selected, { panel = null }) { street ->
            selected = street.id
            panel = null
            scope.launch { if (state.isReady) state.moveTo(street.path[1], 6.0) }
        }
    }
    if (panel == "settings") Dialog(onDismissRequest = { panel = null }) {
        Column(Modifier.background(Color.White).verticalScroll(rememberScrollState())) {
            BasicText("В области отрисовки ${layer.selectedCount} из ${streets.size}", Modifier.padding(16.dp))
            val title = when (mode) {
                TileTapMode.Confirmed -> "С подтверждением"
                TileTapMode.ImmediateOnLines -> "Сразу на дорогах"
                TileTapMode.Immediate -> "Сразу везде"
            }
            BasicText("Нажатие · $title", Modifier.clickable(role = Role.Button, onClickLabel = "Сменить режим") {
                mode = when (mode) {
                    TileTapMode.Confirmed -> TileTapMode.ImmediateOnLines
                    TileTapMode.ImmediateOnLines -> TileTapMode.Immediate
                    TileTapMode.Immediate -> TileTapMode.Confirmed
                }
            }.padding(16.dp))
            Column(Modifier.fillMaxWidth()) {
                BasicText(if (adaptive) "Группировка · вкл" else "Группировка · выкл",
                    Modifier.clickable(role = Role.Button, onClickLabel = "Переключить группировку") {
                        adaptive = !adaptive
                    }.padding(horizontal = 16.dp, vertical = 14.dp))
                BasicText("Кэш сдвига · ${cacheMode.title}",
                    Modifier.clickable(role = Role.Button, onClickLabel = "Сменить запас кэша") {
                        val choices = RoadCacheMode.entries
                        cacheMode = choices[(cacheMode.ordinal + 1) % choices.size]
                    }.padding(horizontal = 16.dp, vertical = 14.dp))
                BasicText(
                    if (layer.selectedCount < 2_000) "Для проверки кэша выберите «Весь город». Нужно от 2 000 дорог."
                    else "Запас с каждой стороны карты. Лимит изображения — 16 МиБ. Сдвигайте карту без зума.",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            val detail = when (traceMode) {
                1 -> "при движении"
                2 -> "всегда"
                else -> "выкл"
            }
            BasicText("Упрощение трека · $detail", Modifier.clickable(
                role = Role.Button, onClickLabel = "Переключить упрощение трека"
            ) { traceMode = (traceMode + 1) % 3 }.padding(horizontal = 16.dp, vertical = 12.dp))
            Action("Готово") { panel = null }
        }
    }
}

@Composable
private fun Action(title: String, enabled: Boolean = true, action: () -> Unit) {
    BasicText(title, Modifier.clickable(enabled = enabled, role = Role.Button, onClick = action)
        .heightIn(min = 48.dp).padding(14.dp))
}

@Composable
private fun StreetList(
    streets: List<Street>, bounds: MapBounds<PixelPoint>?, chosen: String?,
    close: () -> Unit, choose: (Street) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    // The demo has one representative point per street. Build this list only while it is open.
    val choices = remember(streets, bounds, query) {
        streets.filter { street ->
            val p = street.path[1]
            if (query.isNotBlank()) street.id.contains(query.trim(), ignoreCase = true)
            else bounds == null || p.x in bounds.topLeft.x..bounds.bottomRight.x &&
                p.y in bounds.topLeft.y..bounds.bottomRight.y
        }.sortedBy { it.id.removePrefix("road-").toInt() }
    }
    Dialog(onDismissRequest = close) {
        Column(Modifier.fillMaxWidth().background(Color.White).padding(12.dp)) {
            BasicText("Найти по номеру во всём городе")
            BasicTextField(query, { query = it }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                    .background(Color(0xffe8effa)).semantics { contentDescription = "Номер дороги" }
                    .heightIn(min = 48.dp).padding(12.dp))
            BasicText(when {
                choices.isEmpty() -> "Дорог не найдено"
                query.isBlank() -> "На карте · ${choices.size}"
                else -> "Найдено · ${choices.size}"
            })
            key(query) {
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(choices, key = { it.id }) { street ->
                        BasicText(street.id, Modifier.fillMaxWidth()
                            .semantics { selected = street.id == chosen }
                            .clickable(role = Role.Button, onClickLabel = "Показать на карте") { choose(street) }
                            .heightIn(min = 48.dp).padding(12.dp))
                    }
                }
            }
            Action("Закрыть", action = close)
        }
    }
}
