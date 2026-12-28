package example

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.tilemap.*
import dev.tilemap.editor.*
import kotlinx.coroutines.*

private const val OPEN_PARCEL = false

class MainActivity : ComponentActivity() {
    private val owner by viewModels<EditorOwner>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var polygon by rememberSaveable { mutableStateOf(OPEN_PARCEL) }
            val tiles: (String) -> ByteArray = { path -> assets.open("city/$path").use { it.readBytes() } }
            val back: @Composable (Boolean, () -> Unit) -> Unit = { enabled, action ->
                BackHandler(enabled, action)
            }
            val current = if (polygon) owner.parcel else owner.track
            when {
                owner.loadFailed || current == null -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                    if (owner.loadFailed) {
                        BasicText("Не удалось открыть данные. Повторить",
                            Modifier.clickable { owner.open(polygon) }.padding(24.dp))
                    } else BasicText("Открываем карту…")
                }
                polygon -> PolygonScreen(tiles, checkNotNull(owner.parcel), back,
                    onSwitch = { polygon = false }, onReload = { owner.open(true) })
                else -> MapScreen(tiles, checkNotNull(owner.track), back,
                    onSwitch = { polygon = true }, onReload = { owner.open(false) })
            }
            LaunchedEffect(polygon) {
                if (current == null && !owner.loadFailed) owner.open(polygon)
            }
        }
    }
}

/** The owner holds accepted data and storage operations. Camera and gestures belong to the view. */
class EditorOwner(app: Application) : AndroidViewModel(app) {
    private val lineFile = AndroidEditorStore(app.noBackupFilesDir, "track", WebMercatorSpace(0..3),
        initialTrack, { it.latitude to it.longitude }, ::GeoPoint)
    private val polygonFile = AndroidEditorStore(app.noBackupFilesDir, "parcel", parcelSpace,
        initialParcel, { it.x to it.y }, ::PixelPoint)

    var track by mutableStateOf<EditorSession<GeoPoint, Unit>?>(null)
        private set
    var parcel by mutableStateOf<EditorSession<PixelPoint, Unit>?>(null)
        private set
    var loadFailed by mutableStateOf(false)
        private set
    private var opening: Job? = null

    private suspend fun <P : Any> session(store: AndroidEditorStore<P>): EditorSession<P, Unit> =
        EditorSession(store.load(), store.key, store.space.id, viewModelScope, store::write)
            .also { it.watchDraft() }

    fun open(polygon: Boolean) {
        if (opening?.isActive == true) return
        loadFailed = false
        opening = viewModelScope.launch {
            try {
                if (polygon) {
                    val next = session(polygonFile)
                    parcel?.stopWatching()
                    parcel = next
                } else {
                    val next = session(lineFile)
                    track?.stopWatching()
                    track = next
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Never overwrite a failed or incompatible record with fresh demo geometry.
                loadFailed = true
            }
        }
    }
}
