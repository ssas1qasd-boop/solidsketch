import gzip, json, sys, math
import numpy as np
from PIL import Image, ImageDraw
h = json.loads(gzip.open(sys.argv[1]).read())
bodies = [(np.array(b['shape']['vp']).reshape(-1, 3), np.array(b['shape']['tv']).reshape(-1, 3), b['color']) for b in h['doc']['bodies']]
views = {'Top': ((1,0,0),(0,1,0),(0,0,1)), 'Front': ((1,0,0),(0,0,1),(0,-1,0)), 'Side (Right)': ((0,1,0),(0,0,1),(1,0,0))}
r3 = 1/math.sqrt(3); b = np.array([r3,-r3,r3]); rr = np.cross([0,0,1], b); rr /= np.linalg.norm(rr); views['Isometric'] = (tuple(rr), tuple(np.cross(b, rr)), tuple(b))
W, H = 520, 520
tiles = []
for name, (R, U, B) in views.items():
    R, U, B = map(np.array, (R, U, B))
    allp = np.vstack([v for v, _, _ in bodies])
    xs, ys = allp @ R, allp @ U
    s = 0.9 * min(W / (xs.max() - xs.min()), H / (ys.max() - ys.min())); cx, cy = (xs.max() + xs.min()) / 2, (ys.max() + ys.min()) / 2
    wpp = 1 / s
    img = Image.new('RGB', (W, H), (238, 241, 245)); d = ImageDraw.Draw(img, 'RGBA')
    polys = []
    for v, t, col in bodies:
        P = v[t]; n = np.cross(P[:, 1] - P[:, 0], P[:, 2] - P[:, 0]); n /= np.linalg.norm(n, axis=1)[:, None] + 1e-30
        vis = n @ B > 0
        light = np.minimum(0.45 + 0.55 * np.abs(n @ B), 1.0)
        base = np.array([(col >> 16) & 255, (col >> 8) & 255, col & 255])
        depth = (P @ B).mean(axis=1)
        for i in np.nonzero(vis)[0]:
            c = tuple(int(x) for x in base * light[i])
            pts = [((p @ R - cx) * s + W / 2, H / 2 - (p @ U - cy) * s) for p in P[i]]
            polys.append((depth[i], pts, c))
        # feature edges (dihedral over 35 deg) and the renderer's fade
        e = {}
        for k, tri in enumerate(t):
            for a, c2 in ((0, 1), (1, 2), (2, 0)):
                key = tuple(sorted((tri[a], tri[c2]))); e.setdefault(key, []).append(k)
        fe = [key for key, ks in e.items() if len(ks) == 2 and n[ks[0]] @ n[ks[1]] < math.cos(math.radians(35))]
        L = sum(np.linalg.norm(v[a] - v[c2]) for a, c2 in fe)
        bb = v.max(0) - v.min(0); dd = sorted(bb, reverse=True)
        px = dd[0] * dd[1] / max(L, 1e-9) / wpp
        alpha = min(max((px - 1.5) / 6.5, 0.2), 1.0)
        fe = [key for key in fe if any(vis[k] for k in e[key])]  # only edges of faces turned to the viewer
        bodies_edges = (fe, v, alpha)
        polys.append((1e9, bodies_edges, None))
    polys.sort(key=lambda q: q[0])
    for dep, pts, c in polys:
        if c is None:
            fe, v, alpha = pts
            for a, c2 in fe:
                p1, p2 = v[a], v[c2]
                d.line([((p1 @ R - cx) * s + W / 2, H / 2 - (p1 @ U - cy) * s), ((p2 @ R - cx) * s + W / 2, H / 2 - (p2 @ U - cy) * s)], fill=(38, 43, 52, int(255 * alpha)), width=1)
        else:
            d.polygon(pts, fill=c)
    d.text((8, 8), f"{name} (orthographic) - edge alpha {alpha:.2f}", fill=(20, 20, 20))
    tiles.append(img)
out = Image.new('RGB', (W * 2, H * 2), 'white')
for i, im in enumerate(tiles): out.paste(im, ((i % 2) * W, (i // 2) * H))
out.save(sys.argv[2]); print('ok')
