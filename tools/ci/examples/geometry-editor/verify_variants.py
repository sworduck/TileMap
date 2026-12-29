"""Check standalone Android and KMP clients of the same Maven editor publication."""
import argparse
from pathlib import Path
import io
import zipfile


def check(value, problem):
    if not value:
        raise ValueError(problem)


def artifact(project, module, ext):
    folder = project / "repository/dev/tilemap" / module / "0.1.0-SNAPSHOT"
    file = folder / (module + "-" + folder.name + ext)
    check(file.is_file(), f"Missing {file}")
    return file.read_bytes()


def check_classes(data, kind):
    if kind == "android":
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            data = archive.read("classes.jar")
    with zipfile.ZipFile(io.BytesIO(data)) as jar:
        entries = {s for s in jar.namelist() if s.endswith(".class")}
        check(all(s.startswith("dev/tilemap/editor/") for s in entries), f"Foreign classes in {kind}")
        for name in ("EditorMapKt", "EditorStateKt", "EditorSession", "GeometryEditor", "LineEditorKt", "PolygonEditorKt"):
            check("dev/tilemap/editor/" + name + ".class" in entries, f"Missing {name} in {kind}")


def verify(project, kind):
    build = "build.gradle.kts"
    app = project / "app"
    settings = (project / "settings.gradle.kts").read_text(encoding="utf8")
    check("editor-" not in settings and ":tilemap-editor" not in settings, f"Local editor project in {project}")
    if kind == "android":
        check("multiplatform" not in (project / build).read_text(encoding="utf8"), f"KMP plugin in {project}")
    consumer = (app if kind == "android" else project / "shared") / build
    config = consumer.read_text(encoding="utf8")
    check(config.count("dev.tilemap:tilemap-editor:") == 1 and "dev.tilemap:tilemap:" not in config,
          f"Expected just the published editor dependency in {consumer}")
    for folder in (app, project / "shared"):
        for file in (folder / "src").rglob("*.kt"):
            check("package dev.tilemap.editor" not in file.read_text(encoding="utf8"), f"Copied source in {file}")
    for name in ("debugRuntimeClasspath", "releaseRuntimeClasspath", "releaseCompileClasspath"):
        graph = (app / f"build/graphs/{name}.txt").read_text(encoding="utf8").splitlines()
        modules = {item.split(":")[1] for item in graph if item.startswith("dev.tilemap:")}
        check({"tilemap-android", "tilemap-editor-android"} <= modules, f"Missing Android API in {project} {name}")
        check(modules <= {"tilemap", "tilemap-android", "tilemap-editor", "tilemap-editor-android"},
              f"Unexpected optional module in {project} {name}: {modules}")
        check(not any(item.startswith(("io.ktor:", "com.squareup.okhttp3:")) for item in graph),
              f"Unexpected network client in {project} {name}")
    check(any((app / "build/outputs/apk/release").glob("*.apk")), f"Missing release APK {project}")
    check((app / "build/outputs/mapping/release/mapping.txt").is_file(), f"No R8 mapping {project}")
    aar = artifact(project, "tilemap-editor-android", ".aar")
    check_classes(aar, "android")
    if kind == "kmp":
        check_classes(artifact(project, "tilemap-editor-desktop", ".jar"), "desktop")
    with zipfile.ZipFile(io.BytesIO(artifact(project, "tilemap-editor-android", "-sources.jar"))) as sources:
        check(any(n.endswith("/EditorMap.kt") for n in sources.namelist()), "Missing source documentation")
    return aar


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path, help="Parent of android-simple, android-advanced, kmp-simple and kmp-advanced")
    base = parser.parse_args().directory
    first = None
    for variant in ("simple", "advanced"):
        for kind in ("android", "kmp"):
            path = base / (kind + "-" + variant)
            aar = verify(path, kind)
            if first is None:
                first = aar
            check(first == aar, f"Different editor AAR in {path}")
            print("PASS", path.name, "Maven-only editor, transitive core and R8")


if __name__ == "__main__":
    main()
