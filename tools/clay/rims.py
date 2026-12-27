"""The openings and seams of the app's own hull and canopy against their outlines in the drawing set, in mm on the outline's plane.
python3 rims.py <drawing set folder> <the app's bodies>: writes holes.txt there (measure leaves those places out of the plain skin)."""
import sys, numpy as np
from up import load
S = load(sys.argv[1] + '/generator/v2/ship.pkl'); A = sys.argv[2]
P = [p for p in S['pages'] if 'on plane y = 120' in p['en'] or 'on plane z = 80' in p['en']]
KIND = {'Front window': 'canopy', 'Side window': 'canopy'}; GROOVE = ('Front window', 'Side window', 'Side eye: outer', 'Front hull seam', 'Rear hull seam')
def sharp(name, deg=8):  # the middle and ends of every edge where the skin breaks
    T = np.loadtxt(f'{A}/{name}.txt').reshape(-1, 3, 3); k = np.round(T.reshape(-1, 3), 4); u, i = np.unique(k, axis=0, return_inverse=True); f = i.reshape(-1, 3)
    n = np.cross(u[f[:, 1]] - u[f[:, 0]], u[f[:, 2]] - u[f[:, 0]]); l = np.linalg.norm(n, axis=1); ok = l > 1e-9; f = f[ok]; n = n[ok] / l[ok, None]
    e = np.sort(np.concatenate([f[:, [0, 1]], f[:, [1, 2]], f[:, [2, 0]]]), axis=1); t = np.tile(np.arange(len(f)), 3); o = np.lexsort((e[:, 1], e[:, 0])); e, t = e[o], t[o]
    s = np.flatnonzero((e[:-1] == e[1:]).all(1)); d = (n[t[s]] * n[t[s + 1]]).sum(1); s = s[d < np.cos(np.radians(deg))]
    q, first, many = np.unique(e, axis=0, return_index=True, return_counts=True); s = np.concatenate([s, first[many == 1]])  # beside a sliver of no area the other face is gone: the break is there
    a, b = u[e[s, 0]], u[e[s, 1]]
    m = np.maximum(1, (np.linalg.norm(b - a, axis=1) / .05).astype(int)); return np.concatenate([a[i] + (b[i] - a[i]) * np.linspace(0, 1, m[i] + 1)[:, None] for i in range(len(a))])
def dense(c, step=.05): d = np.roll(c, -1, 0) - c; return np.concatenate([c[i] + d[i] * np.arange(0, 1, step / max(step, np.linalg.norm(d[i])))[:, None] for i in range(len(c))])
def to(a, b):  # from every a to the nearest b
    b = b[np.argsort(b[:, 0])]; r = np.full(len(a), 9.)
    for i, p in enumerate(a): lo, hi = np.searchsorted(b[:, 0], (p[0] - 2, p[0] + 2)); r[i] = min(9., np.sqrt(((b[lo:hi] - p) ** 2).sum(1)).min()) if hi > lo else 9.
    return r
E_ = {n: sharp(n) for n in ('hull', 'canopy')}; out = []; worst = 0
print('== openings and seams of the app\'s own bodies against the drawing\'s outlines, mm on the outline\'s plane')
for p in P:
    name = p['en'].split(' on plane')[0]; body = KIND.get(name, 'hull'); g = name.startswith(GROOVE); c = np.asarray(p['shapes'][0][3], float); y = p['base'] == 'Front'; q = dense(c)
    out.append(f"{body} {'y' if y else 'z'} {'groove' if g else 'opening'} {len(c)} " + ' '.join('%.4f %.4f' % tuple(x) for x in c))
    for side in (-1, 1):
        R = E_[body]; z = R[(R[:, 1] * side > 0) & (True if y else R[:, 2] > 0)] if y else R[R[:, 2] > 0]
        r = np.c_[z[:, 0], z[:, 2]] if y else np.c_[z[:, 0], z[:, 1] * side]; d = to(q, r)
        # a groove has a sharp bottom line in its middle: that line is what is measured
        print('%-32s %-6s %s  mean %.3f  95%% %.3f  worst %.3f  at %.1f %.1f' % (name, body, 'left ' if side < 0 else 'right', d.mean(), np.sort(d)[int(.95 * (len(d) - 1))], d.max(), *q[d.argmax()])); worst = max(worst, d.max())
open(A + '/holes.txt', 'w').write('\n'.join(out) + '\n'); print('worst of all %.3f' % worst)
