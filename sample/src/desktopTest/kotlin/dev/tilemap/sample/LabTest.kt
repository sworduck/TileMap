@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.sample

import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test

class LabTest {
    @Test fun desktopScreen() = onUi {
        val requests = ConcurrentHashMap.newKeySet<String>()
        val ui = scene(820) { MapLab { requests.add(it); readFixture(it) } }
        try {
            ui.until("A visible") {
                "A/2/3/1.png" in requests && ui.frame { bmp ->
                    // Wait for the whole 4x4 grid, including the clipped outer cells.
                    listOf(100, 215, 475, 735).withIndex().all { (x, px) ->
                        listOf(143, 232, 486, 692).withIndex().all { (y, py) ->
                            bmp.getColor(px, py) == mint + (x * 12 shl 16) - (y * 13 shl 8)
                        }
                    }
                }
            }
            ui.frame("desktop") {}
            ui.tap(145, 80)
            ui.until("B visible") { "B/2/3/1.png" in requests && ui.pixel(100, 200) == 0xffffdc8d.toInt() }
            ui.tap(245, 80)
            ui.until("floor overview") { requests.count { it.startsWith("floor/") } == 16 }
            ui.until("receiving and shipping areas") {
                ui.pixel(205, 215) == 0xff75c8b6.toInt() && ui.pixel(380, 585) == 0xffccaeec.toInt()
            }
            ui.frame("desktop-floor") {}
            ui.tap(139, 746)
            ui.until("zoom preserves the center of the floor") {
                ui.pixel(410, 417) == 0xffe7e9e9.toInt() && ui.pixel(205, 215) != 0xff75c8b6.toInt()
            }
            ui.tap(740, 30)
            ui.until("library floor overview") { ui.pixel(205, 215) == 0xff75c8b6.toInt() }
            ui.tap(55, 80)
            ui.until("library world") { ui.pixel(200, 200) == mint }
            ui.frame("desktop-library") {}
            ui.tap(145, 80)
            ui.until("library palette B") { ui.pixel(200, 200) == apricot }
        } finally {
            ui.close()
        }
    }
}
