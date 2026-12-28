@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

class ActionAndResultTest {
    @Test fun allActionsDispatchWithIndependentNamesAndHitAreas() = ui {
        val space = PixelSpace("plan", 512,512,2)
        val src = TileSource("plan", space) { null }
        fun p(x: Int, y: Int = 0) = PixelPoint(256.0+x,256.0+y)
        val state = TileMapState(p(0),1.0)
        val clicks = mutableListOf<String>()
        withScene(content = {
            TileMap(src,state=state,style=flat,behavior=TileMapBehavior(zoomEnabled=false)) {
                marker("pin:1",p(0),action=MapAction("Start") { clicks += "start" },
                    anchor=Offset(.5f,.5f)) { Box(Modifier.size(20.dp).background(Color.Black)) }
                markers(listOf(50), { "station:$it" }, { p(it) },
                    action=MapItemAction({ "Station $it" }) { clicks += "station:$it" },
                    anchor=Offset(.5f,.5f)) { Box(Modifier.size(20.dp).background(Color.Blue)) }
                circle("circle:1",p(0),70.0,action=MapAction("Circle") { clicks += "circle" },
                    appearance=ShapeStyle(zIndex=2f))
                polygon("zone:1",listOf(p(-95,-95),p(95,-95),p(95,95),p(-95,95)),
                    action=MapAction("Area") { clicks += "area" })
            }
        }) {
            until("ready") { state.isViewportSettled }
            frames(5)
            touch(128,128)
            touch(178,128)
            touch(128,178)
            touch(128,210)
            assertEquals(listOf("start","station:50","circle","area"),clicks)
        }
    }

    @Test fun missingLabelsPreserveHitTargetsAcrossLanguageChanges() = ui {
        val src = TileSource("plan", PixelSpace("plan", 512, 512, 2)) { null }
        val center = PixelPoint(256.0, 256.0)
        val state = TileMapState(center, 1.0)
        var count = 0
        var observed = ""
        fun language(word: String) = object : MapStrings() {
            override fun circle(number: Int): String = "$word $number".also { observed = it }
        }
        var labels by mutableStateOf(language("Circle"))
        withScene(content = {
            CompositionLocalProvider(LocalMapStrings provides labels) {
                TileMap(src, state = state, style = flat, behavior = TileMapBehavior(zoomEnabled = false)) {
                    circle("opaque-id", center, 70.0) { count++ }
                }
            }
        }) {
            until("ready") { state.isViewportSettled && observed == "Circle 1" }
            frames(4)
            touch(128,128)
            labels = language("Kreis")
            until("translation") { observed == "Kreis 1" }
            touch(128,128)
            assertEquals(2, count)
            assertEquals(1.0, state.zoom)
        }
    }

    @Test fun customLoaderAndOverlayRetryRemainIndependent() = ui {
        val map = TileMapState(GeoPoint(0.0,0.0),0.0)
        val layer = TileOverlayState()
        val grid = WebMercatorSpace(0..0)
        fun failing(name: String) = AtomicInteger().let { counter ->
            tileSourceFromResult(name, grid) {
                if (counter.incrementAndGet() == 1) TileLoadResult.Failure(TileErrorKind.HTTP_STATUS,503,true)
                else TileLoadResult.Image(png())
            }
        }
        val base = failing("base")
        val upper = failing("upper")
        assertFalse(map.tryRetryFailedTiles())
        assertFalse(layer.tryRetryFailedTiles())
        withScene(content = {
            TileMap(base,state=map,style=flat) { tileOverlay("overlay", upper, state=layer) }
        }) {
            until("both failed") { map.loadState.failed == 1 && layer.loadState.failed == 1 }
            assertTrue(layer.tryRetryFailedTiles { it.retryable && it.httpStatus == 503 })
            until("overlay recovered") { layer.loadState.loaded == 1 }
            assertEquals(1, map.loadState.failed)
            assertTrue(map.tryRetryFailedTiles { it.retryable && it.kind == TileErrorKind.HTTP_STATUS })
            until("base recovered") { map.loadState.loaded == 1 }
        }
        assertFalse(map.tryRetryFailedTiles())
        assertFalse(layer.tryRetryFailedTiles())
        val id = TileId(0,0,0)
        assertNull(tileSourceFromResult("missing",grid) { TileLoadResult.Missing }.load(id))
        assertFailsWith<IllegalArgumentException> { TileLoadResult.Failure(TileErrorKind.NETWORK,503) }
        assertFailsWith<IllegalArgumentException> { TileLoadResult.Failure(TileErrorKind.HTTP_STATUS,999) }
    }

    @Test fun lateEvictionFromCustomCacheDoesNotDeleteReplacement() = ui {
        val first = byteArrayOf(1,2,3)
        val next = png()
        val cache = object : TileCache {
            @Volatile var current: ByteArray? = first
            override suspend fun get(key: TileCacheKey): ByteArray? {
                val version = current ?: return null
                onTileDecodeFailure(version) {
                    if (current === version) current = null
                }
                if (version === first) current = next
                return version
            }
            override suspend fun put(key: TileCacheKey, bytes: ByteArray) { error("cache only") }
        }
        val src = xyzTileSource("test",0..0) { error("no network") }.cached(cache,TileCachePolicy.CacheOnly)
        val state = TileMapState(GeoPoint(0.0,0.0),0.0)
        withScene(content = { TileMap(src,state=state,style=flat) }) {
            until("invalid") { state.loadState.failed == 1 }
            assertSame(next,cache.current)
            assertTrue(state.tryRetryFailedTiles())
            until("replacement") { state.loadState.loaded == 1 }
        }
    }
}
