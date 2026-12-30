# Contributing to TileMap

Use JDK 21 and the SDK packages listed in [CI](.github/workflows/verify.yml). Follow the [local build steps](README.md#build-from-source) before opening a standalone sample. For app compatibility see [Android and R8](docs/compatibility.md).

- Keep ordinary Android projects working without a multiplatform plugin. Put optional features in their own modules. Keep application permissions, storage and network decisions under the caller's control.
- Include a small regression test. For rendering issues, describe viewport and tile sizes, zoom, actions, expected output and actual output. Use synthetic data and local fixtures.
- Run the following commands from the repository root after publishing all six modules into `android-only/repository`.

~~~powershell
.\gradlew.bat stage10
python -B tools/check_licenses.py android-only/repository
python -B tools/check_kotlin_compatibility.py
python -B tools/api/test_api.py
python -B tools/api/verify.py --repo android-only/repository
python -B consumer-tests/contracts/verify_consumers.py build/consumer-check --repo android-only/repository
~~~

The library compiler, Kotlin language level and published standard library have separate version constraints. Keep the 2.3 language level in each library module. When changing the compiler or standard library, test the local Maven artifacts with Kotlin and Compose plugins 2.3.21 in both a plain Android app and KMP on Gradle 8.14.9, AGP 8.13.2 and compile SDK 36. Check Debug, minified Release and Desktop. The metadata check above supplements these builds. It cannot detect all transitive upgrades.

Review Kotlin default arguments, named parameters and binary compatibility before changing a public signature. Update the [Kotlin source baseline](tools/api/source-api.tsv) with `python -B tools/api/verify.py --update` only after reviewing the diff. Android and Desktop ABI checks have separate baselines. Include English KDoc for new public declarations and parameters.

Before 1.0.0, reviewed breaking changes are allowed. Starting with 1.0.0, preserve stable source, binary, behavioral and persisted-data compatibility on every subsequent release. Keep old entry points as delegating bridges and test old clients, including plain Android. Record a release baseline at 1.0.0. Do not replace it with the working snapshot. See the [compatibility policy](docs/compatibility.md).

## Documentation and examples

Open [examples/](examples/) directly in Android Studio for Android or [examples/kmp/](examples/kmp/) for the shared screen. Both use the published library. Keep the English and Russian entry points in sync. The CI fixtures under `tools/ci/examples/` also test local publications and additional consumer configurations.

~~~powershell
.\examples\gradlew.bat -p examples assembleDebug :showcase:checkShowcase
.\examples\kmp\gradlew.bat -p examples/kmp :app:assembleDebug :shared:compileKotlinDesktop
python -B tools/check_docs.py
python -B tools/check_examples.py
~~~

## Local Maven build for CI checks

From the repository root in PowerShell, build and pin the local modules before running the local checks. Only the consumer fixtures need this repository. The Android Studio projects under `examples/` always use Maven Central.

~~~powershell
.\gradlew.bat "-Dmaven.repo.local=$pwd/android-only/repository" :tilemap:publishToMavenLocal :tilemap-ktor:publishToMavenLocal :tilemap-roads:publishToMavenLocal :tilemap-editor:publishToMavenLocal :tilemap-mbtiles:publishToMavenLocal :tilemap-location:publishToMavenLocal
python -B tools/pin_local.py
python -B tools/check_examples.py --repo android-only/repository
python -B tools/dokka/generate.py --repo android-only/repository
~~~

Use `-PtilemapLocal` to exercise the local library in `android-only`, `tesmcomposemap` or `desktop-only`. See the [CI workflow](.github/workflows/verify.yml) for the editor and release matrices.

## Pull requests

Explain the user scenario, observable change, affected platforms and checks run. Include before and after measurements for rendering changes under the same conditions. Mention new permissions, dependency changes and migration steps. Update the [unreleased changelog](CHANGELOG.md) for user-facing changes. Report security issues [privately](SECURITY.md).

Original TileMap contributions use the [MIT License](LICENSE). Preserve the [notices](NOTICE) and [Apache-2.0 terms](LICENSES/Apache-2.0.txt) of embedded components. Do not include credentials, private URLs, user coordinates, private recordings or third-party tiles in reports or patches.
