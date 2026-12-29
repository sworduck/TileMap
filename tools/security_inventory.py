"""Export verified Maven binaries or resolved runtime classpaths as CycloneDX."""
import argparse
from pathlib import Path
from urllib.parse import quote
import json
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
BUILDS = ("gradle", "android-only/gradle", "desktop-only/gradle", "tesmcomposemap/gradle",
          "consumer-tests", "examples/gradle", "examples/kmp/gradle")


def packages(path):
    doc = ET.parse(path)
    if doc.findtext(".//{*}verify-metadata") != "true" or doc.find(".//{*}trusted-artifacts") is not None:
        raise ValueError(f"Check Gradle verification policy in {path}")
    coordinates = set()
    for module in doc.findall(".//{*}component"):
        binary = False
        for artifact in module.findall("{*}artifact"):
            checks = artifact.findall("{*}sha256")
            if len(checks) != 1 or len(checks[0]) or not re.fullmatch("[0-9a-f]{64}", checks[0].get("value", "")):
                raise ValueError(f"Expected a single verified SHA-256 for {artifact.attrib} in {path}")
            # Gradle can consult older POMs and metadata during version selection.
            binary |= not artifact.attrib["name"].endswith((".pom", ".module", ".xml"))
        if binary and module.get("group") != "dev.tilemap":
            coordinates.add(tuple(module.attrib[key] for key in ("group", "name", "version")))
    if not coordinates:
        raise ValueError(f"Empty checksum list in {path}")
    return coordinates


def verified_binaries():
    components = set()
    for folder in BUILDS:
        entries = packages(ROOT / folder / "verification-metadata.xml")
        print(f"{folder}: {len(entries)} modules")
        components.update(entries)
    return components


def runtime_components(graphs):
    components = set()
    for graph in graphs:
        resolved = set()
        for entry in graph.read_text(encoding="utf8").splitlines():
            group, name, version = entry.split(":")
            if not group or not name or not version:
                raise ValueError(f"Invalid coordinates in {graph}: {entry}")
            # Local modules and project nodes do not come from Maven Central.
            if group != "dev.tilemap" and version != "unspecified":
                resolved.add((group, name, version))
        if not resolved:
            raise ValueError(f"No external dependencies in {graph}")
        print(f"{graph}: {len(resolved)} modules")
        components.update(resolved)
    return components


def export():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--runtime", type=Path, nargs="+", metavar="GRAPH",
                        help="Use resolved runtime classpaths instead of all verified binaries")
    graphs = parser.parse_args().runtime
    components = runtime_components(graphs) if graphs else verified_binaries()
    result = {"bomFormat": "CycloneDX", "specVersion": "1.5", "version": 1, "components": [
        {"type": "library", "group": group, "name": name, "version": version,
         "purl": f"pkg:maven/{quote(group, safe='')}/{quote(name, safe='')}@{quote(version, safe='')}"}
        for group, name, version in sorted(components)
    ]}
    target = ROOT / "build/security" / ("runtime.cdx.json" if graphs else "dependencies.cdx.json")
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps(result, indent=2) + "\n", encoding="utf8")
    print(f"{len(components)} distinct modules in {target}")


if __name__ == "__main__":
    export()
