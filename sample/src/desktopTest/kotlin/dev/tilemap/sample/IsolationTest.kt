@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.*
import ovh.plrapps.mapcompose.api.*
import ovh.plrapps.mapcompose.core.TileStreamProvider
import ovh.plrapps.mapcompose.ui.MapUI

class IsolationTest {
    @Test fun t3SoftSwitch() = onUi {
        withMap { map ->
            val id = map.addLayer(TileStreamProvider { _, _, _ -> tile() })
            until("A") { pixel(70, 70) == mint }
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            assertNotNull(map.replaceLayer(id, TileStreamProvider { _, _, _ ->
                started.complete(Unit)
                gate.await()
                null
            }))
            until("B requested") { started.isCompleted }
            frame("soft-wait") { assertEquals(mint, it.getColor(70, 70)) }
            gate.complete(Unit)
            until("B missing") { pixel(70, 70) == WHITE }
        }
    }

    @Test fun t3HardSwitch() = onUi {
        // At the RawSource boundary both 403 and 404 become missing bytes.
        for (result in listOf("missing", "data")) {
            val a = state()
            val b = state()
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val finished = java.util.concurrent.atomic.AtomicInteger()
            a.addLayer(TileStreamProvider { _, _, _ -> tile() })
            a.addMarker("old", 0.5, 0.5, relativeOffset = Offset(-0.5f, -0.5f)) {
                Box(Modifier.size(48.dp).background(Color.Blue))
            }
            b.addLayer(TileStreamProvider { _, _, _ ->
                started.complete(Unit)
                gate.await()
                finished.incrementAndGet()
                if (result == "data") tile("B") else null
            })
            var owner by mutableStateOf(a)
            val ui = scene {
                key(owner) {
                    val current = owner
                    DisposableEffect(current) { onDispose { current.shutdown() } }
                    Box {
                        MapUI(Modifier.fillMaxSize(), current)
                        if (current === a) {
                            Box(Modifier.size(100.dp, 20.dp).background(Color.Red))
                            Box(Modifier.offset(30.dp, 330.dp).size(70.dp).background(Color.Black))
                        }
                    }
                }
            }
            try {
                ui.until("old tile and marker") { ui.pixel(70, 70) == mint && ui.pixel(256, 256) == BLUE }
                ui.frame("hard-a") {
                    assertEquals(RED, it.getColor(10, 10))
                    assertEquals(0xff000000.toInt(), it.getColor(55, 350))
                }
                owner = b
                ui.frame("hard-b-first") { bmp ->
                    for (y in 0..511) for (x in 0..511) {
                        check(bmp.getColor(x, y) == WHITE) { "Leaked A at ($x, $y)" }
                    }
                }
                ui.until("B waiting") { started.isCompleted }
                gate.complete(Unit)
                ui.until("B completed") { finished.get() == 4 }
                val target = if (result == "data") apricot else WHITE
                ui.until("final B") { ui.pixel(70, 70) == target }
                ui.frames(8)
                ui.frame("hard-b-$result") { assertEquals(target, it.getColor(70, 70)) }
            } finally {
                gate.complete(Unit)
                ui.close()
                if (owner === a) b.shutdown()
            }
        }
    }
}
