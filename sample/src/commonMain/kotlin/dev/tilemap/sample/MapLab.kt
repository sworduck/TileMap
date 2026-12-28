package dev.tilemap.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import dev.tilemap.TileMap
import dev.tilemap.TileSource
import dev.tilemap.UnitPoint
import dev.tilemap.TileMapBehavior
import kotlinx.coroutines.launch
import ovh.plrapps.mapcompose.api.centroidX
import ovh.plrapps.mapcompose.api.centroidY
import ovh.plrapps.mapcompose.api.scale
import ovh.plrapps.mapcompose.api.snapScrollTo
import ovh.plrapps.mapcompose.ui.MapUI
import kotlin.math.roundToInt

private val ink = Color(0xFF172D40)
private val accent = Color(0xFF146753)
private val paper = Color(0xFFFAF9F5)

@Composable
private fun Action(label: String, active: Boolean = false, click: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(12.dp))
            .background(if (active) accent else Color(0xFFE6ECE9))
            .clickable(role = Role.Button, onClick = click)
            .defaultMinSize(48.dp, 48.dp).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        BasicText(label, style = TextStyle(if (active) Color.White else ink, 15.sp, FontWeight.SemiBold))
    }
}

@Composable
fun MapLab(read: (String) -> ByteArray) {
    var fixture by remember { mutableStateOf(Fixture.Mint) }
    var library by remember { mutableStateOf(false) }
    var exploring by remember { mutableStateOf(false) }
    if (exploring) {
        dev.tilemap.demo.RouteExplorer(read) { exploring = false }
        return
    }
    Column(Modifier.fillMaxSize().background(paper).safeDrawingPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText(if (library) "TileMap" else "TileMap Lab", style = TextStyle(ink, 24.sp, FontWeight.Bold))
            Spacer(Modifier.weight(1f))
            BasicText(if (library) "Вернуться к MapUI" else "Открыть TileMap",
                Modifier.clickable(role = Role.Button) { library = !library }.padding(vertical = 5.dp),
                style = TextStyle(accent, 14.sp, FontWeight.Medium))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Fixture.entries.forEach { item ->
                Action(item.title, active = fixture == item) { fixture = item }
            }
            Action("Маршрут") { exploring = true }
        }
        if (library) {
            val floor = fixture == Fixture.Warehouse
            val source = remember(fixture, read) { fixture.source(read) }
            var selected by remember(floor) { mutableStateOf<String?>(null) }
            // Compatible palettes may share a layer transition. The floor has a separate owner.
            key(floor) {
                FixtureMap(source, floor, Modifier.weight(1f)) { selected = it }
            }
            BasicText(selected ?: ("1024 × 1024 px   ·   Тайл 256 px   ·   " + if (floor) "z = 0" else "z = 0…2"),
                style = TextStyle(ink, 13.sp))
        } else key(fixture) {
            val map = remember(read) { fixture.map(read) }
            DisposableEffect(map) { onDispose { map.shutdown() } }
            val scope = rememberCoroutineScope()
            fun zoomBy(factor: Double) {
                scope.launch {
                    val x = map.centroidX
                    val y = map.centroidY
                    map.scale *= factor
                    map.snapScrollTo(x, y)
                }
            }
            var size by remember { mutableStateOf(IntSize.Zero) }
            Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(Color(0xFFE4E9EC)).onSizeChanged { size = it }) {
                MapUI(Modifier.fillMaxSize(), map)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action("−") { zoomBy(0.5) }
                BasicText("${(map.scale * 100).roundToInt()}%", style = TextStyle(ink, 15.sp))
                Action("+") { zoomBy(2.0) }
                Spacer(Modifier.weight(1f))
                if (fixture != Fixture.Warehouse) {
                    Action("2/3/1") {
                        scope.launch {
                            map.scale = 2.0
                            map.snapScrollTo(0.875, 0.375)
                        }
                    }
                }
                Action("Всё") {
                    scope.launch {
                        map.scale = minOf(size.width, size.height) / 1024.0
                        map.snapScrollTo(0.5, 0.5)
                    }
                }
            }
            BasicText("Окно ${size.width} × ${size.height} px   ·   Тайл 256 px   ·   z = " +
                if (fixture == Fixture.Warehouse) "0" else "0…2", style = TextStyle(ink, 13.sp))
        }
    }
}


@Composable
private fun <P : Any> FixtureMap(source: TileSource<P>, floor: Boolean, modifier: Modifier, select: (String?) -> Unit) {
    TileMap(
        tileSource = source,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFFE4E9EC)),
        behavior = TileMapBehavior(minDisplayZoom = if (floor) -1.0 else null),
        onMapClick = { select(null) }
    ) {
        val name = if (floor) "Склад" else "Центр"
        marker("center", source.space.unproject(UnitPoint(.5, .5)),
            contentDescription = name, onClick = { select(name) })
    }
}
