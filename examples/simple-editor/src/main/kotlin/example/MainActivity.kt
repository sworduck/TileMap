package example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

private const val OPEN_PARCEL = false

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SimpleScreen(OPEN_PARCEL) { path -> assets.open("city/$path").use { it.readBytes() } }
        }
    }
}
