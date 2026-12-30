"""Create separate Gradle builds that see TileMap only through Maven metadata."""
from pathlib import Path
import argparse
import hashlib
import json
import re
import runpy
import xml.etree.ElementTree as ET
import shutil

here = Path(__file__).resolve().parent
repo = here.parent


def repository_arg(parser):
    parser.add_argument("--repo", type=Path,
                        help="Copy artifacts from a trusted local Maven repository instead of Maven Central")


def resolve_repo(args):
    return args.repo.resolve() if args.repo else None


def coordinates(maven):
    # Release preparation rewrites the local coordinates for its own checkout.
    return ("dev.tilemap", "0.1.0-SNAPSHOT") if maven else ("io.github.sworduck", "0.2.0")


def dependency(maven, name):
    group, version = coordinates(maven)
    return f'implementation("{group}:{name}:{version}")'


def write_verification(out, *, template=None, local_repo=None, allowed=None):
    """Retain checked-in Central pins. Recompute pins only for explicit local publications."""
    namespace = "https://schema.gradle.org/dependency-verification"
    ET.register_namespace("", namespace)
    ET.register_namespace("xsi", "http://www.w3.org/2001/XMLSchema-instance")
    tree = ET.parse(template or here / "verification-metadata.xml")
    components = tree.find(f"{{{namespace}}}components")
    for entry in list(components):
        if entry.get("group") == "dev.tilemap" and entry.get("version") == "0.1.0-SNAPSHOT":
            components.remove(entry)
    # These snapshots are published from the current checkout. Pin just the copied
    # files, without trusting an entire group or relaxing external checksums.
    maven = (local_repo or out / "repository") / "dev/tilemap"
    if allowed is not None:
        for name in allowed:
            directory = maven / name / "0.1.0-SNAPSHOT"
            if not (directory / f"{name}-0.1.0-SNAPSHOT.module").is_file():
                raise ValueError(f"Publish the local module first: {name}")
    for version in sorted(maven.glob("*/0.1.0-SNAPSHOT")):
        if allowed is not None and version.parent.name not in allowed:
            continue
        module = ET.SubElement(components, "component", group="dev.tilemap",
                               name=version.parent.name, version=version.name)
        for path in sorted(version.iterdir()):
            if path.suffix not in {".jar", ".aar", ".pom", ".module"}:
                continue
            digest = hashlib.sha256(path.read_bytes()).hexdigest()
            names = {path.name}
            # Legacy androidTarget can verify an AAR under its Gradle variant
            # name (tilemap.aar) instead of its versioned Maven filename.
            if path.suffix == ".aar" and version.parent.name.endswith("-android"):
                metadata = json.loads(path.with_suffix(".module").read_text(encoding="utf8"))
                alias = version.parent.name.removesuffix("-android") + ".aar"
                for variant in metadata["variants"]:
                    for entry in variant.get("files", []):
                        if entry["url"] == path.name and entry["name"] == alias:
                            if entry.get("sha256") != digest:
                                raise ValueError(f"AAR does not match published metadata: {path.name}")
                            names.add(alias)
            for name in sorted(names):
                artifact = ET.SubElement(module, "artifact", name=name)
                ET.SubElement(artifact, "sha256", value=digest, origin="Local TileMap test publication")
    ET.indent(tree, space="   ")
    contents = ET.tostring(tree.getroot(), encoding="unicode").replace(" />", "/>")
    (out / "gradle/verification-metadata.xml").write_text(
        '<?xml version="1.0" encoding="UTF-8"?>\n' + contents + "\n", encoding="utf8", newline="\n")


def generate(out, maven, kmp, network, roads=False, *, agp8=False, legacy_kmp=False, project_only=False, editor=False):
    if legacy_kmp and not (kmp and agp8):
        raise SystemExit("--legacy-kmp requires kmp --agp8")
    if out.exists():
        raise SystemExit(f"Select an empty output location: {out}")
    out.mkdir(parents=True)
    for name in ("gradlew", "gradlew.bat"):
        shutil.copy2(repo / name, out / name)
    (out / "gradlew").chmod(0o755)
    shutil.copytree(repo / "gradle/wrapper", out / "gradle/wrapper")
    if agp8:
        # Use the official launcher from the same distribution series.
        launcher = here / "wrapper/gradle-wrapper.jar"
        if hashlib.sha256(launcher.read_bytes()).hexdigest() != "ad16bca46cb71bb5887c546860d93992aeee35c1fdaf4a242b0a612375d937e0":
            raise ValueError("Unexpected Gradle 8.14.9 launcher")
        shutil.copyfile(launcher, out / "gradle/wrapper/gradle-wrapper.jar")
        props = out / "gradle/wrapper/gradle-wrapper.properties"
        values = {
            "distributionUrl": r"https\://services.gradle.org/distributions/gradle-8.14.9-bin.zip",
            "distributionSha256Sum": "a74b0d619ee5e00f660528209c00d653b176ff2bdd98f449573c5817c74cb8ff",
            "networkTimeout": "60000",
        }
        lines = [line for line in props.read_text(encoding="utf8").splitlines()
                 if line.partition("=")[0] not in values]
        lines.extend(f"{key}={value}" for key, value in values.items())
        props.write_text("\n".join(lines) + "\n", encoding="utf8", newline="\n")
    modules = ["tilemap"]
    if editor:
        modules.append("tilemap-editor")
    if network:
        modules.append("tilemap-ktor")
    if roads:
        modules.append("tilemap-roads")
    if maven:
        for module in modules:
            for suffix in ("", "-android", "-desktop") if kmp else ("", "-android"):
                rel = Path("dev/tilemap") / (module + suffix)
                folder = maven / rel
                assert len(list(folder.glob("0.1.0-SNAPSHOT/*.module"))) == 1, folder
                shutil.copytree(folder, out / "repository" / rel)
        write_verification(out)
    else:
        shutil.copyfile(here / "verification-metadata.xml", out / "gradle/verification-metadata.xml")

    def write(path, text):
        target = out / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text, encoding="utf8", newline="\n")
    def source(name):
        return (here / name).read_text(encoding="utf8")

    for filename in ("LICENSE", "NOTICE", "LICENSES/Apache-2.0.txt"):
        (out / filename).parent.mkdir(exist_ok=True, parents=True)
        shutil.copy2(repo / filename, out / filename)
    shutil.copytree(repo / "android-only/notices", out / "notices")
    variant = "Kmp" if kmp else "Android"
    namespace = "dev.tilemap.check." + variant.lower() + ("" if network else ".local")
    local = source("local-repository.gradle.kts") if maven else ""
    settings = source("settings.gradle.kts").replace("        // @localRepository\n", local)
    write("settings.gradle.kts", settings + f'rootProject.name = "Map{variant}"\ninclude(":app")\n'
          + ('include(":shared")\n' if kmp else ""))
    write("gradle.properties", "android.useAndroidX=true\norg.gradle.jvmargs=-Xmx2304m -Dfile.encoding=UTF-8\norg.gradle.workers.max=2\n")
    write(".gitignore", ".idea/\n.gradle/\n.kotlin/\n**/build/\nlocal.properties\n")
    agp = "8.13.2" if agp8 else "9.2.1"
    kotlin = "2.4.21"
    plugins = []
    if agp8:
        plugins.append(("org.jetbrains.kotlin.android", kotlin))
    plugins.extend([("com.android.application", agp), ("org.jetbrains.kotlin.plugin.compose", kotlin)])
    if kmp:
        plugins.append(("org.jetbrains.kotlin.multiplatform", kotlin))
        plugins.append(("com.android.library" if legacy_kmp else "com.android.kotlin.multiplatform.library", agp))
    # Reuse the example's classpath constraints even for the AGP 8 fixtures.
    android_build = (repo / "android-only/build.gradle.kts").read_text(encoding="utf8")
    classpath, separator, example = android_build.partition("\nplugins {")
    if not separator or "buildscript {" not in classpath:
        raise ValueError("Missing Android buildscript constraints")
    tools = example.split("\n}\n", 1)[1].partition("tasks.register(")[0].strip()
    if "androidLintTool" not in tools or "unified-test-platform" not in tools:
        raise ValueError("Missing Android tool constraints")
    if agp8:
        tools += "\n" + source("legacy-lint.gradle.kts").rstrip()
    write("build.gradle.kts", classpath + "\nplugins {\n" + "".join(
        f'    id("{plugin}") version "{version}" apply false\n' for plugin, version in plugins
    ) + "}\n\n" + tools + "\n")
    # Every optional library exports the core. Avoid masking a missing API dependency.
    group, version = coordinates(maven)
    sdk = "\n            ".join(dependency(maven, name) for name in (modules[1:] or modules))
    app = source("app.gradle.kts").replace("@id", namespace).replace("@roads", str(roads).lower())
    app = app.replace("@editor", str(editor).lower())
    app = app.replace("@kotlinAndroid\n", '    id("org.jetbrains.kotlin.android")\n' if agp8 else "")
    # Match the published modules on AGP 8.13.2. Keep the patched compiler plugin.
    language = ("    // R8 8.13.19 reads Kotlin metadata through 2.3.\n"
                "    compilerOptions.languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)\n")
    app = app.replace("@kotlinTarget\n", (
        "kotlin {\n" + language +
        "    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)\n}\n\n"
        if agp8 else ""))
    app = app.replace("@resMethod", "srcDir" if agp8 else "directories.add")
    app = app.replace("@map", 'implementation(project(":shared"))' if kmp else sdk)
    app = app.replace("@http", 'implementation("com.squareup.okhttp3:okhttp:" + providers.gradleProperty("appHttp").getOrElse("4.12.0"))' if network else "")
    write("app/build.gradle.kts", app.replace("@network", str(network).lower()).replace("@group", group))
    if kmp:
        template = "shared-legacy.gradle.kts" if legacy_kmp else "shared.gradle.kts"
        shared = source(template).replace("@map", sdk)
        if agp8:
            shared = shared.replace("kotlin {\n", "kotlin {\n" + language, 1)
        write("shared/build.gradle.kts", shared)
    write("app/src/main/AndroidManifest.xml", source("AndroidManifest.xml").replace("@internet",
          '<uses-permission android:name="android.permission.INTERNET" />' if network else ''))
    # Standalone examples supply their own activity, screens, assets and instructions.
    if project_only:
        return
    ui = "shared/src/commonMain/kotlin/example/" if kmp else "app/src/main/kotlin/example/"
    write(ui + "MapScreen.kt", source("RoadScreen.kt" if roads and not network else "MapScreen.kt"))
    if roads and not network:
        choices = repo / "examples/roads/src/main/kotlin/example/RoadCacheMode.kt"
        write(ui + "RoadCacheMode.kt", choices.read_text(encoding="utf8"))
    if not network:
        plan = (repo / "docs/image-source.md").read_text(encoding="utf8").split("~~~kotlin")[1].split("~~~")[0]
        write(ui + "ImagePlan.kt", plan)
    if roads:
        snippet = (repo / "docs/roads.md").read_text(encoding="utf8").split("## Выбор участка")[1].split("~~~kotlin")[1].split("~~~")[0]
        write(ui + "RoadReadme.kt", "package example.readme.roads\n" + snippet)
        tracks = (repo / "docs/roads.md").read_text(encoding="utf8").split("## Упрощение треков")[1].split("~~~kotlin")[1].split("~~~")[0]
        write(ui + "TrackReadme.kt", "package example.readme.tracks\n" + tracks)
    raster = (repo / "docs/features.md").read_text(encoding="utf8").split("## Независимые растровые слои")[1].split("~~~kotlin")[1].split("~~~")[0]
    write(ui + "ZoneMap.kt", "package example.readme\n" + raster)
    chooser = (repo / "docs/features.md").read_text(encoding="utf8").split("## Выбор совпадающих маркеров")[1].split("~~~kotlin")[1].split("~~~")[0]
    write(ui + "StationMap.kt", "package example.readme\n" + chooser)
    zones = (repo / "docs/features.md").read_text(encoding="utf8").split("## Круги и полигоны")[1].split("~~~kotlin")[1].split("~~~")[0]
    write(ui + "DeliveryMap.kt", "package example.readme\n" + zones)
    for guide in ("draggable-markers", "location-picker"):
        examples = (repo / f"docs/{guide}.md").read_text(encoding="utf8").split("~~~kotlin")[1:]
        for snippet in examples:
            code = snippet.split("~~~")[0]
            if not network and "import dev.tilemap.OsmMap" in code:
                continue
            name = re.search(r"fun (\w+)\(", code).group(1)
            write(ui + name + ".kt", "package example.readme.picking\n" + code)
    recipes = runpy.run_path(str(repo / "tools/readme_examples.py"))
    for name, code in recipes["examples"](network).items():
        # Only the assets reader belongs to the Android shell of the KMP fixture.
        folder = "app/src/main/kotlin/example/" if name == "CityMap.kt" else ui
        write(folder + name, code)
    if network:
        module = out / ("shared" if kmp else "app")
        recipes["check_setup"](settings, (module / "build.gradle.kts").read_text(encoding="utf8"), local=bool(maven))
        write(ui + "NetworkProbe.kt", source("NetworkProbe.kt"))
        groups = (repo / "docs/features.md").read_text(encoding="utf8").split("## OSM")[1].split("~~~kotlin")[1].split("~~~")[0]
        write(ui + "Places.kt", "package example.readme\n" + groups)
    write("app/src/main/kotlin/example/MainActivity.kt", source("MainActivity.kt" if network else "OfflineActivity.kt"))
    shutil.copytree(repo / "sample/fixtures/A", out / "app/src/main/assets/city")
    description = (f"Локальная публикация `{group}:@artifact:{version}` скопирована в `repository`."
                   if maven else f"Gradle получит `{group}:@artifact:{version}` из Maven Central.")
    guide = source("START.md").replace("@publication", description)
    if roads and not network:
        guide = (guide.split("## Первый экран")[0] +
            "## Выбор участка\n\nКнопка «Весь город» показывает все 5 000 участков на общем Canvas. "
            "В «Меню» кнопка «Район» возвращает крупный масштаб. Нажмите на дорогу или переместите карту. "
            "Счётчик показывает число отобранных участков из 5 000. "
            "Выберите «Весь город», немного приблизьте карту и подвигайте её. Кэш сдвига и группировка включаются независимо. Порог каждого режима равен 2 000 участкам. "
            "В «Меню» → «Настройки» нажимайте «Кэш сдвига», чтобы менять запас по краям или выключить кэш. "
            "Режим «авто 8–48 dp» подбирает запас в пределах 16 МиБ на слой. "
            "Фиолетовый трек содержит 10 000 сегментов и не перехватывает касания. "
            "В «Меню» → «Настройки» кнопка «Упрощение трека» переключает режимы при движении, всегда и выкл. В «Списке дорог» введите номер и выберите участок через Tab и Enter. "
            "На остановленной карте каждый участок рисуется отдельно. "
            "Кнопка «Нажатие» переключает режимы подтверждения. Временная подсветка оранжевая, "
            "выбранный участок красный. Нажатие на пустое место снимает выбор.\n\n[Код экрана](@sourceMapScreen.kt)\n\n@extra\n")
    write("README.md", guide.replace("@variant", "KMP" if kmp else variant)
          .replace("@source", ui).replace("@artifact", modules[1] if len(modules) > 1 else modules[0])
          .replace("@extra", (
              f"Примеры из README — [карта]({ui}QuickStart.kt), [список]({ui}PlacesMap.kt), "
              f"[кластеры]({ui}StopsMap.kt), [маршрут]({ui}RouteMap.kt) и [слои]({ui}LayersMap.kt). "
              "В приложении уже есть OkHttp 4.12.0. В проверенной конфигурации сеть карты "
              "поднимает версию в Android runtime до 5.3.2. Для сборки с прямой зависимостью на "
              "5.3.2 передайте Gradle аргумент `\"-PappHttp=5.3.2\"`. Автотест NetworkProbe "
              "доступен только с отдельным тестовым сервером в сборке с суффиксом .lab."
              if network else "Пример использует tilemap-roads. Ядро подключается транзитивно, Ktor и OkHttp отсутствуют." if roads
              else "Этот вариант использует только ядро без Ktor и OkHttp.")))


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("kind", choices=("android", "kmp"))
    p.add_argument("output", type=Path)
    repository_arg(p)
    p.add_argument("--local", action="store_true")
    p.add_argument("--roads", action="store_true")
    p.add_argument("--agp8", action="store_true", help="Gradle 8.14.9, AGP 8.13.2 and Kotlin Android")
    p.add_argument("--legacy-kmp", action="store_true", help="Use com.android.library + androidTarget with kmp --agp8")
    args = p.parse_args()
    generate(args.output.resolve(), resolve_repo(args), args.kind == "kmp", not args.local, args.roads,
             agp8=args.agp8, legacy_kmp=args.legacy_kmp)
