@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")
package dev.tilemap.internal.mapcompose

import androidx.compose.runtime.*
import dev.tilemap.*
import kotlin.test.*
import kotlinx.coroutines.runBlocking

class ClustersTest {
    private val space = PixelSpace("floor",2048,2048,4)
    @Test fun zoomThresholdAndCoincidence() = runBlocking {
        val points = listOf(10,10,97,1760).mapIndexed { i,x ->
            ClusterPoint("$i",i,space.project(PixelPoint(x.toDouble(),900.0)))
        }
        suspend fun counts(z: Int, options: ClusterOptions = ClusterOptions()) =
            groupMarkers(points,space,z,48.0,options).map { it.items.size }
        assertEquals(listOf(3,1),counts(2))
        assertEquals(listOf(2,1,1),counts(3))
        assertEquals(listOf(1,1,1,1),counts(3,ClusterOptions(minSize = 3)))
        assertEquals(listOf(1,1,1,1),counts(2,ClusterOptions(enabled = false)))
        assertEquals(listOf(1,1,1,1),counts(2,ClusterOptions(disableAtZoom = 2)))
        for (n in listOf(500,1000,10000)) {
            val data = List(n) { ClusterPoint("$it", it, UnitPoint((it%100)/100.0, (it/100)/100.0)) }
            val groups = groupMarkers(data,space,2,48.0,ClusterOptions())
            assertEquals((0 until n).toList(),groups.flatMap { it.items }.sorted())
        }
    }
    @Test fun clickAndZoom() = ui {
        val s = TileMapState(PixelPoint(1024.0,1024.0), 2.0)
        val source = TileSource("floor",space) { null }
        val items = listOf(984,1064)
        var count = 0
        var clicks = 0
        withScene(content = {
            val clusters = rememberMarkerClusters(s,items,Int::toString,{ PixelPoint(it.toDouble(),1024.0) },
                onClusterClick = { clicks++ })
            SideEffect { count = clusters.groups.size }
            TileMap(source,state = s) { clusteredMarkers(clusters) }
        }) {
            until("one group") { count == 1 }
            frames(8)
            touch(128,128)
            assertEquals(1,clicks)
            s.moveTo(s.center,3.0)
            until("two markers") { count == 2 }
        }
    }

    @Test fun defaultTapFitsThenSplitsAndZoomingBackRejoins() = ui {
        val state = TileMapState(PixelPoint(1024.0,1024.0),2.0)
        val source = TileSource("fixture",space) { null }
        val items = listOf(980,1068)
        var count = 0
        withScene(content = {
            val clusters = rememberMarkerClusters(state,items,Int::toString,{ PixelPoint(it.toDouble(),1024.0) })
            SideEffect { count = clusters.groups.size }
            TileMap(source,state = state) { clusteredMarkers(clusters) }
        }) {
            until("initial group") { count == 1 }
            frames(8)
            touch(128,128)
            until("expanded") { count == 2 && state.zoom >= 2.99 }
            state.moveTo(state.center,2.0)
            until("regrouped") { count == 1 }
        }
    }
}
