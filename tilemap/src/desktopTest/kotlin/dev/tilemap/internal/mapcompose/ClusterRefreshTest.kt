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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.*

class ClusterRefreshTest {
    private val source = TileSource("plan", PixelSpace("floor", 256, 256, 1)) { null }
    private val camera = TileMapState(PixelPoint(128.0, 128.0), 0.0)
    private data class Place(val id: String, val x: Int, val status: Int = 0) {
        val pos get() = PixelPoint(x.toDouble(), 128.0)
    }
    private val initial = listOf(Place("a",64), Place("b",64), Place("c",192), Place("d",192))

    @Test fun noEmptyFrameAndNeighborRemainsClickableDuringProjection() = ui {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = mutableListOf<Place>()
        var data by mutableStateOf(initial)
        val position: (Place) -> PixelPoint = {
            if (it.status == 1) {
                started.countDown()
                check(release.await(12, TimeUnit.SECONDS))
            }
            it.pos
        }
        var emptyCommits = 0
        var shown = emptyList<MarkerCluster<PixelPoint, Place>>()
        try {
            withScene(content = {
                val result = rememberMarkerClusters(camera, data, Place::id, position,
                    onClusterClick = { calls.add(it.items.first()) })
                SideEffect {
                    shown = result.groups
                    if (shown.isEmpty()) emptyCommits++
                }
                TileMap(source, state = camera, style = flat) {
                    clusteredMarkers(result, clusterContent = { Box(Modifier.size(32.dp).background(Color.Red)) })
                }
            }) {
                until("two rendered clusters") { shown.size == 2 && frame { it.getColor(192,128) == 0xffff0000.toInt() } }
                val before = emptyCommits
                val neighbor = shown.last()
                data = initial.toMutableList().apply { this[0] = first().copy(status = 1) }
                until("background projection blocked") { started.count == 0L }
                frames(4)
                assertEquals(before, emptyCommits)
                assertEquals(0xffff0000.toInt(), frame { it.getColor(192,128) })
                touch(192,128)
                touch(64,128)
                assertEquals(listOf(data[2], data[0]), calls)
                release.countDown()
                until("new status") { shown.firstOrNull()?.items?.first()?.status == 1 }
                assertSame(neighbor, shown.last())
                assertEquals(before, emptyCommits)
                touch(64,128)
                assertEquals(data[0], calls.last())
            }
        } finally { release.countDown() }
    }

    @Test fun obsoleteProjectionCannotPublishAndRemovedPointCannotBeSelected() = ui {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        var data by mutableStateOf(listOf(initial[0], initial[2]))
        val position: (Place) -> PixelPoint = {
            if (it.status == 1) {
                started.countDown()
                check(release.await(12, TimeUnit.SECONDS))
                finished.countDown()
            }
            it.pos
        }
        val calls = mutableListOf<Pair<Int,Place>>()
        var callback by mutableIntStateOf(0)
        lateinit var latest: MarkerClusters<PixelPoint,Place>
        try {
            withScene(content = {
                val n = callback
                val result = rememberMarkerClusters(camera, data, Place::id, position,
                    onItemClick = { calls.add(n to it) })
                SideEffect { latest = result }
                TileMap(source, state = camera, style = flat) {
                    clusteredMarkers(result, anchor = Offset(.5f,.5f),
                        itemContent = { Box(Modifier.size(32.dp).background(Color.Red)) })
                }
            }) {
                until("two places") { latest.groups.size == 2 && frame { it.getColor(64,128) == 0xffff0000.toInt() } }
                val stale = latest
                data = listOf(initial[2].copy(status = 1))
                until("middle version stalled") { started.count == 0L }
                frames(3)
                val oldAction = checkNotNull(stale.select)
                oldAction(initial[0])
                touch(64,128)
                assertTrue(calls.isEmpty())
                callback = 2
                data = listOf(initial[2].copy(x = 174, status = 2))
                until("newest version wins") { latest.groups.singleOrNull()?.items == data }
                release.countDown()
                until("late projection returned") { finished.count == 0L }
                frames(5)
                assertEquals(data, latest.groups.single().items)
                callback = 3
                frames(3)
                oldAction(initial[2])
                assertEquals(listOf(3 to data.single()), calls)
                touch(174,128)
                assertEquals(listOf(3 to data.single(), 3 to data.single()), calls)
                data = emptyList()
                frames(2)
                assertTrue(latest.groups.isEmpty())
                oldAction(initial[2])
                assertEquals(2, calls.size)
            }
        } finally { release.countDown() }
    }

    @Test fun scaleOptionsAndDensityAreAppliedTogetherWithTheLatestData() = ui {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val gate = java.util.concurrent.atomic.AtomicBoolean(false)
        val position: (Place) -> PixelPoint = {
            if (it.status == 1 && gate.compareAndSet(false, true)) {
                started.countDown()
                check(release.await(10, TimeUnit.SECONDS))
            }
            it.pos
        }
        val levels = TileSource("map", PixelSpace("other", 512, 512, 2)) { null }
        val map = TileMapState(PixelPoint(256.0,256.0), 0.0)
        var density by mutableFloatStateOf(1f)
        var data by mutableStateOf(listOf(Place("a",230), Place("b",285)))
        var options by mutableStateOf(ClusterOptions())
        var groups = emptyList<MarkerCluster<PixelPoint,Place>>()
        var level = -1
        try {
            withScene(content = {
                CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
                    androidx.compose.ui.unit.Density(density)) {
                    val result = rememberMarkerClusters(map, data, Place::id, position, options)
                    SideEffect { groups = result.groups; level = result.level }
                    TileMap(levels, state = map) { clusteredMarkers(result) }
                }
            }) {
                until("one initial group") { level == 0 && groups.size == 1 }
                data = data.reversed().map { it.copy(status = 1) }
                until("projection in progress") { started.count == 0L }
                map.moveTo(map.center,1.0)
                options = ClusterOptions(radius = 40.dp)
                density = 2f
                release.countDown()
                until("density keeps group at z1") {
                    level == 1 && groups.singleOrNull()?.items?.firstOrNull()?.status == 1
                }
                density = 1f
                until("lower density splits") { groups.size == 2 }
                options = ClusterOptions(radius = 80.dp)
                until("radius joins") { groups.size == 1 }
                options = ClusterOptions(enabled = false)
                until("disabled") { groups.size == 2 }
                assertEquals(listOf("a","b"), groups.map { it.items.single().id })
            }
        } finally { release.countDown() }
    }

    @Test fun replacingSpaceOrRemovingClusterInvalidatesPreviousActions() = ui {
        var current by mutableStateOf(camera)
        var data by mutableStateOf(initial)
        var calls = 0
        lateinit var latest: MarkerClusters<PixelPoint, Place>
        val other = TileSource("new", PixelSpace("next", 256, 256, 1)) { null }
        withScene(content = {
            val result = rememberMarkerClusters(current, data, Place::id, Place::pos,
                onClusterClick = { calls++ })
            SideEffect { latest = result }
            TileMap(if (current === camera) source else other, state = current) { clusteredMarkers(result) }
        }) {
            until("first floor") { latest.groups.size == 2 }
            val first = latest
            val group = first.groups.first()
            current = TileMapState(PixelPoint(128.0,128.0), 0.0)
            until("same IDs on a different floor") { current.isReady && latest.groups.size == 2 && first.groups !== latest.groups }
            first.expand(group)
            assertEquals(0, calls)
            val second = latest
            val active = second.groups.first()
            second.expand(active)
            assertEquals(1, calls)
            data = initial.takeLast(2)
            until("deleted group") { latest.groups.size == 1 }
            second.expand(active)
            assertEquals(1, calls)
        }
        latest.expand(latest.groups.single())
        assertEquals(1, calls)
    }
}
