"""Check the portable skill and optionally build its snippets against a trusted local candidate."""
import csv
import io
import os
from pathlib import Path
import re
import subprocess
import sys
import argparse
from textwrap import indent

ROOT = Path(__file__).resolve().parents[2]
SKILL = ROOT / "skills/tilemap"


def read(path):
    return path.read_text(encoding="utf8")


def check_index(candidate):
    index = read(SKILL / "references/api.tsv")
    if index != read(candidate / "tools/api/source-api.tsv"):
        raise ValueError("Skill API drift. Review changes and refresh the index for this release.")
    rows = list(csv.DictReader(io.StringIO(index), delimiter="\t", quoting=csv.QUOTE_NONE))

    def lookup(*args, status=0):
        proc = subprocess.run([sys.executable, "-B", SKILL / "scripts/api.py", *args],
                              text=True, encoding="utf8", capture_output=True)
        if proc.returncode != status:
            raise ValueError((args, proc.returncode, proc.stderr))
        return proc.stdout

    for module in sorted({r["module"] for r in rows}):
        name = next(r["name"] for r in rows if r["module"] == module and not r["owner"])
        results = lookup(name, "--module", module).splitlines()
        if not results or any(not line.startswith(module + " | ") for line in results[::2]):
            raise ValueError(f"Unexpected module in {module} lookup")
    expected = [r["signature"] for r in rows if r["name"] == "rememberMarkerClusters"]
    if len(expected) < 2 or lookup("rememberMarkerClusters").splitlines()[1::2] != expected:
        raise ValueError("Missing cluster overload")
    if "suspend fun animateTo" not in lookup("TileMapState.animateTo"):
        raise ValueError("Owner lookup failed")
    if "onViewportIdle" not in lookup("--find", "onViewportIdle"):
        raise ValueError("Parameter search failed")
    lookup("NonexistentSymbol", status=1)
    lookup("rememberMbTiles", "--module", "tilemap-ktor", status=1)
    print("PASS skill index and queries,", len(rows), "declarations")


def samples():
    files, gradle = {}, {}
    for guide in sorted((SKILL / "references").glob("*.md")):
        for code in re.findall(r"^~~~kotlin\n(.*?)^~~~$", read(guide), re.M | re.S):
            header = re.match(r"// ([A-Za-z][A-Za-z0-9]*\.kt)\n", code)
            if not header:
                gradle.setdefault(guide.stem, []).append(code.strip())
                continue
            name = header[1]
            if name in files:
                raise ValueError(f"Duplicate snippet {name}")
            files[name] = (guide.stem == "android", code)
    if set(gradle) != {"setup", "targets"} or len(gradle["setup"]) != 2 or len(gradle["targets"]) != 1:
        raise ValueError("Name each Kotlin source block with // FileName.kt and check the Gradle examples")
    if not {"CityMap.kt", "Stops.kt", "LocalArchive.kt", "Position.kt", "Streets.kt", "Parcel.kt"} <= files.keys():
        raise ValueError("Missing skill example")
    return files, gradle


def build(candidate, repo, out, kind, offline):
    files, gradle = samples()
    local, dependency = gradle["setup"]
    kmp = kind == "kmp"
    subprocess.run([sys.executable, "-B", candidate / "consumer-tests/contracts/prepare.py",
                    kind, out, "--repo", repo, "--with-location"], check=True)
    settings = out / "settings.gradle.kts"
    original = read(settings)
    start = original.index("        exclusiveContent {")
    end = original.index("        google()", start)
    settings.write_text(original[:start] + indent(local, "        ") + "\n" + original[end:], encoding="utf8")
    app = out / "app/src/main/kotlin"
    common = out / "shared/src/commonMain/kotlin" if kmp else app
    module = out / ("shared" if kmp else "app") / "build.gradle.kts"
    config = read(module)
    if config.count(dependency) != 1:
        raise ValueError("The skill dependency does not match the candidate coordinates")
    if kmp:
        config = config.replace(dependency, "") + "\n" + gradle["targets"][0] + "\n"
        module.write_text(config, encoding="utf8")
    # Keep the fixture's manifest and dependency graph checks. Compile just the guide's UI.
    (common / "audit/Screen.kt").unlink()
    (app / "example/MainActivity.kt").write_text("""package example
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import audit.CityMap

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { CityMap() }
    }
}
""", encoding="utf8")
    for name, (android, snippet) in files.items():
        target = (app if android else common) / "audit" / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text("package audit\n\n" + snippet, encoding="utf8")
    wrapper = out / ("gradlew.bat" if os.name == "nt" else "gradlew")
    tasks = [":app:assembleDebug", ":app:assembleRelease", ":app:checkFive"]
    if kmp:
        tasks.append(":shared:compileKotlinDesktop")
    subprocess.run([wrapper, "-p", out, *tasks, "--max-workers=2", "--no-configuration-cache",
                    "--dependency-verification=strict", "--console=plain", *(["--offline"] if offline else [])],
                   cwd=out, check=True)
    print("PASS", kind, len(files), "Kotlin snippets and Gradle configuration", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--candidate", type=Path, default=ROOT, help="Trusted checkout from tools/release/prepare.py")
    parser.add_argument("--repo", type=Path, help="Root containing io/github/sworduck in the unpacked Maven bundle")
    parser.add_argument("--output", type=Path, help="Fresh directory for both Gradle projects")
    parser.add_argument("--offline", action="store_true")
    args = parser.parse_args()
    if bool(args.repo) != bool(args.output):
        parser.error("Use --repo and --output together")
    candidate = args.candidate.resolve()
    check_index(candidate)
    files, _ = samples()
    print("Checked", len(files), "Kotlin samples", flush=True)
    if args.repo:
        props = candidate / "gradle/tilemap-release.properties"
        if not props.is_file() or "mode=candidate" not in read(props):
            parser.error("Use a generated release candidate matching the skill with --candidate")
        out = args.output.resolve()
        out.mkdir(parents=True, exist_ok=False)
        for kind in ("android", "kmp"):
            build(candidate, args.repo.resolve(), out / kind, kind, args.offline)


if __name__ == "__main__":
    main()
