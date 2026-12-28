package dev.tilemap

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.*
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Visual defaults for tiles and overlays. Set shared defaults with [TileMapTheme] or pass
 * a style to one map. Individual lines can override color and width. The content slots of
 * [MapScope.marker] and [clusteredMarkers] accept custom composable icons.
 *
 * @property background Color behind the map and uncovered tiles.
 * @property markerColor Default fill color of the built-in pin.
 * @property lineColor Default stroke color for polylines.
 * @property lineWidth Positive default stroke width in density-independent pixels.
 * @property fadeInMillis Duration of the tile fade in milliseconds. Set to zero to skip fading.
 * @property filterTiles Enables bitmap filtering when scaling tile images.
 */
data class TileMapStyle(
    val background: Color = Color.Transparent,
    val markerColor: Color = Color(0xFF2763E8),
    val lineColor: Color = Color(0xFF2763E8),
    val lineWidth: Dp = 4.dp,
    val fadeInMillis: Int = 250,
    val filterTiles: Boolean = true
) {
    init {
        require(fadeInMillis >= 0) { "fadeInMillis must be non-negative" }
        require(lineWidth.value.isFinite() && lineWidth.value > 0) { "lineWidth must be finite and positive" }
    }
}

internal val LocalMapStyle = compositionLocalOf { TileMapStyle() }

internal val LocalMapBehavior = compositionLocalOf { TileMapBehavior() }
internal val LocalMarker = compositionLocalOf<(@Composable () -> Unit)?> { null }

/**
 * Shared defaults for map screens. A value passed directly to a map takes precedence.
 * Use [TileMapDefaults.settings] and copy to override one field in a nested theme.
 *
 * @property loading Queue priority and concurrency for newly configured maps.
 * @property contentPadding Insets for the camera and controls. Tiles still fill the container.
 * @property placeholders Optional loading, missing and failed tile drawings. Pass null to turn them off.
 * @property gestureMode Interaction with scrolling parents. A themed TapToActivate serves as
 *     a template. Equal label and initial activity preserve activation across recompositions.
 *     Supply it directly to a map to control its live activation state.
 */
data class TileMapSettings(
    val loading: TileLoading = TileLoading(),
    val contentPadding: PaddingValues = PaddingValues(0.dp),
    val placeholders: TilePlaceholders? = null,
    val gestureMode: TileGestureMode = TileGestureMode.Standard
)

private val LocalMapSettings = compositionLocalOf { TileMapSettings() }

/** Current style and behavior inherited from [TileMapTheme], with built-in fallbacks. */
object TileMapDefaults {
    /** Loading, padding, placeholder and gesture defaults for the current subtree. */
    @get:Composable val settings: TileMapSettings get() = LocalMapSettings.current
    /** Each map receives its own activation state, even inside a shared theme. */
    @get:Composable val gestureMode: TileGestureMode
        get() {
            val mode = settings.gestureMode
            return if (mode is TileGestureMode.TapToActivate) {
                // Inline theme declarations often recreate the template on unrelated recompositions.
                val initiallyActive = mode.active
                remember(initiallyActive, mode.label) { TileGestureMode.TapToActivate(initiallyActive, mode.label) }
            } else mode
        }
    /** Appearance inherited from the nearest map theme. */
    @get:Composable val style: TileMapStyle get() = LocalMapStyle.current
    /** Interaction and camera limits inherited from the nearest map theme. */
    @get:Composable val behavior: TileMapBehavior get() = LocalMapBehavior.current
}

/**
 * Scope defaults to this subtree. A null marker inherits the nearest renderer.
 * Use marker = { DefaultMapMarker() } to restore the built-in pin inside a custom theme.
 *
 * @param style Default tile, line and marker appearance for descendants.
 * @param behavior Default gesture and camera behavior for descendants.
 * @param marker Optional replacement for the built-in marker renderer.
 * @param content Composables that inherit these defaults.
 */
@Composable
fun TileMapTheme(
    style: TileMapStyle = TileMapDefaults.style,
    behavior: TileMapBehavior = TileMapDefaults.behavior,
    marker: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(
        LocalMapStyle provides style,
        LocalMapBehavior provides behavior,
        LocalMarker provides (marker ?: LocalMarker.current),
        content = content
    )
}

/**
 * Configure a group of maps and their built-in controls without changing their call sites.
 * A nested theme can reuse [TileMapDefaults.settings] and override individual values.
 *
 * @param settings Shared scheduling, inset, placeholder and gesture defaults.
 * @param style Default appearance, inherited when omitted.
 * @param behavior Camera and gesture preferences, inherited when omitted.
 * @param strings Built-in control and object labels. Explicit labels take precedence.
 * @param marker Optional replacement marker. Null inherits the nearest renderer.
 * @param content Screens sharing these defaults.
 */
@Composable
fun TileMapTheme(
    settings: TileMapSettings,
    style: TileMapStyle = TileMapDefaults.style,
    behavior: TileMapBehavior = TileMapDefaults.behavior,
    strings: MapStrings = LocalMapStrings.current,
    marker: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalMapSettings provides settings, LocalMapStrings provides strings) {
        TileMapTheme(style, behavior, marker, content)
    }
}
