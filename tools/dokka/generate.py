"""Build the six-module public Kotlin API as one offline Dokka HTML site."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import urllib.request

here = Path(__file__).resolve().parent
root = here.parents[1]
build = root / "build/dokka"
modules = ["tilemap", "tilemap-ktor", "tilemap-editor", "tilemap-roads", "tilemap-mbtiles", "tilemap-location"]


def dependency(info, offline):
    name, version = info["name"], info["version"]
    filename = f"{name}-{version}.jar"
    target = build / "deps" / filename
    target.parent.mkdir(exist_ok=True, parents=True)
    def valid(file):
        return hashlib.sha256(file.read_bytes()).hexdigest() == info["sha256"]
    if not target.exists() and not offline:
        url = "/".join(["https://repo.maven.apache.org/maven2", info["group"].replace(".", "/"),
                       name, version, filename])
        with tempfile.TemporaryDirectory(dir=build) as temp:
            tmp = Path(temp) / filename
            with urllib.request.urlopen(url, timeout=180) as source, tmp.open("wb") as output:
                shutil.copyfileobj(source, output)
            if not valid(tmp):
                raise SystemExit(f"Unexpected SHA-256 for {filename}")
            tmp.replace(target)
    if not target.is_file() or not valid(target):
        raise SystemExit(f"Missing or invalid {filename} in {target.parent}")
    return str(target)


def classpath(repo, offline):
    # Derive a classpath from a standalone Android consumer so Dokka is never
    # applied to the host app, library variants or the Android plugin classpath.
    with tempfile.TemporaryDirectory(dir=build) as temp:
        app = Path(temp) / "consumer"
        subprocess.run([sys.executable, "-B", root / "consumer-tests/contracts/prepare.py", "android",
                        app, "--repo", repo, "--with-location"], check=True)
        wrapper = app / ("gradlew.bat" if os.name == "nt" else "gradlew")
        subprocess.run([wrapper, "-p", app, "-I", here / "classpath.gradle", "--dependency-verification",
                        "strict", "--no-configuration-cache", "--max-workers=2",
                        *(["--offline"] if offline else []), ":app:tileMapDocClasspath"], check=True)
        paths = (app / "classpath.txt").read_text(encoding="utf8").splitlines()
    if not paths or not all(Path(x).is_file() for x in paths):
        raise SystemExit("Incomplete Android API classpath")
    return paths


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, default=root / "android-only/repository")
    parser.add_argument("--offline", action="store_true", help="Use only verified, cached tool and Gradle dependencies")
    args = parser.parse_args()
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk or not (android := Path(sdk) / "platforms/android-36/android.jar").is_file():
        parser.error("Set ANDROID_HOME and install Android SDK platform 36")
    cli, *plugins = [dependency(d, args.offline) for d in json.loads((here / "dependencies.json").read_text())]
    jars = classpath(args.repo.resolve(), args.offline) + [str(android)]
    inputs = [root / m / "src" / ("main" if m in modules[-2:] else "commonMain") / "kotlin" for m in modules]
    out = build / "html"
    # Release preparation substitutes the exact version for the local snapshot token.
    version = "0.1.0-SNAPSHOT"
    settings = {
        "moduleName": "TileMap", "moduleVersion": "development" if version.endswith("-SNAPSHOT") else version, "outputDir": str(out),
        "pluginsClasspath": plugins, "offlineMode": True, "failOnWarning": True,
        "sourceSets": [{
            "includes": [str(here / "overview.md")],
            "sourceSetID": {"scopeId": "tilemap", "sourceSetName": "public"},
            "displayName": "Kotlin", "analysisPlatform": "jvm", "jdkVersion": 21,
            "sourceRoots": list(map(str, inputs)), "classpath": jars,
            "noJdkLink": True, "noStdlibLink": True, "skipDeprecated": True,
            "documentedVisibilities": ["PUBLIC"],
            "perPackageOptions": [{"matchingRegex": r"dev\.tilemap\.internal(\..*)?", "suppress": True, "documentedVisibilities": ["PUBLIC"], "skipDeprecated": True, "reportUndocumented": False}],
        }]
    }
    config = build / "dokka.json"
    config.write_text(json.dumps(settings, indent=2), encoding="utf8")
    if out.exists():
        if out.resolve() != out or out.is_symlink():
            raise SystemExit("Unexpected Dokka output directory")
        shutil.rmtree(out)
    java = Path(os.environ["JAVA_HOME"]) / "bin" / ("java.exe" if os.name == "nt" else "java")
    subprocess.run([java, "-Xmx1800m", "-Dfile.encoding=UTF-8", "-jar", cli, config], cwd=root, check=True)
    if not (out / "index.html").is_file():
        raise SystemExit("No Dokka entry point")
    pages = {p.name for p in out.rglob("*.html")}
    required = {"-tile-map.html", "-osm-map.html", "remember-mb-tiles.html",
                "remember-roads.html", "remember-android-location.html", "-line-editor-map.html"}
    index = (out / "index.html").read_text(encoding="utf8")
    if any(f'/{page}"' not in index for page in required):
        raise SystemExit("Dokka landing page must link all six modules")
    if required - pages or any(out.rglob("dev.tilemap.internal*")):
        raise SystemExit(f"Review public packages and missing pages {required - pages}")
    from check_links import check, repair
    print("Repaired grouped function links", repair(out))
    check(out)
    print("Dokka HTML", out)


if __name__ == "__main__":
    main()
