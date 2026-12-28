@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package dev.tilemap.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.dp
import dev.tilemap.*
import dev.tilemap.sample.*
import kotlinx.coroutines.*
import kotlin.test.*

private val centre = PixelPoint(1024.0,1024.0)
private val floor = PixelSpace("office",2048,2048,4)
private val tiles = TileSource("office",floor) { null }
private val line = EditGeometry.line(listOf(centre.copy(x = 880.0),centre,centre.copy(x = 1168.0)))
private val middleId = line.main.vertices[1].id
private val moved = centre.copy(y = 970.0)

class EditorSessionTest {
    @Test fun doubleSaveFailureRetryAndSwitchToViewer() = onUi {
        val editor = GeometryEditor(line,baseRevision = 30)
        val gate = CompletableDeferred<Unit>()
        var count = 0
        val session = EditorSession(editor,"track",floor.id,this) { draft, commit ->
            assertTrue(commit)
            assertEquals(moved,draft.geometry.main.points[1])
            count++
            if (count == 1) {
                gate.await()
                WriteResult.Failed("Storage unavailable")
            } else WriteResult.Stored(31)
        }
        editor.move(middleId,moved)
        assertTrue(session.save())
        assertFalse(session.save())
        assertEquals(1,count)
        assertFalse(editor.canUndo)
        gate.complete(Unit)
        yield()
        assertEquals("Storage unavailable",session.saveError)
        assertTrue(editor.canUndo)
        assertTrue(editor.isDirty)
        assertTrue(session.save())
        assertTrue(editor.isReadOnly)
        assertEquals(2,count)
        assertEquals(31L,editor.baseRevision)
        assertFalse(editor.isDirty)
        assertFalse(session.backupPending)
        assertNull(session.saveError)
    }

    @Test fun sourceUpdateWhileWritingIgnoresLateSuccess() = onUi {
        val editor = GeometryEditor(line)
        val gate = CompletableDeferred<WriteResult>()
        val session = EditorSession(editor,"track",floor.id,this) { _,_ -> gate.await() }
        editor.move(middleId,moved)
        session.save()
        editor.sourceChanged(8)
        gate.complete(WriteResult.Stored(1))
        yield()
        assertEquals(8L,editor.conflictingRevision)
        assertTrue(editor.isDirty)
        assertFalse(editor.isReadOnly)
        assertEquals(0L,editor.baseRevision)
        assertFalse(session.save())
    }

    @Test fun cancellationReleasesReservationAndDoesNotAcknowledgeSave() = onUi {
        val editor = GeometryEditor(line)
        val owner = CoroutineScope(coroutineContext + SupervisorJob())
        val session = EditorSession(editor,"track",floor.id,owner) { _,_ -> awaitCancellation() }
        editor.move(middleId,moved)
        session.save()
        assertNotNull(editor.pendingSave)
        owner.cancel()
        yield()
        assertNull(editor.pendingSave)
        assertTrue(editor.canSave)
    }

    @Test fun oldBackupCannotOvertakeCommitAndPendingCandidateIsExcluded() = onUi {
        val editor = GeometryEditor(line)
        val gate = CompletableDeferred<Unit>()
        val writes = mutableListOf<Pair<Boolean,PixelPoint>>()
        val session = EditorSession(editor,"track",floor.id,this) { state,commit ->
            if (!commit) gate.await()
            writes.add(commit to state.geometry.main.points[1])
            WriteResult.Stored(if (commit) 1 else 0)
        }
        val ui = scene { }
        try {
            val watcher = session.watchDraft()
            assertSame(watcher,session.watchDraft())
            editor.move(middleId,moved)
            ui.frames(5)
            val last = moved.copy(y = 989.0)
            editor.move(middleId,last)
            assertTrue(session.save())
            assertFalse(session.save())
            assertTrue(session.backupPending)
            gate.complete(Unit)
            ui.until("stored") { editor.isReadOnly }
            ui.frames(4)
            assertEquals(listOf(false to moved,true to last),writes)
            assertFalse(session.backupPending)
        } finally {
            session.stopWatching()
            ui.close()
        }
    }

    @Test fun localBackupFailureRetryAndExternalConflict() = onUi {
        val editor = GeometryEditor(line)
        var count = 0
        val session = EditorSession(editor,"track",floor.id,this) { _,_ ->
            when (++count) {
                1 -> error("Disk")
                2 -> WriteResult.Stored(0)
                else -> WriteResult.Conflict(3)
            }
        }
        editor.move(middleId,moved)
        session.retryBackup().join()
        assertEquals("Disk",session.backupError)
        assertTrue(session.backupPending)
        session.retryBackup().join()
        assertNull(session.backupError)
        assertFalse(session.backupPending)
        assertTrue(session.save())
        assertEquals(3L,editor.conflictingRevision)
        assertTrue(editor.isDirty)
        assertEquals(moved,editor.geometry.main.points[1])
    }

    @Test fun backAndDetachDiscardOnlyTransientWork() = onUi {
        val editor = GeometryEditor(line)
        val session = EditorSession(editor,"track",floor.id,this) { _,_ -> WriteResult.Stored(1) }
        var mounted by mutableStateOf(true)
        lateinit var editing: PathEditorState<PixelPoint,Unit>
        var action: LinePlacement<PixelPoint>? = null
        val ui = scene {
            val camera = rememberTileMapState(centre,3.0)
            val state = if (mounted) rememberLineEditing(editor,camera) else null
            if (state != null) SideEffect { editing = state }
            TileMap(tiles,state = camera) {
                if (state != null) lineEditor(state,picker = { action = it })
            }
        }
        try {
            ui.frames(2)
            ui.until("ready") { editing.canAct }
            assertEquals(EditResult.Applied,editing.selectAdjacent(true))
            editing.selectAdjacent(true)
            assertEquals(middleId,editing.selectedId)
            editor.move(middleId,moved)
            assertTrue(editing.pickSelected())
            ui.until("reticle") { action?.enabled == true }
            assertTrue(session.back(editing))
            assertFalse(session.confirmingExit)
            assertEquals(1,editor.undoCount)
            action = null
            assertTrue(editing.pickSelected())
            ui.until("reticle again") { action?.enabled == true }
            val old = editing
            val oldAction = assertNotNull(action)
            mounted = false
            ui.frames(5)
            assertFalse(old.inProgress)
            mounted = true
            ui.frames(5)
            oldAction.confirm(centre)
            assertFalse(old.canAct)
            assertFalse(old.pickSelected())
            assertEquals(moved,editor.geometry.main.points[1])
            assertTrue(session.back(editing))
            assertTrue(session.confirmingExit)
            assertTrue(session.back(editing))
            assertFalse(session.confirmingExit)
            assertFalse(session.discardAndClose())
            assertTrue(session.back(editing))
            assertTrue(session.discardAndClose())
            assertTrue(editor.isReadOnly)
            assertFalse(editor.isDirty)
            assertEquals(0,editor.undoCount)
        } finally { ui.close() }
    }

    @Test fun stylusDragSecondFingerOverlayAndViewer() = onUi {
        val editor = GeometryEditor(line)
        lateinit var editing: PathEditorState<PixelPoint,Unit>
        var overlay by mutableStateOf(true)
        var presses = 0
        var mapClicks = 0
        val ui = scene {
            val camera = rememberTileMapState(centre,3.0)
            val state = rememberLineEditing(editor,camera)
            SideEffect { editing = state }
            Box(Modifier.fillMaxSize()) {
                TileMap(tiles,state = camera,onMapClick = { mapClicks++ }) {
                    lineEditor(state,handle = { _,_ -> Box(Modifier.size(22.dp).background(Color.Magenta)) })
                }
                if (overlay) Box(Modifier.align(Alignment.Center).size(54.dp).background(Color.Blue)
                    .clickable { presses++ })
            }
        }
        try {
            ui.frames(2)
            ui.until("ready") { editing.canAct }
            ui.frames(5)
            ui.tap(256,256)
            assertEquals(1,presses)
            assertNull(editor.selection)
            overlay = false
            ui.frames(4)
            fun finger(id: Long, x: Float, down: Boolean = true) =
                ComposeScenePointer(PointerId(id),Offset(x,256f),down,PointerType.Touch)
            fun send(type: PointerEventType,vararg fingers: ComposeScenePointer) =
                ui.sendPointerEvent(type,fingers.toList())
            send(PointerEventType.Press,finger(1,256f))
            send(PointerEventType.Move,finger(1,212f))
            assertTrue(editing.isDragging)
            send(PointerEventType.Press,finger(1,212f),finger(2,334f))
            ui.frames(2)
            send(PointerEventType.Release,finger(1,212f,false),finger(2,334f))
            send(PointerEventType.Release,finger(2,334f,false))
            ui.frames(6)
            assertFalse(editing.inProgress)
            assertEquals(0,editor.undoCount)
            fun stylus(type: PointerEventType,y: Float) =
                ui.sendPointerEvent(type,Offset(256f,y),type = PointerType.Stylus)
            stylus(PointerEventType.Press,256f)
            stylus(PointerEventType.Move,222f)
            ui.frames(3)
            stylus(PointerEventType.Release,202f)
            ui.frames(6)
            assertEquals(1,editor.undoCount)
            assertEquals(moved,editor.geometry.main.points[1])
            assertEquals(0,mapClicks)
            editor.discard()
            editor.setReadOnly(true)
            ui.frames(5)
            ui.tap(256,256)
            assertEquals(1,mapClicks)
            assertFalse(editing.canAct)
            assertEquals(0,editor.undoCount)
        } finally { ui.close() }
    }
}
