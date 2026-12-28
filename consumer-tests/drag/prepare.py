"""Build the same marker drag probe in two standalone Gradle 8 consumers."""
import argparse
from pathlib import Path
import shutil
import sys

here = Path(__file__).resolve().parent
sys.path.insert(0, str(here.parent))
from prepare import generate

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("kind", choices=("android", "kmp"))
parser.add_argument("output", type=Path)
parser.add_argument("--repo", required=True, type=Path)
args = parser.parse_args()
out = args.output.resolve()
kmp = args.kind == "kmp"
generate(out, args.repo.resolve(), kmp, network=False, agp8=True)
app = out / "app/src/main/kotlin/example"
ui = out / "shared/src/commonMain/kotlin/example" if kmp else app
shutil.copyfile(here / "MainActivity.kt", app / "MainActivity.kt")
shutil.copyfile(here / "MapScreen.kt", ui / "MapScreen.kt")
shutil.copyfile(here / "PickerChecks.kt", ui / "PickerChecks.kt")
build = out / "app/build.gradle.kts"
# This disposable app is also installed on the test emulator with minification enabled.
text = build.read_text(encoding="utf8").replace(
    'namespace = "dev.tilemap.check.', 'namespace = "dev.tilemap.dragcheck.')
text = text.replace('isMinifyEnabled = true',
                    'isMinifyEnabled = true\n            signingConfig = signingConfigs.getByName("debug")')
build.write_text(text, encoding="utf8")
