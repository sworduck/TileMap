package example

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import dev.tilemap.*
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

private class Input(val file: File, val revision: String) {
    var result by mutableStateOf<MbTilesState?>(null)
    suspend fun ready() = (snapshotFlow { result }.first { it is MbTilesState.Ready } as MbTilesState.Ready).archive
}

class MainActivity : ComponentActivity() {
    private var active by mutableStateOf<Scene?>(null)
    private var input by mutableStateOf<Input?>(null)
    private fun info(message: String) { Log.i("ArchiveCheck", message) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            input?.let { request ->
                val result = rememberMbTiles(request.file, MbTilesOptions(revision = request.revision))
                SideEffect { request.result = result }
            }
            active?.let { scene -> key(scene) { MapScreen(scene) } }
            LaunchedEffect(Unit) {
                try {
                    withTimeout(75_000) {
                        val dir = withContext(Dispatchers.IO) {
                            File(cacheDir, "mb-test-${System.nanoTime()}").apply { check(mkdir()) }
                        }
                        val jpeg = archiveChecks(dir, ::info)
                        composeChecks(jpeg)
                        if (assets.list("")?.contains("world.mbtiles") == true) realChecks(dir)
                    }
                    info("PASS")
                } catch (e: Exception) {
                    Log.e("ArchiveCheck", "FAIL " + e.javaClass.simpleName, e)
                }
            }
        }
    }

    private suspend fun composeChecks(file: File) {
        val missing = File(file.parentFile, "retry.mbtiles")
        val a = Input(missing, "1")
        input = a
        val failure = snapshotFlow { a.result }.first { it is MbTilesState.Failed } as MbTilesState.Failed
        check(failure.reason == MbTilesError.FileUnavailable)
        withContext(Dispatchers.IO) { file.copyTo(missing) }
        failure.retry()
        val first = a.ready()
        val equal = Input(missing, "1")
        input = equal
        check(equal.ready() === first)
        val b = Input(missing, "2")
        input = b
        val second = b.ready()
        check(second !== first && second.source.revision == "2")
        suspend fun awaitClosed(archive: MbTilesArchive) {
            withTimeout(4000) {
                while (true) {
                    val e = runCatching { archive.source.load(TileId(4, 2, 10)) }.exceptionOrNull()
                    if (e is MbTilesException && e.reason == MbTilesError.Closed) break
                    delay(10)
                }
            }
        }
        awaitClosed(first)
        val back = Input(file, "1")
        input = back
        val third = back.ready()
        awaitClosed(second)
        input = null
        awaitClosed(third)
        info("compose retry reuse revision switch dispose OK")
    }

    private suspend fun display(scene: Scene) {
        active = scene
        val result = try { scene.result.await() } finally {
            active = null
            withTimeout(4000) { scene.disposed.await() }
        }
        check(result.failed == scene.expectedErrors.size && if (scene.empty) result.missing == result.visible else result.loaded > 0)
        info("map ${scene.source.id} visible=${result.visible} loaded=${result.loaded} missing=${result.missing} failed=${result.failed}")
        scene.layer?.let { layer ->
            check(layer.failed == 0)
            if (scene.at.z in checkNotNull(scene.overlay).space.grid.zoomRange) check(layer.loaded > 0)
            else check(layer.visible == 0)
            info("overlay z=${scene.at.z} loaded=${layer.loaded}")
        }
    }

    private suspend fun realChecks(dir: File) {
        suspend fun copy(name: String) = withContext(Dispatchers.IO) {
            File(dir, "$name.mbtiles").also { f ->
                assets.open(f.name).use { input -> f.outputStream().use { input.copyTo(it) } }
            }
        }
        suspend fun verify(archive: MbTilesArchive, levels: IntRange, at: TileId, sha: String) {
            check(archive.info.zoomRange == levels && archive.info.tileSize == 256)
            check(archive.info.format == MbTilesFormat.Png && archive.info.bounds != null)
            val bytes = checkNotNull(archive.source.load(at))
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            check(hash.startsWith(sha))
            check(archive.source.load(at.copy(z = levels.last + 1)) == null)
            coroutineScope {
                List(8) { async { repeat(8) { check(bytes.contentEquals(archive.source.load(at))) } } }.awaitAll()
            }
            display(Scene(archive.source, at))
        }
        withMbTiles(copy("world"), MbTilesOptions(id = "world")) { world ->
            val worldId = TileId(6, 33, 21)
            verify(world, 0..6, worldId, "61260920ea1f75b303")
            withMbTiles(copy("region"), MbTilesOptions(id = "region")) { region ->
                val at = TileId(8, 132, 85)
                verify(region, 4..8, at, "137cb8334e48263001")
                display(Scene(region.source, TileId(8, 80, 128), true))
                display(Scene(world.source, worldId, overlay = region.source))
                display(Scene(world.source, TileId(3, 4, 2), overlay = region.source))
                val adjacent = at.copy(x = at.x + 1)
                val faulty = region.source.intercept { tile, next ->
                    when (tile) {
                        at -> throw java.io.IOException("simulated failure")
                        adjacent -> byteArrayOf()
                        else -> next(tile)
                    }
                }
                display(Scene(faulty, at, expectedErrors = mapOf(at to TileErrorKind.PROVIDER,
                    adjacent to TileErrorKind.INVALID_IMAGE)))
            }
        }
    }
}
