package example

import android.util.AtomicFile
import dev.tilemap.*
import dev.tilemap.editor.*
import java.io.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Small offline example for one app process. Keep object names private and fixed.
 * A single replacement stores the published baseline and its local draft together.
 * Replace this class with a database transaction for shared or multi-process data.
 */
internal class AndroidEditorStore<P : Any>(
    directory: File,
    val key: String,
    val space: MapSpace<P>,
    private val initial: EditGeometry<P, Unit>,
    private val coordinates: (P) -> Pair<Double, Double>,
    private val point: (Double, Double) -> P,
    private val validate: (EditGeometry<P, Unit>) -> String? = { null }
) {
    private val file = AtomicFile(File(directory, "geometry-$key.bin"))

    suspend fun load(): GeometryEditor<P, Unit> = withContext(Dispatchers.IO) {
        val snapshot = synchronized(lock) { readRecord() }
        snapshot.restore(key, space, snapshot.baseRevision, validate = validate)
    }

    suspend fun write(draft: EditorCheckpoint<P, Unit>, commit: Boolean): WriteResult =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                require(draft.objectId == key && draft.spaceId == space.id)
                val revision = readRecord().baseRevision
                if (revision != draft.baseRevision) return@synchronized WriteResult.Conflict(revision)
                val next = if (commit) draft.committed(revision + 1) else draft
                val stream = file.startWrite()
                try {
                    val out = DataOutputStream(BufferedOutputStream(stream))
                    out.writeInt(FORMAT)
                    out.writeUTF(key)
                    out.writeUTF(space.id)
                    out.writeLong(next.baseRevision)
                    out.writeBoolean(next.readOnly)
                    out.writeLong(next.nextId)
                    out.shape(next.baseline)
                    out.shape(next.geometry)
                    out.selection(next.selection)
                    out.stack(next.undo)
                    out.stack(next.redo)
                    out.writeInt(next.reservedIds.size)
                    next.reservedIds.forEach { out.writeUTF(it) }
                    out.flush()
                    file.finishWrite(stream)
                } catch (e: Throwable) {
                    file.failWrite(stream)
                    throw e
                }
                WriteResult.Stored(next.baseRevision)
            }
        }

    private fun readRecord(): EditorCheckpoint<P, Unit> {
        val stream = try {
            file.openRead()
        } catch (e: FileNotFoundException) {
            if (file.baseFile.exists()) throw e
            return EditorCheckpoint(key,space.id,0,initial)
        }
        return DataInputStream(BufferedInputStream(stream)).use { input ->
            require(input.readInt() == FORMAT && input.readUTF() == key && input.readUTF() == space.id)
            val revision = input.readLong()
            val viewing = input.readBoolean()
            val counter = input.readLong()
            val state = EditorCheckpoint(key,space.id,revision,input.shape(),input.shape(),input.selection(),
                input.stack(),input.stack(),List(input.count()) { input.readUTF() },counter,viewing)
            require(input.read() == -1)
            state
        }
    }

    private fun DataOutputStream.vertex(v: Vertex<P, Unit>) {
        writeUTF(v.id)
        val (a, b) = coordinates(v.point)
        writeDouble(a)
        writeDouble(b)
    }

    private fun DataInputStream.vertex() = Vertex(readUTF(),point(readDouble(),readDouble()))
    private fun DataInputStream.count() = readInt().also { require(it in 0..1_000_000) }

    private fun DataOutputStream.shape(value: EditGeometry<P, Unit>) {
        writeInt(value.paths.size)
        for (path in value.paths) {
            writeUTF(path.id)
            writeInt(path.vertices.size)
            path.vertices.forEach { vertex(it) }
        }
    }

    private fun DataInputStream.shape(): EditGeometry<P, Unit> {
        val paths = List(count()) { VertexPath(readUTF(),List(count()) { vertex() }) }
        return if (initial.isPolygon) EditGeometry.polygon(paths.first(),paths.drop(1))
        else EditGeometry.line(paths.single())
    }

    private fun DataOutputStream.selection(target: EditSelection?) {
        when (target) {
            null -> writeByte(0)
            is EditSelection.Path -> { writeByte(1); writeUTF(target.id) }
            is EditSelection.Vertex -> { writeByte(2); writeUTF(target.id) }
            is EditSelection.Edge -> { writeByte(3); writeUTF(target.leftId); writeUTF(target.rightId) }
        }
    }

    private fun DataInputStream.selection(): EditSelection? = when (readUnsignedByte()) {
        0 -> null
        1 -> EditSelection.Path(readUTF())
        2 -> EditSelection.Vertex(readUTF())
        3 -> EditSelection.Edge(readUTF(),readUTF())
        else -> error("Unknown selection")
    }

    private fun DataOutputStream.stack(steps: List<VertexChange<P, Unit>>) {
        writeInt(steps.size)
        for (step in steps) {
            writeInt(step.path)
            writeInt(step.index)
            writeBoolean(step.before != null)
            step.before?.let { vertex(it) }
            writeBoolean(step.after != null)
            step.after?.let { vertex(it) }
            selection(step.previousSelection)
        }
    }

    private fun DataInputStream.stack() = List(readInt().also { require(it in 0..64) }) {
        VertexChange(readInt(),readInt(),if (readBoolean()) vertex() else null,
            if (readBoolean()) vertex() else null,selection())
    }

    companion object {
        private val lock = Any()
        private const val FORMAT = 1
    }
}
