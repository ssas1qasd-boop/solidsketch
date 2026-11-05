# Host stand-in for the phone's OpenGL drawing of a body (step 6.6f): the app's camera (45 degree perspective, near =
# dist x 0.002, far = dist x 3000), a quantized depth buffer of DEPTH bits (16: the m6.6e app; 24: the m6.6f app), depth
# test GL_LESS, polygon offset (1, 1) as EditorRenderer draws bodies, no back-face culling, the app's mesh shader.
# CULL=1: back faces culled (the m6.6f app, web FrontSide). LOGDEPTH=1: the web build's logarithmic depth (three.js logarithmicDepthBuffer), as the m6.6f app draws.
# Usage: glsim.py <dir> <tag> <out.png> eye_x eye_y eye_z target_x target_y target_z [W H]
import os, sys, numpy as np
from PIL import Image
d, tag, out = sys.argv[1], sys.argv[2], sys.argv[3]
eye = np.array(list(map(float, sys.argv[4:7]))); tg = np.array(list(map(float, sys.argv[7:10])))
W, H = (int(sys.argv[10]), int(sys.argv[11])) if len(sys.argv) > 11 else (900, 720)
cull = os.environ.get('CULL', '0') == '1'; bits = int(os.environ.get('DEPTH', '16')); logd = os.environ.get('LOGDEPTH', '0') == '1'
rd = np.fromfile(d + '/' + tag + '.rd', dtype=np.float32).reshape(-1, 3, 6).astype(np.float64)
dist = np.linalg.norm(tg - eye); n_, f_ = dist * 0.002, dist * 3000
fwd = (tg - eye) / dist; up = [0, 0, 1.0] if abs(fwd[2]) < 0.99 else [0, 1.0, 0]
r = np.cross(fwd, up); r /= np.linalg.norm(r); u = np.cross(r, fwd)
ty = 1 / np.tan(np.radians(45) / 2); tx = ty * H / W
P = rd[:, :, :3] - eye
z = P @ fwd  # view depth
sx = W / 2 + (P @ r) * tx / z * W / 2; sy = H / 2 - (P @ u) * ty / z * H / 2
if logd:  # three.js: gl_FragDepth = log2(1 + w) * logDepthBufFC * 0.5, logDepthBufFC = 2 / log2(far + 1)
    win = np.log2(1 + z) / np.log2(f_ + 1)
else:
    ndc = (f_ + n_) / (f_ - n_) - 2 * f_ * n_ / ((f_ - n_) * z); win = (ndc + 1) / 2
q = float(2 ** bits - 1)
img = np.full((H, W, 3), 240.0); zb = np.full((H, W), np.inf)
L1 = np.array([0.45, -0.6, 0.85]); L1 /= np.linalg.norm(L1); L2 = np.array([-0.6, 0.5, 0.3]); L2 /= np.linalg.norm(L2)
col = np.array([0.36, 0.6, 0.9])
for t in range(len(rd)):
    if min(z[t]) <= n_: continue
    a, b, c = np.stack([sx[t], sy[t], win[t]], axis=-1)
    x0, x1 = max(int(min(a[0], b[0], c[0])), 0), min(int(max(a[0], b[0], c[0])) + 1, W - 1)
    y0, y1 = max(int(min(a[1], b[1], c[1])), 0), min(int(max(a[1], b[1], c[1])) + 1, H - 1)
    if x0 > x1 or y0 > y1: continue
    den = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1])
    if abs(den) < 1e-12: continue
    if cull and den > 0: continue  # wound clockwise on screen (y down): a back face
    # depth slope across the screen (window units per pixel) for glPolygonOffset(1, 1)
    e1, e2 = b - a, c - a; nz = e1[0] * e2[1] - e1[1] * e2[0]
    dzdx = -(e1[1] * e2[2] - e1[2] * e2[1]) / nz; dzdy = -(e1[2] * e2[0] - e1[0] * e2[2]) / nz
    off = max(abs(dzdx), abs(dzdy)) + 1 / q
    X, Y = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
    w0 = ((b[1] - c[1]) * (X - c[0]) + (c[0] - b[0]) * (Y - c[1])) / den
    w1 = ((c[1] - a[1]) * (X - c[0]) + (a[0] - c[0]) * (Y - c[1])) / den
    w2 = 1 - w0 - w1
    m = (w0 >= 0) & (w1 >= 0) & (w2 >= 0)
    if not m.any(): continue
    if logd:  # per-pixel log depth from the perspective-correct view depth
        iz = w0 / z[t, 0] + w1 / z[t, 1] + w2 / z[t, 2]; zz = np.log2(1 + 1 / iz) / np.log2(f_ + 1)
    else:
        zz = w0 * a[2] + w1 * b[2] + w2 * c[2]
    zq = np.floor(np.clip(zz + off, 0, 1) * q + 0.5)
    sub = zb[y0:y1 + 1, x0:x1 + 1]; m &= zq < sub
    if not m.any(): continue
    iz = w0 / z[t, 0] + w1 / z[t, 1] + w2 / z[t, 2]  # perspective-correct normal
    nrm = (w0[..., None] / z[t, 0] * rd[t, 0, 3:] + w1[..., None] / z[t, 1] * rd[t, 1, 3:] + w2[..., None] / z[t, 2] * rd[t, 2, 3:]) / iz[..., None]
    nrm /= np.linalg.norm(nrm, axis=-1, keepdims=True) + 1e-12
    hemi = np.array([0.227, 0.259, 0.314]) * (0.5 - nrm[..., 2:3] * 0.5) + (nrm[..., 2:3] * 0.5 + 0.5)
    light = hemi * 0.55 + np.clip(nrm @ L1, 0, None)[..., None] * 0.5 + np.clip(nrm @ L2, 0, None)[..., None] * 0.18
    sub[m] = zq[m]
    img[y0:y1 + 1, x0:x1 + 1][m] = (col * light * 255)[m]
Image.fromarray(np.clip(img, 0, 255).astype(np.uint8)).save(d + '/' + out)
