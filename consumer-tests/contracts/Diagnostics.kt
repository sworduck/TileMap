package example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import dev.tilemap.*
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/** Optional replacement entry point for the synthetic Android-only probes. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var result by remember { mutableStateOf("Testing") }
            val public = rememberUrlTileSource("https://example.invalid/{z}/{x}/{y}.png")
            LaunchedEffect(public) {
                result = withContext(Dispatchers.IO) {
                    // Local response before DNS, TLS or a socket.
                    val client = OkHttpClient.Builder().addInterceptor { chain ->
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK").body("local".toResponseBody()).build()
                    }.build()
                    val ok = client.newCall(Request.Builder().url("https://example.invalid").build())
                        .execute().use { it.body.string() }
                    val file = File(filesDir, "mixed.mbtiles")
                    assets.open(file.name).use { input -> file.outputStream().use { input.copyTo(it) } }
                    val first = try {
                        withMbTiles(file) { archive ->
                            checkNotNull(archive.source.load(TileId(3,0,0)))
                            "Opened"
                        }
                    } catch (e: MbTilesException) { e.reason.name }
                    val layer = withMbTiles(file, MbTilesOptions(zoomRange = 3..3)) {
                        checkNotNull(it.source.load(TileId(3,0,0)))
                        it.source
                    }
                    val close = try {
                        layer.load(TileId(3,0,0))
                        "Still open"
                    } catch (e: MbTilesException) { e.reason.name }
                    "OkHttp=$ok / open=$first / z3=read / after=$close"
                }
            }
            BasicText(result)
        }
    }
}
