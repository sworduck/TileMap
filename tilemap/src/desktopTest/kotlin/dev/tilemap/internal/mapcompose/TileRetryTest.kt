@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import dev.tilemap.*
import kotlinx.coroutines.*
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

class TileRetryTest {
    private val origin = GeoPoint(0.0, 0.0)
    private val address = TileId(0, 0, 0)
    private val bad = byteArrayOf(1, 2, 3, 4)

    @Test fun fullReloadRecoversCorruptMemoryEntryWithoutClearingTheCache() = ui {
        val calls = AtomicInteger()
        val cache = TileMemoryCache()
        val source = xyzTileSource("base", 0..0) { if (calls.incrementAndGet() == 1) bad else png() }
        val cached = source.cached(cache).shareLoads(this)
        val offline = source.cached(cache, TileCachePolicy.CacheOnly)
        lateinit var map: TileMapState<GeoPoint>
        withScene(content = {
            map = rememberTileMapState(origin, 0.0)
            TileMap(cached, state = map, style = flat)
        }) {
            until("decoder failure") { map.loadState.failed == 1 }
            assertNull(offline.load(address))
            map.reloadTiles()
            until("corrected image") { map.loadState.loaded == 1 && pixel() == MINT }
            assertContentEquals(png(), offline.load(address))
            assertEquals(2, calls.get())
        }
    }

    @Test fun retryFiltersTheCurrentFrameAndKeepsReadyMissingAndPendingCells() = ui {
        val calls = CopyOnWriteArrayList<TileId>()
        val pending = CompletableDeferred<Unit>()
        val state = TileMapState(PixelPoint(256.0, 256.0), 1.0)
        val source = TileSource("floor", PixelSpace("floor", 512, 512, 2)) { id ->
            calls.add(id)
            when {
                id.x == 0 && id.y == 0 -> { pending.await(); png() }
                id.x == 0 -> null
                calls.count { it == id } > 1 -> png()
                id.y == 0 -> error("offline")
                else -> bad
            }
        }
        withScene(512, content = { TileMap(source, state = state, style = flat) }) {
            until("two failures") { state.loadState == TileLoadState(4, 0, 1, 2) && calls.size == 4 }
            state.dismissTileError()
            val uiThread = Thread.currentThread()
            val seen = mutableListOf<TileError>()
            state.retryFailedTiles {
                assertSame(uiThread, Thread.currentThread())
                seen.add(it)
                it.kind == TileErrorKind.INVALID_IMAGE
            }
            assertEquals(setOf(TileErrorKind.PROVIDER, TileErrorKind.INVALID_IMAGE), seen.map { it.kind }.toSet())
            until("only image repaired") { state.loadState == TileLoadState(4, 1, 1, 1) }
            assertEquals(5, calls.size)
            assertEquals(TileId(1, 1, 1), calls.last())
            repeat(2) { state.retryFailedTiles() }
            until("only provider repaired") { state.loadState == TileLoadState(4, 2, 1, 0) }
            assertEquals(TileId(1, 1, 0), calls.last())
            pending.complete(Unit)
            until("gate released") { state.loadState == TileLoadState(4, 3, 1, 0) }
            state.retryFailedTiles { fail("no failure left") }
            frames(5)
            assertEquals(6, calls.size)
        }
    }

    @Test fun baseAndOverlayRetryDoNotRestartEachOther() = ui {
        val calls = List(2) { AtomicInteger() }
        val cache = TileMemoryCache()
        val base = xyzTileSource("base", 0..0) { if (calls[0].incrementAndGet() == 1) bad else png() }
        val ink = xyzTileSource("ink", 0..0) { if (calls[1].incrementAndGet() == 1) bad else png("B/0/0/0") }
        val state = TileMapState(origin, 0.0)
        val layer = TileOverlayState()
        withScene(workers = 1, content = {
            TileMap(base.cached(cache), state = state, style = flat) {
                tileOverlay("ink", ink.cached(cache), state = layer)
            }
        }) {
            until("both failed") { state.loadState.failed == 1 && layer.loadState.failed == 1 }
            state.retryFailedTiles()
            until("only base") { state.loadState.loaded == 1 && pixel() == MINT && state.tileError == null }
            assertEquals(1, calls[1].get())
            assertEquals(1, layer.loadState.failed)
            layer.dismissTileError()
            layer.retryFailedTiles { it.tile != address }
            frames(3)
            assertEquals(1, layer.loadState.failed)
            repeat(2) { layer.retryFailedTiles { it.tile == address } }
            until("overlay recovered") { layer.loadState.loaded == 1 && pixel() == PEACH && layer.tileError == null }
            assertEquals(listOf(2, 2), calls.map { it.get() })
        }
        layer.retryFailedTiles { fail("detached") }
    }

    @Test fun offlineCorruptionBecomesAMissAndNeverCallsTheLoader() = ui {
        val cache = TileMemoryCache()
        val calls = AtomicInteger()
        val raw = xyzTileSource("offline", 0..0) { calls.incrementAndGet(); png() }
        cache.put(TileCacheKey(raw.id, raw.revision, raw.space.id, raw.space.grid, address), bad)
        val state = TileMapState(origin, 0.0)
        withScene(content = {
            TileMap(raw.cached(cache, TileCachePolicy.CacheOnly), state = state)
        }) {
            until("offline decoder") { state.loadState.failed == 1 }
            state.retryFailedTiles()
            until("offline miss") { state.loadState.missing == 1 && state.tileError == null }
            state.retryFailedTiles()
            frames(4)
            assertEquals(0, calls.get())
        }
    }

    @Test fun corruptionDoesNotEvictANewerGenerationAnotherRevisionOrTheInputOfATransform() = ui {
        val cache = TileMemoryCache()
        val raw = xyzTileSource("base", 0..0) { bad }
        val key = TileCacheKey(raw.id, raw.revision, raw.space.id, raw.space.grid, address)
        val other = key.copy(revision = "other")
        val bytes = png()
        cache.put(other, bytes)
        val state = TileMapState(origin, 0.0)
        // Deterministically replace the entry after lookup and before the decoder returns.
        val source = raw.cached(cache).intercept { tile, next ->
            val stale = next(tile)
            cache.put(key, bytes)
            stale
        }
        withScene(content = { TileMap(source, state = state, style = flat) }) {
            until("late decoder") { state.loadState.failed == 1 }
            assertSame(bytes, cache.get(key))
            assertSame(bytes, cache.get(other))
            state.retryFailedTiles()
            until("new entry") { state.loadState.loaded == 1 && pixel() == MINT }
        }
        val transformed = raw.cached(cache).intercept { tile, next -> next(tile); bad }
        withScene(content = { TileMap(transformed, state = state) }) {
            until("transform failure") { state.loadState.failed == 1 }
            assertSame(bytes, cache.get(key))
        }
        val read = TileCacheRead()
        withContext(read) { assertSame(bytes, cache.get(key)) }
        cache.put(key, bytes)
        checkNotNull(read.onRejected(bytes)).invoke()
        assertSame(bytes, cache.get(key))
    }

    @Test fun replacingErrorsBetweenFramesRepaintsBothBaseAndOverlay() = ui {
        val baseCalls = AtomicInteger()
        val inkCalls = AtomicInteger()
        val base = xyzTileSource("base", 0..0) { if (baseCalls.incrementAndGet() == 1) bad else png() }
        val ink = xyzTileSource("ink", 0..0) { if (inkCalls.incrementAndGet() == 1) bad else png("B/0/0/0") }
        val state = TileMapState(origin, 0.0)
        val layer = TileOverlayState()
        withScene(content = {
            TileMap(base, state = state, style = flat) { tileOverlay("ink", ink, state = layer) }
        }) {
            until("failed frame") { state.loadState.failed == 1 && layer.loadState.failed == 1 }
            frames(2)
            assertEquals(WHITE, pixel())
            // Deliberately let the worker replace the tile without rendering an empty frame.
            state.retryFailedTiles()
            withTimeout(5000) { while (state.loadState.loaded != 1) delay(5) }
            until("base actually drawn") { pixel() == MINT }
            layer.retryFailedTiles()
            withTimeout(5000) { while (layer.loadState.loaded != 1) delay(5) }
            until("overlay actually drawn") { pixel() == PEACH }
            assertEquals(2, baseCalls.get())
            assertEquals(2, inkCalls.get())
        }
    }

    @Test fun identicalFailuresRequireNewExplicitRetriesEvenWithCoalescedEvents() = ui {
        val calls = AtomicInteger()
        val state = TileMapState(origin, 0.0)
        val source = xyzTileSource("broken", 0..0) {
            if (calls.incrementAndGet() <= 3) bad else png()
        }.cached(TileMemoryCache())
        withScene(content = { TileMap(source, state = state, style = flat) }) {
            for (attempt in 1..3) {
                until("attempt $attempt") { calls.get() == attempt && state.loadState.failed == 1 }
                frames(6)
                assertEquals(attempt, calls.get())
                state.retryFailedTiles()
            }
            until("fourth attempt succeeds") { state.loadState.loaded == 1 && pixel() == MINT }
            assertEquals(4, calls.get())
        }
    }

    @Test fun replacingRevisionDuringRetryCancelsStaleWorkAndDoesNotRetryTheReplacement() = ui {
        val calls = AtomicInteger()
        val blocked = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val cache = TileMemoryCache()
        val state = TileMapState(origin, 0.0)
        val layer = TileOverlayState()
        val base = xyzTileSource("base", 0..0) { png() }
        var version by mutableStateOf("one")
        withScene(content = {
            val current = version
            val source = xyzTileSource("layer", 0..0, revision = current) {
                when {
                    calls.incrementAndGet() == 1 -> bad
                    current == "two" -> png("B/0/0/0")
                    else -> {
                        blocked.complete(Unit)
                        try { awaitCancellation() } finally { cancelled.complete(Unit) }
                    }
                }
            }
            TileMap(base, state = state, style = flat) {
                tileOverlay("layer", source.cached(cache), state = layer)
            }
        }) {
            until("initial error") { layer.loadState.failed == 1 }
            layer.retryFailedTiles()
            until("old retry in progress") { blocked.isCompleted && layer.loadState.pending == 1 }
            version = "two"
            until("new revision") { cancelled.isCompleted && layer.loadState.loaded == 1 && pixel() == PEACH }
            layer.retryFailedTiles()
            frames(5)
            assertNull(layer.tileError)
            assertEquals(3, calls.get())
        }
    }

    @Test fun baseRetryWaitsForAnActiveOverlayWhenBothShareOnePermit() = ui {
        val calls = List(2) { AtomicInteger() }
        val release = CompletableDeferred<Unit>()
        val base = xyzTileSource("base", 0..0) { if (calls[0].incrementAndGet() == 1) bad else png() }
        val ink = xyzTileSource("ink", 0..0) { calls[1].incrementAndGet(); release.await(); png() }
        val state = TileMapState(origin, 0.0)
        val layer = TileOverlayState()
        withScene(content = {
            TileMap(base, state = state, loading = TileLoading(1)) { tileOverlay("ink", ink, state = layer) }
        }) {
            until("running overlay") { state.loadState.failed == 1 && calls[1].get() == 1 }
            state.retryFailedTiles()
            frames(8)
            release.complete(Unit)
            until("both recovered") { state.loadState.loaded == 1 && layer.loadState.loaded == 1 }
            assertEquals(listOf(2, 1), calls.map { it.get() })
        }
    }

    @Test fun builtInBannerRetriesInvalidImagesOnlyOnceAndKeepsTheOtherThreeCells() = ui {
        val state = TileMapState(PixelPoint(256.0, 256.0), 1.0)
        val calls = AtomicInteger()
        val source = TileSource("floor", PixelSpace("floor", 512, 512, 2)) {
            if (calls.incrementAndGet() == 1) bad else png()
        }
        withScene(512, content = {
            TileMap(source, state = state)
            TileErrorBanner(state)
        }) {
            until("visible failure") { state.loadState == TileLoadState(4, 3, 0, 1) && state.tileError != null }
            frames(2)
            touch(480, 32)
            until("banner retry") { state.loadState.loaded == 4 && state.tileError == null }
            assertEquals(5, calls.get())
        }
    }

    @Test fun allVisibleFailuresAreSelectedEvenBeyondTheNotificationQueueCapacity() = ui {
        val calls = AtomicInteger()
        val state = TileMapState(PixelPoint(192.0, 192.0), 0.0)
        val source = TileSource("many", PixelSpace("floor", 384, 384, 1, tileSize = 64)) {
            if (calls.incrementAndGet() <= 36) error("unavailable")
            null
        }
        withScene(384, content = { TileMap(source, state = state) }) {
            until("36 failures") { state.loadState.failed == 36 }
            state.dismissTileError()
            val selected = mutableSetOf<TileId>()
            state.retryFailedTiles { selected.add(it.tile) }
            assertEquals(36, selected.size)
            until("36 recovered as normal misses") { state.loadState.missing == 36 }
            assertEquals(72, calls.get())
        }
    }

    @Test fun staleNotificationCannotReopenCellsOutsideTheWindow() = ui {
        val state = TileMapState(PixelPoint(384.0, 384.0), 0.0)
        val calls = CopyOnWriteArrayList<TileId>()
        val source = TileSource("sheet", PixelSpace("floor", 2048, 1024, 1)) {
            calls.add(it)
            if (it.x < 3) error("left")
            png()
        }
        withScene(256, content = { TileMap(source, state = state, style = flat) }) {
            until("left failed") { state.loadState.failed > 0 && state.tileError != null }
            state.moveTo(PixelPoint(1664.0, 384.0))
            until("right loaded") { state.loadState.phase == TileLoadPhase.Complete && pixel() == MINT }
            assertNotNull(state.tileError)
            val before = calls.size
            state.retryFailedTiles { fail("offscreen") }
            frames(4)
            assertEquals(before, calls.size)
        }
    }
}
