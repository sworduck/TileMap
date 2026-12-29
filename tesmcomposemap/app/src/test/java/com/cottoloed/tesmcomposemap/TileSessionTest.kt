package com.cottoloed.tesmcomposemap

import dev.tilemap.TileId
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class TileSessionTest {
    @get:Rule val temp = TemporaryFolder()
    private val tile = TileId(14, 1, 3)

    @Test fun simultaneousRequestsStayBelowBudgetAndDoNotOverlap() = runBlocking {
        val budget = RequestBudget(null,limit = 3,spacingMs = 0)
        val active = AtomicInteger()
        val results = List(20) { i ->
            async {
                budget.load(TileId(14, i, 1)) {
                    assertEquals(1,active.incrementAndGet())
                    delay(10)
                    active.decrementAndGet()
                    byteArrayOf(1,2)
                }
            }
        }.awaitAll()
        assertEquals(3,results.count { it != null })
        assertEquals(Traffic(attempts = 3,bytes = 6,blocked = 17),budget.traffic.value)
        budget.resume()
        assertNull(budget.load(tile) { error("over budget") })
    }

    @Test fun firstFailurePausesUntilManualResumeAndStopIsFinal() = runBlocking {
        val budget = RequestBudget(null,spacingMs = 0)
        try {
            budget.load(tile) { throw IOException() }
            fail("expected the loader failure")
        } catch (_: IOException) {}
        assertTrue(budget.traffic.value.paused)
        assertNull(budget.load(tile) { error("unexpected auto retry") })
        budget.resume()
        assertNotNull(budget.load(tile) { byteArrayOf(1) })
        assertEquals(2,budget.traffic.value.attempts)
        budget.stop()
        budget.resume()
        assertNull(budget.load(tile) { error("after stop") })
    }

    @Test fun cachedTileSurvivesReopenButExpiresAfterSevenDays() = runBlocking {
        val dir = temp.newFolder()
        val content = byteArrayOf(8,9,10)
        val first = RequestBudget(dir,spacingMs = 0)
        first.load(tile) { content }
        first.stop()
        val second = RequestBudget(dir,spacingMs = 0)
        assertArrayEquals(content,second.load(tile) { error("fresh item refetched") })
        assertEquals(Traffic(hits = 1),second.traffic.value)
        assertTrue(dir.listFiles()!!.single().setLastModified(System.currentTimeMillis() - 8L*86_400_000))
        assertArrayEquals(byteArrayOf(5),second.load(tile) { byteArrayOf(5) })
        assertEquals(1,second.traffic.value.attempts)
        assertArrayEquals(byteArrayOf(5), dir.listFiles()!!.single().readBytes())
        val reopened = RequestBudget(dir, spacingMs = 0)
        assertArrayEquals(byteArrayOf(5), reopened.load(tile) { error("replacement not persisted") })
    }

    @Test fun normalMissIsNotAnErrorAndCancellationDoesNotBlockTheNextTile() = runBlocking {
        val budget = RequestBudget(null,spacingMs = 0)
        assertNull(budget.load(tile) { null })
        try {
            budget.load(tile) { throw CancellationException() }
            fail("cancellation swallowed")
        } catch (_: CancellationException) {}
        assertFalse(budget.traffic.value.paused)
        assertNotNull(budget.load(tile) { byteArrayOf(7) })
        assertEquals(3,budget.traffic.value.attempts)
        assertEquals(1,budget.traffic.value.cancelled)
        assertEquals(1,budget.traffic.value.empty)
        assertEquals(2,budget.traffic.value.repeated)
        assertFalse(budget.traffic.value.busy)
    }

    @Test fun cacheFailureStopsFurtherCalls() = runBlocking {
        val budget = RequestBudget(temp.newFile(),spacingMs = 0)
        try {
            budget.load(tile) { byteArrayOf(4) }
            fail("write should fail")
        } catch (_: IOException) {}
        assertTrue(budget.traffic.value.cacheFailed)
        assertNull(budget.load(tile) { error("unexpected request") })
    }

    @Test fun freezeKeepsCachedTilesAndBlocksQueuedMissesEvenAfterResume() = runBlocking {
        val budget = RequestBudget(temp.newFolder(), spacingMs = 0)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val first = async {
            budget.load(tile) {
                entered.complete(Unit)
                release.await()
                byteArrayOf(8)
            }
        }
        withTimeout(5000) { entered.await() }
        assertTrue(budget.traffic.value.busy)
        val queued = async(start = CoroutineStart.UNDISPATCHED) {
            budget.load(TileId(14,2,1)) { error("queued network") }
        }
        budget.freeze()
        release.complete(Unit)
        assertArrayEquals(byteArrayOf(8),first.await())
        assertNull(queued.await())
        budget.resume()
        assertNull(budget.load(TileId(14,3,1)) { error("resumed") })
        assertArrayEquals(byteArrayOf(8),budget.load(tile) { error("refetched") })
        assertTrue(budget.cacheOnly.value)
        assertEquals(Traffic(attempts = 1,hits = 1,bytes = 1,blocked = 2),budget.traffic.value)
    }

    @Test fun coldCacheOnlyNeverAdmitsAnyNetwork() = runBlocking {
        val budget = RequestBudget(temp.newFolder())
        budget.freeze()
        repeat(10) { assertNull(budget.load(tile) { error("network") }) }
        assertEquals(Traffic(blocked = 10),budget.traffic.value)
    }
}
