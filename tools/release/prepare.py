"""Materialize one local release candidate without editing the development checkout."""
import argparse
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile

root = Path(__file__).resolve().parents[2]
modules = ("tilemap", "tilemap-ktor", "tilemap-roads", "tilemap-editor", "tilemap-mbtiles", "tilemap-location")
snapshot = "0.1.0-SNAPSHOT"


def coordinates(text, path, group, version):
    # Only Maven identifiers change. Kotlin imports, Android namespaces, metadata
    # paths inside AARs, ID strings and KDoc links remain independent of groupId.
    if path.parts[:2] in {("tools", "release"), ("skills", "tilemap")}:
        # The versioned skill describes both development and release coordinates.
        return text
    if path == Path("build.gradle.kts"):
        return text.replace("dev.tilemap:", group + ":")
    if path.parts[0] in modules and path.suffix != ".md":
        return text
    text = text.replace(snapshot, version).replace("dev.tilemap:", group + ":")
    text = text.replace('includeGroup("dev.tilemap")', 'includeGroup("' + group + '")')
    if path.suffix in (".py", ".kts", ".gradle", ".xml"):
        text = text.replace('"dev.tilemap"', '"' + group + '"').replace("'dev.tilemap'", "'" + group + "'")
    if path.suffix in (".py", ".md", ".kts", ".ps1"):
        # Match Maven group paths and TileMap artifact names, never Kotlin class paths.
        text = re.sub(r"""(?<![\w./])(repository/)?dev/tilemap(?=["']|/tilemap(?:[-/"']|$))""",
                      lambda match: (match[1] or "") + group.replace(".", "/"), text)
    if path.name in {"README.md", "README.ru.md"} and len(path.parts) == 1:
        text = text.replace("is a local preview", "is a local release candidate")
    return text


def materialize(destination):
    private = root / "study/stage17/export.py"
    if private.exists():
        subprocess.run([sys.executable, "-B", private, destination], check=True)
        return
    # A public checkout or extracted source ZIP. Copy only source directories and
    # source files. Never copy a user's Maven cache, .git history or credentials.
    folders = {".github", "LICENSES", "gradle", *modules, "android-only", "desktop-only", "tesmcomposemap",
               "consumer-tests", "examples", "sample", "androidApp", "benchmark", "test-support", "docs", "tools", "skills"}
    skip = {".git", ".gradle", ".kotlin", ".idea", "build", "out", "repository", "local.properties",
            "__pycache__", "captures", "secrets.properties", "keystore.properties", "signing.properties"}
    files = {".gitignore", ".gitattributes", "LICENSE", "NOTICE", "gradlew", "gradlew.bat",
             "build.gradle.kts", "settings.gradle.kts", "gradle.properties"}
    for item in sorted(root.iterdir()):
        if item.is_symlink():
            raise ValueError(f"Unexpected symlink {item}")
        if item.is_file() and (item.name in files or item.suffix == ".md"):
            shutil.copy2(item, destination / item.name)
        if item.is_dir() and item.name in folders:
            def ignore(folder, names):
                return [n for n in names if n in skip or n.startswith(".env") or
                        (Path(folder) == root / "skills" and n != "tilemap") or
                        Path(n).suffix in {".key", ".asc", ".jks", ".keystore", ".pem", ".p12", ".log", ".apk", ".aab"}
                        or (Path(folder) / n).is_symlink()]
            shutil.copytree(item, destination / item.name, ignore=ignore)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("destination", type=Path)
    p.add_argument("--version", default="0.2.0")
    p.add_argument("--group", default="dev.tilemap")
    p.add_argument("--github", help="Owner/repository, only after confirming the publishing namespace")
    p.add_argument("--developer", help="Public developer name. Defaults to the GitHub owner.")
    args = p.parse_args()
    dest = args.destination.resolve()
    if dest.exists() or dest.is_relative_to(root):
        p.error("Choose a new directory outside this checkout")
    if (root / "gradle/tilemap-release.properties").exists():
        p.error("Start with a development checkout")
    if not re.fullmatch(r"(?:0|[1-9]\d*)(?:\.(?:0|[1-9]\d*)){2}", args.version):
        p.error("Specify a numeric release version")
    if not re.fullmatch(r"[a-z][a-z0-9_]*(?:\.[a-z][a-z0-9_-]*)+", args.group):
        p.error("Invalid Maven group")
    if args.github and not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9-]*/[A-Za-z0-9_-][A-Za-z0-9_.-]*", args.github):
        p.error("Specify a GitHub owner/repository")
    if args.github and args.group == "dev.tilemap":
        p.error("dev.tilemap is reserved for the local rehearsal. Supply the confirmed namespace.")
    owner = args.github.split("/")[0] if args.github else "local-rehearsal"
    if args.github and args.group.startswith("io.github.") and args.group != "io.github." + owner.lower():
        p.error("The io.github namespace must match the repository owner")
    developer = args.developer or owner
    if not re.fullmatch(r"[\w .'-]{1,90}", developer) or any(ord(c) > 65535 for c in developer):
        p.error("Invalid developer name")
    props = dict(group=args.group, version=args.version, owner=owner, developer=developer,
                 repository=("https://github.com/" + args.github if args.github else "https://example.invalid/TileMap"),
                 mode="candidate" if args.github else "rehearsal")
    dest.parent.mkdir(exist_ok=True, parents=True)
    with tempfile.TemporaryDirectory(dir=dest.parent) as temp:
        source = Path(temp) / "checkout"
        if not (root / "study/stage17/export.py").exists():
            source.mkdir()
        materialize(source)
        for file in source.rglob("*"):
            if file.suffix not in {".md", ".py", ".gradle", ".kts", ".xml", ".ps1", ".txt", ".toml"} or not file.is_file():
                continue
            old = file.read_text(encoding="utf8")
            new = coordinates(old, file.relative_to(source), args.group, args.version)
            if new != old:
                file.write_text(new, encoding="utf8", newline="\n")
        meta = source / "gradle/tilemap-release.properties"
        meta.write_bytes("".join(f"{k}={v}\n" for k, v in props.items()).encode("ascii", "backslashreplace"))
        subprocess.run([sys.executable, "-B", source / "tools/check_docs.py"], check=True)
        if dest.exists():
            raise FileExistsError(dest)
        source.rename(dest)
    print("Prepared", args.group, args.version, props["mode"], dest)


if __name__ == "__main__":
    main()
