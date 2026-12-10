#!/usr/bin/env python3
"""Find Bagsy (the close button) on a raw `adb exec-out screencap` from stdin; print "x y".

The live card redraws twice a second, which keeps uiautomator from ever seeing an idle screen,
so locate him by colour instead: the biggest patch of Bagsy purple in the card's top-right area.
"""
import sys

data = sys.stdin.buffer.read()
w = int.from_bytes(data[0:4], "little")
h = int.from_bytes(data[4:8], "little")
px = data[len(data) - w * h * 4:]
target = (0x99, 0x45, 0xFF)
xs, ys = [], []
for y in range(0, int(h * 0.6), 3):
    row = y * w * 4
    for x in range(int(w * 0.72), w, 3):
        i = row + x * 4
        r, g, b = px[i], px[i + 1], px[i + 2]
        if abs(r - target[0]) < 40 and abs(g - target[1]) < 40 and abs(b - target[2]) < 40:
            xs.append(x)
            ys.append(y)
if len(xs) < 20:
    sys.exit(1)
# The top-most cluster is the card's Bagsy (the bar's rider sits lower and further left).
ys_sorted = sorted(ys)
top = ys_sorted[0]
pts = [(x, y) for x, y in zip(xs, ys) if y < top + h * 0.06]
print(sum(p[0] for p in pts) // len(pts), sum(p[1] for p in pts) // len(pts))
