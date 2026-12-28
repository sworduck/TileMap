"""Record SHA-256 only for TileMap snapshots just built by this checkout."""
from pathlib import Path
import argparse
import runpy

root = Path(__file__).resolve().parents[1]
maven = root / "android-only/repository"
pin = runpy.run_path(str(root / "consumer-tests/prepare.py"))["write_verification"]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--standalone-tesm", type=Path, help="Separate tesmcomposemap checkout containing tilemap-repo")
args = parser.parse_args()


def update(project, platform, repository):
    modules = {base + suffix for base in ("tilemap", "tilemap-ktor") for suffix in ("", "-" + platform)}
    pin(project, template=project / "gradle/verification-metadata.xml", local_repo=repository, allowed=modules)
    print(project.name, "pinned", len(modules), "local modules")


if args.standalone_tesm:
    update(args.standalone_tesm, "android", args.standalone_tesm / "tilemap-repo")
else:
    for name, platform in (("android-only", "android"), ("desktop-only", "desktop"), ("tesmcomposemap", "android")):
        update(root / name, platform, maven)
