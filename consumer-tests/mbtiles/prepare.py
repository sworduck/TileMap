"""Generate isolated AGP 8 consumers of the published Android-only MBTiles AAR."""
import argparse
import hashlib
from pathlib import Path
import shutil
import sys

here = Path(__file__).resolve().parent
sys.path.insert(0, str(here.parent))
from prepare import coordinates, dependency, generate, repository_arg, resolve_repo, write_verification

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("kind", choices=("android", "kmp"))
parser.add_argument("out", type=Path)
repository_arg(parser)
parser.add_argument("--countries", type=Path)
parser.add_argument("--region", type=Path)
args = parser.parse_args()
d = args.out.resolve()
repo = resolve_repo(args)
kmp = args.kind == "kmp"
generate(d, repo, kmp, network=False, agp8=True)
if repo:
    module = Path("dev/tilemap/tilemap-mbtiles")
    shutil.copytree(repo/module, d/"repository"/module)
    write_verification(d)
app = d/"app/src/main/kotlin/example"
shared = d/"shared/src/commonMain/kotlin/example" if kmp else app
shutil.copyfile(here/"MapScreen.kt", shared/"MapScreen.kt")
for file in ["MainActivity.kt", "ArchiveChecks.kt", "OfflineMap.kt"]:
    shutil.copyfile(here/file, app/file)
archive = dependency(repo, "tilemap-mbtiles")
build = d/"app/build.gradle.kts"
text = build.read_text(encoding="utf8").replace('namespace = "dev.tilemap.check.', 'namespace = "dev.tilemap.offlinecheck.')
text = text.replace('isMinifyEnabled = true',
                    'isMinifyEnabled = true\n            signingConfig = signingConfigs.getByName("debug")')
if kmp:
    text = text.replace('implementation(project(":shared"))', 'implementation(project(":shared"))\n    '+archive)
else:
    text = text.replace(dependency(repo, "tilemap"), archive)
assert archive in text
text += """
tasks.register("checkArchive") {
    dependsOn("checkConsumer")
    doLast {
        val graph = layout.buildDirectory.file("graphs/releaseRuntimeClasspath.txt").get().asFile.readText()
        check("@group:tilemap-mbtiles:" in graph)
        check(listOf("androidx.room:", "androidx.sqlite:", "org.xerial:", "io.ktor:", "okhttp", "tilemap-roads")
            .none { it in graph })
    }
}
"""
build.write_text(text.replace("@group", coordinates(repo)[0]), encoding="utf8")
if args.countries or args.region:
    for src, name, digest in [
        (args.countries, "world", "31bc159cad3b8e86fce3148678248651566e590c7b22cd6aefbfce6587e3aa72"),
        (args.region, "region", "60da51a2fa6a0104a123264f23545ae1706c0cca5e7e660f734ddc04e34bfc00")
    ]:
        if not src or src.stat().st_size > 10_000_000 or hashlib.sha256(src.read_bytes()).hexdigest() != digest:
            raise ValueError("Check the size and SHA-256 of the optional MBTiles fixtures")
        shutil.copyfile(src, d/("app/src/main/assets/"+name+".mbtiles"))
