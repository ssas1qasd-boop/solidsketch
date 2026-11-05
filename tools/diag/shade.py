# Software rasterizer for host diagnostics (step 6.6e): the app shader (hemisphere light, key and fill lights, body
# colour), the render data of ss_mesh_render_data (.rd), the face of each triangle (.tf, the target tinted orange) and the
# feature edges (.ed, drawn dark; EDGES=0 leaves them out).
# Usage: shade.py <dir> <tag> <out.png> eye_x eye_y eye_z target_x target_y target_z scale [target_face]
# z-buffer rasterizer with the app's shading; optional orange tint for one face (the Move target)
import sys, numpy as np
from PIL import Image
d, tag, out = sys.argv[1], sys.argv[2], sys.argv[3]
ex, ey, ez, tx, ty, tz, scale = map(float, sys.argv[4:11])
target = int(sys.argv[11]) if len(sys.argv) > 11 else -1
rd = np.fromfile(d + '/' + tag + '.rd', dtype=np.float32).reshape(-1, 3, 6).astype(np.float64)
tf = np.fromfile(d + '/' + tag + '.tf', dtype=np.int32)
eye = np.array([ex, ey, ez]); tg = np.array([tx, ty, tz])
f = tg - eye; f /= np.linalg.norm(f); up = [0, 0, 1.0] if abs(f[2]) < 0.99 else [0, 1.0, 0]
r = np.cross(f, up); r /= np.linalg.norm(r); u = np.cross(r, f)
W, H = 800, 640
img = np.full((H, W, 3), 240.0); zb = np.full((H, W), np.inf)
L1 = np.array([0.45, -0.6, 0.85]); L1 /= np.linalg.norm(L1); L2 = np.array([-0.6, 0.5, 0.3]); L2 /= np.linalg.norm(L2)
col = np.array([0.36, 0.6, 0.9]); orange = np.array([1.0, 0.478, 0.0])
P = rd[:, :, :3] - eye
S = np.stack([W / 2 + (P @ r) * scale, H / 2 - (P @ u) * scale, P @ f], axis=-1)
for t in range(len(rd)):
    a, b, c = S[t]
    if min(a[2], b[2], c[2]) <= 0: continue
    x0, x1 = max(int(min(a[0], b[0], c[0])), 0), min(int(max(a[0], b[0], c[0])) + 1, W - 1)
    y0, y1 = max(int(min(a[1], b[1], c[1])), 0), min(int(max(a[1], b[1], c[1])) + 1, H - 1)
    if x0 > x1 or y0 > y1: continue
    den = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1])
    if abs(den) < 1e-12: continue
    X, Y = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
    w0 = ((b[1] - c[1]) * (X - c[0]) + (c[0] - b[0]) * (Y - c[1])) / den
    w1 = ((c[1] - a[1]) * (X - c[0]) + (a[0] - c[0]) * (Y - c[1])) / den
    w2 = 1 - w0 - w1
    m = (w0 >= -1e-6) & (w1 >= -1e-6) & (w2 >= -1e-6)
    if not m.any(): continue
    z = w0 * a[2] + w1 * b[2] + w2 * c[2]
    sub = zb[y0:y1 + 1, x0:x1 + 1]; m &= z < sub
    if not m.any(): continue
    n = w0[..., None] * rd[t, 0, 3:] + w1[..., None] * rd[t, 1, 3:] + w2[..., None] * rd[t, 2, 3:]
    n /= np.linalg.norm(n, axis=-1, keepdims=True) + 1e-12
    hemi = np.array([0.227, 0.259, 0.314]) * (0.5 - n[..., 2:3] * 0.5) + (n[..., 2:3] * 0.5 + 0.5)
    light = hemi * 0.55 + np.clip(n @ L1, 0, None)[..., None] * 0.5 + np.clip(n @ L2, 0, None)[..., None] * 0.18
    cc = col if tf[t] != target else col * 0.4 + orange * 0.6
    sub[m] = z[m]
    img[y0:y1 + 1, x0:x1 + 1][m] = (cc * light * 255)[m]
import os
ef = d + '/' + tag + '.ed'
if os.path.exists(ef) and os.environ.get('EDGES', '1') == '1':
    E = np.fromfile(ef, dtype=np.float32).reshape(-1, 2, 3).astype(np.float64)
    Q = E - eye
    SE = np.stack([W / 2 + (Q @ r) * scale, H / 2 - (Q @ u) * scale, Q @ f], axis=-1)
    for a, b in SE:
        n = int(max(abs(b[0] - a[0]), abs(b[1] - a[1]))) + 2
        for k in range(n + 1):
            p = a + (b - a) * k / n
            x, y = int(p[0]), int(p[1])
            if 0 <= x < W and 0 <= y < H and p[2] <= zb[y, x] + 0.01 * max(p[2], 1e-9):
                img[y, x] = (30, 38, 52)
Image.fromarray(np.clip(img, 0, 255).astype(np.uint8)).save(d + '/' + out)
