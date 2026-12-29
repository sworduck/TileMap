"""Fast release-tool checks. Run from the root, no credentials or network needed."""
from pathlib import Path
import json
import tempfile
import unittest
from bundle import local_path, metadata, names
from prepare import coordinates


class ReleaseTests(unittest.TestCase):
    def test_packages_stay_put(self):
        sample = '''import dev.tilemap.OsmMap
implementation("dev.tilemap:tilemap-ktor:0.1.0-SNAPSHOT")
filter { includeGroup("dev.tilemap") }
'''
        result = coordinates(sample, Path("tilemap-editor/README.md"), "io.github.example", "1.2.3")
        self.assertIn("import dev.tilemap.OsmMap", result)
        self.assertIn('"io.github.example:tilemap-ktor:1.2.3"', result)
        self.assertIn('includeGroup("io.github.example")', result)
        self.assertEqual(14, len(names))

    def test_versioned_skill_keeps_development_coordinates(self):
        document = "dev.tilemap:tilemap:0.1.0-SNAPSHOT and io.github.sworduck:tilemap:0.1.0"
        path = Path("skills/tilemap/references/setup.md")
        self.assertEqual(document, coordinates(document, path, "io.github.sworduck", "0.1.0"))

    def test_source_paths(self):
        text = 'maven = repo / "dev/tilemap"\nsource = module / "kotlin/dev/tilemap"'
        result = coordinates(text, Path("consumer-tests/prepare.py"), "io.github.example", "1.2.3")
        self.assertIn('repo / "io/github/example"', result)
        self.assertIn('module / "kotlin/dev/tilemap"', result)

    def test_candidate_paths_in_example_tools(self):
        root = Path(__file__).resolve().parents[2]
        for relative in ("tools/android_bundle.py", "tools/ci/examples/geometry-editor/verify_variants.py"):
            with self.subTest(relative=relative):
                tool = (root / relative).read_text(encoding="utf8")
                if (root / "gradle/tilemap-release.properties").exists():
                    props = (root / "gradle/tilemap-release.properties").read_text(encoding="ascii").splitlines()
                    group = dict(line.split("=", 1) for line in props)["group"]
                    converted = tool
                else:
                    group = "io.github.example"
                    converted = coordinates(tool, Path(relative), group, "1.2.3")
                self.assertIn('"repository/' + group.replace(".", "/") + '"', converted)
                if relative.endswith("verify_variants.py"):
                    self.assertIn('"dev/tilemap/editor/"', converted)

    def test_adapter_path(self):
        source = 'Path("dev/tilemap/tilemap-mbtiles")'
        result = coordinates(source, Path("consumer-tests/mbtiles/prepare.py"), "io.github.example", "1.2.3")
        self.assertEqual('Path("io/github/example/tilemap-mbtiles")', result)

    def test_reject_cross_directory_reference(self):
        with tempfile.TemporaryDirectory() as td:
            target = Path(td).resolve()
            (target / "artifact").mkdir()
            (target / "other").write_bytes(b"outside")
            with self.assertRaises(ValueError):
                local_path(target / "artifact", "../other")

    def test_tampered_publication(self):
        meta = dict(group="io.github.example", owner="example", version="1.2.3", repository="https://example.org/a")
        with tempfile.TemporaryDirectory() as td:
            folder = Path(td).resolve()
            pom = folder / "tilemap.pom"
            pom.write_text("""<project><groupId>io.github.example</groupId><artifactId>tilemap</artifactId>
                <version>1.2.3</version><name>Map</name><description>Test</description>
                <licenses><license><name>MIT</name></license></licenses>
                <url>https://example.org/a</url><developers><developer><name>example</name>
                <id>example</id></developer></developers><scm><url>https://example.org/a</url>
                <tag>v1.2.3</tag><connection>git</connection><developerConnection>git</developerConnection>
                </scm></project>""")
            pom.with_suffix(".module").write_text(json.dumps({
                "component": {"group": meta["group"], "module": "tilemap", "version": meta["version"]},
                "variants": [{"files": [{"url": "binary.jar", "sha256": "0" * 64}]}]}))
            (folder / "binary.jar").write_bytes(b"modified")
            with self.assertRaisesRegex(ValueError, "digest mismatch"):
                metadata(meta, pom, "tilemap", folder)


if __name__ == "__main__":
    unittest.main()
