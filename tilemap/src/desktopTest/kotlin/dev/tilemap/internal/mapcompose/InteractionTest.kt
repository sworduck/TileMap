@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")
package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.*

class InteractionTest {
    private val space = PixelSpace("floor",512,512,2)
    private val mid = PixelPoint(256.0,256.0)

    @Test fun placeholdersNeverMaskARealTile() = ui {
        val gate = CompletableDeferred<Unit>()
        val bytes = png()
        val source = TileSource("first",space) { id ->
            when {
                id.x == 0 && id.y == 0 -> bytes
                id.x == 0 -> null
                id.y == 0 -> error("test")
                else -> { gate.await(); bytes }
            }
        }
        val state = TileMapState(mid,1.0)
        val art = TilePlaceholders(ColorPainter(Color.Yellow),ColorPainter(Color.Blue),ColorPainter(Color.Red))
        withScene(512,content = { TileMap(source,state = state,style = flat,placeholders = art) }) {
            until("partial") { state.loadState == TileLoadState(4,1,1,1) }
            frames(4)
            frame { image ->
                assertEquals(MINT,image.getColor(70,70))
                assertEquals(0xff0000ff.toInt(),image.getColor(70,326))
                assertEquals(0xffff0000.toInt(),image.getColor(326,70))
                assertEquals(0xffffff00.toInt(),image.getColor(326,326))
            }
            gate.complete(Unit)
            until("loaded") { frame { it.getColor(326,326) == MINT } }
        }
    }

    @Test fun parentCanScrollInBothCardModes() = ui {
        for (mode in listOf(TileGestureMode.TwoFinger,TileGestureMode.TapToActivate())) {
            val state = TileMapState(mid,1.0)
            val source = TileSource("x",space) { null }
            lateinit var list: LazyListState
            var clicks = 0
            withScene(content = {
                list = rememberLazyListState()
                LazyColumn(state = list) {
                    item {
                        TileMap(source,Modifier.height(256.dp),state,gestureMode = mode,onMapClick = { clicks++ })
                    }
                    item { Spacer(Modifier.height(600.dp)) }
                }
            }) {
                until("ready") { state.isReady }
                fun event(type: PointerEventType, y: Int) =
                    sendPointerEvent(type,Offset(90f,y.toFloat()),type = PointerType.Touch)
                event(PointerEventType.Press,200)
                for (y in 190 downTo 80 step 10) { event(PointerEventType.Move,y); frames(2) }
                event(PointerEventType.Release,80)
                frames(10)
                assertTrue(list.firstVisibleItemScrollOffset > 0 || list.firstVisibleItemIndex > 0)
                assertEquals(0,clicks)
                assertEquals(256.0,state.center.y,1.0)
            }
        }
    }
}
