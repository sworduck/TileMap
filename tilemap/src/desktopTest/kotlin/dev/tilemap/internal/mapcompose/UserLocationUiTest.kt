@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.internal.mapcompose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import kotlin.test.*

class UserLocationUiTest {
    private val point = GeoPoint(0.0, 0.0)
    private val source = xyzTileSource("local", 0..17) { null }

    @Test fun northWrapAccuracyAndLossAreReflectedInTheRenderedPixels() = ui {
        val state = TileMapState(point, 16.0)
        val style = UserLocationStyle(color = Color.Blue, accuracyFillColor = Color.Green)
        var fix by mutableStateOf<UserLocation?>(UserLocation(point, 100.0, 359.0))
        withScene(content = {
            TileMap(source, style = flat, state = state) { userLocation(fix, style = style) }
        }) {
            fun color(x: Int, y: Int) = frame { it.getColor(x, y) }
            until("direction and disk") { color(128,128) == Color.Blue.toArgb() &&
                color(128,114) == Color.Blue.toArgb() && color(156,128) == Color.Green.toArgb() }
            fix = UserLocation(point, 100.0, 0.0)
            frames(4)
            assertEquals(Color.Blue.toArgb(), color(128,114))
            fix = UserLocation(point, 100.0, 90.0)
            until("east") { color(142,128) == Color.Blue.toArgb() && color(128,114) == Color.Green.toArgb() }
            fix = UserLocation(point)
            until("no bearing or radius") { color(142,128) == WHITE && color(156,128) == WHITE }
            assertEquals(Color.Blue.toArgb(), color(128,128))
            fix = null
            until("lost fix") { color(128,128) == WHITE }
        }
    }

    @Test fun independentOfClustersPickerScrollingAndOverlayWithFreshClickHandler() = ui {
        val state = TileMapState(point, 16.0)
        val overlay = xyzTileSource("labels", 0..17) { null }
        var fix by mutableStateOf<UserLocation?>(UserLocation(point, timeMillis = 1))
        var tapped = 0L
        var groupSize = 0
        var ready = false
        val models = listOf(1, 2, 3)
        withScene(content = {
            val clusters = rememberMarkerClusters(state, models, Int::toString, { point },
                options = ClusterOptions(disableAtZoom = 17))
            SideEffect { groupSize = clusters.groups.singleOrNull()?.items?.size ?: 0 }
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TileMap(source, modifier = Modifier.size(256.dp), style = flat, state = state) {
                    tileOverlay("labels", overlay)
                    clusteredMarkers(clusters)
                    locationPicker(reticle = {}, controls = {}, onConfirm = {})
                    userLocation(fix, zIndex = 2000f, contentDescription = "Моя позиция",
                        onClick = { tapped = it.timeMillis!! }) {
                        DisposableEffect(Unit) { ready = true; onDispose { ready = false } }
                        Box(Modifier.size(36.dp).background(Color.Red))
                    }
                }
                Spacer(Modifier.height(128.dp))
            }
        }) {
            until("independent icon") { ready && groupSize == 3 && frame { it.getColor(128,128) } == Color.Red.toArgb() }
            touch(128,128)
            assertEquals(1L, tapped)
            fix = UserLocation(point, timeMillis = 2)
            frames(6)
            touch(128,128)
            assertEquals(2L, tapped)
            fix = null
            until("only the cluster remains") { !ready && groupSize == 3 }
        }
    }

    @Test fun followPausesAcrossSignalLossAndResumesAtChosenZoom() = ui {
        val state = TileMapState(point, 14.5)
        val follow = MapFollowState(false)
        var fix by mutableStateOf<UserLocation?>(UserLocation(GeoPoint(0.0, 0.05)))
        withScene(content = {
            MapFollowEffect(state, fix?.position, follow, animated = false)
            TileMap(source, state = state) { userLocation(fix) }
        }) {
            until("ready") { state.isViewportSettled }
            assertEquals(0.0, state.center.longitude, 0.00001)
            follow.resume()
            until("follow") { kotlin.math.abs(state.center.longitude - 0.05) < 0.00001 }
            state.userGesture()
            until("gesture pauses") { !follow.enabled }
            state.moveTo(point, 15.0)
            fix = null
            frames(4)
            fix = UserLocation(GeoPoint(0.0, 0.02))
            frames(6)
            assertEquals(0.0, state.center.longitude, 0.00001)
            follow.resume()
            until("resume") { kotlin.math.abs(state.center.longitude - 0.02) < 0.00001 }
            assertEquals(15.0, state.zoom, 0.001)
        }
    }
}
