@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.sample

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.tilemap.*
import dev.tilemap.demo.*
import kotlin.test.*

class AccuracyTest {
    @Test fun highZoomClipsCircleWithoutCapturingInput() = onUi {
        val center = GeoPoint(0.0,0.0)
        assertTrue(radiusPixels(0.0,20.0,100000.0) > 500000)
        assertEquals(2f,radiusPixels(60.0,20.0,1.0)/radiusPixels(0.0,20.0,1.0),.001f)
        lateinit var camera: TileMapState<GeoPoint>
        val tiles = xyzTileSource("world",18..20) { null }
        var clicks = 0
        var fix by mutableStateOf<GeoPoint?>(null)
        val ui = scene {
            camera = rememberTileMapState(center,20.0)
            Box(Modifier.fillMaxSize()) {
                TileMap(tiles,state = camera,style = TileMapStyle(background = Color.White),
                    onMapClick = { clicks++ })
                AccuracyOverlay(camera,fix,100000.0,Color.Red,Modifier.matchParentSize())
            }
        }
        try {
            ui.until("camera") { camera.isReady && ui.pixel(10,10) == WHITE }
            fix = center
            ui.until("circle") { ui.pixel(10,10) != WHITE }
            ui.frame("accuracy") {
                val corner = it.getColor(10,10)
                assertEquals(corner,it.getColor(500,500))
                assertEquals(corner,it.getColor(256,256))
            }
            ui.tap(288,240)
            assertEquals(1,clicks)
            fix = null
            ui.until("cleared") { ui.pixel(256,256) == WHITE }
        } finally { ui.close() }
    }
}
