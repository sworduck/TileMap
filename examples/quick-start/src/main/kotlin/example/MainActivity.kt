package example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

import dev.tilemap.GeoPoint
import dev.tilemap.OsmMap

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            OsmMap(center = GeoPoint(55.7512, 37.6184), zoom = 12.0)
        }
    }
}
