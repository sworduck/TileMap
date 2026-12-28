package dev.tilemap.internal.mapcompose

import dev.tilemap.*
import kotlinx.coroutines.*
import kotlin.test.*

class SharedLoadsTest {
    @Test fun cancellingOneOfTwoSubscribersDoesNotCancelTheSource() = runBlocking {
        val opened = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val s = xyzTileSource("shared") {
            calls++
            opened.complete(Unit)
            gate.await()
            byteArrayOf(1)
        }.shareLoads(this)
        val id = TileId(1,0,0)
        val first = async { s.load(id) }
        withTimeout(5000) { opened.await() }
        val other = async(start = CoroutineStart.UNDISPATCHED) { s.load(id) }
        first.cancelAndJoin()
        gate.complete(Unit)
        assertContentEquals(byteArrayOf(1),other.await())
        assertEquals(1,calls)
        s.load(id)
        assertEquals(2,calls)
    }
}
