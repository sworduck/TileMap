package dev.tilemap.demo

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import dev.tilemap.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val paper = Color(0xFFFAF9F5)
private val ink = Color(0xFF172D40)
private val pine = Color(0xFF126452)
private val mist = Color(0xFFE5ECE8)
private val trail = Color(0xFFAC3820)
private val round = RoundedCornerShape(14.dp)
private val label = TextStyle(ink, 15.sp, FontWeight.Medium)
private val city = listOf(
    Destination("A", "Кафе у реки", "Кафе", GeoPoint(43.0, 68.0)),
    Destination("B", "Кафе на площади", "Кафе", GeoPoint(-38.0, 12.0)),
    Destination("C", "Северный парк", "Парки", GeoPoint(48.0, -65.0)),
    Destination("D", "Южный парк", "Парки", GeoPoint(-51.0, 87.0))
)
private val building = PixelSpace("warehouse", 1024, 1024, 1)
private val floors = listOf(
    listOf(
        Destination("A", "Контроль", "Посты", PixelPoint(150.0, 445.0)),
        Destination("B", "Упаковка", "Посты", PixelPoint(210.0, 850.0)),
        Destination("C", "Ряд 3", "Ряды", PixelPoint(582.0, 600.0))
    ),
    listOf(
        Destination("D", "Отгрузка", "Посты", PixelPoint(570.0, 850.0)),
        Destination("E", "Ряд 1", "Ряды", PixelPoint(362.0, 600.0)),
        Destination("F", "Ряд 4", "Ряды", PixelPoint(692.0, 600.0))
    )
)

@Composable
internal fun RouteExplorer(read: (String) -> ByteArray, back: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val cityCamera = rememberTileMapState(GeoPoint(0.0, 0.0), 1.9)
    val floorCamera = rememberTileMapState(PixelPoint(512.0, 512.0), 0.0)
    BoxWithConstraints(Modifier.fillMaxSize().background(paper).safeDrawingPadding().imePadding().padding(10.dp)) {
        val showList = maxHeight >= 600.dp
        Column(Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Chip("Назад", click = back)
                listOf(0 to "Город", 3 to "Трек", 1 to "Склад 1", 2 to "Склад 2").forEach { (i, name) ->
                    Chip(name, i == tab) { tab = i }
                }
            }
            // Reuse the camera across compatible floors, never the previous search results.
            key(tab) {
                if (tab == 3) {
                    TrackDemo(read, Modifier.weight(1f))
                } else if (tab == 0) {
                    val source = remember(read) {
                        xyzTileSource("city", 0..3) { read("city/${it.z}/${it.x}/${it.y}.png") }
                    }
                    Explorer(showList, source, cityCamera, city, GeoPoint(-57.0, -90.0),
                        coordinates = { "${it.latitude.roundToInt()}°  ·  ${it.longitude.roundToInt()}°" }
                    ) { start, end -> listOf(start, GeoPoint(-15.0, -42.0), GeoPoint(7.0, 12.0), end) }
                } else {
                    val folder = if (tab == 1) "floor" else "floor2"
                    val source = remember(read, folder) {
                        TileSource("floor-$tab", building) { read("$folder/${it.z}/${it.x}/${it.y}.png") }
                    }
                    Explorer(showList, source, floorCamera, floors[tab - 1], PixelPoint(150.0, 170.0),
                        coordinates = { "X ${it.x.roundToInt()}   Y ${it.y.roundToInt()} px" }
                    ) { start, end ->
                        val aisle = minOf(end.y, 670.0)
                        listOf(start, PixelPoint(start.x, aisle), PixelPoint(end.x, aisle), end).distinct()
                    }
                }
            }
        }
    }
}

@Composable
private fun <P : Any> ColumnScope.Explorer(
    showList: Boolean, source: TileSource<P>, state: TileMapState<P>, catalog: List<Destination<P>>,
    start: P, coordinates: (P) -> String, route: (P, P) -> List<P>
) {
    val scope = rememberCoroutineScope()
    val model = remember(source.space, catalog) {
        ViewportSearch<P>(scope) { key ->
            delay(120) // Stand-in for a cancellable repository.
            visiblePlaces(source.space, key, catalog)
        }
    }
    BindSearch(state, model, "demo", source.id)
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val filters = model.filters
    val selected = model.selected
    val points = remember(selected) { selected?.let { route(start, it.point) }.orEmpty() }
    var showRoute by remember(selected) { mutableStateOf(false) }
    val bounds = remember(points, source.space) { source.space.routeBounds(points) }
    var position by remember { mutableStateOf<String?>(null) }
    val choose: (Destination<P>) -> Unit = {
        focus.clearFocus()
        position = null
        model.select(it.id)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.weight(1f).background(Color.White, round).border(1.dp, mist, round)
            .height(48.dp).padding(start = 12.dp), contentAlignment = Alignment.CenterStart) {
            BasicTextField(filters.text, { model.filter(filters.copy(text = it)) },
                modifier = Modifier.fillMaxWidth().padding(end = if (filters.text.isEmpty()) 8.dp else 48.dp)
                    .semantics { contentDescription = "Поиск по названию" },
                textStyle = label, singleLine = true, decorationBox = { field ->
                    if (filters.text.isEmpty()) BasicText("Поиск", style = label.copy(color = Color(0xFF59696F)))
                    field()
                })
            if (filters.text.isNotEmpty()) Box(Modifier.align(Alignment.CenterEnd).size(48.dp)
                .semantics { contentDescription = "Очистить поиск" }
                .clickable(role = Role.Button) { model.filter(filters.copy(text = "")) },
                contentAlignment = Alignment.Center) { BasicText("×", style = label.copy(fontSize = 22.sp)) }
        }
        Row(Modifier.widthIn(max = 216.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (category in listOf(null) + catalog.map { it.category }.distinct()) {
                Chip(category ?: "Все", filters.category == category) {
                    model.filter(filters.copy(category = category))
                }
            }
        }
    }
    var mapSize by remember { mutableStateOf(IntSize.Zero) }
    val margin = with(androidx.compose.ui.platform.LocalDensity.current) {
        (minOf(mapSize.width, mapSize.height) / 5).toDp().coerceAtMost(32.dp)
    }
    Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { mapSize = it }.clip(round)) {
        TileMap(source, state = state, behavior = TileMapBehavior(minDisplayZoom = -1.0),
            style = TileMapStyle(background = mist, lineColor = trail, lineWidth = 5.dp),
            onMapClick = { focus.clearFocus(); model.select(null); position = coordinates(it) }) {
            if (showRoute) polyline("route", points)
            marker("origin", start, anchor = Offset(.5f, .5f), contentDescription = "Начало маршрута") {
                Box(Modifier.size(20.dp).background(trail, CircleShape).border(3.dp, Color.White, CircleShape))
            }
            markers(model.items, key = { it.id }, position = { it.point }, anchor = Offset(.5f, .5f),
                zIndex = { if (selected == it) 1f else 0f }, contentDescription = { it.title },
                onClick = choose
            ) { place ->
                Box(Modifier.size(48.dp).padding(3.dp)
                    .background(if (place == selected) trail else pine, CircleShape)
                    .border(3.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                    BasicText(place.id, style = TextStyle(Color.White, 17.sp, FontWeight.Bold))
                }
            }
        }
    }
    // Keep two rows reserved even for zero hits so filtering never changes the search viewport.
    if (showList) Column(Modifier.fillMaxWidth().height(112.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (pair in model.items.chunked(2)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (place in pair) {
                    val active = selected == place
                    Row(Modifier.weight(1f).height(53.dp).clip(round)
                        .background(if (active) ink else mist)
                        .clickable(role = Role.Button) { choose(place) }.padding(horizontal = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(26.dp).background(if (active) trail else pine, CircleShape),
                            contentAlignment = Alignment.Center) {
                            BasicText(place.id, style = label.copy(color = Color.White))
                        }
                        BasicText(place.title, style = label.copy(color = if (active) Color.White else ink),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val status = when {
            model.failed -> "Ошибка поиска"
            selected != null -> selected.title
            model.loading || !state.isViewportSettled -> "Поиск…"
            model.items.isEmpty() -> "Ничего не найдено"
            else -> position ?: "В области · ${model.items.size}   Выберите метку"
        }
        BasicText(status, Modifier.weight(1f), style = label, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (model.failed) Chip("Повторить", true, model::retry)
        else if (bounds != null && state.isReady) Chip("Показать маршрут", true) {
            showRoute = true
            scope.launch { if (state.isReady) state.fitBounds(bounds, margin) }
        }
    }
}

@Composable
private fun Chip(title: String, active: Boolean = false, click: () -> Unit) {
    Box(Modifier.clip(round).background(if (active) pine else mist)
        .clickable(role = Role.Button, onClick = click).heightIn(min = 48.dp).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center) {
        BasicText(title, style = label.copy(color = if (active) Color.White else ink), maxLines = 1)
    }
}
