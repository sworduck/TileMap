"""Check generated Android, KMP and legacy consumer fixtures in CI."""
from pathlib import Path
import argparse
import re
import sqlite3
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]


def check_android_tools(project, pins):
    # Each build must also work when opened on its own, without the root build logic.
    script = (project / "build.gradle.kts").read_text(encoding="utf8")
    reference = (root / "build.gradle.kts").read_text(encoding="utf8")
    agp8 = 'id("com.android.application") version "8.' in script
    for module in ("commons-compress", "commons-lang3", "commons-io"):
        # IO is also resolved directly by the emulator controller, without Compress.
        group = "commons-io" if module == "commons-io" else "org.apache.commons"
        rule = rf'requested\.name == "{module}"\s*&&\s*requested\.version .*?->\s*useVersion\("([^"]+)"\)'
        versions = re.findall(rule, reference)
        assert len(versions) == 1, (root, module, versions)
        assert re.findall(rule, script) == versions, (project, module)
        version = versions[0]
        coordinate = f"{group}:{module}:{version}"
        if group == "org.apache.commons":
            assert f'classpath("{coordinate}")' in script, (project, coordinate)
            if agp8:
                assert f'add("{coordinate}")' in script, (project, "lint-gradle", coordinate)
        component = pins.find(f'.//{{*}}component[@group="{group}"][@name="{module}"][@version="{version}"]')
        assert component is not None, (project, coordinate)
        for ext in ("jar", "pom"):
            name = f"{module}-{version}.{ext}"
            assert component.find(f'{{*}}artifact[@name="{name}"]/{{*}}sha256') is not None, (project, name)


def check_studio_projects():
    examples = root / "examples"
    for project in (root, root / "android-only", root / "tesmcomposemap", examples, examples / "kmp"):
        check_android_tools(project, ET.parse(project / "gradle/verification-metadata.xml"))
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
    # Keep the runnable Android app list in sync with the standalone project.
    settings = (examples / "settings.gradle.kts").read_text(encoding="utf8")
    guide = (examples / "README.md").read_text(encoding="utf8")
    apps = set(re.findall(r'":([a-z][a-z0-9-]*)"', settings))
    documented = set(re.findall(r"^\| \[([a-z][a-z0-9-]*)\]\(", guide, re.MULTILINE))
    assert apps and apps == documented, f"Android example index differs: {apps ^ documented}"
    # Test the screens people copy, including their accessibility and marker defaults.
    for app, fixture in (("markers", "MapScreen.kt"), ("roads", "RoadScreen.kt")):
        screen = examples / app / "src/main/kotlin/example/MapScreen.kt"
        consumer = root / "consumer-tests" / fixture
        assert screen.read_text(encoding="utf8") == consumer.read_text(encoding="utf8"), app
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
    group, version = ("dev.tilemap", "0.1.0-SNAPSHOT") if repo else ("io.github.sworduck", "0.2.0")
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
        check_android_tools(dest, pins)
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
