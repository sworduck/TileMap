package example

import androidx.compose.foundation.clickable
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
import dev.tilemap.roads.RoadPanCache
import dev.tilemap.roads.RoadSimplification
import dev.tilemap.roads.rememberRoads
import dev.tilemap.roads.roads
import kotlinx.coroutines.launch
import kotlin.math.sin

private data class Street(val id: String, val path: List<PixelPoint>)

@Composable
fun MapScreen(read: (String) -> ByteArray) {
    val source = remember {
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
    var cache by rememberSaveable { mutableStateOf(true) }
    val layer = rememberRoads(state,streets,Street::id,Street::path,width=1.5.dp,
        grouping = if (adaptive) RoadGrouping(minRoads = 2_000) else null,
        panCache = if (cache) RoadPanCache(minRoads = 2_000) else null)
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var mode by rememberSaveable { mutableStateOf(TileTapMode.Confirmed) }
    val preview = state.pendingTap?.lineId
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            BasicText("Весь город", Modifier.clickable(enabled = state.isReady, role = Role.Button) {
                scope.launch { state.fitBounds(MapBounds(PixelPoint(0.0,0.0),PixelPoint(16384.0,16384.0))) }
            }.padding(16.dp))
            BasicText("Район", Modifier.clickable(enabled = state.isReady, role = Role.Button) {
                scope.launch { state.moveTo(center,6.0) }
            }.padding(16.dp))
        }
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
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            BasicText(if (adaptive) "Группировка · вкл" else "Группировка · выкл",
                Modifier.clickable(role = Role.Button, onClickLabel = "Переключить группировку") {
                    adaptive = !adaptive
                }.padding(vertical = 14.dp))
            BasicText(if (cache) "Кэш сдвига · вкл" else "Кэш сдвига · выкл",
                Modifier.clickable(role = Role.Button, onClickLabel = "Переключить кэш сдвига") {
                    cache = !cache
                }.padding(vertical = 14.dp))
        }
        val detail = when (traceMode) {
            1 -> "при движении"
            2 -> "всегда"
            else -> "выкл"
        }
        BasicText("Упрощение трека · $detail", Modifier.clickable(
            role = Role.Button, onClickLabel = "Переключить упрощение трека"
        ) { traceMode = (traceMode + 1) % 3 }.padding(horizontal = 16.dp, vertical = 12.dp))
        BasicText(selected ?: "Выберите дорогу", Modifier.padding(horizontal = 16.dp))
        BasicText("В области отрисовки ${layer.selectedCount} из ${streets.size}", Modifier.padding(16.dp))
        TileMap(source, state=state, modifier=Modifier.fillMaxSize(), onMapClick={ selected=null },
            behavior=TileMapBehavior(tapMode=mode)) {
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
}
