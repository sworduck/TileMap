package dev.tilemap

import android.database.Cursor
import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.graphics.BitmapFactory
import android.os.CancellationSignal
import android.os.OperationCanceledException
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal class ArchiveReader private constructor(
    private val db: SQLiteDatabase,
    private val options: MbTilesOptions
) {
    private val gate = Mutex()
    private val closing = AtomicBoolean()
    private val active = AtomicReference<CancellationSignal?>()

    companion object {
        fun open(file: File, options: MbTilesOptions): ArchiveReader {
            try {
                if (!file.isFile || !file.canRead()) failArchive(MbTilesError.FileUnavailable)
                val flags = SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
                // Android's default corruption handler may delete the original database.
                val db = SQLiteDatabase.openDatabase(file.absolutePath, null, flags) { /* preserve input */ }
                return ArchiveReader(db, options)
            } catch (_: SecurityException) {
                failArchive(MbTilesError.FileUnavailable)
            } catch (_: SQLiteCantOpenDatabaseException) {
                failArchive(MbTilesError.FileUnavailable)
            } catch (_: SQLiteException) {
                failArchive(MbTilesError.InvalidArchive)
            }
        }
    }

    suspend fun prepare(search: MbTilesSearch): MbTilesArchive = access(MbTilesError.InvalidArchive) { signal ->
        val sql = ArchiveQueries(db, signal, options)
        val metadata = sql.metadata()
        val declared = metadata["format"]?.let(::rasterFormat)
        val levels = options.zoomRange ?: sql.levels(metadata)
        val (sample, header) = sql.sample(levels, declared, search)
        val space = try {
            WebMercatorSpace(levels, header.edge)
        } catch (_: IllegalArgumentException) {
            failArchive(MbTilesError.InvalidGrid)
        }
        val info = MbTilesInfo(metadata["name"], metadata["attribution"], parseBounds(metadata["bounds"]),
            levels, header.edge, header.format, options.rows)
        val initial = startView(metadata["center"], info, sample) { id ->
            val row = id.storedRow(levels, options.rows)
            row != null && sql.usable(id, row, header)
        }
        val source = TileSource(options.id ?: "mbtiles-${UUID.randomUUID()}", space, options.revision) { id ->
            val row = id.storedRow(levels, options.rows) ?: return@TileSource null
            access(MbTilesError.ReadFailed) { readSignal ->
                val bytes = ArchiveQueries(db, readSignal, options).tile(id, row) ?: return@access null
                // Empty bytes are the core's INVALID_IMAGE signal. Do not hand a mismatched
                // or excessively large image to the full bitmap decoder.
                if (rasterHeader(bytes) == header) bytes else ByteArray(0)
            }
        }
        MbTilesArchive(source, info, initial.point, initial.zoom)
    }

    // The mutex is local to this archive. It also keeps close behind the last Cursor.use.
    private suspend fun <T> access(error: MbTilesError, block: (CancellationSignal) -> T): T =
        withContext(Dispatchers.IO) {
            gate.withLock {
                suspendCancellableCoroutine { continuation ->
                    val signal = CancellationSignal()
                    active.set(signal)
                    continuation.invokeOnCancellation { signal.cancel() }
                    try {
                        if (closing.get()) failArchive(MbTilesError.Closed)
                        signal.throwIfCanceled()
                        continuation.resumeWith(Result.success(block(signal)))
                    } catch (_: OperationCanceledException) {
                        continuation.cancel(CancellationException("Archive read cancelled"))
                    } catch (failure: MbTilesException) {
                        continuation.resumeWith(Result.failure(failure))
                    } catch (_: SQLiteException) {
                        continuation.resumeWith(Result.failure(MbTilesException(error)))
                    } catch (_: SecurityException) {
                        continuation.resumeWith(Result.failure(MbTilesException(MbTilesError.FileUnavailable)))
                    } finally {
                        active.set(null)
                    }
                }
            }
        }

    suspend fun close() {
        closing.set(true)
        withContext(NonCancellable + Dispatchers.IO) {
            active.get()?.cancel()
            gate.withLock { if (db.isOpen) db.close() }
        }
    }
}

private data class Header(val format: MbTilesFormat, val edge: Int)

private fun rasterHeader(bytes: ByteArray): Header? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth !in 1..MAX_RASTER_EDGE || bounds.outHeight != bounds.outWidth) return null
    val format = when (bounds.outMimeType) {
        "image/png" -> MbTilesFormat.Png
        "image/jpeg" -> MbTilesFormat.Jpeg
        "image/webp" -> MbTilesFormat.WebP
        else -> return null
    }
    return Header(format, bounds.outWidth)
}

// Keep the fixed projection small enough for legacy CursorWindow implementations.
// A larger allowed tile is copied in bounded slices from the same immutable file.
private const val CHUNK = 256 * 1024
private const val ADDRESS = "zoom_level=CAST(? AS INTEGER) AND tile_column=CAST(? AS INTEGER) AND tile_row=CAST(? AS INTEGER)"

// Keep malformed addresses out of both the fast probes and the recovery cursor.
private const val VALID_ADDRESS = "typeof(zoom_level)='integer' AND zoom_level BETWEEN 0 AND 30 " +
    "AND typeof(tile_column)='integer' AND tile_column BETWEEN 0 AND (1 << zoom_level)-1 " +
    "AND typeof(tile_row)='integer' AND tile_row BETWEEN 0 AND (1 << zoom_level)-1"

private class ArchiveQueries(
    val db: SQLiteDatabase,
    val signal: CancellationSignal,
    val options: MbTilesOptions
) {
    private fun query(sql: String, vararg args: Int): Cursor {
        signal.throwIfCanceled()
        return db.rawQuery(sql, Array(args.size) { args[it].toString() }, signal)
    }

    fun metadata(): Map<String, String> = query(
        """SELECT name, substr(value,1,4096) FROM metadata
           WHERE name IN ('format','minzoom','maxzoom','name','center','bounds','attribution') LIMIT 32"""
    ).use { cursor ->
        buildMap {
            while (cursor.moveToNext()) {
                val value = cursor.getString(1)?.trim()
                if (!value.isNullOrEmpty()) put(cursor.getString(0), value)
            }
        }
    }

    fun levels(metadata: Map<String, String>): IntRange {
        fun edge(first: Boolean): Int {
            val order = if (first) "ASC" else "DESC"
            return query("SELECT zoom_level FROM tiles WHERE typeof(zoom_level)='integer' AND zoom_level BETWEEN 0 AND 30 ORDER BY zoom_level $order LIMIT 1").use {
                if (!it.moveToFirst()) noAddresses(null)
                it.index(0, 30)
            }
        }
        val min = metadata["minzoom"]?.toIntOrNull()
        val max = metadata["maxzoom"]?.toIntOrNull()
        if (min != null && max != null && min >= 0 && max >= min && max <= 30) return min..max
        return edge(true)..edge(false)
    }

    private fun Cursor.index(column: Int, max: Int): Int {
        val n = getLong(column)
        if (getType(column) != Cursor.FIELD_TYPE_INTEGER || n !in 0L..max.toLong()) failArchive(MbTilesError.InvalidGrid)
        return n.toInt()
    }

    private fun noAddresses(levels: IntRange?): Nothing {
        val found = if (levels == null) query("SELECT 1 FROM tiles LIMIT 1")
        else query("SELECT 1 FROM tiles WHERE zoom_level BETWEEN CAST(? AS INTEGER) AND CAST(? AS INTEGER) LIMIT 1",
            levels.first, levels.last)
        failArchive(if (found.use { it.moveToFirst() }) MbTilesError.InvalidGrid else MbTilesError.Empty)
    }

    fun sample(levels: IntRange, declared: MbTilesFormat?, search: MbTilesSearch): Pair<TileId, Header> {
        var error = MbTilesError.UnsupportedFormat
        val seen = mutableSetOf<TileId>()
        val candidates = sequence {
            for (id in sampleAddresses(levels, ::addresses)) if (seen.add(id)) yield(id)
            if (seen.size >= 8) yieldAll(recoveryAddresses(search, options, levels, seen) { after, limit ->
                recoveryPage(levels, after, limit)
            })
        }
        for (id in candidates) {
            val row = checkNotNull(id.storedRow(levels, options.rows))
            val bytes = try {
                tile(id, row)
            } catch (failure: MbTilesException) {
                if (failure.reason != MbTilesError.TileTooLarge) throw failure
                error = failure.reason
                continue
            }
            val header = bytes?.let(::rasterHeader) ?: continue
            if (declared != null && declared != header.format) continue
            if (options.tileSize != null && options.tileSize != header.edge) {
                error = MbTilesError.InvalidGrid
                continue
            }
            return id to header
        }
        throw MbTilesException(error, sampleExhausted = true)
    }

    // Close each cursor before reading a BLOB. The normal first query still returns at most 8 IDs.
    private fun addresses(levels: IntRange, backwards: Boolean): List<TileId> {
        val order = if (backwards) "zoom_level DESC, tile_column DESC, tile_row DESC LIMIT 4"
            else "zoom_level LIMIT 8"
        return query(
            """SELECT zoom_level,tile_column,tile_row FROM tiles
               WHERE zoom_level BETWEEN CAST(? AS INTEGER) AND CAST(? AS INTEGER)
               AND $VALID_ADDRESS ORDER BY $order""", levels.first, levels.last
        ).use { c ->
            if (!backwards && c.count == 0) noAddresses(levels)
            buildList {
                while (c.moveToNext()) {
                    val z = c.index(0, 30)
                    val last = (1 shl z) - 1
                    val stored = TileId(z, c.index(1, last), c.index(2, last))
                    add(stored.copy(y = stored.storedRow(levels, options.rows) ?: failArchive(MbTilesError.InvalidGrid)))
                }
            }
        }
    }

    // Three disjoint index ranges implement a seek without OFFSET or rowid. This
    // also works on old SQLite versions and normalized archives exposing a view.
    private fun recoveryPage(levels: IntRange, after: TileId?, limit: Int): List<ArchiveCandidate> {
        val select = """SELECT zoom_level, tile_column, tile_row,
            CASE WHEN typeof(tile_data)='blob' THEN length(tile_data) ELSE 0 END AS encoded
            FROM tiles WHERE $VALID_ADDRESS AND """
        val order = " ORDER BY zoom_level, tile_column, tile_row LIMIT ?"
        val cursor = if (after == null) {
            query(select + "zoom_level BETWEEN CAST(? AS INTEGER) AND CAST(? AS INTEGER)" + order,
                levels.first, levels.last, limit)
        } else {
            query(select + "zoom_level=CAST(? AS INTEGER) AND tile_column=CAST(? AS INTEGER) AND tile_row>CAST(? AS INTEGER)" +
                " UNION ALL " + select + "zoom_level=CAST(? AS INTEGER) AND tile_column>CAST(? AS INTEGER)" +
                " UNION ALL " + select + "zoom_level>CAST(? AS INTEGER) AND zoom_level<=CAST(? AS INTEGER)" + order,
                after.z, after.x, after.y, after.z, after.x, after.z, levels.last, limit)
        }
        return cursor.use { c ->
            buildList {
                while (c.moveToNext()) {
                    signal.throwIfCanceled()
                    add(ArchiveCandidate(TileId(c.getInt(0), c.getInt(1), c.getInt(2)), c.getLong(3)))
                }
            }
        }
    }

    fun usable(id: TileId, row: Int, header: Header): Boolean = try {
        tile(id, row)?.let(::rasterHeader) == header
    } catch (failure: MbTilesException) {
        if (failure.reason != MbTilesError.TileTooLarge) throw failure
        false
    }

    fun tile(id: TileId, row: Int): ByteArray? {
        val bytes = query(
            """SELECT CASE WHEN typeof(tile_data)='blob' THEN length(tile_data) ELSE 0 END,
               CASE WHEN typeof(tile_data)='blob' AND length(tile_data) BETWEEN 1 AND CAST(? AS INTEGER)
               THEN substr(tile_data,1,$CHUNK) END FROM tiles WHERE $ADDRESS LIMIT 1""",
            options.maxTileBytes, id.z, id.x, row
        ).use { c ->
            if (!c.moveToFirst()) return null
            val size = c.getLong(0)
            if (size > options.maxTileBytes) failArchive(MbTilesError.TileTooLarge)
            if (size <= 0 || c.isNull(1)) return ByteArray(0)
            val first = c.getBlob(1)
            if (first.size.toLong() == size) return first
            if (first.size != CHUNK || size < CHUNK) failArchive(MbTilesError.ReadFailed)
            first.copyOf(size.toInt())
        }
        var offset = CHUNK
        while (offset < bytes.size) {
            query("SELECT substr(tile_data,?,$CHUNK) FROM tiles WHERE $ADDRESS LIMIT 1",
                offset + 1, id.z, id.x, row).use { c ->
                if (!c.moveToFirst() || c.isNull(0)) failArchive(MbTilesError.ReadFailed)
                val part = c.getBlob(0)
                if (part.size != minOf(CHUNK, bytes.size - offset)) failArchive(MbTilesError.ReadFailed)
                part.copyInto(bytes, offset)
                offset += part.size
            }
        }
        return bytes
    }
}
