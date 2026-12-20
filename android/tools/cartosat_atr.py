#!/usr/bin/env python3
"""Copy the Cartosat tiles that cover Amrabad Tiger Reserve into the APK's offline assets.

Usage: cartosat_atr.py <atr-rofr checkout>/cartosat <repo>/assets/map <output dir>

Source: the RoFR site's Cartosat-1 layer (cartosat/{z}/{x}/{y}.webp, zoom 9-15, ISRO/NRSC).
Kept: every tile that touches the core (PA) or buffer boundary, grown by MARGIN degrees (about 1 km).
The app serves them for https://atrdbms.github.io/atr-rofr/cartosat/... (OfflineCache), so the
dashboard map and the RoFR module both show them without internet.
"""
import json, math, os, shutil, sys

MARGIN = 0.01  # degrees, about 1.1 km


def rings(js_file):
    s = open(js_file, encoding='utf-8').read()
    fc = json.loads(s[s.index('=') + 1:].strip().rstrip(';'))
    out = []
    for f in fc['features']:
        g = f['geometry']
        polys = g['coordinates'] if g['type'] == 'MultiPolygon' else [g['coordinates']]
        out += [p[0] for p in polys]  # outer rings only: core.js has the buffer cut out as holes
    return out


def inside(x, y, ring):
    c = False
    j = len(ring) - 1
    for i in range(len(ring)):
        xi, yi = ring[i][0], ring[i][1]
        xj, yj = ring[j][0], ring[j][1]
        if (yi > y) != (yj > y) and x < (xj - xi) * (y - yi) / (yj - yi) + xi:
            c = not c
        j = i
    return c


def seg_hits_box(a, b, x0, y0, x1, y1):
    """Liang-Barsky clip: does segment a-b cross the box?"""
    dx, dy = b[0] - a[0], b[1] - a[1]
    t0, t1 = 0.0, 1.0
    for p, q in ((-dx, a[0] - x0), (dx, x1 - a[0]), (-dy, a[1] - y0), (dy, y1 - a[1])):
        if p == 0:
            if q < 0:
                return False
        else:
            t = q / p
            if p < 0:
                t0 = max(t0, t)
            else:
                t1 = min(t1, t)
            if t0 > t1:
                return False
    return True


def tile_box(z, x, y):
    n = 2 ** z
    lat = lambda yy: math.degrees(math.atan(math.sinh(math.pi - 2 * math.pi * yy / n)))
    return x / n * 360 - 180, lat(y + 1), (x + 1) / n * 360 - 180, lat(y)


def main(src, mapdir, out):
    rs = rings(os.path.join(mapdir, 'core.js')) + rings(os.path.join(mapdir, 'buffer.js'))
    bb = [(min(p[0] for p in r), min(p[1] for p in r), max(p[0] for p in r), max(p[1] for p in r)) for r in rs]

    def touches(box):
        x0, y0, x1, y1 = box[0] - MARGIN, box[1] - MARGIN, box[2] + MARGIN, box[3] + MARGIN
        for r, b in zip(rs, bb):
            if b[2] < x0 or b[0] > x1 or b[3] < y0 or b[1] > y1:
                continue
            if any(inside(cx, cy, r) for cx, cy in ((x0, y0), (x1, y0), (x0, y1), (x1, y1))):
                return True
            if any(seg_hits_box(r[i - 1], r[i], x0, y0, x1, y1) for i in range(1, len(r))):
                return True
        return False

    n = size = 0
    for z in sorted(os.listdir(src)):
        if not z.isdigit():
            continue
        for x in os.listdir(os.path.join(src, z)):
            for f in os.listdir(os.path.join(src, z, x)):
                y = f.split('.')[0]
                if not (x.isdigit() and y.isdigit()) or not touches(tile_box(int(z), int(x), int(y))):
                    continue
                d = os.path.join(out, z, x)
                os.makedirs(d, exist_ok=True)
                shutil.copyfile(os.path.join(src, z, x, f), os.path.join(d, f))
                n += 1
                size += os.path.getsize(os.path.join(d, f))
    print(f'Cartosat: {n} tiles, {size / 1e6:.1f} MB copied to {out}')
    if n == 0:
        sys.exit('no Cartosat tiles copied')


if __name__ == '__main__':
    main(*sys.argv[1:4])
