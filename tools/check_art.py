#!/usr/bin/env python3
"""Check the vehicle art register and print unresolved model years per series."""
import argparse
import json
import re
from pathlib import Path

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--release', action='store_true', help='require full reviewed coverage')
parser.add_argument('--list', action='store_true', help='list gaps by catalog series')
args = parser.parse_args()
catalog = json.loads((root / 'assets/vehicles/pakistan.json').read_text())
art = json.loads((root / 'assets/vehicles/artwork.json').read_text())


def identity(row):
    return tuple(row[k] for k in ('make', 'model', 'generation', 'market'))


def keys(row):
    return {(*identity(row), year) for year in range(row['from'], row['to'] + 1)}


expected = set().union(*map(keys, catalog))
artwork, approved, models = set(), set(), {}
for item in art:
    name = item['asset']
    coverage = keys(item)
    if not coverage or not coverage <= expected or coverage & artwork:
        raise SystemExit(f'Invalid or ambiguous mapping for {name}')
    if not re.fullmatch(r'[a-z0-9-]+', name) or item['status'] not in ('study', 'verified'):
        raise SystemExit(f'Invalid art registration for {name}')
    if models.setdefault(name, identity(item)[:2]) != identity(item)[:2]:
        raise SystemExit(f'Cannot share a mesh across different models: {name}')
    for ext, magic in [('.glb', b'glTF'), ('.webp', b'RIFF')]:
        path = root / 'web/site/public/models' / (name + ext)
        with path.open('rb') as stream:
            if stream.read(4) != magic or ext == '.webp' and stream.read(8)[4:] != b'WEBP':
                raise SystemExit(f'Invalid artwork file {path}')
    artwork.update(coverage)
    if item['status'] == 'verified':
        review = root / 'assets/vehicles/reviews' / (name + '.md')
        if not review.is_file() or not review.read_text().strip():
            raise SystemExit(f'Missing review evidence for {name}')
        approved.update(coverage)

if args.list:
    for car in catalog:
        missing = sorted(k[-1] for k in keys(car) - approved)
        if missing:
            print(*identity(car), ','.join(map(str, missing)), sep=' | ')
print(f'{len(models)} dedicated models, {len(artwork)} of {len(expected)} series/year combinations with artwork, {len(approved)} approved.')
if args.release and expected != approved:
    raise SystemExit('Vehicle art review incomplete. Run python3 tools/check_art.py --list for outstanding years.')
