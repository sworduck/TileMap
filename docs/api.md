# Kotlin API reference

[Examples by task](examples.md) · [Android setup](../README.md#android-quick-start)

## Read the reference

Extract the complete Dokka ZIP and open `index.html` in a browser. Keep the JavaScript, styles and relative directories together. The generated site contains the public Kotlin declarations for the six modules. Search by function name, such as `OsmMap` or `rememberRoads`. To inspect a callback, open its function and find the parameter, for example `onViewportIdle` on `TileMap`.

| Package | Start with | Artifact |
| --- | --- | --- |
| `dev.tilemap` | `TileMap`, `rememberTileMapState`, `MapScope` | `tilemap` |
| `dev.tilemap` | `OsmMap`, `rememberUrlTileSource` | `tilemap-ktor` |
| `dev.tilemap` | `rememberMbTiles` | `tilemap-mbtiles`, Android only |
| `dev.tilemap.roads` | `rememberRoads`, `roads` | `tilemap-roads` |
| `dev.tilemap.editor` | `LineEditorMap`, `rememberLineEditor` | `tilemap-editor` |
| `dev.tilemap.location` | `rememberAndroidLocation` | `tilemap-location`, Android only |
| `dev.tilemap.spi` | Rendering extension points | `tilemap` |

Packages are shared across artifacts. Finding a declaration in the reference does not add its dependency to your project. Experimental declarations still require the opt-in shown in their KDoc. Deprecated compatibility overloads and the internal renderer are omitted from this site.

## Generate HTML from the checkout

First [build the local artifacts](../README.md#build-from-source). Set `JAVA_HOME` to JDK 21 and `ANDROID_HOME` to the Android SDK with platform 36 installed. From the repository root run the command below.

~~~sh
python -B tools/dokka/generate.py --repo android-only/repository
~~~

Open `build/dokka/html/index.html`. The output folder is regenerated on each run. The [Dokka CLI](https://kotlinlang.org/docs/dokka-cli.html) and plugins are downloaded from Maven Central with [pinned checksums](../tools/dokka/dependencies.json). After the dependencies have been cached, append `--offline` to reuse them.

The generator reads the shared Kotlin sources and the two Android adapters, and resolves types against an isolated Android consumer. It checks for an entry point from each artifact and fails on Dokka warnings. Consumer projects need no Dokka plugin. The [source signature inventory](../tools/api/source-api.tsv) is a separate compatibility check.
