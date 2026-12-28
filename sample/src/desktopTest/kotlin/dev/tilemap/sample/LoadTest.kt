@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.sample

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*
import kotlinx.coroutines.*
import ovh.plrapps.mapcompose.api.*
import ovh.plrapps.mapcompose.core.TileStreamProvider
import ovh.plrapps.mapcompose.ui.MapUI

internal val mint = 0xffabe9e0.toInt()
internal val apricot = 0xffffdc99.toInt()

class LoadTest {
    @Test fun t1Timeout() = onUi {
        for (workers in listOf(1, 4)) for (guard in listOf(false, true)) {
            val side = if (workers == 1) 512 else 1024
            val calls = AtomicInteger()
            val successes = ConcurrentHashMap.newKeySet<Pair<Int, Int>>()
            val timeouts = AtomicInteger()
            withMap(state(workers), side) { m ->
                m.addLayer(TileStreamProvider { y, x, _ ->
                    if (calls.incrementAndGet() <= workers) {
                        try {
                            withTimeout(25) { awaitCancellation() }
                        } catch (e: TimeoutCancellationException) {
                            timeouts.incrementAndGet()
                            if (!guard) throw e
                            currentCoroutineContext().ensureActive()
                            null
                        }
                    } else {
                        successes.add(x to y)
                        tile()
                    }
                })
                until("all initial timeouts") { timeouts.get() == workers }
                if (guard) {
                    val origin = (1024 - side) / 2
                    until("healthy tiles visible") {
                        successes.size == (side / 256) * (side / 256) - workers &&
                            frame { bmp -> successes.all { (x, y) ->
                                bmp.getColor(x * 256 - origin + 70, y * 256 - origin + 70) == mint
                            } }
                    }
                    assertEquals((side / 256) * (side / 256), calls.get())
                } else {
                    delay(1000)
                    assertEquals(workers, calls.get())
                    assertEquals(WHITE, pixel(70, 70))
                }
                println("T1 workers=$workers guard=$guard requests=${calls.get()} drawn=${successes.size}")
            }
        }
    }

    @Test fun t1CloseDuringLoad() = onUi {
        val map = state(1)
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val ui = scene { MapUI(Modifier.fillMaxSize(), map) }
        try {
            map.addLayer(TileStreamProvider { _, _, _ ->
                calls.incrementAndGet()
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    if (!currentCoroutineContext().isActive) cancelled.complete(Unit)
                }
            })
            ui.until("waiting for tile") { started.isCompleted }
        } finally {
            ui.close()
            map.shutdown()
        }
        withTimeout(3000) { cancelled.await() }
        delay(300)
        assertEquals(1, calls.get())
    }

    @Test fun t2Reload() = onUi {
        for (replace in listOf(false, true)) withMap(state(1), 256) { m ->
            m.snapScrollTo(0.375, 0.375)
            frames(5)
            val calls = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val done = CompletableDeferred<Unit>()
            val provider = TileStreamProvider { _, _, _ ->
                if (calls.incrementAndGet() == 1) {
                    started.complete(Unit)
                    try {
                        // An uncooperative old backend finishes after the refresh.
                        withContext(NonCancellable) { withTimeout(5000) { release.await() } }
                        null // dropped by generation
                    } finally {
                        done.complete(Unit)
                    }
                } else tile("B")
            }
            val id = m.addLayer(provider)
            until("first request") { started.isCompleted }
            if (replace) assertNotNull(m.replaceLayer(id, provider)) else m.reloadTiles()
            frames(12)
            release.complete(Unit)
            until("old response") { done.isCompleted }
            if (replace) {
                until("replacement painted") { pixel(70, 70) == apricot }
                assertEquals(2, calls.get())
            } else {
                delay(800)
                assertEquals(1, calls.get())
                assertEquals(WHITE, pixel(70, 70))
            }
            println("T2 replace=$replace requests=${calls.get()}")
        }
    }

    @Test fun t2ReturnToA() = onUi {
        withMap(state(1), 256) { m ->
            m.snapScrollTo(0.375, 0.375)
            frames(5)
            val waiting = CompletableDeferred<Unit>()
            val stopped = CompletableDeferred<Unit>()
            val first = m.addLayer(TileStreamProvider { _, _, _ -> tile() })
            until("A") { pixel(70, 70) == mint }
            val second = assertNotNull(m.replaceLayer(first, TileStreamProvider { _, _, _ ->
                waiting.complete(Unit)
                try { awaitCancellation() } finally { stopped.complete(Unit) }
            }))
            until("B started") { waiting.isCompleted }
            val fresh = AtomicInteger()
            // A returns with different bytes. An old, retained A bitmap cannot satisfy the check.
            assertNotNull(m.replaceLayer(second, TileStreamProvider { _, _, _ ->
                fresh.incrementAndGet()
                kotlinx.io.Buffer().apply { write(readFixture("A/2/3/1.png")) }
            }))
            until("new A") { stopped.isCompleted && fresh.get() == 1 && pixel(70, 70) == 0xffcfdce0.toInt() }
            frames(10)
            assertEquals(1, fresh.get())
        }
    }
}
