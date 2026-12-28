"""From the repository root, run after Gradle has resolved the Kotlin compiler."""
import os
import argparse
from pathlib import Path
import subprocess
import xml.etree.ElementTree as ET

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--output", type=Path)
parser.add_argument("--snapshot", action="store_true", help="Include signatures, entries and public secondary constructors")
args = parser.parse_args()
if args.snapshot and not args.output:
    parser.error("--snapshot requires --output")
here = Path(__file__).resolve().parent
cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1"
java = Path(os.environ["JAVA_HOME"]) / "bin" / ("java.exe" if os.name == "nt" else "java")

def artifact(group, name, version, ext):
    return next((cache / group / name / version).glob(f"*/{name}-{version}.{ext}"))

compiler = ("org.jetbrains.kotlin", "kotlin-compiler-embeddable", "2.4.21")
pom = ET.parse(artifact(*compiler, "pom"))
jars = [artifact(*compiler, "jar")]
for dep in pom.findall("./{*}dependencies/{*}dependency"):
    jars.append(artifact(*(dep.findtext("{*}" + key) for key in ("groupId", "artifactId", "version")), "jar"))
command = [java, "-Dfile.encoding=UTF-8", "-Dtilemap.snapshot=" + str(args.snapshot), "-cp", os.pathsep.join(map(str, jars)), here / "ApiSurface.java",
           "tilemap", "tilemap-ktor", "tilemap-roads", "tilemap-editor", "tilemap-mbtiles"]
if args.output:
    command.append("tilemap-location")
    args.output.parent.mkdir(parents=True,exist_ok=True)
data = subprocess.check_output(command, cwd=here.parents[1])
(args.output or here / "api.tsv").write_bytes(data.replace(b"\r\n", b"\n"))
