"""Build and verify a Central-layout ZIP locally. This command never uploads data."""
from contextlib import contextmanager
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
from zipfile import ZipFile, ZIP_DEFLATED

root = Path(__file__).resolve().parents[2]
shared = ("tilemap", "tilemap-ktor", "tilemap-editor", "tilemap-roads")
adapters = ("tilemap-mbtiles", "tilemap-location")
names = {m + s for m in shared for s in ("", "-android", "-desktop")} | set(adapters)
checksums = ("md5", "sha1", "sha256", "sha512")


def require(condition, message):
    if not condition:
        raise ValueError(message)


def digest(data, kind):
    # MD5/SHA-1 are legacy Central sidecar formats. Verification also uses SHA-256 and OpenPGP.
    return hashlib.new(kind, data, usedforsecurity=False).hexdigest()


def local_path(base, relative):
    path = (base / relative).resolve()
    require(path.is_relative_to(base) and path.is_file(), f"Missing file or unsafe path {relative}")
    return path


def metadata(meta, pom, module, folder):
    group, version = meta["group"], meta["version"]
    tree = ET.parse(pom)
    for tag, expected in (("groupId", group), ("artifactId", module), ("version", version),
                          ("url", meta["repository"]), ("developers/developer/id", meta["owner"]),
                          ("scm/url", meta["repository"]), ("scm/tag", "v" + version)):
        require(tree.findtext("./{*}" + tag.replace("/", "/{*}")) == expected, f"{module} has wrong {tag}")
    for tag in ("name", "description", "licenses/license/name", "developers/developer/name",
                "scm/connection", "scm/developerConnection"):
        require(tree.findtext("./{*}" + tag.replace("/", "/{*}")), f"{module} lacks {tag}")
    for dep in tree.findall(".//{*}dependency"):
        target = dep.findtext("{*}groupId")
        if target == group:
            require(dep.findtext("{*}version") == version and dep.findtext("{*}artifactId") in names,
                    f"{module} has an invalid local dependency")
        require(group == "dev.tilemap" or target != "dev.tilemap", "Stale group in POM")
    info = pom.with_suffix(".module")
    for item in (pom, info):
        require(b"-SNAPSHOT" not in item.read_bytes(), f"Snapshot in {item}")
    data = json.loads(info.read_bytes())
    comp = data["component"]
    require(comp["group"] == group and comp["version"] == version, f"{module} component mismatch")
    require(comp["module"] in {module, module.removesuffix("-desktop").removesuffix("-android")},
            f"{module} unexpected parent")
    for entry in [comp] + [v["available-at"] for v in data["variants"] if "available-at" in v]:
        if "url" in entry:
            target = entry["module"]
            require(target in names and entry["group"] == group and entry["version"] == version,
                    f"Invalid platform reference in {module}")
            require((info.parent / entry["url"]).resolve() == folder / target / version / f"{target}-{version}.module",
                    f"Invalid metadata reference in {module}")
    for variant in data["variants"]:
        for f in variant.get("files", []):
            item = local_path(info.parent, f["url"])
            require(digest(item.read_bytes(), "sha256") == f["sha256"], f"Gradle digest mismatch {item.name}")
        for dep in variant.get("dependencies", []):
            if dep["group"] == group:
                require(dep["module"] in names and dep["version"].get("requires") == version,
                        f"Wrong module dependency in {module}")
            require(group == "dev.tilemap" or dep["group"] != "dev.tilemap", "Stale group in metadata")


def stage(repo, docs, target, meta):
    version = meta["version"]
    require(re.fullmatch(r"[a-z][\w-]*(\.[a-z][\w-]*)+", meta["group"]), "Check group")
    require(re.fullmatch(r"\d+\.\d+\.\d+", version), "Check release version")
    path = Path(*meta["group"].split("."))
    folder = (repo / path).resolve()
    require(folder.is_relative_to(repo), "Maven path escapes repository")
    require({f.parent.parent.name for f in folder.glob(f"*/{version}/*.pom")} == names,
            "Expected exactly 14 Maven publications")
    index = local_path(docs, "index.html").read_text(encoding="utf8")
    require(version in index and "SNAPSHOT" not in index and "remember-mb-tiles.html" in index,
            "Regenerate the Dokka reference for the release")
    javadoc = target.parent / "docs.jar"
    with ZipFile(javadoc, "w", ZIP_DEFLATED) as jar:
        for f in sorted(docs.rglob("*")):
            if f.is_file():
                require(f.resolve() == f, "Unexpected symlink in Dokka")
                jar.write(f, f.relative_to(docs).as_posix())
    for name in sorted(names):
        stem = f"{name}-{version}"
        src = folder / name / version
        dest = target / path / name / version
        dest.mkdir(parents=True)
        metadata(meta, src / (stem + ".pom"), name, folder)
        ext = ".aar" if name.endswith("-android") or name in adapters else ".jar"
        suffixes = [".pom", ".module", "-sources.jar", ext]
        if name in shared:
            suffixes.append("-kotlin-tooling-metadata.json")
        for suffix in suffixes:
            p = local_path(src, stem + suffix)
            require(p.stat().st_size and p == src / p.name, "Unexpected publication file")
            shutil.copyfile(p, dest / p.name)
        shutil.copyfile(javadoc, dest / (stem + "-javadoc.jar"))
    return sorted(p for p in target.rglob("*") if p.is_file())


def gpg_path(gpg, path):
    # The MSYS build bundled with Git for Windows expects /c/... for its
    # agent socket and its input files. Native GnuPG uses Windows paths.
    sibling = Path(gpg).with_name("msys-2.0.dll")
    if os.name == "nt" and sibling.is_file():
        return subprocess.check_output([str(sibling.with_name("cygpath.exe")), "-u", str(path)],
                                       text=True).strip()
    return str(path)


@contextmanager
def signer(gpg, fingerprint, ephemeral):
    command = [gpg, "--batch", "--no-tty", "--no-auto-key-retrieve"]
    with tempfile.TemporaryDirectory() as td:
        if ephemeral:
            # This isolated, short-lived test key is never imported into the user's keyring.
            command += ["--homedir", gpg_path(gpg, td)]
            subprocess.run(command + ["--pinentry-mode", "loopback", "--passphrase", "",
                           "--quick-generate-key", "TileMap rehearsal <test@example.invalid>",
                           "rsa3072", "sign", "1d"], check=True)
            listing = subprocess.check_output(command + ["--with-colons", "--list-secret-keys"], text=True)
            fingerprint = next(line.split(":")[9] for line in listing.splitlines() if line.startswith("fpr:"))
        require(re.fullmatch(r"[0-9A-F]{40}|[0-9A-F]{64}", fingerprint), "Use a full signing-key fingerprint")
        try:
            yield command, fingerprint
        finally:
            if ephemeral:
                conf = Path(gpg).with_name("gpgconf.exe" if os.name == "nt" else "gpgconf")
                if conf.is_file():
                    subprocess.run([conf, "--homedir", gpg_path(gpg, td), "--kill", "all"], check=True)


def sign(files, command, fingerprint):
    for item in files:
        asc = item.with_name(item.name + ".asc")
        subprocess.run(command + ["--armor", "--detach-sign", "--local-user", fingerprint + "!",
                       "--output", gpg_path(command[0], asc), gpg_path(command[0], item)], check=True)
        status = subprocess.check_output(command + ["--status-fd=1", "--verify", gpg_path(command[0], asc), gpg_path(command[0], item)],
                                         text=True, stderr=subprocess.PIPE)
        require(f"[GNUPG:] VALIDSIG {fingerprint} " in status, f"Signer mismatch {item.name}")
        data = item.read_bytes()
        for kind in checksums:
            item.with_name(item.name + "." + kind).write_text(digest(data, kind), encoding="ascii")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--repo", type=Path, required=True)
    p.add_argument("--output", type=Path, required=True)
    p.add_argument("--gpg", default="gpg")
    mode = p.add_mutually_exclusive_group(required=True)
    mode.add_argument("--rehearse", action="store_true")
    mode.add_argument("--fingerprint", help="Full fingerprint of a configured release signing key")
    args = p.parse_args()
    meta = dict(line.split("=", 1) for line in (root / "gradle/tilemap-release.properties").read_text().splitlines())
    if args.rehearse:
        require(args.output.name.endswith("-TEST-ONLY.zip"), "Mark rehearsal bundles with -TEST-ONLY.zip")
    else:
        require(meta["mode"] == "candidate" and meta["repository"].startswith("https://github.com/")
                and meta["group"] != "dev.tilemap", "Configure a confirmed publisher before signing")
    require(not args.output.exists(), "Choose a fresh output path")
    gpg = shutil.which(args.gpg)
    require(gpg, "Install GnuPG or pass --gpg")
    subprocess.run([sys.executable, "-B", root / "tools/check_licenses.py", args.repo], check=True)
    args.output.parent.mkdir(exist_ok=True, parents=True)
    with tempfile.TemporaryDirectory(dir=args.output.parent) as td:
        stage_dir = Path(td).resolve() / "repository"
        files = stage(args.repo.resolve(), root / "build/dokka/html", stage_dir, meta)
        with signer(gpg, (args.fingerprint or "").upper(), args.rehearse) as (cmd, fingerprint):
            sign(files, cmd, fingerprint)
        tmp = stage_dir.parent / "bundle.zip"
        with ZipFile(tmp, "w", ZIP_DEFLATED) as bundle:
            for f in sorted(stage_dir.rglob("*")):
                if f.is_file():
                    bundle.write(f, f.relative_to(stage_dir).as_posix())
        with ZipFile(tmp) as z:
            require(z.testzip() is None and len(z.namelist()) == len(files) * 6, "Invalid ZIP contents")
            for item in files:
                name = item.relative_to(stage_dir).as_posix()
                for kind in checksums:
                    require(z.read(name + "." + kind).decode() == digest(z.read(name), kind), name)
        tmp.rename(args.output)
    print("Verified", len(names), "publications,", len(files), "signatures and", len(files) * 4, "checksums")
    print("Local rehearsal only" if args.rehearse else "Signed locally, no upload", args.output)


if __name__ == "__main__":
    main()
