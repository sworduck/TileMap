package dev.tilemap.editor

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Result of a storage operation. [Stored] reports the version of the confirmed object. */
sealed interface WriteResult {
    /** Successful storage write. [revision] is the current persisted object version. */
    data class Stored(val revision: Long) : WriteResult
    /** Conditional write failed because the current version is [actualRevision]. */
    data class Conflict(val actualRevision: Long) : WriteResult
    /** Recoverable storage failure with a user-facing [message]. */
    data class Failed(val message: String) : WriteResult
}

/**
 * Serialize writes for an editor owned by a screen model. Keep this object across rotations.
 * Call actions from the UI thread. [scope] must outlive the composable (e.g. viewModelScope).
 *
 * @param editor One restored or newly opened object.
 * @param objectId Persistent object key in the application.
 * @param spaceId Coordinate reference used for this session.
 * @param write Main-safe storage callback. Compare the baseline revision and atomically
 *     replace the local draft (commit=false) or publish and clear it (commit=true).
 *     Only a commit advances the version. Return a localized failure for expected errors.
 */
class EditorSession<P : Any, A>(
    val editor: GeometryEditor<P, A>,
    private val objectId: String,
    private val spaceId: String,
    private val scope: CoroutineScope,
    private val write: suspend (snapshot: EditorCheckpoint<P, A>, commit: Boolean) -> WriteResult
) {
    private val writes = Mutex()
    private var watcher: Job? = null
    private var savedVersion by mutableStateOf(editor.version)
    private var savedSelection by mutableStateOf(editor.selection)

    /** Show a discard confirmation while this flag is true. */
    var confirmingExit by mutableStateOf(false)
        private set
    /** Latest draft backup failure, cleared by a successful backup. */
    var backupError by mutableStateOf<String?>(null)
        private set
    private var failedWrite by mutableStateOf<Pair<DraftVersion, String>?>(null)
    /** Write error for the current edit version, or null after the draft changes. */
    val saveError get() = failedWrite?.takeIf { it.first === editor.version }?.second

    /** Wait for this flag to clear before navigating away from a freshly changed draft. */
    val backupPending get() = savedVersion !== editor.version || savedSelection != editor.selection

    /** Observe accepted edits and selection, never pointer motion. Call once per owner. */
    fun watchDraft(): Job {
        watcher?.takeIf { it.isActive }?.let { return it }
        return scope.launch {
            snapshotFlow { Triple(editor.version, editor.selection, editor.pendingSave) }.collect {
                if (backupPending && editor.pendingSave == null) backup()
            }
        }.also { watcher = it }
    }

    /** Call before replacing a conflicted owner. A pending commit must finish first. */
    fun stopWatching() { watcher?.cancel() }

    /** Retry the local checkpoint after an I/O failure. */
    fun retryBackup() = scope.launch { backup() }

    private suspend fun backup() = writes.withLock {
        if (!backupPending || editor.pendingSave != null || editor.conflictingRevision != null) return@withLock
        val version = editor.version
        val snapshot = editor.checkpoint(objectId, spaceId)
        when (val result = store(snapshot, false)) {
            is WriteResult.Stored -> {
                if (result.revision != snapshot.baseRevision) {
                    editor.sourceChanged(result.revision)
                } else {
                    savedVersion = version
                    savedSelection = snapshot.selection
                    backupError = null
                }
            }
            is WriteResult.Conflict -> editor.sourceChanged(result.actualRevision)
            is WriteResult.Failed -> backupError = result.message
        }
    }

    private suspend fun store(snapshot: EditorCheckpoint<P, A>, commit: Boolean): WriteResult = try {
        write(snapshot, commit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        WriteResult.Failed(e.message ?: "Storage error")
    }

    /**
     * Back cancels the active action first. Return false to delegate to the host.
     *
     * @param editing Current binding for this session’s editor.
     */
    fun back(editing: PathEditorState<P, A>): Boolean {
        require(editing.editor === editor)
        if (editing.cancel()) return true
        when {
            confirmingExit -> confirmingExit = false
            editor.pendingSave != null -> return true
            editor.pendingCheck != null -> editor.cancelCheck()
            editor.conflictingRevision != null -> return false
            editor.isReadOnly -> return backupPending && backupError == null
            editor.isDirty -> confirmingExit = true
            else -> editor.setReadOnly(true)
        }
        return true
    }

    /** Dismiss the exit prompt, keeping the document, selection and undo history intact. */
    fun keepEditing() { confirmingExit = false }

    /** Explicit negative response to the exit prompt, never triggered by dismissing it. */
    fun discardAndClose(): Boolean {
        if (!confirmingExit || !editor.canEdit) return false
        confirmingExit = false
        failedWrite = null
        editor.discard()
        editor.setReadOnly(true)
        return true
    }

    /** Reserve synchronously so a second tap cannot start a second write. */
    fun save(): Boolean {
        if (!scope.isActive) return false
        val ticket = editor.beginSave() ?: return false
        confirmingExit = false
        failedWrite = null
        val snapshot = editor.checkpoint(objectId, spaceId)
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                writes.withLock {
                    if (editor.pendingSave !== ticket) return@withLock
                    val result = store(snapshot, true)
                    if (editor.pendingSave !== ticket) return@withLock
                    when (result) {
                        is WriteResult.Stored -> {
                            if (result.revision == ticket.baseRevision) {
                                fail(ticket, "Unchanged revision")
                            } else {
                                editor.saved(ticket, result.revision)
                                editor.setReadOnly(true)
                                savedVersion = editor.version
                                savedSelection = editor.selection
                                backupError = null
                            }
                        }
                        is WriteResult.Conflict -> editor.saveConflict(ticket, result.actualRevision)
                        is WriteResult.Failed -> fail(ticket, result.message)
                    }
                }
            } finally {
                if (editor.pendingSave === ticket) editor.saveFailed(ticket, "Write interrupted")
            }
        }
        return true
    }

    private fun fail(ticket: EditSave<P, A>, message: String) {
        if (editor.saveFailed(ticket, message) == EditResult.Rejected) failedWrite = editor.version to message
    }
}
