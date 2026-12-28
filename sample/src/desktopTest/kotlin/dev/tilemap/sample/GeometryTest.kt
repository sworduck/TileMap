@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.sample

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.test.*
import ovh.plrapps.mapcompose.api.*

class GeometryTest {
    @Test fun t9Reversal() = onUi {
        withMap { m ->
            m.addPath("track", width = 10.dp, color = Color.Red) {
                addPoint(0.375, 0.5)
                addPoint(0.6875, 0.5)
                addPoint(0.4375, 0.5)
            }
            until("start of line") { pixel(160, 256) == RED }
            frame("route-default") { assertEquals(WHITE, it.getColor(384, 256)) }
            m.updatePath("track", simplify = 0f)
            until("end of line") { pixel(384, 256) == RED }
            frame("route-exact") { assertEquals(RED, it.getColor(160, 256)) }
        }
    }

    @Test fun t10Fit() = onUi {
        withMap { map ->
            map.setVisibleAreaPadding(left = 0, right = 0, top = 0, bottom = 192)
            val bounds = BoundingBox(0.45, 0.87, 0.55, 0.99)
            val padding = Offset(32f / 512, 32f / 320)
            for ((ratio, target) in listOf(0f to 501.76, 0.375f to 309.76, 0.40625f to 293.76, 0f to 501.76)) {
                map.setScrollOffsetRatio(0f, ratio)
                map.snapScrollTo(bounds, padding)
                frames(3)
                val y = 256.0 + (bounds.yBottom - map.centroidY) * 1024 * map.scale
                assertEquals(target, y, 1.0)
                assertEquals(ratio == 0.40625f, y <= 304)
                println("T10 ratio=$ratio y=$y")
            }
        }
    }
}
