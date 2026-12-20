#!/usr/bin/env python3
"""Make the offline colour satellite map of Amrabad Tiger Reserve from Sentinel-2 (assets/s2/{z}/{x}/{y}.webp).

Usage: sentinel2_atr.py <repo>/assets/map <output dir>      (needs: pip install rasterio pillow numpy)

Source: Copernicus Sentinel-2 L2A true-colour (TCI, 10 m) scenes of 6 Feb 2025, cloud-free over ATR, read
straight from the public AWS "sentinel-cogs" bucket. Copernicus Sentinel data is free and open (attribution:
"Contains modified Copernicus Sentinel data 2025"). Zoom 14 (about 9 m per pixel) tiles touching the core
or buffer boundary (+~1 km) are rendered from the scenes; zoom 9-13 are made by shrinking them.
"""
import math, os, sys, time
from multiprocessing import Pool
import numpy as np
import rasterio
from rasterio.enums import Resampling
from rasterio.transform import from_bounds
from rasterio.warp import reproject
from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import cartosat_atr as ca   # boundary rings and tile tests

BASE = '/vsicurl/https://sentinel-cogs.s3.us-west-2.amazonaws.com/sentinel-s2-l2a-cogs/44/'
SCENES = ['Q/KD/2025/2/S2B_44QKD_20250206_0_L2A', 'Q/LD/2025/2/S2B_44QLD_20250206_0_L2A',
          'P/KC/2025/2/S2B_44PKC_20250206_0_L2A', 'P/LC/2025/2/S2B_44PLC_20250206_0_L2A']
ZMAX, ZMIN, QUALITY = 14, 9, 72
os.environ.setdefault('GDAL_DISABLE_READDIR_ON_OPEN', 'EMPTY_DIR')
os.environ.setdefault('CPL_VSIL_CURL_ALLOWED_EXTENSIONS', '.tif')

_src = None


def merc(lon, lat):
    return lon * 20037508.34 / 180, math.log(math.tan((90 + lat) * math.pi / 360)) * 6378137


def stretch_table():
    """One contrast stretch for all bands (2nd-99th percentile of the scenes, keeps the colours true) with a little gamma."""
    vals = [[], [], []]
    for s in SCENES:
        with rasterio.open(BASE + s + '/TCI.tif', overview_level=3) as d:
            a = d.read()
            m = a.any(0)
            for b in range(3):
                vals[b].append(a[b][m])
    v = np.concatenate([np.concatenate(vals[b]) for b in range(3)])
    lo, hi = np.percentile(v, 2), np.percentile(v, 99)
    x = np.clip((np.arange(256) - lo) / max(hi - lo, 1), 0, 1) ** 0.9
    return [(x * 255).astype(np.uint8)] * 3


def init(lut):
    global _src, _lut
    _src = [rasterio.open(BASE + s + '/TCI.tif') for s in SCENES]
    _lut = lut


def render(job):
    z, x, y, out = job
    b = ca.tile_box(z, x, y)
    (l, bm), (r, tp) = merc(b[0], b[1]), merc(b[2], b[3])
    img = np.zeros((3, 256, 256), np.uint8)
    for s in _src:
        a = np.zeros((3, 256, 256), np.uint8)
        for attempt in range(4):   # reads go over the internet: retry a dropped request
            try:
                reproject(rasterio.band(s, [1, 2, 3]), a, dst_transform=from_bounds(l, bm, r, tp, 256, 256),
                          dst_crs='EPSG:3857', resampling=Resampling.bilinear, src_nodata=0, dst_nodata=0)
                break
            except Exception:
                if attempt == 3:
                    raise
                time.sleep(2 + 3 * attempt)
        m = a.any(0)
        img[:, m] = a[:, m]
    alpha = img.any(0)
    if not alpha.any():
        return 0
    for c in range(3):
        img[c] = _lut[c][img[c]]
    rgba = np.dstack([img.transpose(1, 2, 0), (alpha * 255).astype(np.uint8)])
    save(Image.fromarray(rgba, 'RGBA'), out, z, x, y)
    return 1


def save(im, out, z, x, y):
    d = os.path.join(out, str(z), str(x))
    os.makedirs(d, exist_ok=True)
    if im.getchannel('A').getextrema()[0] == 255:
        im = im.convert('RGB')
    im.save(os.path.join(d, f'{y}.webp'), 'WEBP', quality=QUALITY, method=6)


def tiles(z, rs, touches):
    lons = [p[0] for r in rs for p in r]
    lats = [p[1] for r in rs for p in r]
    n = 2 ** z
    ty = lambda la: int((1 - math.log(math.tan(math.radians(la)) + 1 / math.cos(math.radians(la))) / math.pi) / 2 * n)
    for x in range(int((min(lons) - .02 + 180) / 360 * n), int((max(lons) + .02 + 180) / 360 * n) + 1):
        for y in range(ty(max(lats) + .02), ty(min(lats) - .02) + 1):
            if touches(ca.tile_box(z, x, y)):
                yield x, y


def main(mapdir, out):
    rs = ca.rings(os.path.join(mapdir, 'core.js')) + ca.rings(os.path.join(mapdir, 'buffer.js'))

    def touches(box):
        x0, y0, x1, y1 = box[0] - ca.MARGIN, box[1] - ca.MARGIN, box[2] + ca.MARGIN, box[3] + ca.MARGIN
        for r in rs:
            if any(ca.inside(cx, cy, r) for cx, cy in ((x0, y0), (x1, y0), (x0, y1), (x1, y1))):
                return True
            if any(ca.seg_hits_box(r[i - 1], r[i], x0, y0, x1, y1) for i in range(1, len(r))):
                return True
        return False

    lut = stretch_table()
    jobs = [(ZMAX, x, y, out) for x, y in tiles(ZMAX, rs, touches)]
    with Pool(8, initializer=init, initargs=(lut,)) as p:
        done = sum(p.imap_unordered(render, jobs, chunksize=4))
    print(f'zoom {ZMAX}: {done} tiles')
    for z in range(ZMAX - 1, ZMIN - 1, -1):
        n = 0
        for x, y in tiles(z, rs, touches):
            canvas = Image.new('RGBA', (512, 512))
            have = False
            for dx in (0, 1):
                for dy in (0, 1):
                    f = os.path.join(out, str(z + 1), str(2 * x + dx), f'{2 * y + dy}.webp')
                    if os.path.exists(f):
                        canvas.paste(Image.open(f).convert('RGBA'), (dx * 256, dy * 256))
                        have = True
            if have:
                save(canvas.resize((256, 256), Image.LANCZOS), out, z, x, y)
                n += 1
        print(f'zoom {z}: {n} tiles')
    size = sum(os.path.getsize(os.path.join(dp, f)) for dp, _, fs in os.walk(out) for f in fs)
    print(f'Sentinel-2: {size / 1e6:.1f} MB in {out}')


if __name__ == '__main__':
    main(*sys.argv[1:3])
