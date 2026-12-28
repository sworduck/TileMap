"""Verify Kotlin source docs, the six modules' public source archives and consumer call sites."""
import argparse
import csv
from pathlib import Path
import subprocess
import sys
from zipfile import ZipFile

root = Path(__file__).resolve().parents[2]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--output", type=Path, default=root/"build/api/api.tsv")
parser.add_argument("--repo", type=Path, help="Published local Maven root for the source and KDoc comparison")
args = parser.parse_args()
output = args.output.resolve()
repo = args.repo.resolve() if args.repo else None
modules = ("tilemap","tilemap-ktor","tilemap-roads","tilemap-editor","tilemap-mbtiles","tilemap-location")
subprocess.run([sys.executable,"-B",str(root/"tools/api/inventory.py"),"--output",str(output)],
               cwd=root, check=True)
with output.open(encoding="utf8",newline="") as source:
    rows=list(csv.DictReader(source,delimiter="\t"))
if {r["module"] for r in rows}!=set(modules):
    raise SystemExit("Incomplete module inventory")
errors=[]
for r in rows:
    if r["kdoc"]!="yes" or r["params_without_reference"]!="-":
        errors.append(f"{r['file']}:{r['line']} {r['name']} KDoc={r['kdoc']} missing={r['params_without_reference']}")
if errors:
    raise SystemExit("\n".join(errors))
for m in modules:
    api=[r for r in rows if r["module"]==m]
    print(m,len(api),"declarations,",sum(int(r["parameters"]) for r in api),"parameters")
    if repo is None:
        continue
    android_only=m in modules[-2:]
    for suffix in (("",) if android_only else ("","-android","-desktop")):
        folder=repo/"dev/tilemap"/(m+suffix)/"0.1.0-SNAPSHOT"
        jar,=folder.glob("*-sources.jar")
        with ZipFile(jar) as archive:
            for file in sorted({row["file"] for row in api}):
                path=Path(file)
                source_set=path.parts[2]
                if not android_only and source_set!="commonMain" and not suffix.startswith("-"+source_set.removesuffix("Main")):
                    continue
                entry=("" if android_only else source_set+"/")+path.relative_to(Path(m,"src",source_set,"kotlin")).as_posix()
                if archive.read(entry).decode("utf8").replace("\r\n","\n")!=(root/path).read_text(encoding="utf8"):
                    raise SystemExit(f"{jar.name} does not match {file}")
    print(m,"source archives match")
subprocess.run([sys.executable,"-B","consumer-tests/check_docs.py",*(["--repo",str(repo)] if repo else [])],
               check=True,cwd=root)
print(f"PASS {len(rows)} declarations. Compiled examples are checked by consumer-tests/contracts/verify_consumers.py.")
