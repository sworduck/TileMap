@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.internal.*
import dev.tilemap.internal.session.TileErrors
import kotlinx.coroutines.*
import kotlin.test.*

class ThemeTest {
    @Test fun inlineActivationTemplateKeepsEachMapIndependentAcrossSettingsUpdates() = ui {
        var workers by mutableStateOf(1)
        var applied = 0
        lateinit var left: TileGestureMode.TapToActivate
        lateinit var right: TileGestureMode.TapToActivate
        withScene(content = {
            TileMapTheme(TileMapSettings(loading = TileLoading(workers),
                gestureMode = TileGestureMode.TapToActivate())) {
                left = TileMapDefaults.gestureMode as TileGestureMode.TapToActivate
                right = TileMapDefaults.gestureMode as TileGestureMode.TapToActivate
                val observed = TileMapDefaults.settings.loading.parallelism
                SideEffect { applied = observed }
            }
        }) {
            until("first") { applied == 1 }
            val original = left
            left.active = true
            workers++
            until("recomposed") { applied == 2 }
            assertSame(original, left)
            assertTrue(left.active)
            assertFalse(right.active)
        }
    }

    @Test fun sharedSettingsApplyToShortCallsWithIndependentActivationAndLocalOverrides() = ui {
        val source = TileSource("themed", PixelSpace("sheet",256,256,1)) { png() }
        val placeholder = TilePlaceholders()
        val activation = TileGestureMode.TapToActivate(label = "Activate")
        val settings = TileMapSettings(TileLoading(2), PaddingValues(8.dp), placeholder, activation)
        val language = object : MapStrings() { override val myLocation get() = "Hier" }
        var explicit by mutableStateOf(false)
        var applied = false
        var first: TileGestureMode.TapToActivate? = null
        withScene(content = {
            TileMapTheme(settings, strings = language) {
                val one = TileMapDefaults.gestureMode as TileGestureMode.TapToActivate
                val two = TileMapDefaults.gestureMode as TileGestureMode.TapToActivate
                assertNotSame(one, two)
                assertNotSame(activation, one)
                first?.let { assertSame(it, one) }
                first = one
                TileMapTheme(style = flat) {
                    assertSame(language, LocalMapStrings.current)
                    assertSame(settings, TileMapDefaults.settings)
                    val icon: @Composable () -> Unit = {
                        val current = LocalTilePlaceholders.current
                        val twoFinger = LocalTwoFinger.current
                        SideEffect { applied = if (explicit) current == null && twoFinger else current === placeholder && !twoFinger }
                    }
                    if (explicit) TileMap(source, gestureMode = TileGestureMode.TwoFinger, placeholders = null) {
                        marker("test", PixelPoint(128.0,128.0), content = icon)
                    } else TileMap(source) {
                        marker("test", PixelPoint(128.0,128.0), content = icon)
                    }
                }
            }
        }) {
            until("themed short call") { applied }
            applied = false
            explicit = true
            until("individual overrides") { applied }
        }
    }

    @Test fun defaultsScopeMapOverridesAndExplicitSlots() = ui {
        val source = TileSource("local", PixelSpace("sheet",256,256,1)) { png() }
        val metrics = MapMetrics()
        var color by mutableStateOf(Color.Red)
        var selected = 0
        val anchor = Offset(.5f,.5f)
        val behavior = TileMapBehavior(zoomEnabled = false)
        val route = listOf(PixelPoint(32.0,164.0),PixelPoint(224.0,164.0))
        withScene(content = {
            CompositionLocalProvider(LocalMapMetrics provides metrics) {
                TileMapTheme(flat.copy(markerColor = Color.Yellow, lineColor = color), behavior, marker = {
                    assertEquals(behavior, TileMapDefaults.behavior)
                    Box(Modifier.size(18.dp).background(TileMapDefaults.style.markerColor))
                }) {
                    TileMapTheme {
                        TileMap(source, style = TileMapDefaults.style.copy(markerColor = color)) {
                            marker("left",PixelPoint(64.0,96.0),anchor,contentDescription = "Test",
                                onClick = { selected++ })
                            markers(listOf("group"),{ it },{ PixelPoint(128.0,96.0) },anchor)
                            marker("own",PixelPoint(192.0,96.0),anchor) {
                                Box(Modifier.size(16.dp).background(Color.Blue))
                            }
                            polyline("line",route)
                            polyline("fixed",route.map { it.copy(y = 206.0) },Color.Green,8.dp)
                        }
                    }
                }
                assertEquals(TileMapStyle(), TileMapDefaults.style)
                assertEquals(TileMapBehavior(), TileMapDefaults.behavior)
                assertNull(LocalMarker.current)
            }
        }) {
            fun matches() = frame {
                it.getColor(64,96) == color.toArgb() && it.getColor(128,96) == color.toArgb() &&
                    it.getColor(192,96) == Color.Blue.toArgb() && it.getColor(100,164) == color.toArgb() &&
                    it.getColor(100,208) == Color.Green.toArgb()
            }
            until("theme") { metrics.loads.images == 1 && matches() }
            color = Color.Magenta
            until("theme swap") { matches() }
            touch(64,96)
            assertEquals(1, selected)
            assertEquals(1,metrics.opened)
            assertEquals(1,metrics.loads.started)
            assertTrue(metrics.dslNs > 0 && metrics.diffNs > 0 && metrics.applyNs > 0)
            assertEquals(0,metrics.queued)
        }
        assertEquals(0,metrics.sessions)
    }

    @Test fun diagnosticsCountEachOutcomeOnce() = runBlocking {
        val metrics = MapMetrics()
        val provider = TileProviderAdapter(xyzTileSource("test",3..3) {
            when (it.x) {
                0 -> null
                1 -> error("local")
                2 -> byteArrayOf()
                3 -> png()
                else -> awaitCancellation()
            }
        },TileErrors(),metrics)
        repeat(4) { provider.getTileStream(0,it,0)?.close() }
        val pending = (4..5).map { x -> launch(start = CoroutineStart.UNDISPATCHED) {
            provider.getTileStream(0,x,0)
        } }
        assertEquals(2,metrics.loads.active)
        pending.first().cancelAndJoin()
        provider.invalidate()
        pending.last().join()
        assertEquals(Loads(0,2,6,1,1,2,mapOf(TileErrorKind.PROVIDER to 1,TileErrorKind.INVALID_IMAGE to 1)),
            metrics.loads)
    }

    @Test fun replayMovesCameraOnlyOnFitAndRespectsPanel() = ui {
        val grid = PixelSpace("plan",1024,1024,3)
        val source = TileSource("plan",grid) { null }
        val start = PixelPoint(240.0,340.0)
        val end = PixelPoint(816.0,826.0)
        val camera = TileMapState(PixelPoint(512.0,512.0),1.0)
        var points by mutableStateOf(emptyList<PixelPoint>())
        withScene(512,content = {
            TileMap(source,state = camera,contentPadding = PaddingValues(bottom = 128.dp)) {
                polyline("track",points)
                points.lastOrNull()?.let { marker("fix",it) }
            }
        }) {
            until("initial") { camera.isViewportSettled }
            assertNull(grid.routeBounds(points))
            for (path in listOf(listOf(start),listOf(start,end))) {
                val before = camera.center to camera.zoom
                points = path
                frames(6)
                assertEquals(before,camera.center to camera.zoom)
                val box = assertNotNull(grid.routeBounds(points))
                assertFailsWith<IllegalArgumentException> { camera.fitBounds(MapBounds(end,start)) }
                assertFailsWith<IllegalArgumentException> { camera.fitBounds(box,(-1).dp) }
                assertFailsWith<IllegalArgumentException> { camera.fitBounds(MapBounds(start,end.copy(x = 1400.0))) }
                assertEquals(before,camera.center to camera.zoom)
                val fit = launch { camera.fitBounds(box,16.dp) }
                until("show route") { fit.isCompleted && camera.isViewportSettled }
                assertFalse(fit.isCancelled)
                points.forEach {
                    val p = assertNotNull(camera.pointToScreen(it))
                    assertTrue(p.x in 15f..497f && p.y in 15f..369f,p.toString())
                }
            }
        }
    }
}
