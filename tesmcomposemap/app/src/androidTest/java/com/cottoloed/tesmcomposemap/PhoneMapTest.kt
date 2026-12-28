package com.cottoloed.tesmcomposemap

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.tilemap.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

class PhoneMapTest {
    @get:Rule val ui = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val image = context.assets.open("city/0/0/0.png").use { it.readBytes() }

    @Test fun missingErrorAndPendingArePaintedPerTile() {
        val gate = CompletableDeferred<Unit>()
        val source = TileSource("mix", PixelSpace("local",512,512,2)) { id ->
            when {
                id.x == 0 && id.y == 0 -> image
                id.x == 0 -> null
                id.y == 0 -> byteArrayOf(1,2,3)
                else -> { gate.await(); image }
            }
        }
        lateinit var state: TileMapState<PixelPoint>
        ui.setContent {
            state = rememberTileMapState(PixelPoint(256.0,256.0),1.0)
            val size = with(LocalDensity.current) { 512.toDp() }
            TileMap(source,Modifier.requiredSize(size).testTag("tiles"),state = state,
                style = TileMapStyle(fadeInMillis = 0),
                placeholders = TilePlaceholders(ColorPainter(Color.Yellow),ColorPainter(Color.Blue),ColorPainter(Color.Red)))
        }
        try {
            ui.waitUntil(12_000) { state.loadState == TileLoadState(4,1,1,1) }
            assertEquals(TileLoadPhase.Partial,state.loadState.phase)
            assertEquals(TileErrorKind.INVALID_IMAGE,state.tileError?.kind)
            val pixels = ui.onNodeWithTag("tiles").captureToImage().toPixelMap()
            assertEquals(Color.Red,pixels[380,128])
            assertEquals(Color.Blue,pixels[128,380])
            assertEquals(Color.Yellow,pixels[380,380])
            assertNotEquals(Color.Yellow,pixels[128,128])
        } finally { gate.complete(Unit) }
        ui.waitUntil(10_000) { state.loadState == TileLoadState(4,2,1,1) }
        assertEquals(TileLoadPhase.Incomplete,state.loadState.phase)
        assertNotEquals(Color.Yellow,ui.onNodeWithTag("tiles").captureToImage().toPixelMap()[380,380])
    }

    @Test fun holdFollowDragPauseResumeAndNewestPosition() {
        val source = xyzTileSource("follow",0..10) { image }
        var target by mutableStateOf<GeoPoint?>(GeoPoint(0.0,1.0))
        val follow = MapFollowState()
        lateinit var state: TileMapState<GeoPoint>
        val holds = AtomicInteger()
        val taps = AtomicInteger()
        ui.setContent {
            state = rememberTileMapState(GeoPoint(0.0,0.0),6.0)
            Box(Modifier.fillMaxSize()) {
                TileMap(source,Modifier.testTag("follow"),state = state,
                    onMapClick = { taps.incrementAndGet() }, onMapLongClick = { holds.incrementAndGet() })
                MapFollowEffect(state,target,follow)
                TileMapControls(state, center = { MapFollowButton(follow) })
            }
        }
        ui.waitUntil(12_000) { state.isReady && abs(state.center.longitude - 1.0) < .05 }
        ui.onNodeWithTag("follow").performTouchInput { longClick() }
        ui.waitUntil(5_000) { holds.get() == 1 }
        assertEquals(0,taps.get())
        for (i in 2..11) {
            target = GeoPoint(0.0,i.toDouble())
            Thread.sleep(100)
        }
        ui.waitUntil(10_000) { abs(state.center.longitude - 11.0) < .05 }
        ui.onNodeWithTag("follow").performTouchInput { swipeLeft() }
        ui.waitUntil(10_000) { !follow.enabled && state.isViewportSettled }
        val panned = state.center
        target = null
        ui.waitForIdle()
        target = GeoPoint(0.0,-10.0)
        ui.waitForIdle()
        assertEquals(panned,state.center)
        ui.onNodeWithContentDescription("Resume following").performClick()
        ui.waitUntil(10_000) { follow.enabled && abs(state.center.longitude + 10.0) < .05 }
        assertEquals(0,taps.get())
    }

    @Test fun sharedLoadSurvivesOneMapLeaving() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val source = xyzTileSource("shared") {
            calls.incrementAndGet()
            started.complete(Unit)
            release.await()
            image
        }.shareLoads(this)
        val a = async { source.load(TileId(0,0,0)) }
        withTimeout(4_000) { started.await() }
        val b = async(start = CoroutineStart.UNDISPATCHED) { source.load(TileId(0,0,0)) }
        a.cancelAndJoin()
        release.complete(Unit)
        assertArrayEquals(image,withTimeout(4_000) { b.await() })
        assertEquals(1,calls.get())
    }

    @Test fun diskReopenRevisionClearNoStoreAndConditionalRead() {
        assumeTrue("Start the private loopback fixture first",
            InstrumentationRegistry.getArguments().getString("tilemapLab") == "1")
        val cache = TileDiskCache(context.cacheDir.absolutePath,"lab-${System.nanoTime()}",2L*1024*1024)
        var generation by mutableIntStateOf(0)
        var revision by mutableStateOf("a")
        lateinit var remote: TileSource<GeoPoint>
        ui.setContent {
            key(generation) {
                remote = rememberUrlTileSource("https://localhost:19643/{z}/{x}/{y}.png",
                    diskCache = cache, revision = revision, http = TileHttpOptions(maxRetries = 0))
            }
        }
        fun read(x: Int): ByteArray {
            ui.waitForIdle()
            return checkNotNull(runBlocking { remote.load(TileId(2,x,0)) })
        }
        try {
            val first = read(0)
            generation++
            assertArrayEquals(first,read(0))
            revision = "b"
            assertFalse(first.contentEquals(read(0)))
            revision = "a"
            assertArrayEquals(first,read(0))
            runBlocking { cache.clear("a") }
            assertFalse(first.contentEquals(read(0)))
            val noStore = read(1)
            assertFalse(noStore.contentEquals(read(1)))
            val validated = read(2)
            assertArrayEquals(validated,read(2))
        } finally { runBlocking { cache.clear("a"); cache.clear("b") } }
    }
}
