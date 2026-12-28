@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.internal.*
import kotlin.test.*

class PanCostTest {
    @Test fun movingTheCameraDoesNotRebuildStaticMarkers() = ui {
        for (described in listOf(false, true)) {
            val metrics = MapMetrics()
            val camera = TileMapState(PixelPoint(512.0,512.0), 2.0)
            val source = TileSource("probe",PixelSpace("page",1024,1024,3)) { null }
            val points = List(1000) { PixelPoint(320.0 + it % 40 * 10,320.0 + it / 40 * 15) }
            var builders = 0
            var renders = 0
            withScene(512, content = {
                CompositionLocalProvider(LocalMapMetrics provides metrics) {
                    TileMap(source, state = camera, style = flat) {
                        builders++
                        markers(points, key = { it.toString() }, position = { it },
                            contentDescription = { if (described) "pin" else null },
                            onClick = if (described) ({ _: PixelPoint -> }) else null) {
                            SideEffect { renders++ }
                            Box(Modifier.size(3.dp))
                        }
                    }
                }
            }) {
                until("complete") { camera.isReady && renders >= 1000 && metrics.queued == 0 }
                frames(4)
                val before = listOf(builders, renders, metrics.applied)
                repeat(40) { i ->
                    camera.moveTo(PixelPoint(480.0 + i,512.0))
                    frames()
                }
                assertEquals(519.0, camera.center.x, .01)
                assertEquals(before,listOf(builders,renders,metrics.applied),"described=$described")
                assertEquals(1000,metrics.applied)
            }
        }
    }
}
