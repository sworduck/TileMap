# Kotlin API reference

[Examples by task](examples.md) · [Android setup](../README.md#android-quick-start)

## Read the reference

**[Download the TileMap 0.2.0 API reference (ZIP, 2.7 MiB)](https://github.com/sworduck/TileMap/releases/download/v0.2.0/TileMap-0.2.0-api.zip)** · [GitHub release](https://github.com/sworduck/TileMap/releases/tag/v0.2.0)

[Previous reference for 0.1.1](https://github.com/sworduck/TileMap/releases/download/v0.1.1/TileMap-0.1.1-api.zip) · [0.1.0](https://github.com/sworduck/TileMap/releases/download/v0.1.0/TileMap-0.1.0-api.zip)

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

## Versioned web reference

The [static site builder](../tools/dokka/site.py) prepares a local preview without changing release archives. Its landing page links to versioned entry points, example apps and the official offline ZIPs. The optional development section is separate from released APIs. The Pages deployment is pending.

For maintainers, put the three unmodified release ZIPs linked above in a local folder and pass that folder as the first argument. The builder verifies their SHA-256 digests. Use a new directory for each build.

~~~sh
python -B tools/dokka/site.py path/to/archives build/api-site
python -B tools/dokka/site.py path/to/archives build/api-preview --preview build/dokka/html
~~~

Open index.html at the site root, or serve the directory under a subpath. Versioned paths include api/0.2.0/-tile-map/dev.tilemap/-tile-map.html and api/0.1.0/index.html. Use api/next/ for local development only. For the eventual public deployment use the first build with release versions only.

The builder checks local files, search entries and anchors. It redirects missing links to the two inherited listIterator overloads in RoadItems to the actual group anchor and keeps the original archives unchanged.

## Regenerate the reference for development

For changes since the release, first [build the local artifacts](../CONTRIBUTING.md#local-maven-build-for-ci-checks). Set `JAVA_HOME` to JDK 21 and `ANDROID_HOME` to the Android SDK with platform 36 installed. From the repository root run the command below.

~~~sh
python -B tools/dokka/generate.py --repo android-only/repository
~~~

Open `build/dokka/html/index.html`. The output folder is regenerated on each run. The [Dokka CLI](https://kotlinlang.org/docs/dokka-cli.html) and plugins are downloaded from Maven Central with [pinned checksums](../tools/dokka/dependencies.json). After the dependencies have been cached, append `--offline` to reuse them.

The generator reads the shared Kotlin sources and the two Android adapters, and resolves types against an isolated Android consumer. It checks for an entry point from each artifact and fails on Dokka warnings. Consumer projects need no Dokka plugin. The [source signature inventory](../tools/api/source-api.tsv) is a separate compatibility check.

For a release, [prepare a versioned candidate](../tools/release/README.md) from the source commit and run the generator inside that candidate. The regular CI build uses the development label. Run these commands in the candidate directory after generation. The [offline packager](../tools/dokka/pack_offline.py) checks the release version, embeds the menu, icons and search data, and writes the archive under `build/distributions/`.

~~~sh
python -B -c "import shutil; shutil.make_archive('build/TileMap-Dokka', 'zip', 'build/dokka/html')"
python -B tools/dokka/pack_offline.py build/TileMap-Dokka.zip --version 0.2.0
~~~
