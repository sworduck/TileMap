@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import dev.tilemap.*
import androidx.compose.ui.unit.dp
import dev.tilemap.internal.scene.*
import dev.tilemap.spi.ExperimentalLineRendering
import dev.tilemap.spi.LineBatchRenderer
import dev.tilemap.spi.useLineRenderer
import kotlin.test.*

private class RecordingLines : LineBackend {
    val ops = mutableListOf<String>()
    override fun addLine(id: String, line: LineSpec) { ops += "line+/$id" }
    override fun removeLine(id: String) { ops += "line-/$id" }
    override fun updateLine(id: String, points: List<UnitPoint>?, color: androidx.compose.ui.graphics.Color?,
                            width: androidx.compose.ui.unit.Dp?, z: Float?) {
        ops += "line/$id/${points != null}/${color != null}/${width != null}/${z != null}"
    }

}

class MarkerSceneTest {
    private val space = PixelSpace("plan", 256, 256, 1)
    private val engine = RecordingLines()
    private val router = EventRouter { true }
    private val metrics = dev.tilemap.internal.MapMetrics()
    private val scene = SceneReconciler(engine, router, metrics)
    private val slots get() = scene.markers.value
    private val clicks = mutableListOf<String>()
    private fun desired(ids: List<String>, version: Int, x: Double = 100.0) =
        buildScene(space, TileMapStyle()) {
            markers(ids, key = { it }, position = { PixelPoint(if (it == "B") x else 60.0, 32.0) },
                contentDescription = { "$it/$version" }, onClick = { clicks += "$it/$version" })
        }

    @OptIn(ExperimentalLineRendering::class)
    @Test fun batchCollectsAllLinesOnceAndLeavesOnlyMarkersInQueue() = ui {
        val layers = SceneLayers()
        val factory: () -> LineBatchRenderer = { error("Renderer may only be created by the mounted canvas") }
        val points = listOf(PixelPoint(0.0, 20.0), PixelPoint(240.0, 20.0))
        val desired = buildScene(space, TileMapStyle(), layers = layers) {
            polyline("before", points)
            useLineRenderer(factory)
            repeat(5000) { i -> polyline("r$i", points) { clicks.add("r$i") } }
            useLineRenderer(factory)
            marker("pin", points.first())
            polyline("after", points)
        }
        val batch = assertNotNull(layers.batch)
        assertEquals(5002, batch.strokes.size)
        assertEquals("before", batch.strokes.first().id)
        assertEquals("after", batch.strokes.last().id)
        assertEquals(5000, batch.lines.count { it.click != null })
        assertEquals(setOf("pin"), desired.keys)
        scene.submit(desired, true)
        scene.applyBatch(limit = 1)
        assertFalse(scene.pending)
        assertEquals(1, slots.size)
        assertTrue(engine.ops.isEmpty())
        scene.close()
        assertFailsWith<IllegalArgumentException> {
            buildScene(space, TileMapStyle()) {
                polyline("same", points)
                useLineRenderer(factory)
                marker("same", points.first())
            }
        }
        assertFailsWith<IllegalArgumentException> {
            buildScene(space, TileMapStyle()) {
                useLineRenderer(factory)
                useLineRenderer { error("conflicting renderer") }
            }
        }
    }

    @Test fun mixedSceneUpdatesOnlyChangedFieldsAndReplacesTypes() = ui {
        val points = listOf(PixelPoint(10.0, 20.0), PixelPoint(40.0, 20.0))
        suspend fun apply(block: MapScope<PixelPoint>.() -> Unit): List<String> {
            engine.ops.clear()
            scene.submit(buildScene(space, TileMapStyle(), content = block), true)
            while (scene.pending) scene.applyBatch(limit = 1)
            return engine.ops.toList()
        }
        val blue = androidx.compose.ui.graphics.Color.Blue
        assertEquals(listOf("line+/r"), apply { polyline("r", points) })
        assertTrue(apply { polyline("r", points.toList()) }.isEmpty())
        assertEquals(listOf("line/r/false/true/false/true"), apply { polyline("r", points, blue, zIndex = 2f) })
        assertEquals(listOf("line/r/true/false/false/false"), apply {
            polyline("r", points.reversed(), blue, zIndex = 2f)
        })
        assertEquals(listOf("line-/r"), apply { marker("r", points.first()) })
        val pin = slots.single()
        assertEquals(space.project(points.first()), pin.placement.point)
        assertEquals(listOf("line+/r"), apply { polyline("r", points) })
        assertTrue(slots.isEmpty())
        assertFalse(pin.active)
        assertEquals(listOf("line-/r"), apply { polyline("r", points.take(1)) })
    }

    @Test fun onlyGeometryOrPaintChangesReachBackendEvenDuringPendingAdds() = ui {
        val points = listOf(PixelPoint(0.0,128.0), PixelPoint(256.0,128.0))
        val view = dev.tilemap.internal.camera.Geometry(
            dev.tilemap.internal.camera.Window(androidx.compose.ui.unit.IntSize(256,256),
                dev.tilemap.internal.camera.Insets(0,0,0,0,1f)),
            dev.tilemap.internal.camera.Position(.5,.5,1.0),space.grid)
        fun roads(version: Int, highlight: Int = -1) = buildScene(space, TileMapStyle()) {
            repeat(5000) { id ->
                polyline("road$id", points, width = if (id == highlight) 6.dp else 2.dp,
                    hitTolerance = version.dp, onClick = { clicks += "$version/$id" })
            }
        }
        scene.submit(roads(1),true)
        scene.applyBatch(10,Long.MAX_VALUE)
        val generation = scene.generation
        scene.submit(roads(2),true)
        assertEquals(generation, scene.generation)
        while (scene.pending) scene.applyBatch()
        assertEquals(5000,engine.ops.size)
        engine.ops.clear()
        scene.submit(roads(3),true)
        assertFalse(scene.pending)
        assertTrue(scene.selectLine(UnitPoint(.5,132.0/256),view))
        assertEquals(listOf("3/4999"),clicks)
        scene.submit(roads(4,77),true)
        while (scene.pending) scene.applyBatch()
        assertEquals(listOf("line/road77/false/false/true/false"),engine.ops)
        scene.submit(buildScene(space, TileMapStyle()) {
            repeat(5000) { id -> polyline("road$id", points, width = if(id==77) 6.dp else 2.dp) }
        },true)
        assertFalse(scene.pending)
        assertFalse(scene.selectLine(UnitPoint(.5,.5),view))
        scene.close()
    }

    @Test fun descriptionCanAppearAndDisappearWithoutReplacingAnIcon() = ui {
        fun mark(label: String?) = buildScene(space, TileMapStyle()) {
            marker("id", PixelPoint(50.0, 50.0), contentDescription = label)
        }
        scene.submit(mark(null), true)
        scene.applyBatch()
        assertTrue(router.described.isEmpty())
        val slot = slots.single()
        scene.submit(mark("Place"), true)
        assertSame(slot, router.described.values.single())
        scene.submit(mark(null), true)
        assertTrue(router.described.isEmpty())
        scene.submit(mark("Again"), true)
        scene.close()
        assertTrue(router.described.isEmpty())
    }

    @Test fun reorderFilterAndReuseId() = ui {
        val abc = listOf("A","B","C")
        val cbd = listOf("C","B","D")
        scene.submit(desired(abc, 1), true)
        scene.applyBatch(budgetNanos = Long.MAX_VALUE)
        val a = slots.first()
        val b = slots[1]
        engine.ops.clear()
        scene.submit(desired(cbd, 2, 144.0), true)
        assertFalse(router.activate(a))
        assertTrue(router.activate(b))
        assertEquals(listOf("B/2"), clicks)
        scene.applyBatch(budgetNanos = Long.MAX_VALUE)
        assertTrue(engine.ops.isEmpty())
        assertEquals(listOf(2L,3L,4L), slots.map { it.token })
        assertSame(b, slots.first())
        assertEquals(144.0 / 256, b.placement.point.x)
        val published = slots
        engine.ops.clear()
        scene.submit(desired(cbd.reversed(), 3, 144.0), true)
        assertFalse(scene.pending)
        assertTrue(engine.ops.isEmpty())
        assertSame(published, slots)
        assertTrue(router.activate(b))
        assertEquals("B/3", clicks.last())
        scene.submit(emptyMap(), true)
        scene.submit(desired(listOf("B"), 4), true)
        scene.applyBatch(budgetNanos = Long.MAX_VALUE)
        val fresh = slots.single()
        assertNotSame(fresh, b)
        assertFalse(router.activate(b))
        assertEquals(2, clicks.size)
        assertTrue(router.activate(fresh))
        assertEquals("B/4", clicks.last())
        scene.close()
        assertFalse(router.activate(fresh))
    }

    @Test fun replace7000After450AndKeepOnly80() = ui {
        val all = (1..7000).map { it.toString() }
        scene.submit(desired(all, 1), true)
        scene.applyBatch(450, Long.MAX_VALUE)
        assertEquals(450, slots.size)
        val version = scene.generation
        scene.submit(desired(all, 2), true)
        assertEquals(version, scene.generation)
        val wanted = all.take(30) + all.takeLast(50)
        scene.submit(desired(wanted, 3), true)
        var steps = 0
        while (scene.pending) {
            scene.applyBatch(13, Long.MAX_VALUE)
            scene.submit(desired(wanted, ++steps + 3), true)
            assertTrue(steps < 40)
        }
        assertEquals(80, slots.size)
        assertEquals(500L, slots.maxOf { it.token })
        assertEquals(420 + 500, metrics.applied)
        assertEquals(30, slots.count { it.token <= 450L })
        slots.forEach { router.activate(it) }
        assertEquals(wanted.map { "$it/${steps+3}" }.toSet(), clicks.toSet())
    }

    @Test fun continuousUpdatesServeEveryKeyAndLineWithoutQuiescence() = ui {
        val ids = (0..255).toList()
        val points = listOf(PixelPoint(10.0,10.0), PixelPoint(40.0,30.0))
        fun feed(tick: Int) = buildScene(space, TileMapStyle()) {
            markers(if (tick % 2 == 0) ids else ids.reversed(),
                key = { "id-$it" }, position = { PixelPoint(it.toDouble(), tick.toDouble()) })
            polyline("route", points, width = (tick + 1).dp)
        }
        repeat(18) { tick ->
            scene.submit(feed(tick),true)
            scene.applyBatch(32,Long.MAX_VALUE)
            if (tick == 8) {
                assertEquals(256,slots.size)
                assertTrue("line+/route" in engine.ops)
            }
        }
        // One pass over 257 pending keys takes at most nine 32-command batches.
        assertTrue(slots.all { it.placement.point.y >= 9.0 / 256.0 })
        assertTrue(engine.ops.any { it.startsWith("line/route/") })
        while (scene.pending) scene.applyBatch(32,Long.MAX_VALUE)
        assertTrue(slots.all { it.placement.point.y == 17.0 / 256.0 })
        assertEquals(0,metrics.queued)
        scene.close()
    }

    @Test fun carriedAddsAreRevalidatedAfterTypeChangeAndKeyReuse() = ui {
        val coordinates = listOf(PixelPoint(10.0,10.0), PixelPoint(80.0,65.0))
        scene.submit(desired(listOf("A","B","C"),1),true)
        scene.applyBatch(1,Long.MAX_VALUE)
        val original = slots.single()
        scene.submit(buildScene(space, TileMapStyle()) {
            polyline("A",coordinates)
            polyline("B",coordinates)
        },true)
        assertFalse(router.activate(original))
        scene.submit(desired(listOf("A","B","D"),3),true)
        while (scene.pending) scene.applyBatch(1,Long.MAX_VALUE)
        assertTrue(engine.ops.isEmpty())
        assertEquals(3,slots.size)
        assertFalse(router.activate(original))
        slots.forEach { assertTrue(router.activate(it)) }
        assertEquals(setOf("A/3","B/3","D/3"),clicks.toSet())
        scene.close()
    }

    @Test fun changingGeometryDuringEachBatchConverges() = ui {
        val ids = listOf("B") + (1..100).map { it.toString() }
        repeat(18) {
            scene.submit(desired(ids, it, 90.0 + it), true)
            scene.applyBatch(8, Long.MAX_VALUE)
        }
        while (scene.pending) scene.applyBatch()
        assertEquals(101, slots.size)
        assertEquals(107.0 / 256, slots.first().placement.point.x)
        engine.ops.clear()
        val before = slots
        scene.submit(desired(ids, 42, 107.0), false)
        assertFalse(scene.pending)
        assertFalse(router.gestures)
        assertSame(before, slots)
        assertTrue(router.activate(slots.first()))
        assertEquals("B/42", clicks.single())
        scene.close()
        assertFalse(scene.pending)
    }
}
