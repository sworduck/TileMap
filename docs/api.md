# Kotlin API reference

[Examples by task](examples.md) · [Android setup](../README.md#android-quick-start)

## Read the reference

**[Download the TileMap 0.1.1 API reference (ZIP, 2.7 MiB)](https://github.com/sworduck/TileMap/releases/download/v0.1.1/TileMap-0.1.1-api.zip)** · [GitHub release](https://github.com/sworduck/TileMap/releases/tag/v0.1.1)

[Previous reference for 0.1.0](https://github.com/sworduck/TileMap/releases/download/v0.1.0/TileMap-0.1.0-api.zip)

Extract the entire archive and open `index.html` in a browser. Keep the JavaScript, styles and relative directories together. Search and the side menu work offline. The archive covers all six modules and requires no build tools. Search by function name, such as `OsmMap` or `rememberRoads`. To inspect a callback, open its function and find the parameter, for example `onViewportIdle` on `TileMap`.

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

## Regenerate the reference for development

For changes since the release, first [build the local artifacts](../CONTRIBUTING.md#local-maven-build-for-ci-checks). Set `JAVA_HOME` to JDK 21 and `ANDROID_HOME` to the Android SDK with platform 36 installed. From the repository root run the command below.

~~~sh
python -B tools/dokka/generate.py --repo android-only/repository
~~~

Open `build/dokka/html/index.html`. The output folder is regenerated on each run. The [Dokka CLI](https://kotlinlang.org/docs/dokka-cli.html) and plugins are downloaded from Maven Central with [pinned checksums](../tools/dokka/dependencies.json). After the dependencies have been cached, append `--offline` to reuse them.

The generator reads the shared Kotlin sources and the two Android adapters, and resolves types against an isolated Android consumer. It checks for an entry point from each artifact and fails on Dokka warnings. Consumer projects need no Dokka plugin. The [source signature inventory](../tools/api/source-api.tsv) is a separate compatibility check.

For a release, use the `TileMap-Dokka` Actions artifact from the exact tag commit. The [offline packager](../tools/dokka/pack_offline.py) checks the version, embeds the menu, icons and search data, and writes a new ZIP under `build/distributions/`.

~~~sh
python -B tools/dokka/pack_offline.py TileMap-Dokka.zip --version 0.1.1
~~~
