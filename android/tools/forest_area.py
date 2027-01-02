#!/usr/bin/env python3
"""Outline of the forest area (all compartments together) for the "only inside the forest" live record.

Reads assets/map/compartments.js and writes the same outline to the two places that use it:
  android/app/src/main/assets/forest-area.txt   (ForestArea.java)
  apps-script/LiveRecord.gs, the FOREST line    (inForest)
Run it again after the compartment map changes:  pip install shapely && python3 android/tools/forest_area.py
One line per ring, in Google's "encoded polyline" format (5 decimals); a ring inside another one is a hole.
"""
import json, math, pathlib, re
from shapely.geometry import Polygon, shape
from shapely.ops import unary_union
import shapely

ROOT = pathlib.Path(__file__).resolve().parents[2]
KX, KY = math.cos(math.radians(16.4)) * 111320, 110600   # degrees to metres, near enough for Amrabad
CLOSE, SIMPLIFY, MIN_HOLE = 30, 20, 10_000               # m, m, m2: gaps between the drawn compartments are not "outside"


def encode(ring):
    out, last = [], (0, 0)
    for x, y in ring:
        p = (round(y / KY * 1e5), round(x / KX * 1e5))
        for a, b in zip(p, last):
            v = a - b
            v = ~(v << 1) if v < 0 else v << 1
            while v >= 0x20:
                out.append(chr((0x20 | (v & 0x1f)) + 63)); v >>= 5
            out.append(chr(v + 63))
        last = p
    return ''.join(out)


src = (ROOT / 'assets/map/compartments.js').read_text()
data = json.loads(src[src.index('{'):src.rindex('}') + 1])
parts = [shapely.transform(shape(f['geometry']), lambda c: c * [KX, KY]).buffer(0) for f in data['features']]
area = unary_union(parts).buffer(CLOSE).buffer(-CLOSE).simplify(SIMPLIFY)
rings = []
for p in getattr(area, 'geoms', [area]):
    rings.append(p.exterior.coords)
    rings += [h.coords for h in p.interiors if Polygon(h).area > MIN_HOLE]
lines = [encode(r) for r in rings]
(ROOT / 'android/app/src/main/assets/forest-area.txt').write_text('\n'.join(lines) + '\n')
gs = ROOT / 'apps-script/LiveRecord.gs'
text = gs.read_text()
line = 'var FOREST = ' + json.dumps('\n'.join(lines)) + ';'
text, n = re.subn(r'^var FOREST = .*$', lambda m: line, text, flags=re.M)
assert n == 1, 'FOREST line not found in LiveRecord.gs'
gs.write_text(text)
print(f'{len(rings)} rings, {sum(len(r) for r in rings)} points, {round(area.area / 1e6)} km2, {len(line)} characters')
