# Release rehearsal

The regular checkout keeps local development snapshots. A release workspace has a fixed version and a Maven group. Kotlin imports and the library's Android namespaces stay under `dev.tilemap`. The examples and Gradle filters in that workspace use the release group.

## Generate a candidate

Run from a clean checkout with JDK 21, Python 3.11+, the Android SDK used in [CI](../../.github/workflows/verify.yml) and GnuPG. Choose a fresh sibling directory. The project owner still needs to [confirm the namespace in Central](https://central.sonatype.org/register/namespace/). GitHub repository access alone does not confirm Maven publishing rights.

~~~powershell
python -B tools/release/prepare.py ../TileMap-RC --version 0.2.0 --group io.github.sworduck --github sworduck/TileMap
Set-Location ../TileMap-RC
.\gradlew.bat "-Dmaven.repo.local=$pwd/android-only/repository" :tilemap:publishToMavenLocal :tilemap-ktor:publishToMavenLocal :tilemap-roads:publishToMavenLocal :tilemap-editor:publishToMavenLocal :tilemap-mbtiles:publishToMavenLocal :tilemap-location:publishToMavenLocal
python -B tools/pin_local.py
python -B tools/api/verify.py --repo android-only/repository
python -B tools/dokka/generate.py --repo android-only/repository
python -B tools/release/bundle.py --repo android-only/repository --rehearse --output ../TileMap-TEST-ONLY.zip
~~~

Check the exit status of each command. On Windows with Git's bundled GnuPG, pass `--gpg "C:/Program Files/Git/usr/bin/gpg.exe"` if it is outside PATH. The rehearsal generates an isolated signing key and discards it. **Never upload a TEST-ONLY archive.** No release key, Central token or remote publication step is used by CI.

## Test the exact artifacts

Run the [standalone example](../../examples/showcase/README.md) and the Android, Android-in-KMP and Desktop consumers in the generated workspace. Start with empty project directories and an empty Gradle user home to exercise dependency verification. Leave the app on Gradle 8.14.9, AGP 8.13.2 and compileSdk 36. Check release shrinking, source attachments, unrelated transitive dependencies and layer behavior on a device. Recheck the [security policy](../../SECURITY.md), licenses and vulnerability reports.

~~~powershell
python -B consumer-tests/contracts/verify_consumers.py build/consumers --repo android-only/repository --release
.\gradlew.bat -p desktop-only smoke --dependency-verification strict
~~~

## Verify the agent skill

Run `python -B tools/skill/verify.py` to compare the portable index with the API snapshot and test lookups. When updating it, review the API changes, refresh `skills/tilemap/references/api.tsv` from `tools/api/source-api.tsv`, and update the candidate coordinates and examples together.

To build the skill examples with a trusted candidate, run this from the development checkout. Point `--repo` at the unpacked bundle directory containing the Maven group hierarchy. Use a new output path. Add `--offline` for a primed Gradle cache.

~~~powershell
python -B tools/skill/verify.py --candidate ../TileMap-RC --repo ../unpacked --output ../skill-consumers
~~~

The check builds Android Debug and minified Release consumers with and without a shared KMP module, then compiles shared code for Desktop. It does not run the app or request map tiles.

## Publisher handoff

Before real signing, verify the project URL and owner, final tag, POMs, source archives, license notices and [Central requirements](https://central.sonatype.org/publish/requirements/). Confirm the signing key and [distribute its public part](https://central.sonatype.org/publish/requirements/gpg/) using the publisher account. Keep secret key material outside the checkout. Only use a trusted release workspace. The examples use the public fingerprint of the exact signing key or subkey. Let the configured GPG agent handle the passphrase.

~~~powershell
python -B tools/release/bundle.py --repo android-only/repository --fingerprint $env:TILEMAP_SIGNING_FINGERPRINT --output ../TileMap-0.2.0.zip
~~~

The bundle contains 14 publications across six modules. The script checks local metadata references and Gradle file digests, adds the full Dokka reference to each documentation JAR and verifies each signature and sidecar. It does not contact Central. After owner approval, use the [Portal validation workflow](https://central.sonatype.org/publish/publish-portal-api/) with `USER_MANAGED`. Inspect validation results before approving publication. Keep the repository private until a separate public release decision. After publication verify a clean install from `mavenCentral()` without any local repository and update both quick starts.
