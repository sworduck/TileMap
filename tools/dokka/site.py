"""Assemble a versioned static site from pinned release ZIPs and an optional local preview."""
import argparse
import hashlib
import html
from pathlib import Path
from zipfile import ZipFile
from check_links import Page, check, repair
from pack_offline import embed_offline_assets, resources
import shutil
import tempfile

RELEASES = {
    "0.2.0": "f9167fd8434cd671d01738a98a6361a10976eb54c7373f3c50bccbfc4074eb6b",
    "0.1.1": "f99fdc8f33a0e461c62576d7f83451c93225cbd5972bd4e5fc876de6ba9e5309",
    "0.1.0": "30a8cd530245ac45d424c88022f773930ec465bb874b259398e7ce52a22e71f7",
}
START = [
    ("TileMap", "dev.tilemap/-tile-map", "place-picker"),
    ("OsmMap", "dev.tilemap/-osm-map", "quick-start"),
    ("rememberRoads", "dev.tilemap.roads/remember-roads", "roads"),
    ("LineEditorMap", "dev.tilemap.editor/-line-editor-map", "simple-editor"),
    ("rememberMbTiles", "dev.tilemap/remember-mb-tiles", "mbtiles"),
    ("rememberAndroidLocation", "dev.tilemap.location/remember-android-location", "user-location"),
]


def prepare_preview(target):
    # The release ZIPs are already self-contained. Make development search work over file:// too.
    paths = set(resources) | {item[0] for item in resources.values()} | {"ui-kit/ui-kit.min.css"}
    paths.update(file.relative_to(target).as_posix() for file in (target / "images").glob("*.svg"))
    files = {name: (target / name).read_bytes() for name in paths}
    embed_offline_assets(files)
    for name in [*resources, "ui-kit/ui-kit.min.css"]:
        (target / name).write_bytes(files[name])


def stage(site, version, folder):
    target = site / "api" / version
    if version == "next":
        shutil.copytree(folder, target)
        prepare_preview(target)
    else:
        archive = folder / f"TileMap-{version}-api.zip"
        if hashlib.sha256(archive.read_bytes()).hexdigest() != RELEASES[version]:
            raise ValueError(f"Incorrect release ZIP for {version}")
        # Only extract the exact pinned release in a fresh staging directory.
        with ZipFile(archive) as z:
            z.extractall(target)
    print("Repaired grouped function links", repair(target))
    check(target)
    return target


def build(archives, out, preview):
    if out.exists():
        raise ValueError(f"Choose a new directory for the site, found {out}")
    out.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=out.parent) as tmp:
        site = Path(tmp) / "site"
        versions = list(RELEASES) + (["next"] if preview else [])
        for v in versions:
            target = stage(site, v, preview if v == "next" else archives)
            choices = []
            for other in versions:
                href = f"../{other}/index.html"
                title = "Development" if other == "next" else other
                choices.append(f'<strong>{title}</strong>' if v == other else f'<a href="{href}">{title}</a>')
            links = []
            demos = START + ([("rememberImageTileSource", "dev.tilemap/remember-image-tile-source", "floor-plan")] if v in ("next", "0.2.0") else [])
            for name, page, demo in demos:
                path = f"-tile-map/{page}.html"
                if not (target / path).is_file():
                    raise ValueError(path)
                link = f'<a href="{path}">{name}</a>'
                if demo:
                    link += f' · <a href="https://github.com/sworduck/TileMap/tree/main/examples/{demo}">example</a>'
                links.append(link)
            content = (f'<nav style="padding:16px;line-height:1.8" aria-label="API versions">'
                       f'<a href="../../index.html">TileMap API</a> &nbsp; ' + " · ".join(choices)
                       + "<br>" + " &nbsp; / &nbsp; ".join(links) + "</nav>")
            # Insert inside the scrollable document, without modifying scripts or search metadata.
            index = target / "index.html"
            text = index.read_text(encoding="utf8")
            pos = text.index("<h1")
            index.write_text(text[:pos] + content + text[pos:], encoding="utf8")
        home = (Path(__file__).parent / "site.html").read_text(encoding="utf8")
        cards = []
        for v in versions:
            name = "Development · unreleased" if v == "next" else "TileMap " + v
            direct = f'<a href="api/{v}/index.html">{html.escape(name)}</a>'
            if v != "next":
                direct += f' <a class="zip" href="https://github.com/sworduck/TileMap/releases/download/v{v}/TileMap-{v}-api.zip">Offline ZIP</a>'
            cards.append("<li>" + direct + "</li>")
        (site / "index.html").write_text(home.replace("<!--VERSIONS-->", "".join(cards)), encoding="utf8")
        (site / ".nojekyll").touch()
        for page in [site / "index.html", *site.glob("api/*/index.html")]:
            for ref in Page(page.read_text(encoding="utf8")).refs:
                if ref.startswith(("https:", "http:", "#", "data:")):
                    continue
                path = (page.parent / ref.split("#")[0]).resolve()
                if not path.is_relative_to(site.resolve()) or not path.is_file():
                    raise ValueError(ref)
        site.rename(out)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archives", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--preview", type=Path, help="Include a separately labelled unreleased build")
    args = parser.parse_args()
    build(args.archives, args.output, args.preview)
