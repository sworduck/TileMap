# Roadmap

[Current features](CHANGELOG.md) · [Choose a module](docs/examples.md)

## Before the first public release

1. Confirm the public repository, publisher namespace, version and release metadata. Verify the signed artifacts and source archives in a staging repository.
2. Recheck the release candidate in a fresh Android app without KMP, a KMP Android app and a Desktop JVM app. Check the documentation against the final coordinates, refresh the dependency review and configure private vulnerability reporting.
3. Prepare the optional AI agent skill against the frozen API immediately before publication. Test its instructions in both Android project layouts.
4. Publish only after release approval. Verify that a clean project can install the public artifacts without the local repository.

## After feedback

- Gather reports from developers integrating the library, particularly the simple and advanced editor APIs.
- Evaluate an optional vector tile module for feature-level styling and picking. The current renderer accepts raster tiles and separately supplied geometry.

These items have no scheduled release date. [Contributions](CONTRIBUTING.md) should include a concrete use case and a way to check it.
