package example

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

// The application owns this client. TileMap never receives or closes it.
private object AppNetwork {
    private val client = OkHttpClient.Builder()
        .callTimeout(10, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("X-App-Probe", "app").build())
        }.build()

    suspend fun get(url: String): String = suspendCancellableCoroutine { continuation ->
        check(!client.dispatcher.executorService.isShutdown)
        val call = client.newCall(Request.Builder().url(url).build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                val value = runCatching {
                    response.use { check(it.isSuccessful); checkNotNull(it.body).string() }
                }
                continuation.resumeWith(value)
            }
        })
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val port = intent.getIntExtra("testPort", 0)
        val run = intent.getIntExtra("testRun", 0)
        val lab = packageName.endsWith(".lab")
        setContent {
            if (lab && port in 1024..65535 && run > 0) {
                NetworkProbe("https://localhost:$port/$run", AppNetwork::get) {
                    Log.i("TileConsumer", "$run|$it")
                }
            } else {
                MapScreen { path -> assets.open("city/$path").use { it.readBytes() } }
            }
        }
    }
}
