package example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ArchiveScreen()
        }
    }
}

@Composable
private fun ArchiveScreen() {
    val context = LocalContext.current
    val archive by produceState<Result<File>?>(null, context) {
        value = withContext(Dispatchers.IO) {
            try {
                val file = File(context.filesDir, "plan.mbtiles")
                if (!file.exists()) {
                    val temp = File.createTempFile("walk", ".tmp", context.filesDir)
                    try {
                        context.assets.open("plan.mbtiles").use { src ->
                            temp.outputStream().use { dst -> src.copyTo(dst) }
                        }
                        if (!temp.renameTo(file)) throw IOException("Cannot install map")
                    } finally {
                        temp.delete()
                    }
                }
                Result.success(file)
            } catch (error: IOException) {
                Result.failure(error)
            }
        }
    }
    val message = Modifier.safeDrawingPadding().padding(24.dp)
    val installed = archive ?: return BasicText("Preparing the map…", message)
    val file = installed.getOrNull() ?: return BasicText("Cannot copy the map", message)
    OfflineMap(
        file,
        loading = { BasicText("Opening the map…", message) },
        error = { reason, retry ->
            BasicText("Cannot open the map ($reason). Tap to retry.", message.clickable { retry() })
        }
    )
}
