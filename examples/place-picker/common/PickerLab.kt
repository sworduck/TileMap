package example

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tilemap.*

internal val Paper = Color(0xfff8f8f4)
internal val Pine = Color(0xff075c53)
internal val Body = TextStyle(Color(0xff263e43), 14.sp)
internal val Strong = TextStyle(Color(0xff123d40), 15.sp, FontWeight.SemiBold)

internal class Lab {
    val base = Fixture()
    val zones = Fixture()
    val list = Fixture()
    val details = Fixture()
    var expanded by mutableStateOf(false)
}

@Composable
internal fun Strip(children: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically, content = children)
}

@Composable
internal fun Action(label: String, selected: Boolean = false, click: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(12.dp)).background(if (selected) Pine else Color(0xffe3efea))
        .clickable(role = Role.Button, onClick = click).heightIn(min = 48.dp).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center) {
        BasicText(label, style = if (selected) Strong.copy(color = Color.White) else Strong)
    }
}

@Composable
internal fun LabPanel(lab: Lab, camera: TileMapState<*>, layer: TileOverlayState, zones: Boolean, details: Boolean, change: () -> Unit) {
    var fault by remember { mutableStateOf(Fault.Error) }
    Strip {
        if (details) Action("Статус", click = change)
        listOf("Сбой" to Fault.Error, "5 секунд" to Fault.Slow, "Нет тайла" to Fault.Missing,
            "Битый PNG" to Fault.Invalid, "Норма" to Fault.Normal).forEach { (label, mode) ->
            Action(label, mode == fault) { fault = mode }
        }
    }
    Strip {
        // Changing the simulated response affects every tile, including successful ones.
        Action("Основа") {
            lab.base.set(fault)
            camera.tryReloadTiles()
        }
        if (zones) Action("Слой") {
            lab.zones.set(fault)
            layer.tryReloadTiles()
        }
        if (fault != Fault.Invalid && fault != Fault.Missing) {
            Action("Список") { lab.list.set(fault) }
            if (details) Action("Карточка") { lab.details.set(fault) }
        }
    }
    fun counts(state: TileLoadState) = "${state.loaded}/${state.visible} · ∅ ${state.missing} · ! ${state.failed}"
    BasicText("Карта " + counts(camera.loadState) + if (zones) "     Зоны " + counts(layer.loadState) else "", style = Body)
}

@Composable
internal fun RetryRows(lab: Lab, camera: TileMapState<*>, layer: TileOverlayState,
                       zones: Boolean, listFailed: Boolean, detailsFailed: Boolean) {
    // The latest notification can be dismissed or belong to a tile outside the viewport.
    val retryBase = camera.isReady && camera.loadState.failed > 0
    val retryZones = zones && layer.isAttached && layer.loadState.failed > 0
    if (retryBase || retryZones || listFailed || detailsFailed) {
        Strip {
            if (retryBase) Action("Повторить карту") {
                lab.base.set(Fault.Normal)
                camera.tryRetryFailedTiles()
            }
            if (retryZones) Action("Повторить зоны") {
                lab.zones.set(Fault.Normal)
                layer.tryRetryFailedTiles()
            }
            if (listFailed) Action("Повторить список") { lab.list.set(Fault.Normal) }
            if (detailsFailed) Action("Повторить детали") { lab.details.set(Fault.Normal) }
        }
    }
}
