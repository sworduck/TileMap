# Roadmap

[Current features](CHANGELOG.md) · [Choose a module](docs/examples.md)

## Available now

[Version 0.1.0](https://github.com/sworduck/TileMap/releases/tag/v0.1.0) ships six modules on Maven Central. The [Android Studio projects](examples/README.md) in main use the published artifacts. The [API reference](docs/api.md) and [optional agent skill](skills/tilemap/SKILL.md) cover that version.

## Current priorities

- Improve the first map experience when the network fails or a provider has no coverage.
- Test small touch targets, keyboard navigation and large fonts on Android, including the default editor controls.
- Keep the Android-only, KMP Android and Desktop examples aligned with supported APIs.

## After feedback

- Gather reports from developers integrating the library, particularly the simple and advanced editor APIs.
- Evaluate an optional vector tile module for feature-level styling and picking. The current renderer accepts raster tiles and separately supplied geometry.

These items have no scheduled release date. [Contributions](CONTRIBUTING.md) should include a concrete use case and a way to check it.
