package example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

import androidx.compose.runtime.remember
import dev.tilemap.GeoPoint
import dev.tilemap.xyzTileSource

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val source = remember {
                xyzTileSource("city", 0..3) { tile ->
                    val path = "city/${tile.z}/${tile.x}/${tile.y}.png"
                    assets.open(path).use { it.readBytes() }
                }
            }
            MovePinMap(source, initial = GeoPoint(0.0, 0.0))
        }
    }
}
