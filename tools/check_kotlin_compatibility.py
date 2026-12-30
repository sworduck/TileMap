"""Check the Kotlin contract on the Maven artifacts Android Studio will consume."""
import argparse
import io
import json
from pathlib import Path
import struct
import xml.etree.ElementTree as ET
from zipfile import ZipFile


def check_version(artifact, origin, version):
    if not version or not version.startswith("2.3."):
        raise ValueError(f"{artifact} requires {origin} {version}, expected Kotlin 2.3.x")


def check_binary(artifact, path):
    data = path.read_bytes()
    if path.suffix == ".aar":
        with ZipFile(io.BytesIO(data)) as aar:
            data = aar.read("classes.jar")
    with ZipFile(io.BytesIO(data)) as jar:
        modules = [name for name in jar.namelist() if name.endswith(".kotlin_module")]
        if not modules:
            raise ValueError(f"{artifact} has no Kotlin module metadata")
        for name in modules:
            size, major, minor, patch = struct.unpack_from(">4I", jar.read(name))
            if size != 3:
                raise ValueError(f"Unknown Kotlin metadata header in {name}")
            check_version(artifact, name, f"{major}.{minor}.{patch}")


def check(repo, artifact, binary):
    version = "0.1.0-SNAPSHOT"
    base = repo / "dev/tilemap" / artifact / version / f"{artifact}-{version}"
    pom = ET.parse(f"{base}.pom")
    deps = pom.findall("./{*}dependencies/{*}dependency")
    stdlib = [dep.findtext("{*}version") for dep in deps
              if dep.findtext("{*}groupId") == "org.jetbrains.kotlin"
              and dep.findtext("{*}artifactId") == "kotlin-stdlib"]
    if len(stdlib) != 1:
        raise ValueError(f"Expected one kotlin-stdlib dependency in {artifact}.pom")
    check_version(artifact, "POM stdlib", stdlib[0])
    metadata = json.loads(Path(f"{base}.module").read_text(encoding="utf-8"))
    versions = [dep.get("version", {}).get("requires") for variant in metadata["variants"]
                for dep in variant.get("dependencies", [])
                if dep["group"] == "org.jetbrains.kotlin" and dep["module"] == "kotlin-stdlib"]
    if set(versions) != set(stdlib):
        raise ValueError(f"{artifact} stdlib differs between Gradle and POM: {versions} vs {stdlib}")
    with ZipFile(f"{base}-sources.jar") as sources:
        if not any(name.endswith(".kt") for name in sources.namelist()):
            raise ValueError(f"Missing Kotlin sources for {artifact}")
    if binary:
        check_binary(artifact, Path(f"{base}.{binary}"))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, default=Path("android-only/repository"))
    repo = parser.parse_args().repo
    for name in ("tilemap", "tilemap-ktor", "tilemap-roads", "tilemap-editor"):
        check(repo, name, None)
        check(repo, name + "-android", "aar")
        check(repo, name + "-desktop", "jar")
    for name in ("tilemap-mbtiles", "tilemap-location"):
        check(repo, name, "aar")
    print("Checked Kotlin 2.3 metadata in 10 binaries and stdlib and sources in 14 publications")
