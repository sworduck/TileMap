package dev.tilemap.demo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.tilemap.sample.MapLab

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val workload = intent.getStringExtra("profileCase")
            if (workload != null) {
                val bytes = androidx.compose.runtime.remember { assets.open("A/0/0/0.png").use { it.readBytes() } }
                dev.tilemap.sample.FrameProbe(workload, bytes,
                    report = { android.util.Log.i("TileMapFrames", it) })
            } else if (intent.getBooleanExtra("measureInsertion", false)) {
                dev.tilemap.sample.InsertionProbe { android.util.Log.i("TileMapInsertion", it) }
            } else {
                MapLab { path -> assets.open(path).use { it.readBytes() } }
            }
        }
    }
}
