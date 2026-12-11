#!/usr/bin/env python3
"""Find the hold-to-zip track on a raw `adb exec-out screencap` from stdin; print "x y" of its centre.

The track is the only full-width bar drawn in SurfaceHi (#1B2430) on the bag page, so look for the
band of rows where that colour spans most of the screen width. Exits 1 if it isn't on screen.
"""
import sys

data = sys.stdin.buffer.read()
w = int.from_bytes(data[0:4], "little")
h = int.from_bytes(data[4:8], "little")
px = data[len(data) - w * h * 4:]
target = (0x1B, 0x24, 0x30)
rows = []
for y in range(0, h, 2):
    row = y * w * 4
    n = 0
    for x in range(0, w, 4):
        i = row + x * 4
        if abs(px[i] - target[0]) < 6 and abs(px[i + 1] - target[1]) < 6 and abs(px[i + 2] - target[2]) < 6:
            n += 1
    if n > (w // 4) * 0.55:
        rows.append(y)
if len(rows) < 8:
    sys.exit(1)
# Take the first band of consecutive rows (the track), not stray matches further down.
band = [rows[0]]
for y in rows[1:]:
    if y - band[-1] > 6:
        break
    band.append(y)
if len(band) < 8:
    sys.exit(1)
print(w // 2, (band[0] + band[-1]) // 2)
