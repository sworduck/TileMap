package dev.tilemap

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.*
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import kotlin.math.*

@Composable
internal fun Control(
    text: String, label: String, enabled: Boolean, modifier: Modifier = Modifier,
    background: Color = Color.White, foreground: Color = if (enabled) Color.Black else Color.Gray,
    click: () -> Unit
) {
    Box(modifier.defaultMinSize(48.dp,48.dp).background(background,RoundedCornerShape(12.dp))
        .clickable(enabled = enabled,role = Role.Button,onClick = click)
        .semantics { contentDescription = label }.padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center) {
        BasicText(text, style = TextStyle(color = foreground, fontSize = 18.sp))
    }
}

/**
 * Displays zoom controls for the current camera.
 *
 * @param state Target map state. Buttons are disabled until the map is ready.
 * @param modifier Applied to the button column.
 * @param zoomInLabel Localized accessibility label for zooming in.
 * @param zoomOutLabel Localized accessibility label for zooming out.
 */
@Composable
fun MapZoomButtons(
    state: TileMapState<*>, modifier: Modifier = Modifier,
    zoomInLabel: String = LocalMapStrings.current.zoomIn, zoomOutLabel: String = LocalMapStrings.current.zoomOut
) {
    val scope = rememberCoroutineScope()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Control("+",zoomInLabel,state.isReady) { scope.launch { if (state.isReady) state.zoomIn() } }
        Control("−",zoomOutLabel,state.isReady) { scope.launch { if (state.isReady) state.zoomOut() } }
    }
}

/**
 * Animates the camera to a point when tapped.
 *
 * @param P Coordinate type of the source.
 * @param state Target map state.
 * @param point Destination in map coordinates.
 * @param zoom Target display zoom, or null to keep the current zoom.
 * @param label Localized accessibility label for the button.
 */
@Composable
fun <P : Any> MapCenterButton(
    state: TileMapState<P>, point: P, zoom: Double? = null, label: String = LocalMapStrings.current.recenter
) = MapCenterButton(state, point, Modifier, zoom, label)

/**
 * Animates the camera to a point when tapped.
 *
 * @param P Coordinate type of the source.
 * @param state Target map state.
 * @param point Destination in map coordinates.
 * @param modifier Applied to the button before its default minimum touch size.
 * @param zoom Target display zoom, or null to keep the current zoom.
 * @param label Localized accessibility label for the button.
 */
@Composable
fun <P : Any> MapCenterButton(
    state: TileMapState<P>, point: P, modifier: Modifier, zoom: Double? = null, label: String = LocalMapStrings.current.recenter
) {
    val scope = rememberCoroutineScope()
    Control("◎",label,state.isReady,modifier) {
        scope.launch { if (state.isReady) state.animateTo(point,zoom ?: state.zoom) }
    }
}

/**
 * Visible while following is paused. The application controls the position source.
 *
 * @param follow State shared with [MapFollowEffect].
 * @param modifier Applied to the button container.
 * @param label Localized accessibility label for resuming camera tracking.
 */
@Composable
fun MapFollowButton(
    follow: MapFollowState, modifier: Modifier = Modifier, label: String = LocalMapStrings.current.resumeFollowing
) {
    if (!follow.enabled) Box(modifier) { Control("◎",label,true,click = follow::resume) }
}

/**
 * Displays a credit for the data provider.
 *
 * @param text Attribution required by your tile provider.
 * @param modifier Applied to the credit label.
 * @param onClick Optional action, for example opening the provider's terms.
 */
@Composable
fun MapAttribution(text: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val action = if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)
    BasicText(text, modifier.background(Color.White).then(action).padding(6.dp),
        style = TextStyle(fontSize = 12.sp,color = Color.Black))
}

/**
 * A small overlay independent of Material. Supply an empty slot to omit a control.
 *
 * @param P Coordinate type of the source.
 * @param state Map supplying the default zoom actions and loading progress.
 * @param modifier Applied to the full-size overlay.
 * @param zoom Top-end slot for zoom controls.
 * @param center Slot below zoom controls for a recenter or follow button.
 * @param attribution Bottom-start slot for provider credits.
 * @param scale Slot above attribution for a scale bar.
 * @param status Top-start slot for progress or error UI.
 */
@Composable
fun <P : Any> TileMapControls(
    state: TileMapState<P>,
    modifier: Modifier = Modifier,
    zoom: @Composable () -> Unit = { MapZoomButtons(state) },
    center: @Composable () -> Unit = {},
    attribution: @Composable () -> Unit = {},
    scale: @Composable () -> Unit = {},
    status: @Composable () -> Unit = { MapLoadIndicator(state.loadState) }
) {
    Box(modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.TopEnd).padding(8.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
            zoom()
            center()
        }
        Box(Modifier.align(Alignment.TopStart)) { status() }
        Column(Modifier.align(Alignment.BottomStart)) {
            scale()
            attribution()
        }
    }
}

/**
 * Displays tile progress and highlights incomplete loads. Hidden before loading and on success.
 *
 * @param load Current [TileMapState.loadState] for the map.
 * @param modifier Applied to the progress bar before its default size.
 */
@Composable
fun MapLoadIndicator(load: TileLoadState, modifier: Modifier = Modifier) {
    if (load.phase == TileLoadPhase.Complete || load.phase == TileLoadPhase.Preparing) return
    val problem = load.phase == TileLoadPhase.Incomplete
    val progress = load.progress
    Canvas(modifier.width(96.dp).height(4.dp).semantics {
        progressBarRangeInfo = ProgressBarRangeInfo(progress,0f..1f)
    }) {
        drawRect(Color(0xFFC7D4E1))
        drawRect(if (problem) Color(0xFFB33C24) else Color(0xFF2763E8),
            size = size.copy(width = size.width * progress))
    }
}

private fun TileError.canRetryFromBanner() = retryable || kind == TileErrorKind.INVALID_IMAGE

/**
 * Offers a manual retry for provider-marked retryable failures and invalid images.
 *
 * @param state Map whose latest tile error is displayed.
 * @param modifier Applied to the banner row.
 * @param retryLabel Localized text for the retry action.
 * @param message Converts an error into a user-facing message.
 * @param onRetry Action for retryable failures. Defaults to retrying visible failures of these kinds.
 */
@Composable
fun TileErrorBanner(
    state: TileMapState<*>, modifier: Modifier = Modifier, retryLabel: String = LocalMapStrings.current.retry,
    message: (TileError) -> String = LocalMapStrings.current::tileError,
    onRetry: () -> Unit = { state.tryRetryFailedTiles { it.canRetryFromBanner() } }
) {
    val error = state.tileError ?: return
    ErrorRow(error, modifier, retryLabel, message, state.isReady && state.loadState.failed > 0, onRetry)
}

/**
 * Display a single raster overlay's error independently of the base map.
 * The banner disappears when this overlay detaches or its error clears.
 *
 * @param state State passed to [tileOverlay]. Use a different state for each layer.
 * @param modifier Applied to the banner row.
 * @param retryLabel Localized text for the retry action.
 * @param message Converts an overlay error into a user-facing message.
 * @param onRetry Replaces the default retry of this overlay's retryable or invalid visible tiles.
 */
@Composable
fun TileErrorBanner(
    state: TileOverlayState,
    modifier: Modifier = Modifier,
    retryLabel: String = LocalMapStrings.current.retry,
    message: (TileError) -> String = LocalMapStrings.current::tileError,
    onRetry: () -> Unit = { state.tryRetryFailedTiles { it.canRetryFromBanner() } }
) {
    val error = state.tileError ?: return
    ErrorRow(error, modifier, retryLabel, message, state.isAttached && state.loadState.failed > 0, onRetry)
}

@Composable
private fun ErrorRow(
    error: TileError, modifier: Modifier, retryLabel: String, message: (TileError) -> String,
    retryEnabled: Boolean, onRetry: () -> Unit
) {
    Row(modifier.background(Color.White).padding(8.dp),verticalAlignment = Alignment.CenterVertically) {
        BasicText(message(error), Modifier.weight(1f), style = TextStyle(color = Color(0xFF8C2614)))
        if (error.canRetryFromBanner()) {
            Control(retryLabel, retryLabel, retryEnabled, click = onRetry)
        }
    }
}

/**
 * Approximate ground distance at the current center of a Web Mercator map.
 *
 * @param state State of the Web Mercator map to measure.
 * @param modifier Applied to the scale bar.
 * @param maxWidth Upper bound on the bar width in density-independent pixels.
 * @param label Formats a distance supplied in meters.
 */
@Composable
fun MapScaleBar(
    state: TileMapState<GeoPoint>, modifier: Modifier = Modifier, maxWidth: Dp = 100.dp,
    label: (Double) -> String = LocalMapStrings.current::distance
) {
    require(maxWidth.value > 0 && maxWidth.value.isFinite())
    val g = state.geometry ?: return
    if (state.currentSpace !is WebMercatorSpace) return
    val metersPerPixel = 40_075_016.6856 * cos(state.center.latitude * PI / 180) / g.sx
    val px = with(LocalDensity.current) { maxWidth.toPx().toDouble() }.coerceAtMost(g.frame.x.available.toDouble())
    val span = metersPerPixel * px
    if (span <= 0) return
    val decade = 10.0.pow(floor(log10(span)))
    val meters = decade * when { span >= 5*decade -> 5; span >= 2*decade -> 2; else -> 1 }
    val width = with(LocalDensity.current) { (meters / metersPerPixel).toFloat().toDp() }
    Column(modifier.background(Color.White).padding(5.dp)) {
        BasicText(label(meters),style = TextStyle(fontSize = 12.sp,color = Color.Black))
        Box(Modifier.width(width).height(2.dp).background(Color.Black))
    }
}
