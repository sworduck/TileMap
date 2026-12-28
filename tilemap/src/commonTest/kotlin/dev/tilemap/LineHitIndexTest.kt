@file:OptIn(dev.tilemap.spi.ExperimentalLineRendering::class)

package dev.tilemap

import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.tilemap.internal.camera.*
import dev.tilemap.internal.scene.*
import dev.tilemap.spi.*
import kotlin.test.*

class LineHitIndexTest {
    private val space = PixelSpace("wide", 8192, 2048, 6)
    private val view = Geometry(Window(IntSize(1024, 512), Insets(0,0,0,0,2f)),
        Position(.5,.5,.5), space.grid)
    private val center = UnitPoint(.5,.5)
    private val path = listOf(PixelPoint(4000.0,1024.0), PixelPoint(4200.0,1024.0))
    private val factory: () -> LineBatchRenderer = { error("No rendering in input tests") }
    private val single = LineHitIndex { _, out -> out.visit(0,0,1); true }
    private val fallback = LineHitIndex { _, _ -> false }

    private fun snapshot(block: MapScope<PixelPoint>.() -> Unit): LineBatch {
        val layers = SceneLayers()
        buildScene(space,TileMapStyle(),layers = layers) { useLineRenderer(factory); block() }
        return checkNotNull(layers.batch)
    }

    @Test fun sharedCanvasCollectsAllLinesAndPreservesHitPriority() {
        val hits = mutableListOf<String>()
        val layers = SceneLayers()
        val rest = buildScene(space, TileMapStyle(), layers = layers) {
            polyline("front", path, zIndex = 1f) { hits.add("front") }
            useLineCanvas()
            polyline("back", path) { hits.add("back") }
            useLineCanvas()
            marker("pin", path.first())
        }
        assertEquals(setOf("pin"), rest.keys)
        val batch = assertNotNull(layers.batch)
        assertSame(sharedLineRenderer, batch.factory)
        assertEquals(listOf("front", "back"), batch.strokes.map { it.id })
        assertTrue(batch.selectLine(center, view))
        assertEquals(listOf("front"), hits)
    }

    @Test fun explicitRendererAlwaysWinsAndDefaultIsUnchanged() {
        for (first in listOf(false, true)) {
            val layers = SceneLayers()
            buildScene(space, TileMapStyle(), layers = layers) {
                if (first) useLineCanvas()
                useLineRenderer(factory)
                withLineHitIndex(single) { polyline("road", path) }
                if (!first) useLineCanvas()
            }
            val batch = assertNotNull(layers.batch)
            assertSame(factory, batch.factory)
            assertEquals(1, batch.groups.size)
        }
        val plain = SceneLayers()
        val scene = buildScene(space, TileMapStyle(), layers = plain) { polyline("line", path) }
        assertNull(plain.batch)
        assertEquals(setOf("line"), scene.keys)
    }

    @Test fun editorsCanRequestCanvasBeforeOrAfterExplicitLimits() {
        val policy = LineCanvasCachePolicy(maxPaths = 20, maxVertices = 300)
        fun render(handler: MapScope<PixelPoint>.() -> Unit): () -> LineBatchRenderer {
            val layers = SceneLayers()
            buildScene(space, TileMapStyle(), layers = layers) {
                handler()
                polyline("sample", path)
            }
            return assertNotNull(layers.batch).factory
        }
        val before = render { useLineCanvas(policy); useLineCanvas() }
        val after = render { useLineCanvas(); useLineCanvas(policy.copy()) }
        assertEquals(before, after)
        assertEquals(policy, assertIs<SharedLineRendererFactory>(before).policy)
        val last = render { useLineCanvas(policy); useLineCanvas(LineCanvasCachePolicy(maxPaths = 0)) }
        assertEquals(0, assertIs<SharedLineRendererFactory>(last).policy.maxPaths)
        assertSame(factory, render { useLineCanvas(policy); useLineRenderer(factory) })
        assertSame(factory, render { useLineRenderer(factory); useLineCanvas(policy) })
        assertFailsWith<IllegalArgumentException> { LineCanvasCachePolicy(maxPaths = -1) }
        assertFailsWith<IllegalArgumentException> { LineCanvasCachePolicy(maxVertices = -1) }
    }

    @Test fun equalCoordinatesKeepTheirVersionWhenCallbacksStylesAndMarkersChange() {
        val original = ProjectionCache()
        val initial = SceneLayers()
        buildScene(space, TileMapStyle(), cache = original, layers = initial) {
            useLineCanvas()
            polyline("a", path) { error("Stale callback") }
            polyline("b", path)
        }
        val layers = SceneLayers()
        var clicks = 0
        buildScene(space, TileMapStyle(), previous = original, layers = layers) {
            useLineCanvas()
            marker("pin", path.first())
            polyline("b", path.reversed())
            polyline("a", path.map { it.copy() }, width = 6.dp, zIndex = 3f) { clicks++ }
        }
        val before = assertNotNull(initial.batch)
        val after = assertNotNull(layers.batch)
        assertSame(before.strokes[0].points, after.strokes[1].points)
        assertNotSame(before.strokes[1].points, after.strokes[0].points)
        assertTrue(after.selectLine(center, view))
        assertEquals(1, clicks)
    }

    @Test fun movedVertexUpdatesHitsAndDoesNotKeepThePreviousCallback() {
        var previous: ProjectionCache? = null
        val clicks = mutableListOf<Int>()
        val source = List(2049) { i ->
            val x = when {
                i < 1024 -> 2850.0 + i
                i == 1024 -> 4096.0
                else -> 4318.0 + (i - 1025)
            }
            PixelPoint(x, 1024.0)
        }
        fun frame(points: List<PixelPoint>, version: Int): LineBatch {
            val layers = SceneLayers()
            val next = ProjectionCache()
            buildScene(space, TileMapStyle(), previous, next, layers) {
                useLineCanvas()
                polyline("track", points, width = 2.dp, hitTolerance = 0.dp) { clicks.add(version) }
            }
            previous = next
            return assertNotNull(layers.batch)
        }
        val up = UnitPoint(.5, .375)
        assertTrue(frame(source, 1).selectLine(center, view))
        val moved = frame(source.toMutableList().apply { set(1024, PixelPoint(4096.0, 768.0)) }, 2)
        assertFalse(moved.selectLine(center, view))
        assertTrue(moved.selectLine(up, view))
        val restored = frame(source, 3)
        assertFalse(restored.selectLine(up, view))
        assertTrue(restored.selectLine(center, view))
        assertEquals(listOf(1, 2, 3), clicks)
    }

    @Test fun queryUsesIndependentAxesDensityAndCurrentTolerance() {
        var calls = 0
        val inspect = LineHitIndex { bounds,out ->
            assertEquals(.5-8.0/4096, bounds.topLeft.x, 2e-12)
            assertEquals(.5+8.0/1024, bounds.bottomRight.y, 2e-12)
            out.visit(0,0,1)
            true
        }
        val edge = path.map { PixelPoint(it.x,1040.0) }
        val batch = snapshot {
            withLineHitIndex(inspect) {
                polyline("short", emptyList())
                polyline("edge",edge,width=2.dp,hitTolerance=3.dp) { calls++ }
                polyline("passive",path,width=60.dp)
            }
        }
        assertTrue(batch.selectLine(center,view))
        assertEquals(1,calls)
        val next = snapshot {
            withLineHitIndex(single) {
                polyline("edge",edge,width=2.dp,hitTolerance=2.99.dp) { calls++ }
            }
        }
        assertFalse(next.selectLine(center,view))
        assertEquals(1,calls)
    }

    @Test fun oneWinnerAcrossGroupsPassiveLayersAndOrdinaryLines() {
        val hits = mutableListOf<String>()
        val passive = LineHitIndex { _, _ -> error("Passive group should not be queried") }
        fun choose(z: Float, end: Boolean) = snapshot {
            polyline("before",path) { hits.add("before") }
            withLineHitIndex(single) { polyline("first",path) { hits.add("first") } }
            marker("pin",path.first())
            withLineHitIndex(passive) { polyline("passive", path, zIndex = 100f) }
            withLineHitIndex(fallback) {
                polyline("offset",path.map { PixelPoint(it.x,1025.0) },zIndex=z) { hits.add("offset") }
            }
            withLineHitIndex(single) { polyline("second",path) { hits.add("second") } }
            if (end) polyline("last",path) { hits.add("last") }
        }.selectLine(center,view)
        assertTrue(choose(0f,false))
        assertTrue(choose(1f,true))
        assertTrue(choose(0f,true))
        assertEquals(listOf("second","offset","last"), hits)
    }

    @Test fun onlyRequestedSegmentsAreCheckedAndMissDoesNotDispatch() {
        val points = path + PixelPoint(8000.0,1024.0)
        val endOnly = LineHitIndex { _, out -> out.visit(0,1,2); true }
        val last = snapshot {
            withLineHitIndex(endOnly) {
                polyline("far",points, hitTolerance=0.dp) { fail("First segment was tested") }
            }
        }
        assertFalse(last.selectLine(center,view))
        val miss = snapshot {
            withLineHitIndex(LineHitIndex { _, _ -> true }) {
                polyline("miss",path) { fail("Unexpected full scan") }
            }
        }
        assertFalse(miss.selectLine(center,view))
    }

    @Test fun invalidOffsetsCannotDispatchOutsideTheGroup() {
        for (bad in listOf(LineHitIndex { _,out -> out.visit(1,0,1); true },
            LineHitIndex { _,out -> out.visit(0,0,2); true })) {
            val batch = snapshot {
                withLineHitIndex(bad) { polyline("a",path) { fail("Unexpected callback") } }
                polyline("b",path) { fail("Unexpected callback") }
            }
            assertFailsWith<IllegalArgumentException> { batch.selectLine(center,view) }
        }
    }

    @Test fun projectedGroupsInterleaveWithOrdinaryLinesAndOldIndexGroups() {
        val hits = mutableListOf<String>()
        val route = path.map(space::project)
        fun MapScope<PixelPoint>.prepared(id: String, index: LineHitIndex, z: Float) {
            projectedLines(listOf(id), index, null, 5.dp, 3.dp, key = { it }, points = { route },
                color = { style.lineColor }, zIndex = { z }) { item, point ->
                assertEquals(space.unproject(center), point)
                hits.add(item)
            }
        }
        for (winner in 0..5) {
            fun level(i: Int) = if (winner == i) 1f else 0f
            val batch = snapshot {
                polyline("under", path, zIndex = level(0)) { hits.add("under") }
                prepared("a", single, level(1))
                prepared("b", fallback, level(2))
                withLineHitIndex(single) {
                    polyline("indexed", path, zIndex = level(3)) { hits.add("indexed") }
                }
                polyline("over", path, zIndex = level(4)) { hits.add("over") }
                prepared("c", single, level(5))
            }
            assertEquals(listOf("under", "a", "b", "indexed", "over", "c"), batch.strokes.map { it.id })
            assertTrue(batch.selectLine(center, view))
        }
        assertEquals(listOf("under", "a", "b", "indexed", "over", "c"), hits)
        assertFailsWith<IllegalArgumentException> {
            snapshot { prepared("same", single, 0f); marker("same", path.first()) }
        }
        assertFailsWith<IllegalArgumentException> {
            snapshot { polyline("same", path); prepared("same", single, 0f) }
        }
        assertFailsWith<IllegalArgumentException> {
            snapshot { prepared("a", single, Float.NaN) }
        }
    }

    @Test fun preparedStrokesShareGeometryAndDoNotRetainAnOldClick() {
        val route = path.map(space::project)
        var last: String? = null
        var committed: ProjectionCache? = null
        fun compose(name: String?): LineBatch {
            val cache = ProjectionCache()
            val layers = SceneLayers()
            buildScene(space, TileMapStyle(), committed, cache, layers) {
                useLineRenderer(factory)
                projectedLines(listOf("item"), single, null, 3.dp, 1.dp, key = { it },
                    points = { route }, color = { style.lineColor }, zIndex = { 0f },
                    onClick = if (name == null) null else { _, _ -> last = name })
            }
            committed = cache
            return checkNotNull(layers.batch)
        }
        val old = compose("first")
        val next = compose("second")
        assertSame(old.strokes.first(), next.strokes.first())
        assertTrue(next.selectLine(center, view))
        assertEquals("second", last)
        val passive = compose(null)
        assertFalse(passive.clickable)
        assertFalse(passive.selectLine(center, view))
    }
}
