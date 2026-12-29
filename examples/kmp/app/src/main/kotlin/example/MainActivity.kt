package example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

import android.widget.Toast
import androidx.compose.runtime.remember
import dev.tilemap.GeoPoint

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val stops = remember {
                listOf(
                    Stop(1, "Театральная", GeoPoint(55.7580, 37.6176)),
                    Stop(2, "Охотный Ряд", GeoPoint(55.7573, 37.6159)),
                    Stop(3, "Библиотека", GeoPoint(55.7520, 37.6102))
                )
            }
            StopsMap(stops) { stop ->
                Toast.makeText(this, stop.name, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
