package dev.tilemap.sources

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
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
    Row(Modifier.fillMaxWidth().padding(10.dp).clip(Round).background(Pale).padding(3.dp)
        .selectableGroup().height(IntrinsicSize.Min)) {
        Base.entries.forEach { item ->
            val active = item == base
            Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).clip(RoundedCornerShape(11.dp))
                .background(if (active) Ink else Color.Transparent)
                .selectable(active, role = Role.Tab, onClick = { onPick(item) })
                .padding(horizontal = 3.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center) {
                Text(item.title, 15, if (active) Color.White else Ink, bold = true)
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
    val value = String.format(Locale.US, "%.4f, %.4f   ·   z%.1f", p.latitude, p.longitude, camera.zoom)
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
    BoxWithConstraints {
        // Keep the viewport stable when the number of status lines changes.
        Column(Modifier.fillMaxWidth().height(minOf(142.dp, maxHeight * .35f))
            .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.Center) {
            Status(base.provider, camera.loadState, camera.tileError) { camera.tryRetryFailedTiles() }
            if (overlay != null) Status("Названия и границы", overlay.loadState, overlay.tileError) {
                overlay.tryRetryFailedTiles()
            }
            if (base == Base.TERRAIN) {
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    ramp.forEachIndexed { i, rgb ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.fillMaxWidth().height(5.dp).background(Color(rgb or 0xff000000.toInt())))
                            Text(if (i == stops.lastIndex) "4500+" else stops[i].toString(), 11)
                        }
                    }
                }
            }
            when (base) {
                Base.OSM -> Credit("© OpenStreetMap contributors", "https://www.openstreetmap.org/copyright")
                Base.SATELLITE -> Credit("Esri, Vantor, Earthstar Geographics, GIS User Community",
                    "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer")
                Base.TERRAIN -> Credit("Mapzen · EU-DEM / Copernicus, USGS и другие источники",
                    "https://github.com/tilezen/joerd/blob/master/docs/attribution.md")
            }
            if (overlay != null) Credit("Esri, HERE, Garmin, © OpenStreetMap contributors, GIS User Community",
                "https://services.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer")
        }
    }
}

@Composable
private fun Status(name: String, state: TileLoadState, error: TileError?, onRetry: () -> Unit) {
    val failed = state.failed > 0
    val text = when {
        failed -> when (error?.kind) {
            TileErrorKind.NETWORK -> "Нет соединения"
            TileErrorKind.TIMEOUT -> "Сервер не ответил"
            TileErrorKind.HTTP_STATUS -> "Ошибка HTTP " + error.httpStatus
            else -> "Ошибок " + state.failed
        }
        state.phase == TileLoadPhase.Preparing -> "Подготовка"
        state.pending > 0 -> "Загрузка"
        state.missing > 0 -> "Нет данных"
        else -> "Готово"
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, 14, Ink, Modifier.weight(1f), bold = true)
        Spacer(Modifier.width(6.dp))
        Text("$text  ${state.loaded}/${state.visible}", 13, if (failed) Color(0xFFA13617) else Green,
            Modifier.weight(1f).semantics { if (failed) liveRegion = LiveRegionMode.Polite })
        if (failed) Box(Modifier.clip(Round).background(Ink).clickable(role = Role.Button, onClick = onRetry)
            .heightIn(min = 48.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text("Повторить", 13, Color.White, bold = true)
        }
    }
}

@Composable
private fun Credit(text: String, url: String) {
    val uri = LocalUriHandler.current
    Text(text, 11, Color(0xFF385D6B), Modifier.fillMaxWidth().clickable {
        try { uri.openUri(url) } catch (_: IllegalArgumentException) { /* No browser installed. */ }
    }.padding(vertical = 3.dp))
}
