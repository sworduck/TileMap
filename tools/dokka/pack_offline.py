"""Make a versioned offline API archive from the TileMap-Dokka artifact of the release commit."""
import argparse
import base64
import json
from pathlib import Path, PurePosixPath
import re
from zipfile import ZipFile, ZIP_DEFLATED

root = Path(__file__).resolve().parents[2]

# Dokka fetches these two resources even on file://. Keep the original parsers
# and supply the exact same response bytes without requiring an HTTP server.
resources = {
    "scripts/navigation-loader.js": ("navigation.html", "text"),
    "scripts/main.js": ("scripts/pages.json", "json"),
}


def bundle_script(script, resource, method, payload):
    pattern = r'fetch\([^\n]*?' + re.escape(resource) + r'[^\n]*?\)(?=\s*\.then\()'
    requests = re.findall(pattern, script)
    if len(requests) != 1 or method + "()" not in script:
        raise ValueError(f"Review the Dokka loader for {resource}")
    inline = "Promise.resolve(new Response(" + json.dumps(payload) + "))"
    return "// Modified by TileMap to embed " + resource + " for offline use.\n" + script.replace(requests[0], inline)


def embed_offline_assets(files):
    for script, (resource, method) in resources.items():
        files[script] = bundle_script(files[script].decode(), resource, method, files[resource].decode()).encode()
    # Chromium treats local SVG masks as cross-origin even when both files are siblings.
    style = "ui-kit/ui-kit.min.css"
    masks = re.compile(rb"url\(\.\./(images/[\w-]+\.svg)\)")
    def embed(match):
        svg = files[match[1].decode()]
        return b"url(data:image/svg+xml;base64," + base64.b64encode(svg) + b")"
    files[style] = b"/* TileMap: embed offline SVG icons. */\n" + masks.sub(embed, files[style])


def pack(artifact, version, destination):
    if not re.fullmatch(r"\d+\.\d+\.\d+", version):
        raise ValueError("Expected a release version such as 0.1.0")
    name = f"TileMap-{version}-api.zip"
    destination.mkdir(parents=True, exist_ok=True)
    with ZipFile(artifact) as source:
        files = {}
        for entry in source.infolist():
            if entry.is_dir():
                continue
            path = entry.filename
            if (PurePosixPath(path).is_absolute() or ".." in PurePosixPath(path).parts
                    or "\\" in path or ":" in path or path in files):
                raise ValueError(f"Unexpected path {path}")
            data = source.read(entry)
            if path.endswith(".html") and path != "navigation.html":
                text = data.decode("utf8")
                label = re.search(r'id="library-version">\s*([^<\s]+)', text)
                if not label or label[1] not in (version, version + "-SNAPSHOT"):
                    raise ValueError(f"Check version of {path}")
                data = (text[:label.start(1)] + version + text[label.end(1):]).encode("utf8")
            files[path] = data
    embed_offline_assets(files)
    index = files["index.html"].decode()
    for page in ("-tile-map", "-osm-map", "remember-mb-tiles", "remember-roads",
                 "remember-android-location", "-line-editor-map"):
        if f'/{page}.html"' not in index:
            raise ValueError(f"Missing module entry point {page}")
    for item in json.loads(files["scripts/pages.json"]):
        if item["location"].split("#")[0] not in files:
            raise ValueError(f"Invalid search result {item['location']}")
    for path in ("LICENSE", "NOTICE", "LICENSES/Apache-2.0.txt"):
        files[path] = (root / path).read_bytes()
    with ZipFile(destination / name, "x", compression=ZIP_DEFLATED) as output:
        for path, data in sorted(files.items()):
            output.writestr(path, data)
    print(destination / name)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("artifact", type=Path)
    parser.add_argument("--version", required=True)
    parser.add_argument("--output", type=Path, default=root / "build/distributions")
    args = parser.parse_args()
    pack(args.artifact, args.version, args.output)
