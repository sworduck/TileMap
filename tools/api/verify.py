"""Check the public Kotlin source contract alongside the existing Android and Desktop ABI gates."""
import argparse
import csv
from collections import Counter
import difflib
from pathlib import Path
import subprocess
import sys

here = Path(__file__).resolve().parent
root = here.parents[1]
baseline = here / "source-api.tsv"


def snapshot(rows):
    # Declaration order within an enum is observable. File and line are diagnostic only.
    result = []
    ordinals = Counter()
    errors = []
    for row in rows:
        if row["kdoc"] != "yes" or row["params_without_reference"] != "-":
            errors.append(f"{row['file']}:{row['line']} {row['name']} KDoc={row['kdoc']} "
                          f"missing={row['params_without_reference']}")
        key = (row["module"], row["package"], row["owner"])
        kind = row["kind"]
        if kind == "entry":
            kind += f"[{ordinals[key]:03}]"
            ordinals[key] += 1
        result.append("\t".join((*key, kind, row["name"], row["signature"])))
    if errors:
        raise SystemExit("\n".join(errors))
    return "module\tpackage\towner\tkind\tname\tsignature\n" + "\n".join(sorted(result)) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, help="Also compare local Maven source JARs with this checkout")
    parser.add_argument("--update", action="store_true", help="Replace the baseline after approval of API changes")
    args = parser.parse_args()
    out = root / "build/api"
    out.mkdir(exist_ok=True, parents=True)
    details = out / "inventory.tsv"
    subprocess.run([sys.executable, "-B", "tools/api/inventory.py", "--snapshot", "--output", details],
                   cwd=root, check=True)
    with details.open(encoding="utf8", newline="") as f:
        rows = list(csv.DictReader(f, delimiter="\t", quoting=csv.QUOTE_NONE))
    actual = snapshot(rows)
    if args.repo:
        subprocess.run([sys.executable, "-B", "tools/api/docs.py", "--repo", args.repo.resolve(),
                        "--output", out / "public.tsv"], cwd=root, check=True)
    if args.update:
        baseline.write_bytes(actual.encode("utf8"))
    expected = baseline.read_text(encoding="utf8")
    if expected != actual:
        print("".join(difflib.unified_diff(expected.splitlines(True), actual.splitlines(True),
                                           fromfile=baseline.name, tofile="current", n=1)))
        raise SystemExit("Kotlin source API changed. Review compatibility before --update.")
    for name in sorted({r["module"] for r in rows}):
        group = [r for r in rows if r["module"] == name]
        print(name, len(group), "declarations,", sum(int(r["parameters"]) for r in group), "parameters")
    print("PASS", len(rows), "declarations,", sum(int(r["parameters"]) for r in rows), "parameters")


if __name__ == "__main__":
    main()
