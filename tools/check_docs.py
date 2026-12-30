"""Validate public entry points and example references without network access."""
from functools import lru_cache
from pathlib import Path
import re
from urllib.parse import unquote, urlsplit

from readme_examples import examples

root = Path(__file__).resolve().parents[1]
pages = """README.md README.ru.md ROADMAP.md SECURITY.md CHANGELOG.md CONTRIBUTING.md
tools/release/README.md docs/api.md docs/image-source.md docs/compatibility.md docs/comparison.md docs/examples.md docs/user-location.md tilemap-editor/README.md
skills/tilemap/SKILL.md""".split()
pages.extend(p.relative_to(root).as_posix() for p in sorted((root / "examples").rglob("*.md"))
             if "build" not in p.relative_to(root).parts)
pages.extend(p.relative_to(root).as_posix() for p in sorted((root / "skills/tilemap/references").glob("*.md")))


def text(path):
    return path.read_text(encoding="utf8")


@lru_cache(None)
def anchors(path):
    headings = re.findall(r"^#{1,6}\s+(.+)$", text(path), re.M)
    return {re.sub(r"[^\w -]", "", title.lower()).replace(" ", "-") for title in headings}


def check_link(page, value):
    link = urlsplit(value)
    if link.scheme == "https":
        return
    target = (page.parent / unquote(link.path)).resolve() if link.path else page
    if link.scheme or link.netloc or not target.is_relative_to(root) or not target.exists():
        raise ValueError(f"{page.name} has an invalid local link {value}")
    if link.fragment and target.suffix == ".md" and unquote(link.fragment) not in anchors(target):
        raise ValueError(f"{page.name} has a missing heading {value}")


def main():
    files = examples()
    links = 0
    for path in pages:
        page = root / path
        content = re.sub(r"^(~~~|\x60{3})[^\n]*\n.*?^\1$", "", text(page), flags=re.S | re.M)
        for value in re.findall(r"\]\(([^)\s]+)\)", content) + re.findall(r'<img src="([^"]+)"', content):
            check_link(page, value)
            links += 1
    archive = "https://github.com/sworduck/TileMap/releases/download/v0.2.0/TileMap-0.2.0-api.zip"
    for path in ("README.md", "README.ru.md", "docs/api.md"):
        if f"]({archive})" not in text(root / path):
            raise ValueError(f"Missing direct download of the versioned API reference in {path}")
    for readme in pages[:2]:
        if "(skills/tilemap/SKILL.md)" not in text(root / readme):
            raise ValueError(f"Missing skill entry point in {readme}")
        for module in ("tilemap", "tilemap-ktor", "tilemap-roads", "tilemap-editor", "tilemap-mbtiles", "tilemap-location"):
            central = f"https://central.sonatype.com/artifact/io.github.sworduck/{module}/0.2.0"
            dependency = f'implementation("io.github.sworduck:{module}:0.2.0")'
            if not any(central in line and dependency in line for line in text(root / readme).splitlines()):
                raise ValueError(f"Missing Maven Central link or coordinate for {module} in {readme}")
    media = root / "docs/media"
    for name, magic in (("river.gif", b"GIF89a"), ("offline.png", b"\x89PNG\r\n\x1a\n"),
                        ("editor.png", b"\x89PNG\r\n\x1a\n")):
        if not (media / name).read_bytes().startswith(magic):
            raise ValueError(f"Missing or invalid preview {name}")
        for path in pages[:2]:
            if f'docs/media/{name}' not in text(root / path):
                raise ValueError(f"Missing {name} from {path}")
    print(f"Checked {len(pages)} documentation pages, {links} links, {len(files)} Kotlin samples and 3 previews")


if __name__ == "__main__":
    main()
