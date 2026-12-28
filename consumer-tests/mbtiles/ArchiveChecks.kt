package example

import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.os.Looper
import android.system.Os
import dev.tilemap.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random
import kotlinx.coroutines.*

private fun image(edge: Int, format: Bitmap.CompressFormat, noise: Boolean): ByteArray {
    val bitmap = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
    if (noise) {
        val random = Random(921)
        val data = IntArray(edge * edge) { random.nextInt() or 0xff000000.toInt() }
        bitmap.setPixels(data, 0, edge, 0, 0, edge, edge)
    } else bitmap.eraseColor(0xff0a6b45.toInt())
    return try {
        val out = ByteArrayOutputStream()
        check(bitmap.compress(format, 92, out))
        out.toByteArray()
    } finally {
        bitmap.recycle()
    }
}

private fun fixture(dir: File, format: String, bytes: ByteArray?, extra: Boolean = false): File {
    val f = File.createTempFile("fixture", ".mbtiles", dir)
    SQLiteDatabase.openOrCreateDatabase(f, null).use { db ->
        db.execSQL("CREATE TABLE metadata(name TEXT, value TEXT)")
        db.execSQL("INSERT INTO metadata VALUES ('format',?)", arrayOf(format))
        db.execSQL("INSERT INTO metadata VALUES ('center','-120,42,4')")
        db.execSQL("CREATE TABLE tiles(zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB)")
        db.execSQL("CREATE UNIQUE INDEX tile_index ON tiles(zoom_level,tile_column,tile_row)")
        if (bytes != null) db.execSQL("INSERT INTO tiles VALUES(4,2,5,?)", arrayOf(bytes))
        if (extra) {
            db.execSQL("INSERT INTO tiles VALUES(4,3,5,zeroblob(1050000))")
            db.execSQL("INSERT INTO tiles VALUES(4,4,5,NULL)")
            db.execSQL("INSERT INTO tiles VALUES(4,5,5,x'0012')")
            db.execSQL("INSERT INTO tiles VALUES(4,6,5,?)", arrayOf(image(256, Bitmap.CompressFormat.PNG, false)))
        }
    }
    return f
}

private suspend fun expect(reason: MbTilesError, action: suspend () -> Unit) {
    val exception = runCatching { action() }.exceptionOrNull()
    check(exception is MbTilesException && exception.reason == reason) { "Expected $reason, got $exception" }
}

@Suppress("DEPRECATION")
suspend fun archiveChecks(dir: File, log: (String) -> Unit): File {
    withContext(Dispatchers.IO) {
        val bytes = image(256, Bitmap.CompressFormat.PNG, false)
        suspend fun recover(count: Int, good: Int, deep: Boolean) {
            val file = fixture(dir, "png", null)
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                db.beginTransaction()
                try {
                    db.execSQL("INSERT INTO tiles VALUES(9,-1,1,NULL)")
                    repeat(count) { i ->
                        db.execSQL("INSERT INTO tiles VALUES(9,?,?,?)",
                            arrayOf(i / 128, i % 128, if (i == good) bytes else byteArrayOf(0, 1)))
                    }
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
                db.execSQL("ALTER TABLE tiles RENAME TO images")
                db.execSQL("CREATE VIEW tiles AS SELECT * FROM images")
            }
            val probe = if (deep) MbTilesSearch.Default else MbTilesSearch.Quick
            val failure = runCatching { withMbTiles(file, search = probe) {} }.exceptionOrNull()
            check(failure is MbTilesException && failure.sampleExhausted)
            val search = if (deep) MbTilesSearch.Exhaustive else MbTilesSearch.Default
            for (rows in MbTilesRows.entries) {
                withMbTiles(file, search, MbTilesOptions(rows = rows)) { archive ->
                    val y = if (rows == MbTilesRows.Tms) 511 - good % 128 else good % 128
                    check(archive.source.load(TileId(9, good / 128, y))?.contentEquals(bytes) == true)
                    check(archive.initialZoom == 9.0)
                }
            }
        }
        recover(190, 133, false)
        recover(430, 400, true)
        log("middle-only raster recovery TMS XYZ view bounded exhaustive OK")
    }
    val jpeg = withContext(Dispatchers.IO) { fixture(dir, "jpg", image(256, Bitmap.CompressFormat.JPEG, false)) }
    val at = TileId(4, 2, 5)
    val xyz = MbTilesOptions(rows = MbTilesRows.Xyz, id = "custom", revision = "v2")
    val retained = withMbTiles(jpeg, xyz) { archive ->
        check(Looper.myLooper() == Looper.getMainLooper())
        check(archive.info.format == MbTilesFormat.Jpeg)
        check(archive.source.id == "custom" && archive.source.revision == "v2")
        check(archive.source.load(at) != null && archive.source.load(at.copy(y = 10)) == null)
        archive.source
    }
    expect(MbTilesError.Closed) { retained.load(at) }
    expect(MbTilesError.InvalidGrid) { withMbTiles(jpeg, xyz.copy(tileSize = 512)) {} }
    expect(MbTilesError.Empty) { withMbTiles(jpeg, xyz.copy(zoomRange = 6..8)) {} }
    expect(MbTilesError.TileTooLarge) { withMbTiles(jpeg, xyz.copy(maxTileBytes = 2)) {} }
    withContext(Dispatchers.IO) {
        val webp = fixture(dir, "image/webp", image(256, Bitmap.CompressFormat.WEBP, false))
        withMbTiles(webp) {
            check(it.info.format == MbTilesFormat.WebP && it.source.load(at.copy(y = 10)) != null)
        }
        val bytes = image(512, Bitmap.CompressFormat.PNG, true)
        check(bytes.size in 524289..1048576)
        val large = fixture(dir, "png", bytes, extra = true)
        withMbTiles(large, xyz) {
            check(it.info.tileSize == 512 && it.source.load(at).contentEquals(bytes))
            expect(MbTilesError.TileTooLarge) { it.source.load(at.copy(x = 3)) }
            for (x in 4..6) check(it.source.load(at.copy(x = x))?.isEmpty() == true)
            check(it.source.load(at.copy(x = 7)) == null)
        }
        expect(MbTilesError.UnsupportedFormat) { withMbTiles(fixture(dir, "pbf", byteArrayOf(1))) {} }
        expect(MbTilesError.Empty) { withMbTiles(fixture(dir, "png", null)) {} }
        val broken = File.createTempFile("broken", ".mbtiles", dir)
        val original = ByteArray(8192) { 42 }
        broken.writeBytes(original)
        expect(MbTilesError.InvalidArchive) { withMbTiles(broken) {} }
        check(broken.readBytes().contentEquals(original))
        log("JPEG WebP PNG512 bytes=${bytes.size} XYZ limits vector corrupt-preserved OK")
    }
    coroutineScope {
        val started = CompletableDeferred<TileSource<GeoPoint>>()
        val owner = launch { withMbTiles(jpeg, xyz) { started.complete(it.source); awaitCancellation() } }
        val source = started.await()
        owner.cancelAndJoin()
        expect(MbTilesError.Closed) { source.load(at) }
    }
    log("scope closed after return and cancellation OK")
    withContext(Dispatchers.IO) {
        val expected = Os.stat(jpeg.absolutePath)
        fun handles(): Int = checkNotNull(File("/proc/self/fd").listFiles()).count { fd ->
            // /data/data and /data/user/0 can refer to the same private app file.
            runCatching {
                val stat = Os.stat(fd.path)
                stat.st_dev == expected.st_dev && stat.st_ino == expected.st_ino
            }.getOrDefault(false)
        }
        val before = handles()
        repeat(100) { pass ->
            withMbTiles(jpeg, xyz) { archive ->
                if (pass == 0) check(handles() > before) { "Open database descriptor not observable" }
                check(archive.source.load(at) != null)
            }
        }
        check(handles() == before)
        // Readers belong to other screens. Cancel the owner while they are still issuing reads.
        supervisorScope {
            val opened = CompletableDeferred<TileSource<GeoPoint>>()
            val owner = launch { withMbTiles(jpeg, xyz) { opened.complete(it.source); awaitCancellation() } }
            val source = opened.await()
            val running = List(8) { CompletableDeferred<Unit>() }
            val readers = running.map { first ->
                async {
                    try {
                        while (isActive) {
                            check(source.load(at) != null)
                            first.complete(Unit)
                        }
                    } catch (e: MbTilesException) {
                        check(e.reason == MbTilesError.Closed)
                    }
                }
            }
            withTimeout(8000) {
                running.awaitAll()
                owner.cancelAndJoin()
                for (job in readers) {
                    try { job.await() } catch (e: CancellationException) { check(job.isCancelled) }
                }
            }
            check(handles() == before)
        }
        log("100 reopens, 8 active readers, leaked descriptors=0 OK")
    }
    return jpeg
}
