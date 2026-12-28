package dev.tilemap.editor

import dev.tilemap.PixelPoint
import kotlin.random.Random
import kotlin.test.*

class HistorySequenceTest {
    private data class Reading(val timestamp: Long, val altitude: Double)

    @Test fun lineAndPolygonRecoverEverySnapshotIncludingMetadata() {
        for (closed in listOf(false, true)) {
            repeat(5) { seed ->
                val random = Random(seed)
                var serial = 0L
                fun point() = PixelPoint((++serial).toDouble(), random.nextDouble(500.0))
                fun vertex(): Vertex<PixelPoint, Reading> {
                    val location = point()
                    return Vertex("sensor/$serial", location, Reading(serial, random.nextDouble(3000.0)))
                }
                fun path(id: String) = VertexPath(id, List(6) { vertex() })
                val initial = if (closed) EditGeometry.polygon(path("outer"), listOf(path("a"), path("b")))
                    else EditGeometry.line(path("track"))
                val editor = GeometryEditor(initial, historyLimit = 200)
                // The oracle stores whole lists, independent of the editor's undo implementation.
                val paths = initial.paths.map { it.vertices.toMutableList() }
                val oracle = mutableListOf(paths.map { it.toList() })
                fun verify(i: Int) {
                    assertEquals(oracle[i], editor.geometry.paths.map { it.vertices }, "closed=$closed seed=$seed step=$i")
                    assertEquals(initial.paths.map { it.id }, editor.geometry.paths.map { it.id })
                    assertEquals(oracle[0] != oracle[i], editor.isDirty)
                    assertEquals(i, editor.undoCount)
                }
                repeat(200) { step ->
                    val list = paths.random(random)
                    val index = random.nextInt(list.size)
                    val old = list[index]
                    val outcome = when (random.nextInt(3)) {
                        0 -> {
                            val moved = point()
                            list[index] = old.copy(point = moved)
                            editor.move(old.id, moved)
                        }
                        1 -> if (list.size > (if (closed) 3 else 2)) {
                            list.removeAt(index)
                            editor.remove(old.id)
                        } else {
                            val new = vertex()
                            list.add(1, new)
                            editor.insertBetween(list[0].id, list[2].id, new)
                        }
                        else -> {
                            val i = if (closed) index else index.coerceAtMost(list.lastIndex - 1)
                            val left = list[i].id
                            val right = list[(i + 1) % list.size].id
                            val inserted = vertex()
                            list.add(i + 1, inserted)
                            editor.insertBetween(left, right, inserted)
                        }
                    }
                    assertEquals(EditResult.Applied, outcome)
                    oracle.add(paths.map { it.toList() })
                    verify(step + 1)
                }
                for (i in 199 downTo 0) {
                    assertEquals(EditResult.Applied, editor.undo())
                    verify(i)
                }
                for (i in 1..200) {
                    assertEquals(EditResult.Applied, editor.redo())
                    verify(i)
                }
                editor.discard()
                verify(0)
                assertFalse(editor.canRedo)
            }
        }
    }
}
