package example

import dev.tilemap.*
import kotlinx.coroutines.*
import kotlin.test.*

class PickerTest {
    @Test fun delayedResponseCannotReplaceNewSelection() = runBlocking {
        val result = PickerRequest("initial")
        val release = CompletableDeferred<Unit>()
        val previous = launch(start = CoroutineStart.UNDISPATCHED) {
            result.load { release.await(); "previous" }
        }
        result.load { "current" }
        release.complete(Unit)
        previous.join()
        assertEquals("current", result.value)
        assertFalse(result.loading)
        result.load { error("offline") }
        assertTrue(result.failed)
        assertEquals("current", result.value)
        result.load { "new" }
        assertFalse(result.failed)
        assertEquals("new", result.value)
    }

    @Test fun cancellationAndPartialCoverage() = runBlocking {
        val result = PickerRequest("cached")
        val pending = launch(start = CoroutineStart.UNDISPATCHED) { result.load { awaitCancellation() } }
        pending.cancelAndJoin()
        assertFalse(result.failed)
        assertFalse(result.loading)
        val calls = mutableListOf<String>()
        val layer = floor(1).tiles({ calls.add(it); byteArrayOf(1) }, true, Fixture())
        assertNull(layer.load(TileId(0, 0, 1)))
        assertTrue(calls.isEmpty())
        assertNotNull(layer.load(TileId(0, 0, 0)))
        assertEquals(listOf("zone.png"), calls)
    }

    @Test fun addressingAndSelectionKeys() {
        val city = city(false)
        assertEquals(6, city.places.size)
        assertEquals(1000, city(true).places.map { it.id }.toSet().size)
        assertEquals(city.places[0].point, city.places[1].point)
        assertTrue(city.inside(city.places[0].point, MapBounds(GeoPoint(20.0,-20.0),GeoPoint(-20.0,20.0))))
        assertFalse(city.inside(city.places[2].point, MapBounds(GeoPoint(20.0,-20.0),GeoPoint(-20.0,20.0))))
        assertEquals(floor(1).places.first().id, floor(2).places.first().id)
        assertNotEquals(floor(1).space.id, floor(2).space.id)
    }
}
