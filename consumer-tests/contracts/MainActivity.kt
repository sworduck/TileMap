package example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.foundation.text.BasicText
import audit.Screen
import dev.tilemap.*
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Install a small deterministic fixture in the disposable test application.
        val file = File(filesDir, "plan.mbtiles")
        if (!file.exists()) assets.open(file.name).use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        }
        setContent {
            var show by remember { mutableStateOf(true) }
            val source = if (show) {
                when (val opened = rememberMbTiles(file, search = MbTilesSearch.Default)) {
                    is MbTilesState.Ready -> opened.archive.source
                    is MbTilesState.Failed -> {
                        BasicText("Failed " + opened.reason)
                        null
                    }
                    MbTilesState.Loading -> {
                        BasicText("Opening")
                        null
                    }
                }
            } else {
                remember { xyzTileSource("assets", 0..2) { t ->
                    assets.open("city/" + t.z + "/" + t.x + "/" + t.y + ".png").use { it.readBytes() }
                } }
            }
            Screen(source) { show = !show }
        }
    }
}
