@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import dev.tilemap.*
import dev.tilemap.internal.session.TileErrors
import kotlinx.coroutines.*
import kotlinx.io.buffered
import kotlinx.io.readByteArray
import kotlin.test.*

class ProviderTest {
    @Test fun recoveryOnlyClearsTheAffectedCellAndNeverResurrects() = runBlocking {
        val queue = TileErrors()
        val token = Any()
        queue.switchTo(token)
        val first = TileError("source", TileId(1,0,0), TileErrorKind.NETWORK)
        val other = first.copy(tile = TileId(1,1,0))
        var last: TileError? = null
        val events = mutableListOf<TileError>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            queue.deliver({ last = it }) { events.add(it) }
        }
        queue.offer(token, first)
        yield()
        assertEquals(first,last)
        queue.resolved(token,other.tile)
        yield()
        assertEquals(first,last)
        queue.offer(token,other)
        queue.dismiss(first) // A late dismissal must not erase a different pending failure.
        queue.resolved(token,first.tile)
        yield()
        assertEquals(other,last)
        queue.resolved(token,other.tile)
        yield()
        assertNull(last)
        queue.offer(token,first)
        queue.dismiss(first)
        yield()
        assertNull(last)
        assertEquals(listOf(first,other),events)
        queue.close()
        job.cancelAndJoin()
    }

    @Test fun recoveryBeforeUiDrainsAndOldGenerationCannotClearCurrentFailure() = runBlocking {
        val queue = TileErrors()
        val old = Any()
        val current = Any()
        val failure = TileError("s",TileId(0,0,0),TileErrorKind.PROVIDER)
        queue.switchTo(old)
        queue.offer(old,failure)
        queue.resolved(old,failure.tile)
        val states = mutableListOf<TileError?>()
        val reader = launch(start = CoroutineStart.UNDISPATCHED) {
            queue.deliver({ states.add(it) }) { }
        }
        assertTrue(states.isNotEmpty() && states.all { it == null })
        queue.switchTo(current)
        queue.offer(current,failure)
        queue.resolved(old,failure.tile)
        queue.offer(old,failure.copy(kind = TileErrorKind.TIMEOUT))
        yield()
        assertEquals(failure, states.last())
        queue.close()
        reader.cancelAndJoin()
    }

    @Test fun aMissOrValidResponseClearsTheSameTileButCancellationDoesNot() = runBlocking {
        for (result in listOf(null, byteArrayOf(1))) {
            var phase = 0
            val queue = TileErrors()
            val source = xyzTileSource("test",0..0) {
                when (phase++) {
                    0 -> error("fixture")
                    1 -> throw CancellationException("cancel")
                    else -> result
                }
            }
            val provider = TileProviderAdapter(source,queue)
            queue.switchTo(provider.token)
            var last: TileError? = null
            val job = launch(start = CoroutineStart.UNDISPATCHED) {
                queue.deliver({ last = it }) { }
            }
            repeat(2) {
                assertNull(provider.getTileStream(0,0,0))
                yield()
                assertEquals(TileErrorKind.PROVIDER,last?.kind)
            }
            provider.getTileStream(0,0,0)?.close()
            yield()
            assertNull(last)
            queue.close()
            job.cancelAndJoin()
        }
    }

    @Test fun independentBuffersAndInvalidAddresses() = runBlocking {
        val addresses = mutableListOf<TileId>()
        val original = byteArrayOf(1, 2, 3)
        val source = xyzTileSource("test", 10..19) {
            addresses.add(it)
            original
        }
        val provider = TileProviderAdapter(source, TileErrors())
        assertNull(provider.getTileStream(-1, 1, 0))
        assertNull(provider.getTileStream(0, 1024, 0))
        assertNull(provider.getTileStream(0, 0, 10))
        val a = checkNotNull(provider.getTileStream(3, 7, 2))
        val b = checkNotNull(provider.getTileStream(3, 7, 2))
        assertNotSame(a, b)
        assertContentEquals(original, a.buffered().readByteArray())
        a.close()
        assertContentEquals(original, b.buffered().readByteArray())
        b.close()
        provider.invalidate()
        assertNull(provider.getTileStream(3, 7, 2))
        assertEquals(listOf(TileId(12, 7, 3), TileId(12, 7, 3)), addresses)
    }

    @Test fun staleAndDuplicateNotifications() = runBlocking {
        val queue = TileErrors()
        val a = Any()
        val b = Any()
        val error = TileError("old", TileId(0, 0, 0), TileErrorKind.PROVIDER)
        queue.switchTo(a)
        queue.offer(a, error)
        queue.switchTo(b)
        val current = error.copy(sourceId = "new")
        queue.offer(b, current)
        queue.offer(b, current)
        val received = mutableListOf<TileError>()
        val reader = launch(start = CoroutineStart.UNDISPATCHED) { queue.deliver { received.add(it) } }
        assertEquals(listOf(current), received)
        queue.close()
        reader.cancelAndJoin()
    }

    @Test fun backpressureDropsOldestEvents() = runBlocking {
        val errors = TileErrors()
        val token = Any()
        errors.switchTo(token)
        repeat(100) { errors.offer(token, TileError("s", TileId(7, it, 0), TileErrorKind.PROVIDER)) }
        val coordinates = mutableListOf<Int>()
        val reader = launch(start = CoroutineStart.UNDISPATCHED) { errors.deliver { coordinates.add(it.tile.x) } }
        errors.close()
        reader.cancelAndJoin()
        assertEquals((68..99).toList(), coordinates)
    }
}
