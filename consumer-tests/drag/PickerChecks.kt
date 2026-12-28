package example

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private val pickerCases = listOf(
    "pickerDefault", "pickerGeo", "pickerRtl", "pickerDisabled", "pickerCancel", "pickerOutside", "pickerPanel"
)

@Composable
internal fun PickerChecks(previous: Int, report: (String) -> Unit, send: (Int, Offset) -> Unit) {
    var index by remember { mutableIntStateOf(0) }
    if (index == pickerCases.size) {
        LaunchedEffect(Unit) { report("done ${previous + index}") }
        return
    }
    val mode = pickerCases[index]
    key(mode) {
        val finish: (String) -> Unit = { report("$mode $it"); index++ }
        if (mode == "pickerGeo") {
            val source = remember { xyzTileSource("geo", 0..18) { null } }
            PickerScreen(mode, source, GeoPoint(55.7512,37.6184), 15.0, send, finish)
        } else {
            val small = mode == "pickerOutside"
            val side = if (small) 128 else 4096
            val source = remember { TileSource("sheet", PixelSpace("page",side,side,if (small) 1 else 4)) { null } }
            PickerScreen(mode, source, PixelPoint(side/2.0,side/2.0), if (small) 0.0 else 3.0, send, finish)
        }
    }
}

@Composable
private fun <P : Any> PickerScreen(
    mode: String, source: TileSource<P>, initial: P, zoom: Double,
    send: (Int, Offset) -> Unit, finish: (String) -> Unit
) {
    val map = rememberTileMapState(initial,zoom)
    val density = LocalDensity.current
    val outside = mode == "pickerOutside"
    val rtl = mode == "pickerRtl"
    val actualButtons = mode == "pickerDefault" || mode == "pickerCancel"
    val direction = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    var bottom by remember { mutableIntStateOf(0) }
    val padding = PaddingValues(start = 24.dp, top = 8.dp, end = 8.dp, bottom = bottom.dp)
    val target = when {
        outside -> Offset(0.02f,.5f)
        rtl -> Offset(.25f,.40f)
        else -> Offset(.5f,.5f)
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var aim by remember { mutableStateOf(Offset.Unspecified) }
    var picker by remember { mutableStateOf<LocationPickerState<P>?>(null) }
    val accepted = remember { mutableListOf<P>() }
    val idle = remember { mutableListOf<P?>() }
    val counts = remember { IntArray(3) }

    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        TileMap(source, modifier = Modifier.fillMaxSize().onGloballyPositioned {
            origin = it.positionInWindow()
            size = it.size
        }, state = map, contentPadding = padding, behavior = TileMapBehavior(idleMillis = 80),
            onGestureStart = { counts[0]++ }, onMapClick = { counts[1]++ }
        ) {
            if (actualButtons) {
                locationPicker(
                    confirmLabel = "Y", cancelLabel = "N",
                    onCancel = if (mode == "pickerCancel") ({ counts[2]++ }) else null,
                    onPositionIdle = { idle += it }
                ) { accepted += it }
            } else {
                locationPicker(
                    target = target, anchor = Offset(.5f,1f),
                    enabled = mode != "pickerDisabled",
                    onPositionIdle = { idle += it },
                    reticle = {
                        Box(Modifier.size(26.dp,30.dp).background(Color.Red).onGloballyPositioned {
                            aim = it.positionInWindow() + Offset(it.size.width/2f,it.size.height.toFloat())
                        })
                    },
                    controls = { SideEffect { picker = it } }
                ) { accepted += it }
            }
        }
    }

    LaunchedEffect(Unit) {
        snapshotFlow { map.isViewportSettled }.first { it }
        delay(140)
        fun expectedAim() = with(density) {
            val left = (if (rtl) 8 else 24).dp.roundToPx()
            val right = (if (rtl) 24 else 8).dp.roundToPx()
            val top = 8.dp.roundToPx()
            Offset(left + (size.width-left-right)*target.x,
                top + (size.height-top-bottom.dp.roundToPx())*target.y)
        }
        val initialAim = expectedAim()
        if (mode == "pickerDefault" || mode == "pickerGeo") {
            val press = origin + initialAim
            send(0,press)
            repeat(10) {
                delay(28)
                send(2,press + Offset(-16f*(it+1),0f))
            }
            send(1,press + Offset(-160f,0f))
            delay(120)
            snapshotFlow { map.isViewportSettled }.first { it }
        }
        if (mode == "pickerPanel") {
            bottom = 120
            delay(160)
            snapshotFlow { map.isViewportSettled }.first { it }
        }
        delay(100)
        val expected = expectedAim()
        val candidate = map.screenToPoint(expected)
        val unexpected = accepted.isNotEmpty()
        if (actualButtons) {
            val xy = with(density) {
                origin + Offset(expected.x - (if (mode == "pickerCancel") 28.dp.toPx() else 0f),
                    size.height - 60.dp.toPx())
            }
            send(0,xy)
            delay(55)
            send(1,xy)
        } else {
            checkNotNull(picker).confirm()
        }
        delay(360)
        val denied = outside || mode == "pickerDisabled" || mode == "pickerCancel"
        val delta = if (actualButtons) 0f else (aim - origin - expected).getDistance()
        val valid = !unexpected && counts[1] == 0 && delta <= 1f && idle.isNotEmpty() &&
            idle.last() == candidate && (outside == (candidate == null)) &&
            (if (denied) accepted.isEmpty() else accepted.size == 1 && accepted.single() == candidate) &&
            counts[2] == (if (mode == "pickerCancel") 1 else 0) &&
            (mode !in listOf("pickerGeo","pickerDefault") || (counts[0] > 0 && map.center != initial))
        finish("${if (valid) "PASS" else "FAIL"} events=${counts.joinToString(",")} idle=${idle.size} accepted=${accepted.size} errorPx=$delta")
    }
}
