"""Summarize external module licenses from published POMs for the four consumers."""
import os, sys, csv, subprocess
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import xml.etree.ElementTree as ET

repo = Path(__file__).resolve().parents[1]
android = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else repo / 'android-only'
cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home()/".gradle"))/"caches/modules-2/files-2.1"
poms = repo / 'build/license-poms'
poms.mkdir(parents=True, exist_ok=True)
groups = {}
for kind, root, graph in [('android', android, 'releaseRuntimeClasspath'),
                          ('desktop', repo / 'desktop-only', 'runtimeClasspath')]:
    for app in (['app','network'] if kind=='android' else ['local','network']):
        file = root/app/'build/graphs'/(graph+'.txt')
        for row in file.read_text().splitlines():
            group, name, version = row.split(':')
            if version != 'unspecified' and group != 'dev.tilemap':
                groups.setdefault(row,set()).add(kind+'-'+app)

def fetch(row):
    group, name, version = row.split(':')
    origin = 'https://dl.google.com/dl/android/maven2' if group.startswith('androidx.') else 'https://repo.maven.apache.org/maven2'
    url = f"{origin}/{group.replace('.', '/')}/{name}/{version}/{name}-{version}.pom"
    pom = next((cache/group/name/version).glob('*/*.pom'), poms / (row.replace(':','-')+'.pom'))
    if not pom.exists():
        data = subprocess.check_output(['curl.exe' if os.name=='nt' else 'curl',
            '-fsSL','--max-time','25','--retry','2',url])
        ET.fromstring(data)
        pom.write_bytes(data)
    tree = ET.parse(pom)
    names = [e.findtext('{*}name', '').strip() for e in tree.findall('./{*}licenses/{*}license')]
    if not names:
        parent = tree.find('./{*}parent')
        if parent is not None:
            parent_id = ':'.join(parent.findtext('{*}'+key) for key in ('groupId','artifactId','version'))
            names = [fetch(parent_id)[1]]
    return row, ' | '.join(names) or 'REVIEW', ', '.join(sorted(groups.get(row, set()))), url

with ThreadPoolExecutor(5) as pool:
    rows = list(pool.map(fetch, sorted(groups)))
with (repo / 'docs/dependencies.csv').open('w', newline='', encoding='utf-8') as out:
    writer = csv.writer(out, lineterminator='\n')
    writer.writerow(['module','licenseFromPom','consumers','pom'])
    writer.writerows(rows)
with (android / 'notices/dependencies.csv').open('w', newline='', encoding='utf-8') as out:
    writer = csv.writer(out, lineterminator='\n')
    writer.writerow(['module','licenseFromPom','consumers','pom'])
    for module, license_name, uses, url in rows:
        apps = ', '.join(app for app in uses.split(', ') if app.startswith('android-'))
        if apps:
            writer.writerow([module, license_name, apps, url])
print(len(rows), 'external Maven coordinates')
for row in rows:
    if 'Apache' not in row[1]:
        print(row[:2])
