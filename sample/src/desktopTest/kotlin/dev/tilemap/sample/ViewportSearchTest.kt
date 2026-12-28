@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.sample

import androidx.compose.runtime.*
import dev.tilemap.*
import dev.tilemap.demo.*
import kotlinx.coroutines.*
import kotlin.coroutines.*
import kotlin.test.*

class ViewportSearchTest {
    private val space = PixelSpace("warehouse", 1024, 1024, 3)
    private val center = PixelPoint(512.0, 512.0)
    private val a = MapViewport(center, 1.0, MapBounds(PixelPoint(0.0, 0.0), PixelPoint(650.0, 650.0)))
    private val b = a.copy(bounds = MapBounds(center, PixelPoint(900.0, 900.0)))
    private val first = Destination("a", "Лес", "Парки", PixelPoint(200.0, 120.0))
    private val second = Destination("b", "Кафе на площади", "Кафе", center)

    // This fake deliberately ignores cancellation. The caller chooses the order of completion.
    private class Repository(scope: CoroutineScope) {
        val keys = mutableListOf<SearchKey<PixelPoint>>()
        val replies = mutableListOf<Continuation<List<Destination<PixelPoint>>>>()
        val model = ViewportSearch<PixelPoint>(scope) { key ->
            keys += key
            suspendCoroutine { replies += it }
        }
    }

    @Test fun t7LateReplyBeforeNextIdleAndSameBoundsChanges() {
        val repo = Repository(CoroutineScope(Dispatchers.Unconfined))
        val token = Any()
        with(repo.model) {
            attach(token, "demo", "1")
            observe(token, a, true) // 0 ms
            observe(token, a, false) // 80 ms
            observe(token, b, false) // 220 ms
            repo.replies[0].resume(listOf(first)) // 350 ms
            assertFalse(loading)
            assertTrue(items.isEmpty())
            assertEquals(1, repo.keys.size)
            observe(token, b, true) // 520 ms
            observe(token, b, true)
            assertTrue(loading)
            repo.replies[1].resume(listOf(second)) // 610 ms
            assertEquals(listOf(second), items)
            select("b")
            assertEquals(second, selected)
            filter(Filters(category = "Парки"))
            filter(filters)
            observe(token, b, true)
            assertEquals(3, repo.keys.size)
            assertNull(selectedId)
            val newOwner = Any()
            attach(newOwner, "demo", "2")
            observe(newOwner, b, true)
            observe(newOwner, b, true)
            detach(token)
            observe(token, a, true)
            assertEquals(4, repo.keys.size)
            assertEquals("2", repo.keys.last().floor)
            assertEquals("Парки", repo.keys.last().filters.category)
            repo.replies[2].resumeWithException(IllegalStateException())
            assertFalse(failed)
            assertTrue(loading)
            repo.replies[3].resume(listOf(first))
            select("a")
            observe(newOwner, b.copy(zoom = 2.0), true)
            repo.replies[4].resume(emptyList())
            assertNull(selectedId)
            retry()
            repo.replies[5].resumeWithException(IllegalStateException())
            assertTrue(failed)
            retry()
            repo.replies[6].resume(emptyList())
            assertFalse(failed)
        }
    }

    @Test fun actualMapDisposalAndReentryWithSameModel() = onUi {
        val repo = Repository(this)
        val source = TileSource("warehouse", space) { null }
        var open by mutableStateOf(true)
        var floor by mutableStateOf("1")
        lateinit var camera: TileMapState<PixelPoint>
        val ui = scene {
            if (open) {
                camera = rememberTileMapState(center, 1.0)
                BindSearch(camera, repo.model, "demo", floor)
                TileMap(source, state = camera, behavior = TileMapBehavior(idleMillis = 120))
            }
        }
        try {
            with(ui) {
                until("A idle") { repo.keys.size == 1 }
                camera.moveTo(center, 2.0)
                until("invalidation before next idle") { !repo.model.loading }
                assertEquals(1, repo.keys.size)
                repo.replies[0].resume(listOf(first))
                frames()
                assertTrue(repo.model.items.isEmpty())
                until("B idle") { repo.keys.size == 2 }
                open = false
                until("detached") { !repo.model.loading }
                open = true
                until("reopened") { repo.keys.size == 3 }
                repo.replies[1].resume(listOf(first))
                frames(2)
                assertTrue(repo.model.loading)
                assertTrue(repo.model.items.isEmpty())
                repo.replies[2].resume(listOf(second))
                until("fresh result") { repo.model.items == listOf(second) }
                floor = "2"
                until("floor") { repo.keys.size == 4 }
                frames(4)
                assertEquals(4, repo.keys.size)
                assertEquals(repo.keys[2].copy(floor = "2"), repo.keys[3])
                repo.replies[3].resume(emptyList())
            }
        } finally {
            ui.close()
            repo.replies.forEach { runCatching { it.resume(emptyList()) } }
        }
    }

    @Test fun localSearchCombinesAreaCategoryAndText() {
        val key = SearchKey("demo", "1", Filters(" ПЛОЩАДИ ", "Кафе"), a.bounds, a.zoom)
        val places = listOf(first, second)
        assertEquals(listOf(second), visiblePlaces(space, key, places))
        assertTrue(visiblePlaces(space, key.copy(filters = Filters("лес"), bounds = b.bounds), places).isEmpty())
        assertTrue(visiblePlaces(space, key.copy(filters = Filters("лес", "Кафе")), places).isEmpty())
    }
}
