"""Look up the TileMap 0.1.0 public Kotlin surface without Gradle or network access."""
import argparse
import csv
from difflib import get_close_matches
from pathlib import Path
import sys


def symbol(row):
    return ".".join(filter(None, (row["owner"], row["name"])))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("query", help="Declaration or Owner.member, e.g. TileMapState.animateTo")
    parser.add_argument("--find", action="store_true", help="Search signature text including parameter names")
    parser.add_argument("--module", help="Limit results to an artifact such as tilemap-ktor")
    args = parser.parse_args()
    query = args.query.strip().casefold()
    if not query:
        parser.error("Specify a nonempty name")
    path = Path(__file__).resolve().parents[1] / "references/api.tsv"
    with path.open(encoding="utf8", newline="") as source:
        rows = [r for r in csv.DictReader(source, delimiter="\t", quoting=csv.QUOTE_NONE)
                if not args.module or r["module"] == args.module]
    if args.find:
        matches = [r for r in rows if query in r["signature"].casefold()]
    else:
        matches = [r for r in rows if query in (symbol(r).casefold(), r["name"].casefold())]
        # Kotlin names that differ only in case must remain distinguishable.
        exact = [r for r in matches if args.query.strip() in (symbol(r), r["name"])]
        matches = exact or matches
    if not matches:
        names = sorted({symbol(r) for r in rows})
        near = get_close_matches(query, [n.casefold() for n in names], n=3)
        suggestions = [n for n in names if n.casefold() in near]
        print("No matching declaration in this index.", file=sys.stderr)
        if suggestions:
            print("Similar names:", ", ".join(suggestions), file=sys.stderr)
        return 1
    for row in matches:
        print(f'{row["module"]} | {row["package"]} | {symbol(row)}')
        print(row["signature"])
    return 0


if __name__ == "__main__":
    sys.exit(main())
