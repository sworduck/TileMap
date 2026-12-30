# Switch tile sources in Compose

[Watch the Android recording (MP4, 11.5 s)](https://raw.githubusercontent.com/sworduck/TileMap/main/docs/media/tile-sources.mp4) · [MP4 in this checkout](../../docs/media/tile-sources.mp4)

<p align="center"><img src="../../docs/media/tile-sources.gif" width="300" alt="The same view of Chamonix in OpenStreetMap, satellite imagery and shaded terrain, with a switch for place names"></p>

Open [examples/](../) in Android Studio, select **tile-sources** and press **Run**. The app uses the published `tilemap-ktor` dependency. No API key, KMP plugin or location permission is required for this demo. The screen starts over Chamonix and needs internet access.

On narrow screens with large text, the source selector and height scale wrap by whole items. Scroll the status area to see additional layers. Tap the attribution below it to open provider links. The recording shows the earlier compact layout.

1. Pan or zoom, then switch between **Карта** (OpenStreetMap), **Спутник** (Esri World Imagery) and **Рельеф** (colorized Terrarium elevation). Compare the center coordinates and zoom above the status panel. Tap **Сброс** to return to Chamonix.
2. Turn **Подписи Esri** on to add a separate raster overlay of place names and boundaries. It is particularly useful on imagery. The panel reports the number of loaded and visible tiles separately for each layer.
3. For a temporary failure or an invalid image, **Повторить** retries only those visible tiles in the affected layer. If the server is rate limiting requests, wait before retrying. For missing coverage, switch the base or tap **Сброс**. For missing labels, turn off **Подписи Esri** or change the zoom.

[MainActivity.kt](src/main/kotlin/dev/tilemap/sources/MainActivity.kt) keeps one camera outside the source switch. [Sources.kt](src/main/kotlin/dev/tilemap/sources/Sources.kt) shows the XYZ and ArcGIS row/column conventions, separate cache namespaces and a shared zoom range through level 15. [Relief.kt](src/main/kotlin/dev/tilemap/sources/Relief.kt) decodes heights and applies a color ramp and approximate hill shading off the UI thread. The preview is accelerated and the GIF shows selected frames.

## Map credits

The screenshots and video show third-party data. The repository license covers the example code. Check each provider's terms before using its service in your app.

- [© OpenStreetMap contributors](https://www.openstreetmap.org/copyright). Use the [standard tile server](https://operations.osmfoundation.org/policies/tiles/) interactively and preserve caching, attribution and app identification.
- Powered by Esri. [World Imagery](https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer) from Esri, Vantor, Earthstar Geographics and the GIS User Community. [World Boundaries and Places](https://services.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer) from Esri, HERE, Garmin, © OpenStreetMap contributors and the GIS User Community.
- [Mapzen terrain tiles on AWS](https://registry.opendata.aws/terrain-tiles/). European terrain includes Copernicus data and information funded by the European Union, EU-DEM layers. See [source credits](https://github.com/tilezen/joerd/blob/master/docs/attribution.md) and the [Terrarium format](https://github.com/tilezen/joerd/blob/master/docs/formats.md#terrarium).
