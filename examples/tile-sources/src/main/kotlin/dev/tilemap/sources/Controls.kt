package dev.tilemap.sources

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tilemap.*
import java.util.Locale

internal val Ink = Color(0xFF112F39)
private val Green = Color(0xFF006D60)
private val Pale = Color(0xFFEAF1F3)
private val Round = RoundedCornerShape(14.dp)

@Composable
private fun Text(value: String, size: Int, color: Color = Ink, modifier: Modifier = Modifier, bold: Boolean = false) {
    BasicText(value, modifier, style = TextStyle(
        color, size.sp, if (bold) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center
    ))
}

@Composable
internal fun BaseSwitcher(base: Base, onPick: (Base) -> Unit) {
    // Use the actual scaled text size, including Android's non-linear font scaling.
    val spaceForTitle = with(LocalDensity.current) { 15.sp.toDp() * 5 + 8.dp }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(8.dp).clip(Round).background(Pale).padding(3.dp)) {
        val columns = if (maxWidth >= spaceForTitle * 3) 3 else 2
        val cell = with(LocalDensity.current) { (constraints.maxWidth / columns).toDp() }
        FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.Center) {
            Base.entries.forEach { item ->
                val active = item == base
                Box(Modifier.width(cell).heightIn(min = 48.dp).clip(RoundedCornerShape(11.dp))
                    .background(if (active) Ink else Color.Transparent)
                    .selectable(active, role = Role.Tab, onClick = { onPick(item) })
                    .padding(horizontal = 3.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center) {
                    Text(item.title, 15, if (active) Color.White else Ink, bold = true)
                }
            }
        }
    }
}

@Composable
internal fun LabelsToggle(visible: Boolean, onToggle: () -> Unit) {
    Row(Modifier.shadow(3.dp, Round).background(Color.White)
        .toggleable(visible, role = Role.Switch) { onToggle() }.heightIn(min = 48.dp)
        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Подписи Esri", 14, bold = true)
        Spacer(Modifier.width(9.dp))
        Box(Modifier.size(32.dp, 19.dp).clip(Round).background(if (visible) Green else Color(0xFF849299)).padding(3.dp)) {
            Box(Modifier.size(13.dp).align(if (visible) Alignment.CenterEnd else Alignment.CenterStart)
                .clip(Round).background(Color.White))
        }
    }
}

@Composable
internal fun ViewPosition(camera: TileMapState<GeoPoint>, modifier: Modifier, reset: () -> Unit) {
    val p = camera.center
    val large = with(LocalDensity.current) { 13.sp.toDp() > 18.dp }
    val value = String.format(Locale.US, if (large) "%.3f, %.3f%nz%.1f" else "%.4f, %.4f   ·   z%.1f",
        p.latitude, p.longitude, camera.zoom)
    Row(modifier.clip(Round).background(Ink.copy(alpha = .95f))
        .clickable(enabled = camera.isReady, onClickLabel = "Вернуться в Шамони", role = Role.Button, onClick = reset)
        .heightIn(min = 48.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(value, 13, Color.White, Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(12.dp))
        Text("Сброс", 13, Color(0xFF8BF1D4), bold = true)
    }
}

@Composable
internal fun InfoPanel(base: Base, camera: TileMapState<GeoPoint>, overlay: TileOverlayState?) {
    var details by remember { mutableStateOf(false) }
    val large = with(LocalDensity.current) { 14.sp.toDp() > 18.dp }
    BoxWithConstraints {
        val height = minOf(if (large) 224.dp else 156.dp, maxHeight * .40f)
        Column(Modifier.fillMaxWidth().height(height).padding(horizontal = 12.dp)) {
            // Keep attribution reachable while retry and overlay status scroll independently.
            val scroll = androidx.compose.runtime.key(base, overlay != null) { rememberScrollState() }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(top = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Status(base.provider, camera.loadState, camera.tileError, "Смените источник или нажмите «Сброс»") {
                    camera.tryRetryFailedTiles { it.canRetry() }
                }
                if (base == Base.TERRAIN) ElevationLegend()
                if (overlay != null) Status("Названия и границы", overlay.loadState, overlay.tileError, "Отключите подписи или измените масштаб") {
                    overlay.tryRetryFailedTiles { it.canRetry() }
                }
            }
            val credit = when (base) {
                Base.OSM -> "© OpenStreetMap contributors"
                Base.SATELLITE -> "Esri · источники снимков"
                Base.TERRAIN -> "Mapzen · источники высот"
            }
            Box(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Все источники") {
                details = true
            }.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                Text(credit + if (overlay != null) " + Esri" else "", 12, Color(0xFF185A70), bold = true)
            }
        }
    }
    if (details) Dialog(onDismissRequest = { details = false }) {
        Column(Modifier.background(Color.White, Round).verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Источники карты", 16, bold = true, modifier = Modifier.semantics { heading() })
            when (base) {
                Base.OSM -> Credit("© OpenStreetMap contributors", "https://www.openstreetmap.org/copyright")
                Base.SATELLITE -> Credit("Esri, Vantor, Earthstar Geographics, GIS User Community",
                    "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer")
                Base.TERRAIN -> Credit("Mapzen · EU-DEM / Copernicus, USGS и другие источники",
                    "https://github.com/tilezen/joerd/blob/master/docs/attribution.md")
            }
            if (overlay != null) Credit("Esri, HERE, Garmin, © OpenStreetMap contributors, GIS User Community",
                "https://services.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer")
            Box(Modifier.fillMaxWidth().clickable(role = Role.Button) { details = false }.heightIn(min = 48.dp),
                contentAlignment = Alignment.Center) { Text("Закрыть", 14, bold = true) }
        }
    }
}

@Composable
private fun ElevationLegend() {
    BoxWithConstraints {
        val required = with(LocalDensity.current) { 11.sp.toDp() * 3.5f }
        val columns = if (maxWidth >= required * ramp.size) ramp.size else 3
        Column {
            ramp.indices.chunked(columns).forEach { indices ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    indices.forEach { i ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.fillMaxWidth().height(5.dp).background(Color(ramp[i] or 0xff000000.toInt())))
                            Text(if (i == stops.lastIndex) "4500+" else stops[i].toString(), 11)
                        }
                    }
                }
            }
        }
    }
}

private fun TileError.canRetry() = retryable || kind == TileErrorKind.INVALID_IMAGE

@Composable
private fun Status(
    name: String, state: TileLoadState, error: TileError?, alternative: String, onRetry: () -> Unit
) {
    val failed = state.failed > 0
    val canRetry = failed && (error == null || error.canRetry())
    val text = when {
        failed -> when (error?.kind) {
            TileErrorKind.NETWORK -> if (canRetry) "Проверьте подключение к сети" else "Ошибка защищённого соединения"
            TileErrorKind.TIMEOUT -> "Сервер не ответил"
            TileErrorKind.HTTP_STATUS -> if (error.httpStatus == 429) "Лимит запросов. Повторите позже"
                else "Ошибка HTTP " + error.httpStatus
            else -> "Ошибок " + state.failed
        }
        state.phase == TileLoadPhase.Preparing -> "Подготовка"
        state.pending > 0 -> "Загрузка"
        state.missing == state.visible -> "Нет покрытия"
        state.missing > 0 -> "Неполное покрытие"
        else -> "Готово"
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(name, 14, Ink, bold = true)
        Text("$text  ${state.loaded}/${state.visible}", 13, if (failed) Color(0xFFA13617) else Green,
            Modifier.semantics { if (failed || state.phase == TileLoadPhase.Incomplete) liveRegion = LiveRegionMode.Polite })
        if (!canRetry && state.phase == TileLoadPhase.Incomplete) Text(alternative, 13, Ink)
        if (canRetry) Box(Modifier.clip(Round).background(Ink)
            .clickable(role = Role.Button, onClickLabel = "Повторить загрузку $name", onClick = onRetry)
            .heightIn(min = 48.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text("Повторить", 13, Color.White, bold = true)
        }
    }
}

@Composable
private fun Credit(text: String, url: String) {
    val uri = LocalUriHandler.current
    Text(text, 13, Color(0xFF185A70), Modifier.fillMaxWidth().clickable(role = Role.Button) {
        try { uri.openUri(url) } catch (_: IllegalArgumentException) { /* No browser installed. */ }
    }.heightIn(min = 48.dp).padding(vertical = 10.dp))
}
