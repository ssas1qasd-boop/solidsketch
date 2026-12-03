#!/usr/bin/env python3
"""SKILLS-LOOP step 3: docs/ai/bolt-compare.png = the owner's bolt.mp4 (left) next to the emulator bolt run (right).
Usage: python3 scripts/bolt_compare.py <emulator-out dir> [out.png]
Left: frames of tests/ai/bolt/bolt.mp4 at the head, thread, nut and final steps. Right: the emulator shots of run 1
(chat, front, side, iso) and the ai-measure line of each run."""
import os, re, subprocess, sys, tempfile
from PIL import Image, ImageDraw, ImageFont
out_dir = sys.argv[1]; dst = sys.argv[2] if len(sys.argv) > 2 else "docs/ai/bolt-compare.png"
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
f = ImageFont.truetype(FONT, 22); fb = ImageFont.truetype(FONT, 28)
H = 640
def fit(im): return im.resize((int(im.width * H / im.height), H))
tmp = tempfile.mkdtemp()
left = []
for t in (5, 60, 100, 128):
    p = os.path.join(tmp, f"r{t}.png")
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-ss", str(t), "-i", "tests/ai/bolt/bolt.mp4", "-frames:v", "1", p], check=True)
    left.append((f"owner's video {t} s", fit(Image.open(p).convert("RGB"))))
right = []
for n in ("bolt-1-2-chat", "bolt-1-3-front", "bolt-1-3-side", "bolt-1-3-iso"):
    p = os.path.join(out_dir, "shots", n + ".png")
    if os.path.exists(p): right.append(("emulator: " + n.split("-")[-1], fit(Image.open(p).convert("RGB"))))
meas = []
for line in open(os.path.join(out_dir, "steps.md"), encoding="utf-8"):
    if "ai-measure" in line: meas += [re.sub(r"\s+", " ", m).replace(" bbox", ":") for m in re.findall(r"(?:Bolt|Nut) \d+ bbox [^;·]+", line)]
cw = max(im.width for _, im in left + right) + 20
rows = max(len(left), len(right))
W = cw * 2 + 40; Ht = 80 + rows * (H + 50) + 60 + 30 * len(meas)
img = Image.new("RGB", (W, Ht), "white"); d = ImageDraw.Draw(img)
d.text((20, 8), "Left: owner's bolt.mp4", fill="black", font=fb); d.text((20, 38), "Right: emulator + real Gemma 4 E2B (CPU)", fill="black", font=fb)
for col, items in ((0, left), (1, right)):
    for i, (cap, im) in enumerate(items):
        x = 20 + col * (cw + 20); y = 80 + i * (H + 50)
        d.text((x, y), cap, fill="black", font=f); img.paste(im, (x, y + 30))
y = 80 + rows * (H + 50) + 10
d.text((20, y), "ai-measure, 3 runs (truth: bolt 10789.5, nut 1464.6, z 40..47):", fill="black", font=f); y += 30
for i, m in enumerate(meas):
    d.text((20, y), f"run {i // 2 + 1}: {m}", fill="black", font=f); y += 30
img.save(dst); print(dst, img.size)
