"""Check offline navigation and repair the grouped listIterator anchors emitted by Dokka."""
from html.parser import HTMLParser
import json
from pathlib import Path
import posixpath
import re
from urllib.parse import unquote, urlsplit


class Page(HTMLParser):
    def __init__(self, data):
        super().__init__()
        self.ids, self.refs = set(), []
        self.feed(data)
        self.close()

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        if a.get("id"):
            self.ids.add(a["id"])
        if tag == "a" and a.get("name"):
            self.ids.add(a["name"])
        field = "href" if tag in ("a", "link") else "src" if tag in ("img", "script") else None
        if field and a.get(field):
            self.refs.append(a[field])


def repair(folder):
    # Dokka groups both inherited signatures under one id, but links each overload separately.
    # Restrict the workaround to this group and only rewrite absent same-page fragments.
    file = folder / "-tile-map/dev.tilemap.roads/-road-items/index.html"
    if not file.exists():
        return 0
    text = file.read_text(encoding="utf8")
    page = Page(text)
    group = re.search(r'<a [^>]*anchor-label="listIterator"[^>]*id="([^"]+)"[^>]*>', text)
    if not group:
        return 0
    end = text.find('anchor-label="', group.end())
    body = text[group.end():end if end >= 0 else len(text)]
    changed = 0

    def redirect(match):
        nonlocal changed
        target = match.group(1)
        if target in page.ids or unquote(target) in page.ids:
            return match.group()
        changed += 1
        return 'href="index.html#' + group[1] + '"'

    updated = re.sub(r'href="index[.]html#(-?\d+%2FFunctions%2F-?\d+)"', redirect, body)
    if changed:
        file.write_text(text[:group.end()] + updated + text[group.end() + len(body):], encoding="utf8")
    return changed


def check(folder):
    pages = {p.relative_to(folder).as_posix(): Page(p.read_text(encoding="utf8"))
             for p in folder.rglob("*.html")}
    if "index.html" not in pages:
        raise ValueError("Missing index.html")
    files = {p.relative_to(folder).as_posix() for p in folder.rglob("*") if p.is_file()}
    errors = []
    entries = json.loads((folder / "scripts/pages.json").read_text(encoding="utf8"))
    refs = [(path, ref) for path, page in pages.items() for ref in page.refs]
    refs.extend(("index.html", entry["location"]) for entry in entries)
    fragments = 0
    for path, ref in refs:
        url = urlsplit(ref)
        if url.netloc or url.scheme:
            continue
        dest = posixpath.normpath(posixpath.join(posixpath.dirname(path), unquote(url.path))) if url.path else path
        if dest not in files:
            errors.append((path, ref))
        elif url.fragment and dest in pages:
            fragments += 1
            ids = pages[dest].ids
            if url.fragment not in ids and unquote(url.fragment) not in ids:
                errors.append((path, ref))
    if errors:
        raise ValueError(f"{len(errors)} broken local references, first failures {errors[:6]}")
    print(f"{folder.name} · {len(pages)} pages, {fragments} fragments, {len(entries)} search entries")


if __name__ == "__main__":
    import sys
    check(Path(sys.argv[1]))
