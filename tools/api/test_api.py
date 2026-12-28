"""Regression cases for the Kotlin PSI snapshot using the compiler resolved by Gradle."""
import csv
from pathlib import Path
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest

from verify import root, snapshot


class Contract(unittest.TestCase):
    def test_what_changes_the_contract(self):
        with TemporaryDirectory() as temp:
            base = Path(temp)
            parser = base / "tools/api"
            parser.mkdir(parents=True)
            for name in ("ApiSurface.java", "inventory.py"):
                shutil.copyfile(root / "tools/api" / name, parser / name)
            for module in ("tilemap", "tilemap-ktor", "tilemap-roads", "tilemap-editor",
                           "tilemap-location", "tilemap-mbtiles"):
                (base / module / "src/commonMain").mkdir(parents=True)
            source = base / "tilemap/src/commonMain/Test.kt"
            report = base / "out.tsv"

            def collect(data):
                source.write_text(data, encoding="utf8")
                subprocess.run([sys.executable, "-B", parser / "inventory.py", "--output", report, "--snapshot"],
                               check=True)
                with report.open(encoding="utf8", newline="") as f:
                    return list(csv.DictReader(f, delimiter="\t", quoting=csv.QUOTE_NONE))

            code = '''package example
                /** A display policy. */
                class Policy private constructor(private val a: Int) {
                    /** A [name] and an optional [count]. */
                    constructor(name: String, count: Int = 4) : this(count)
                    /** Draw [text]. */
                    fun draw(text: String? = "a  b"): Int = a
                    private fun helper() = 1
                }
                /** Options. */
                enum class Mode { /** First. */ A, /** Second. */ B, }
                internal class Hidden { fun skip(): Int = 1 }
            '''
            first = collect(code)
            self.assertEqual([r["kind"] for r in first], ["class", "constructor", "fun", "class", "entry", "entry"])
            expected = snapshot(first)
            same = code.replace("= a", "= a + 1").replace("helper", "rename").replace("count:", "count :")
            self.assertEqual(expected, snapshot(collect(same)))
            changed = code.replace("= 4", "= 3").replace("a  b", "a b").replace("String?", "String")
            other = collect(changed)
            self.assertNotEqual(first[1]["signature"], other[1]["signature"])
            self.assertIn('"a  b"', first[2]["signature"])
            self.assertNotEqual(first[2]["signature"], other[2]["signature"])
            self.assertNotEqual(expected, snapshot(first[:-2] + first[-2:][::-1]))
            with self.assertRaisesRegex(SystemExit, "missing=count"):
                snapshot(collect(code.replace("[count]", "count")))


if __name__ == "__main__":
    unittest.main()
