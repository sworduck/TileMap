"""Build offline consumers using tilemap-editor."""
import argparse
from pathlib import Path
import runpy
import shutil

root = Path(__file__).resolve().parents[4]
here = root / "examples/geometry-editor"
src = here / "src/main/kotlin/example"
prepare = runpy.run_path(str(root / "consumer-tests/prepare.py"))
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("kind", choices=("android", "kmp"))
parser.add_argument("output", type=Path)
prepare["repository_arg"](parser)
parser.add_argument("--polygon", action="store_true", help="Use the parcel and its two holes")
parser.add_argument("--variant", choices=("simple", "advanced"),
                    default="advanced", help="Choose the demo screen. Both use the same published editor.")
args = parser.parse_args()
simple = args.variant == "simple"
name = "polygoneditor" if args.polygon else "lineeditor"
if simple:
    name = "simple" + name
out = args.output.resolve()
kmp = args.kind == "kmp"
repo = prepare["resolve_repo"](args)
prepare["generate"](out, repo, kmp, network=False, agp8=True, project_only=True, editor=True)
build = out / "app/build.gradle.kts"
build.write_text(build.read_text(encoding="utf8").replace(
    "dev.tilemap.check.", f"dev.tilemap.{name}."), encoding="utf8")
ui = out / ("shared/src/commonMain/kotlin/example" if kmp else "app/src/main/kotlin/example")
app = out / "app/src/main"
(app / "kotlin/example").mkdir(parents=True, exist_ok=True)
if simple:
    src = root / "examples/simple-editor/src/main/kotlin/example"
activity = (src / "MainActivity.kt").read_bytes()
if args.polygon:
    activity = activity.replace(b"OPEN_PARCEL = false", b"OPEN_PARCEL = true")
if kmp:
    # The Android host references types exposed by the shared UI.
    shared = out / "shared/build.gradle.kts"
    text = shared.read_text(encoding="utf8")
    dependency = prepare["dependency"](repo, "tilemap-editor")
    if text.count(dependency) != 1:
        raise ValueError("Expected one editor dependency")
    exported = dependency.replace("implementation(", "api(")
    shared.write_text(text.replace(dependency, exported), encoding="utf8")
ui.mkdir(parents=True, exist_ok=True)
shutil.copyfile(here / "API.md", out / "API.md")
(app / "kotlin/example/MainActivity.kt").write_bytes(activity)
shutil.copytree(root / "sample/fixtures/city", app / "assets/city")
relative = ui.relative_to(out).as_posix()
if simple:
    shutil.copyfile(src / "SimpleScreen.kt", ui / "SimpleScreen.kt")
    guide = (here / "SIMPLE.md").read_text(encoding="utf8").replace("(../simple-editor/src/main/kotlin/example/SimpleScreen.kt)", f"({relative}/SimpleScreen.kt)")
else:
    shutil.copyfile(src / "AndroidEditorStore.kt", app / "kotlin/example/AndroidEditorStore.kt")
    shutil.copyfile(here / "common/EditorFrame.kt", ui / "EditorFrame.kt")
    for screen in ("CustomTrack.kt", "PolygonScreen.kt", "MapScreen.kt"):
        shutil.copyfile(src / screen, ui / screen)
    guide = (here / "LIFECYCLE.md").read_text(encoding="utf8").split("## Проверка в репозитории")[0]
    guide = guide.replace("## Как попробовать",
        f"[API и подключение](API.md) · [Своя панель и метаданные]({relative}/CustomTrack.kt)\n\n## Как попробовать")
    guide = guide.replace("](common/EditorFrame.kt)", f"]({relative}/EditorFrame.kt)")
    for file in ("MapScreen.kt", "PolygonScreen.kt"):
        guide = guide.replace(f"](src/main/kotlin/example/{file})", f"]({relative}/{file})")
    for file in ("MainActivity.kt", "AndroidEditorStore.kt"):
        guide = guide.replace(f"](src/main/kotlin/example/{file})", f"](app/src/main/kotlin/example/{file})")
for module in ("simple-editor", "geometry-editor"):
    guide = guide.replace(f"[examples/](../) и запустите **{module}**", "этот проект и запустите **app**")
(out / "README.md").write_text(guide, encoding="utf8")
