package example

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlinx.coroutines.launch

/** Standalone example. The application owns selection and decides when to confirm it. */
@Composable
fun PlacePicker(onConfirm: (site: String, id: String) -> Unit = { _, _ -> }, read: (String) -> ByteArray) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()) {
        // Keep diagnostics reachable on a short landscape display.
        val size = if (maxHeight < 560.dp) Modifier.verticalScroll(rememberScrollState()).height(620.dp)
            else Modifier.fillMaxSize()
        Column(size.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Strip {
                listOf("Город", "1 000 мест", "Этаж 1", "Этаж 2").forEachIndexed { i, label ->
                    Action(label, page == i) { page = i }
                }
            }
            // A different floor is a different coordinate space, even when two IDs match.
            key(page) {
                if (page < 2) Picker(remember { city(page == 1) }, read, onConfirm)
                else Picker(remember { floor(page - 1) }, read, onConfirm)
            }
        }
    }
}

@Composable
private fun <P : Any> ColumnScope.Picker(site: Site<P>, read: (String) -> ByteArray, confirm: (String, String) -> Unit) {
    val camera = rememberTileMapState(site.center, site.zoom)
    val layer = rememberTileOverlayState()
    val lab = remember { Lab() }
    val base = remember(site, read) { site.tiles(read, false, lab.base) }
    val zones = remember(site, read) { site.tiles(read, true, lab.zones) }
    var showZones by rememberSaveable { mutableStateOf(false) }
    var onlyOpen by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmed by rememberSaveable { mutableStateOf(false) }
    var changed by rememberSaveable { mutableStateOf(listOf<String>()) }
    val catalogue = remember(changed) {
        site.places.map { if (it.id in changed) it.copy(open = !it.open) else it }
    }
    val scope = rememberCoroutineScope()
    var area by remember { mutableStateOf<MapViewport<P>?>(null) }
    val results = remember { PickerRequest(site.places) }
    val window = area
    LaunchedEffect(window, onlyOpen, lab.list.revision) {
        if (window != null) results.load {
            lab.list.waitForResponse(lab.list.fault)
            site.places.filter { site.inside(it.point, window.bounds) }
        }
    }
    val visible = remember(results.value, onlyOpen, catalogue) {
        val inView = results.value.mapTo(hashSetOf()) { it.id }
        catalogue.filter { it.id in inView && (!onlyOpen || it.open) }
    }
    // Leaving the viewport does not remove an object from the application's catalogue.
    val selected = remember(selectedId, onlyOpen, catalogue) { catalogue.find { it.id == selectedId && (!onlyOpen || it.open) } }
    val details = remember(selected) { PickerRequest<String?>(null) }
    LaunchedEffect(selected, lab.details.revision) {
        if (selected != null) details.load {
            lab.details.waitForResponse(lab.details.fault)
            if (selected.open) "Открыто до 21:00" else "Закрыто до завтра"
        }
    }

    fun select(place: Place<P>) {
        if (place.id != selectedId) confirmed = false
        selectedId = place.id
    }
    val groups = rememberMarkerClusters(camera, visible, Place<P>::id, Place<P>::point,
        contentDescription = Place<P>::name, onItemClick = { select(it) })
    TileMap(base, state = camera, modifier = Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(18.dp)),
        onViewportIdle = { area = it }, onMapClick = { selectedId = null; confirmed = false }) {
        tileOverlay("zones", zones, opacity = .48f, visible = showZones, state = layer)
        clusteredMarkers(groups, anchor = Offset(.5f, .5f),
            clusterDescription = { "Мест в группе " + it.items.size },
            clusterContent = { group ->
                Badge(group.items.size.toString(), group.items.any { it.id == selectedId })
            }, itemContent = { Badge(it.name.take(1), it.id == selectedId) })
    }
    Strip {
        Action("Открыты", onlyOpen) {
            onlyOpen = !onlyOpen
            if (onlyOpen && selected?.open == false) { selectedId = null; confirmed = false }
        }
        Action("Зоны", showZones) { showZones = !showZones }
        Action("Проверки", lab.expanded) { lab.expanded = !lab.expanded }
    }
    if (lab.expanded) LabPanel(lab, camera, layer, showZones, selected != null) {
        if (selected != null) {
            val id = selected.id
            changed = if (id in changed) changed - id else changed + id
            confirmed = false
            if (onlyOpen && selected.open) selectedId = null
        }
    }
    RetryRows(lab, camera, layer, showZones, results.failed, details.failed)
    if (visible.isEmpty()) BasicText(if (results.loading) "Ищем места…" else "Нет мест в этой области", style = Body)
    else LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(visible, key = { it.id }) { place ->
            Action(place.name, selectedId == place.id) {
                select(place)
                scope.launch { if (camera.isReady) camera.animateTo(place.point) }
            }
        }
    }
    if (selected != null) {
        Strip {
            Column(Modifier.padding(end = 6.dp)) {
                BasicText(selected.name, style = Strong)
                BasicText(when {
                    details.failed -> "Нет подробностей"
                    details.loading -> "Загрузка…"
                    else -> details.value.orEmpty()
                }, style = Body)
            }
            if (confirmed) BasicText("Выбрано", style = Strong)
            else if (selected.open && details.value != null && !details.failed && !details.loading) {
                Action("Выбрать", true) {
                    if (!confirmed) {
                        confirmed = true
                        confirm(site.folder, selected.id)
                    }
                }
            }
            Action("Закрыть") { selectedId = null; confirmed = false }
        }
    } else BasicText(if (results.loading) "Обновляем список…" else "Выберите место на карте или в списке", style = Body)
}

@Composable
private fun Badge(text: String, active: Boolean) {
    Box(Modifier.size(40.dp).background(if (active) Color(0xffb54218) else Pine, CircleShape),
        contentAlignment = Alignment.Center) {
        BasicText(text, style = Strong.copy(color = Color.White))
    }
}
