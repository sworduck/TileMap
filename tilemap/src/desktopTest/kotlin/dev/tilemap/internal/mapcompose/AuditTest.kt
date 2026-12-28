@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.*
import dev.tilemap.*
import dev.tilemap.internal.MapMetrics
import dev.tilemap.internal.scene.*
import java.io.File
import kotlin.test.*

/**
 * Observational probes. The CSVs record behavior under overload, not acceptance criteria.
 * Only invariants that must already hold (e.g. convergence after quiescence) are assertions.
 */
class AuditTest {
    private val space = PixelSpace("sheet", 1024, 1024, 3)
    private fun output(name: String) = File("build/audit/$name.csv").apply { parentFile.mkdirs() }

    @Test fun movingPrefixAndQueuedAdditions() {
        val lines = object : LineBackend {
            override fun addLine(id: String, line: LineSpec) = error("No lines")
            override fun updateLine(id: String, points: List<UnitPoint>?, color: Color?, width: Dp?, z: Float?) = error("No lines")
            override fun removeLine(id: String) = error("No lines")
        }
        val report = output("queue")
        report.writeText("moving,intervalBatches,appliedAt60,queuedAt60,discarded,drainBatches,finalSize\n")
        val ids = (0 until 1000).toList()
        for (moving in listOf(0, 1, 127, 128, 129, 256, 1000)) for (interval in listOf(1, 2, 6)) {
            val metrics = MapMetrics()
            val queue = SceneReconciler(lines, EventRouter { true }, metrics)
            fun snapshot(tick: Int) = buildScene(space, flat) {
                markers(ids, key = Int::toString, position = {
                    PixelPoint(it.toDouble(), if (it < moving) 250.0 + tick else 250.0)
                })
            }
            repeat(60) { tick ->
                if (tick % interval == 0) queue.submit(snapshot(tick), true)
                if (queue.pending) queue.applyBatch(budgetNanos = Long.MAX_VALUE)
            }
            assertEquals(1000, queue.markers.value.size, "No starvation with $moving moving every $interval")
            val prefix = "$moving,$interval,${queue.markers.value.size},${metrics.queued},${metrics.discarded}"
            var drain = 0
            while (queue.pending) {
                check(++drain <= 10)
                queue.applyBatch(budgetNanos = Long.MAX_VALUE)
            }
            val final = snapshot(59 - 59 % interval).values.map { (it as MarkerSpec).placement }
            assertEquals(final, queue.markers.value.map { it.placement })
            assertEquals(0, metrics.queued)
            report.appendText("$prefix,$drain,${final.size}\n")
            queue.close()
        }
    }

    @Test fun inspectMarkerAndIdleContracts() = ui {
        val sheet = TileSource("sheet", space) { null }
        val point = PixelPoint(512.0, 512.0)
        val camera = TileMapState(point, 2.0)
        val log = mutableListOf<String>()
        var interactive by mutableStateOf(true)
        var listen by mutableStateOf(false)
        var idle = 0
        val report = output("input")
        report.writeText("case,pixel,callback\n")
        withScene(content = {
            TileMap(sheet, state = camera, style = flat,
                behavior = TileMapBehavior(panEnabled = interactive, zoomEnabled = interactive, idleMillis = 0),
                onMapClick = { log.add("map") }, onViewportIdle = if (listen) ({ idle++ }) else null) {
                for ((id, color) in listOf("red" to Color.Red, "blue" to Color.Blue)) {
                    marker(id, point, Offset(.5f,.5f), contentDescription = id, onClick = { log.add(id) }) {
                        Box(Modifier.size(32.dp).background(color))
                    }
                }
            }
        }) {
            until("settled") { camera.isViewportSettled }
            listen = true
            frames(10)
            report.appendText("attachedAfterIdle,na,$idle\n")
            for (mode in listOf(true, false)) {
                interactive = mode
                frames(5)
                val color = frame { it.getColor(128,128) }
                val painted = when (color) {
                    Color.Blue.toArgb() -> "blue"
                    Color.Red.toArgb() -> "red"
                    else -> error("Expected solid pin")
                }
                for (x in listOf(128, 148)) {
                    log.clear()
                    touch(x,128)
                    report.appendText("active=$mode-x=$x,${if (x == 128) painted else "blank"},${log.joinToString("+")}\n")
                    if (x == 128) assertEquals(listOf(painted), log)
                    assertTrue(log.size <= 1)
                }
            }
            camera.moveTo(PixelPoint(532.0, 512.0))
            until("idle after movement") { idle > 0 }
            report.appendText("afterMove,na,$idle\n")
        }
    }

    @Test fun largeHitTargetWithZoomOnly() = ui {
        val sheet = TileSource("sheet", space) { null }
        val point = PixelPoint(512.0, 512.0)
        val camera = TileMapState(point, 2.0)
        val events = mutableListOf<String>()
        withScene(content = {
            TileMap(sheet, state = camera, style = flat,
                behavior = TileMapBehavior(panEnabled = false, zoomEnabled = true),
                onMapClick = { events += "map" }) {
                marker("wide", point, Offset(.5f,.5f), contentDescription = "wide",
                    onClick = { events += "pin" }) { Box(Modifier.size(192.dp).background(Color.Blue)) }
            }
        }) {
            until("ready") { camera.isReady && frame { it.getColor(128,128) == Color.Blue.toArgb() } }
            frames(4)
            sendPointerEvent(PointerEventType.Press, Offset(60f,128f), type = PointerType.Touch)
            repeat(6) { i ->
                frames()
                sendPointerEvent(PointerEventType.Move, Offset(80f + i*20,128f), type = PointerType.Touch)
            }
            sendPointerEvent(PointerEventType.Release, Offset(180f,128f), type = PointerType.Touch)
            frames(28)
            output("drag").writeText("distancePx,centerX,callbacks\n120,${camera.center.x},${events.joinToString("+")}\n")
        }
    }
}
