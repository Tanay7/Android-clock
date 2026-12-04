# Rasterises timezone-boundary-builder (timezones-with-oceans) into assets/tzgrid.bin.
# Usage: python3 scripts/make-tzgrid.py combined-with-oceans.json app/src/main/assets/tzgrid.bin   (needs Pillow)
import json, struct, sys
from PIL import Image, ImageDraw
W, H = 7200, 3600                      # 0.05° cells
cell = 360.0 / W
data = json.load(open(sys.argv[1]))
names = sorted({f['properties']['tzid'] for f in data['features']})
idx = {n: i for i, n in enumerate(names)}
polys = []
for f in data['features']:
    g = f['geometry']; z = idx[f['properties']['tzid']]
    rings = [g['coordinates']] if g['type'] == 'Polygon' else g['coordinates']
    for p in rings:
        ext = p[0]
        a = 0.0
        for i in range(len(ext) - 1):
            a += ext[i][0] * ext[i + 1][1] - ext[i + 1][0] * ext[i][1]
        polys.append((abs(a) / 2, z, ext))
polys.sort(key=lambda t: -t[0])         # big first: enclaves land on top of the zone around them
NONE = len(names)
img = Image.new('I', (W, H), NONE)
d = ImageDraw.Draw(img)
for _, z, ext in polys:
    pts = [((x + 180) / cell - 0.5, (90 - y) / cell - 0.5) for x, y in ext]
    if len(pts) >= 3: d.polygon(pts, fill=z)
px = img.load()
def varint(n, out):
    while True:
        b = n & 0x7F; n >>= 7
        if n: out.append(b | 0x80)
        else: out.append(b); return
out = bytearray(b'TZG1') + struct.pack('>ii', W, H) + struct.pack('>i', len(names))
for n in names:
    b = n.encode(); out += struct.pack('>H', len(b)) + b
for y in range(H):
    runs = []; prev = None; ln = 0
    for x in range(W):
        v = px[x, y]
        if v == prev: ln += 1
        else:
            if prev is not None: runs.append((ln, prev))
            prev, ln = v, 1
    runs.append((ln, prev))
    row = bytearray(); varint(len(runs), row)
    for ln, v in runs: varint(ln, row); varint(v, row)
    out += row
open(sys.argv[2], 'wb').write(out)
print(len(names), 'zones', len(out), 'bytes')
