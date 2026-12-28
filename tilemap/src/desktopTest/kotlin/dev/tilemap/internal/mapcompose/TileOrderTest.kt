package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import dev.tilemap.*
import dev.tilemap.internal.engine.core.*
import kotlinx.coroutines.delay
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

class TileOrderTest {
    @Test fun clippedRingsVisitExactlyTheVisibleRectangleOnce() {
        for (h in listOf(1,2,5,19)) for (w in listOf(1,2,6,17)) {
            val matrix = (30 until 30+h).associateWith { 10 until 10+w }
            val original = mutableListOf<Pair<Int,Int>>()
            matrix.visitTiles(null) { row, col -> original.add(row to col) }
            assertEquals(matrix.flatMap { (row, cols) -> cols.map { row to it } }, original)
            for (y in 29..30+h) for (x in 9..10+w) {
                val expected = y.coerceIn(30,29+h) to x.coerceIn(10,9+w)
                val seen = mutableListOf<Pair<Int,Int>>()
                matrix.visitTiles(TileFocus(y,x)) { row, col -> seen.add(row to col) }
                assertEquals(expected, seen.first())
                assertEquals(original.size, seen.size)
                assertEquals(original.toSet(), seen.toSet())
                val distances = seen.map { (row, col) ->
                    maxOf(kotlin.math.abs(row-expected.first), kotlin.math.abs(col-expected.second))
                }
                assertEquals(distances.sorted(), distances)
            }
        }
        assertFailsWith<IllegalArgumentException> { TileLoading(0) }
        assertFailsWith<IllegalArgumentException> { TileLoading(65) }
        assertFailsWith<IllegalArgumentException> { TileLoadOrder.From(Float.NaN, 0f) }
    }

    @Test fun firstRequestTracksActualCenterAfterReloadAndSettingsChange() = ui {
        val requests = CopyOnWriteArrayList<TileId>()
        val bytes = png()
        val source = TileSource("floor", PixelSpace("floor", 2048, 2048, 4)) { id ->
            requests.add(id)
            bytes
        }
        var order by mutableStateOf<TileLoadOrder>(TileLoadOrder.CenterFirst)
        val state = TileMapState(PixelPoint(1040.0, 1010.0), 3.0)
        withScene(512, content = {
            TileMap(source, loading = TileLoading(1, order), state = state)
        }) {
            suspend fun expect(first: TileId) {
                until("nine visible tiles") { requests.size >= 9 && state.isReady }
                frames(5)
                assertEquals(first, requests.first())
                assertEquals(9, requests.size)
                assertEquals(9, requests.distinct().size)
                assertEquals(1040.0, state.center.x, 1.0)
                requests.clear()
            }
            expect(TileId(3, 4, 3))
            state.reloadTiles()
            expect(TileId(3, 4, 3))
            order = TileLoadOrder.RowMajor
            expect(TileId(3, 3, 2))
            order = TileLoadOrder.From(1f,1f)
            expect(TileId(3, 5, 4))
        }
    }

    @Test fun parallelismLimitsTheLoader() = ui {
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val done = AtomicInteger()
        val source = TileSource("floor", PixelSpace("floor", 2048, 2048, 4)) {
            val n = active.incrementAndGet()
            peak.updateAndGet { p -> maxOf(p, n) }
            try { delay(100); null } finally { active.decrementAndGet(); done.incrementAndGet() }
        }
        withScene(512, content = {
            TileMap(source, TileLoading(2), state = rememberTileMapState(PixelPoint(1040.0,1010.0), 3.0))
        }) {
            until("requests completed") { done.get() >= 9 }
            assertEquals(2, peak.get())
        }
    }
}
