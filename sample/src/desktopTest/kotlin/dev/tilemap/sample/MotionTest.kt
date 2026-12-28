@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.sample

import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.test.*
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import ovh.plrapps.mapcompose.api.*
import ovh.plrapps.mapcompose.ui.MapUI

class MotionTest {
    @Test fun t4Cancel() = onUi {
        for (mode in listOf("cancel", "stop", "both", "replace")) withMap { map ->
            val command = launch { map.scrollTo(0.70, 0.5, animationSpec = tween(500)) }
            until("moving") { map.centroidX > 0.51 }
            if (mode != "stop") command.cancelAndJoin()
            if (mode != "cancel") map.stopAnimations()
            val x = map.centroidX
            assertTrue(x < 0.69)
            if (mode == "replace") map.snapScrollTo(0.4, 0.5)
            frames(60)
            println("T4 $mode $x -> ${map.centroidX}")
            val expected = when (mode) {
                "both" -> x
                "replace" -> 0.4
                else -> 0.70
            }
            assertEquals(expected, map.centroidX, 0.001)
            command.cancelAndJoin()
        }
    }

    @Test fun t5Resize() = onUi {
        val map = state()
        val full = IntSize(512, 512)
        var requested by mutableStateOf(full)
        var measured: IntSize? = null
        val ui = scene {
            Box {
                MapUI(Modifier.requiredSize(requested.width.dp, requested.height.dp)
                    .onSizeChanged { measured = it }, map)
            }
        }
        try {
            ui.until("layout") { measured == full }
            for (pause in listOf(IntSize.Zero, IntSize(0, 512), IntSize(512, 0))) {
                map.snapScrollTo(0.45, 0.45)
                ui.frames(3)
                val x = map.centroidX
                val y = map.centroidY
                requested = pause
                ui.until("zero dimension") { measured == pause }
                ui.frames(2)
                requested = full
                ui.until("valid size") { measured == full }
                ui.frames(2)
                println("T5 $pause drift px = ${(map.centroidX - x) * 1024}, ${(map.centroidY - y) * 1024}")
                if (pause == IntSize.Zero) {
                    assertEquals(0.25, map.centroidX - x, 0.001)
                    assertEquals(0.25, map.centroidY - y, 0.001)
                }
                map.snapScrollTo(x, y)
                ui.frames(4)
                assertEquals(x, map.centroidX, 1.0 / 1024)
                assertEquals(y, map.centroidY, 1.0 / 1024)
            }
        } finally {
            ui.close()
            map.shutdown()
        }
    }
}
