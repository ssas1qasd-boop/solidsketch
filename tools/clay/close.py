"""close.txt: a camera close to every opening and seam of the finished ship, for the film's result pictures. python3 close.py <the app's hull.txt>"""
import sys, os, re, math, numpy as np
H = os.path.dirname(os.path.abspath(__file__)); V = np.loadtxt(sys.argv[1]).reshape(-1, 3); step = 0; plane = ''; pts = None; out = []
for l in open(H + '/film.txt'):
    m = re.match(r'say (\d+)/', l)
    if m:
        step = int(m[1]); y = re.search(r'plane ([yz]) = ', l); plane = y[1] if y else plane
        if '|Project' in l and step >= 18:
            lo, hi = pts.min(0), pts.max(0); c = (lo + hi) / 2; w = max(hi[0] - lo[0], (hi[1] - lo[1]) / 1.5, 7) * (1.6 if plane == 'z' and hi[0] - lo[0] < 9 else 1.15)
            if plane == 'y': near = V[(abs(V[:, 0] - c[0]) < 4) & (abs(V[:, 2] - c[1]) < 4) & (V[:, 1] < 0)]; at = np.array([c[0], near[:, 1].min(), c[1]]); d = np.array([-.25, -1, .3 if c[1] > -5 else -.9])
            else: near = V[(abs(V[:, 0] - c[0]) < 4) & (abs(V[:, 1] - c[1]) < 4)]; at = np.array([c[0], c[1], near[:, 2].max()]); d = np.array([-.25, -.45, 1])
            dist = max(60, 3.8 * w); fov = 2 * math.degrees(math.atan(w / .7 / .45 / 2 / dist)); e = at + d / np.linalg.norm(d) * dist
            out.append(f'{step} ' + ' '.join('%.3f' % x for x in (*e, *at, fov)))
    if l.startswith('taps '): pts = np.array([[float(x) for x in t.split(',')[:2]] for t in l.split()[1:]])
open(H + '/close.txt', 'w').write('\n'.join(out) + '\n'); print('\n'.join(out))
