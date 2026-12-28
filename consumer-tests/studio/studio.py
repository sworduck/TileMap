"""Windows-only, opt-in Android Studio check on a newly generated, trusted sample."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import sys
from zipfile import ZipFile

here = Path(__file__).resolve().parent
root = here.parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("output", type=Path)
parser.add_argument("--repo", type=Path, required=True)
parser.add_argument("--studio", type=Path, required=True, help="Installation containing bin/studio.bat")
args = parser.parse_args()
work = args.output.resolve()
ide = args.studio.resolve()
if os.name != "nt" or not (ide / "bin/studio.bat").is_file():
    parser.error("Requires Android Studio for Windows")
if work.exists():
    parser.error("Select a new output directory")
project = work / "app"
profile = work / "ide"
classes = profile / "classes"
classes.mkdir(parents=True)
subprocess.run([sys.executable, "-B", root / "consumer-tests/prepare.py", "android", project,
                "--agp8", "--repo", args.repo.resolve()], check=True)
sdk = Path(os.environ["ANDROID_HOME"]).resolve()
(project / "local.properties").write_text(f"sdk.dir={sdk.as_posix()}\n", encoding="utf8")
classpath = os.pathsep.join(str(ide / folder / "*") for folder in ("lib", "plugins/android/lib", "plugins/gradle/lib"))
subprocess.run([Path(os.environ["JAVA_HOME"]) / "bin/javac.exe", "-proc:none", "-encoding", "UTF-8",
                "-cp", classpath, "-d", classes, here / "CheckImport.java"], check=True)
plugin = profile / "plugins/TileMapCheck/lib/check.jar"
plugin.parent.mkdir(parents=True)
with ZipFile(plugin, "w") as archive:
    archive.write(here / "plugin.xml", "META-INF/plugin.xml")
    for entry in classes.rglob("*.class"):
        archive.write(entry, entry.relative_to(classes).as_posix())
props = profile / "studio.properties"
options = profile / "studio.vmoptions"
paths = [f"idea.{key}.path={(profile / key).as_posix()}" for key in ("config", "system", "plugins", "log")]
props.write_text("\n".join([*paths, "idea.no.platform.update=true", "idea.initially.ask.config=false",
                           "idea.is.internal=false"]) + "\n", encoding="utf8")
options.write_text("-Xmx1800m\n-Djava.awt.headless=true\n-Didea.no.platform.update=true\n"
                   + "".join(f"-D{p}\n" for p in paths), encoding="utf8")
log = work / "studio.log"
with log.open("wb") as f:
    subprocess.run([ide / "bin/studio.bat", "warmup", f"--project-dir={project}"],
                   env=dict(os.environ, STUDIO_PROPERTIES=str(props), STUDIO_VM_OPTIONS=str(options)),
                   stdout=f, stderr=subprocess.STDOUT, check=True, timeout=480)
text = log.read_text(encoding="utf8", errors="replace")
for line in text.splitlines():
    if line.startswith("TileMapStudio"):
        print(line)
# Warmup may exit successfully even when Gradle failed or the test extension did not load.
if not re.search(r"TileMapStudio syncFinished=[1-9]\d* inProgress=false failed=false", text):
    raise SystemExit(f"No confirmed Android Gradle sync. Inspect {log}")
for name in ("tilemap-android", "tilemap-ktor-android"):
    if not re.search(rf"TileMapStudio .*dev\.tilemap:{name}:.* classes=[1-9]\d* sources=[1-9]\d*", text):
        raise SystemExit(f"Missing classes or sources for {name}. Inspect {log}")
print("PASS Android Studio import and linked sources")
