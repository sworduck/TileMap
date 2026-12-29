"""Read the same Kotlin examples for the Maven ZIP and the external consumer builds."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
ORDER = ("QuickStart.kt", "StatusMap.kt", "LayerStatus.kt", "PlacesMap.kt", "MovePinMap.kt", "PickLocationMap.kt", "StopsMap.kt",
         "ZoomMap.kt", "RouteMap.kt", "ThemedMap.kt", "LayersMap.kt", "CityTiles.kt", "CityMap.kt")
LOCAL = ("LayerStatus.kt", "MovePinMap.kt", "PickLocationMap.kt", "ZoomMap.kt", "CityTiles.kt", "CityMap.kt")


def examples(network=True):
    text = (ROOT / "README.ru.md").read_text(encoding="utf8")
    blocks = re.findall(r"^~~~kotlin\n(.*?)^~~~$", text, re.M | re.S)
    english = (ROOT / "README.md").read_text(encoding="utf8")
    copies = re.findall(r"^~~~kotlin\n(.*?)^~~~$", english, re.M | re.S)
    if copies[:2] != blocks[:2] or any(block not in blocks for block in copies) or not any(
            block.startswith("// QuickStart.kt\n") for block in copies):
        raise ValueError("English README samples must match compiled Kotlin and Gradle snippets")
    files = {}
    for block in blocks:
        if block.startswith(("exclusiveContent {", "implementation(")):
            continue  # Gradle fragments are checked against the generated project below.
        header, _, code = block.partition("\n")
        if not re.fullmatch(r"// [A-Za-z]+\.kt", header):
            raise ValueError(f"Give this README example its own .kt filename: {header}")
        name = header[3:]
        if name in files or re.search(r"^import .*\.\*$", code, re.M):
            raise ValueError(f"Use unique file names and explicit imports in {name}")
        files[name] = "package example.readme\n\n" + code
    if tuple(files) != ORDER:
        raise ValueError(f"Check README example order and missing files: {tuple(files)}")
    return {name: code for name, code in files.items() if network or name in LOCAL}


def check_setup(settings, dependencies, *, local=True):
    """Check the documented quick start and the fixture generated for this checkout."""
    text = (ROOT / "README.ru.md").read_text(encoding="utf8")
    blocks = re.findall(r"^~~~kotlin\n(.*?)^~~~$", text, re.M | re.S)
    if not blocks:
        raise ValueError("Missing README Gradle setup")
    # The public README uses Central. Development fixtures resolve the same module
    # from a local repository. Release preparation rewrites the two fixture values.
    group = "dev.tilemap" if local else "io.github.sworduck"
    version = "0.1.0-SNAPSHOT" if local else "0.1.1"
    fixture = f'implementation("{group}:tilemap-ktor:{version}")'
    repositories = settings.partition("dependencyResolutionManagement")[2]
    if not all(token in repositories for token in ("google()", "mavenCentral()")):
        raise ValueError("Missing consumer repositories or TileMap group filter")
    if local and f'includeGroup("{group}")' not in repositories:
        raise ValueError("Missing local group filter")
    if not local and any(key in repositories for key in ("exclusiveContent", "mavenLocal", "uri(")):
        raise ValueError("The public example must resolve TileMap from Maven Central")
    if blocks[0].startswith("exclusiveContent {"):
        # The development guide includes the local repository snippet.
        if " ".join(blocks[0].split()) not in " ".join(repositories.split()):
            raise ValueError("README Maven repository differs from consumer settings")
        expected, index = fixture, 1
    else:
        expected, index = 'implementation("io.github.sworduck:tilemap-ktor:0.1.1")', 0
    if len(blocks) <= index or blocks[index].strip() != expected:
        raise ValueError(f"Expected this README dependency: {expected}")
    if fixture not in dependencies:
        raise ValueError(f"Consumer does not include {fixture}")
