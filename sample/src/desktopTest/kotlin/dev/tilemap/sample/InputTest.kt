@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.test.*
import ovh.plrapps.mapcompose.api.*
import ovh.plrapps.mapcompose.ui.MapUI

class InputTest {
    @Test fun t6Static() = onUi {
        val map = state()
        map.disableGestures()
        map.disableMouseWheelZoom()
        var engine = 0
        var background = 0
        var selected by mutableStateOf("first")
        val clicks = mutableListOf<String>()
        val anchor = Offset(-0.5f, -0.5f)
        map.onMarkerClick { _, _, _ -> engine++ }
        map.onTap { _, _ -> engine++ }
        map.addMarker("base", 0.375, 0.5, relativeOffset = anchor) {
            Box(Modifier.size(48.dp).background(Color.Red))
        }
        for (priority in 1..2) {
            map.addMarker("slot$priority", 0.625, 0.5, relativeOffset = anchor,
                zIndex = priority.toFloat(), clickable = false) {
                val item = selected
                Box(Modifier.size(48.dp)
                    .background(if (priority == 2) Color.Blue else Color.Green)
                    .clickable { clicks.add("$priority/$item") })
            }
        }
        var intercept by mutableStateOf(false)
        val ui = scene {
            val taps = if (intercept) Modifier.pointerInput(Unit) {
                detectTapGestures { background++ }
            } else Modifier
            MapUI(Modifier.fillMaxSize().then(taps), map)
        }
        try {
            ui.until("markers") { ui.pixel(128, 256) == RED && ui.pixel(384, 256) == BLUE }
            ui.tap(128, 256)
            ui.tap(75, 75)
            assertEquals(0, engine)
            intercept = true
            ui.frames(4)
            ui.tap(384, 256)
            selected = "latest"
            ui.frames(4)
            ui.tap(384, 256)
            assertEquals(listOf("2/first", "2/latest"), clicks)
            assertEquals(0, background)
            ui.tap(75, 75)
            assertEquals(1, background)
            assertEquals(0, engine)
        } finally {
            ui.close()
            map.shutdown()
        }
    }
}
