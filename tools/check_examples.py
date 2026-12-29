"""Check generated Android, KMP and legacy consumer fixtures in CI."""
from pathlib import Path
import argparse
import sqlite3
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]


def check_studio_projects():
    examples = root / "examples"
    for project in (examples, examples / "kmp"):
        settings = (project / "settings.gradle.kts").read_text(encoding="utf8")
        assert "mavenCentral()" in settings and "includeBuild" not in settings and "mavenLocal()" not in settings
        for name in ("gradlew", "gradlew.bat", "gradle/wrapper/gradle-wrapper.jar"):
            assert (project / name).is_file(), project / name
        for script in [project / "build.gradle.kts", *project.glob("*/build.gradle.kts")]:
            if script.parent == examples / "kmp" and project == examples:
                continue
            code = script.read_text(encoding="utf8")
            assert all(term not in code for term in ("python", "SNAPSHOT", "dev.tilemap:", "../")), script
            if project == examples:
                assert 'id("org.jetbrains.kotlin.multiplatform")' not in code, script
            if script.parent != project:
                assert f'":{script.parent.name}"' in settings, script
    # The standalone local bundle and KMP consumer exercise the Android Studio road screen.
    assert (examples / "roads/src/main/kotlin/example/MapScreen.kt").read_text(encoding="utf8") == (
        root / "consumer-tests/RoadScreen.kt"
    ).read_text(encoding="utf8"), "Road sample and consumer fixture differ"
    # These files are part of the checkout, so a standalone copy can run offline.
    for folder in ("city", "floor", "floor2"):
        demo = examples / ("maps" if folder == "city" else "plans") / folder
        for file in (root / "sample/fixtures" / folder).rglob("*.png"):
            target = demo / file.relative_to(root / "sample/fixtures" / folder)
            assert target.read_bytes() == file.read_bytes(), target
    archive = examples / "archive/plan.mbtiles"
    db = sqlite3.connect(archive.as_uri() + "?mode=ro&immutable=1", uri=True)
    try:
        assert db.execute("PRAGMA integrity_check").fetchone() == ("ok",)
        rows = db.execute("SELECT zoom_level, tile_column, tile_row, tile_data FROM tiles")
        tiles = {(z, x, (1 << z) - 1 - y): data for z, x, y, data in rows}
        assert len(tiles) == 85
        for z in range(4):
            for x in range(1 << z):
                for y in range(1 << z):
                    assert tiles[z, x, y] == (examples / f"maps/city/{z}/{x}/{y}.png").read_bytes()
    finally:
        db.close()
    print("Checked Android Studio project boundaries, bundled maps and 85 MBTiles rows")


def generate(base, repo=None):
    cases = [("showcase", "tools/ci/examples/showcase", [])]
    for kind in ("android", "kmp"):
        for name in ("geometry-editor", "user-location", "place-picker"):
            cases.append((name + "-" + kind, "tools/ci/examples/" + name, [kind]))
        cases.append(("simple-" + kind, "tools/ci/examples/geometry-editor", [kind, "--variant", "simple", "--polygon"]))
        for name in ("mbtiles", "drag", "contracts"):
            cases.append((name + "-" + kind, "consumer-tests/" + name, [kind]))
        cases.append(("roads-" + kind, "consumer-tests", [kind, "--agp8", "--roads", "--local"]))
        cases.append(("network-" + kind, "consumer-tests", [kind, "--agp8"]))
    cases.append(("legacy", "tools/ci/examples/user-location", ["legacy"]))
    group, version = ("dev.tilemap", "0.1.0-SNAPSHOT") if repo else ("io.github.sworduck", "0.1.0")
    for name, path, args in cases:
        dest = base / name
        command = [sys.executable, "-B", root / path / "prepare.py", *args, dest]
        if repo:
            command.extend(["--repo", repo])
        subprocess.run(command, check=True, stdout=subprocess.DEVNULL)
        settings = (dest / "settings.gradle.kts").read_text(encoding="utf8")
        scripts = "\n".join(p.read_text(encoding="utf8") for p in dest.rglob("build.gradle.kts"))
        assert (dest / "repository").is_dir() == bool(repo), name
        assert ("exclusiveContent" in settings) == bool(repo) and "mavenCentral()" in settings, name
        assert "mavenLocal()" not in settings and "includeBuild" not in settings, name
        assert all(key not in scripts for key in ("@group", "@map", "@editor", "@network")), name
        if not repo:
            assert "dev.tilemap:" not in scripts and "SNAPSHOT" not in scripts, name
        assert group + ":tilemap" in scripts and ":" + version + '"' in scripts, name
        if repo:
            assert 'includeGroup("' + group + '")' in settings and "uri(\"repository\")" in settings, name
        kmp = name.endswith("-kmp") or name == "legacy"
        assert ('id("org.jetbrains.kotlin.multiplatform")' in scripts) == kmp, name
        pins = ET.parse(dest / "gradle/verification-metadata.xml")
        assert pins.findtext(".//{*}verify-metadata") == "true"
        assert pins.find(f'.//{{*}}component[@group="{group}"][@version="{version}"]') is not None
    print(f"Checked {len(cases)} generated projects for {group}:{version}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path)
    parser.add_argument("--output", type=Path, help="Keep the projects in this new directory for Gradle tests")
    args = parser.parse_args()
    check_studio_projects()
    if args.output:
        args.output.mkdir(parents=True)
        generate(args.output.resolve(), args.repo)
    else:
        with tempfile.TemporaryDirectory() as temp:
            generate(Path(temp), args.repo)
