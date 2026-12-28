# Contributing to TileMap

Use JDK 21 and the SDK packages listed in [CI](.github/workflows/verify.yml). Follow the [local build steps](README.md#build-from-source) before opening a standalone sample. For app compatibility see [Android and R8](docs/compatibility.md).

- Keep ordinary Android projects working without a multiplatform plugin. Put optional features in their own modules. Keep application permissions, storage and network decisions under the caller's control.
- Include a small regression test. For rendering issues, describe viewport and tile sizes, zoom, actions, expected output and actual output. Use synthetic data and local fixtures.
- Run the following commands from the repository root after publishing all six modules into `android-only/repository`.

~~~powershell
.\gradlew.bat stage10
python -B tools/check_licenses.py android-only/repository
python -B tools/api/test_api.py
python -B tools/api/verify.py --repo android-only/repository
python -B consumer-tests/contracts/verify_consumers.py build/consumer-check --repo android-only/repository
~~~

Review Kotlin default arguments, named parameters and binary compatibility before changing a public signature. Update the [Kotlin source baseline](tools/api/source-api.tsv) with `python -B tools/api/verify.py --update` only after reviewing the diff. Android and Desktop ABI checks have separate baselines. Include English KDoc for new public declarations and parameters.

## Documentation and examples

Keep the English quick start and Russian guide in sync. Kotlin snippets marked with a filename in the English README are checked against the compiled examples in the Russian guide. Use the [showcase](examples/showcase/README.md) for a runnable six-module example. Run these checks after publishing locally. Choose a fresh directory for the app.

~~~powershell
python -B tools/check_docs.py
python -B tools/dokka/generate.py --repo android-only/repository
python -B examples/showcase/prepare.py build/showcase-check --repo android-only/repository
.\build\showcase-check\gradlew.bat -p build/showcase-check :app:assembleDebug :app:assembleRelease :app:checkShowcase --dependency-verification strict
~~~

## Pull requests

Explain the user scenario, observable change, affected platforms and checks run. Include before and after measurements for rendering changes under the same conditions. Mention new permissions, dependency changes and migration steps. Update the [unreleased changelog](CHANGELOG.md) for user-facing changes. Report security issues [privately](SECURITY.md).

Original TileMap contributions use the [MIT License](LICENSE). Preserve the [notices](NOTICE) and [Apache-2.0 terms](LICENSES/Apache-2.0.txt) of embedded components. Do not include credentials, private URLs, user coordinates, private recordings or third-party tiles in reports or patches.
