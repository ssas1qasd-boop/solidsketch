# M10 K3 golden: the deformer gestures of videos 02, 03, 05-08, 19 (v_box.py) run on the HTML; after each gesture the
# state and the column's ring corners (from __ss.faces(): side quad i*4+k starts at ring i corner k; the top ring is the
# last quads' 4th corners) are kept. The native op parameters are fitted from the HTML's state arrays (off, scl, Rm,
# wave, Lc, bendTot) and written with the rings to tests/sky/golden/k3_<case>.json and sscore/src/sky_golden_k3.inc.
# Native = prototype x 10 mm, (x, y, z) -> (x, -z, y). Ring corner k = section point SG[k] = (a, b) on (u, v) = (X, Y).
import json, math, os, sys
from lib import *

C = 'c'
N = 240
r = Rec()
def P(t): return r.ev(f"__ss.P({t})")
def Wd(): return r.ev("__ss.W()")
def S(): return r.ev("__ss.getState()")
def setup(view=(0.7, 0.35, 9)):
    r.load(); r.key('b'); r.wait(900); r.ev(f"__ss.view({view[0]},{view[1]},{view[2]})"); r.wait(200)
def circle(cx, cy, rad, turns, a0=0, n=None):
    n = n or int(48 * turns)
    return [[cx + rad * math.cos(a0 + 2 * math.pi * turns * k / n), cy + rad * math.sin(a0 + 2 * math.pi * turns * k / n)] for k in range(n + 1)]
def lerp(a, b, n): return [[a[0] + (b[0] - a[0]) * k / n, a[1] + (b[1] - a[1]) * k / n] for k in range(n + 1)]
def multi(fs, steps, dt=18):
    for k in range(1, steps + 1):
        for i, a, b in fs: r.E(C, 'pointermove', i, a[0] + (b[0] - a[0]) * k / steps, a[1] + (b[1] - a[1]) * k / steps)
        r.wait(dt)
SG = [[1, 1], [-1, 1], [-1, -1], [1, -1]]
def rings():
    F = r.ev("__ss.faces().map(f=>f.q)")
    out = []
    for i in range(N + 1):
        for k in range(4):
            q = F[i * 4 + k][0] if i < N else F[(N - 1) * 4 + k][3]
            out.append([i / N, SG[k][0], SG[k][1], 10 * q[0], -10 * q[2], 10 * q[1]])
    return out
def nat(v): return [v[0], -v[2], v[1]]  # proto vector -> native (for the column: u = X, v = Y, t = Z)

TWIST, TAPER, NECK, WAVE, PUSH, BEND, STRETCH, SPIN = 1, 2, 3, 4, 5, 6, 7, 8
def op(t, region=(), p=(), axis=(0, 0, 1)):  # native op row: type, region[4], p[8], axis t[3]
    return [t] + list(region) + [0] * (4 - len(region)) + list(p) + [0] * (8 - len(p)) + list(axis)
cases = {}

def fit_gauss(scl, base):  # scl = base * (1 + (k-1) exp(-((s-tc)/0.1)^2)) -> tc, k
    f = [scl[i] / base[i] - 1 for i in range(N + 1)]
    i0 = max(range(N + 1), key=lambda i: abs(f[i]))
    best = None
    for j in range(-20000, 20001):
        tc = i0 / N + j / 2000000
        e = [math.exp(-(((i / N - tc) / 0.1) ** 2)) for i in range(N + 1)]
        km1 = sum(a * b for a, b in zip(f, e)) / sum(b * b for b in e)
        res = sum((a - km1 * b) ** 2 for a, b in zip(f, e))
        if best is None or res < best[0]: best = (res, tc, km1 + 1)
    return best[1], best[2], best[0]

def fit_push(d, pins, tguess):  # d[i] = v * prof(i/N, ta) -> ta (both ends pinned), v
    def prof(s, ta):
        if pins == 3:
            g = lambda x: 1 - (1 - x) * (1 - x)
            return g(s / ta) if s <= ta else g((1 - s) / (1 - ta))
        if pins == 1: return s / ta
        if pins == 2: return (1 - s) / (1 - ta)
        return 1
    tas = [0.08 + j * (0.84 / 8400) for j in range(8401)] if pins == 3 else [tguess]
    def solve(ta):
        pr = [prof(i / N, ta) for i in range(N + 1)]
        pp = sum(x * x for x in pr)
        v = [sum(d[i][c] * pr[i] for i in range(N + 1)) / pp for c in range(2)]
        return sum((d[i][c] - v[c] * pr[i]) ** 2 for i in range(N + 1) for c in range(2)), ta, v
    best = min((solve(ta) for ta in tas), key=lambda q: q[0])
    if pins == 3:  # refine around the best
        lo, hi = best[1] - 1e-4, best[1] + 1e-4
        best = min((solve(lo + (hi - lo) * j / 2000) for j in range(2001)), key=lambda q: q[0])
    return best

def spin():
    setup()
    B = r.ev("__ss.screenBox()")
    a = r.down(C, 60, 760); r.wait(500)
    pts = circle(B['cx'], B['cy'], B['r'] * 1.25, 1.0, a0=math.pi * 0.6)
    i = r.down(C, *pts[0]); r.move(C, i, pts[1:], 22); r.wait(300); r.up(C, i); r.wait(200); r.up(C, a); r.wait(600)
    s = S(); R = s['Rm']
    ang = math.acos(max(-1, min(1, (R[0][0] + R[1][1] + R[2][2] - 1) / 2)))
    ax = [R[2][1] - R[1][2], R[0][2] - R[2][0], R[1][0] - R[0][1]]; l = math.hypot(*ax); ax = [x / l for x in ax]
    print('spin', s['spin'], 'Rm angle', ang, 'axis', ax)
    cases['spin'] = {'ops': [op(SPIN, (0, 0, 1), (ang,), nat(ax))], 'state': s, 'rings': rings()}

def bulge():
    setup()
    p0, p1, pm, w = P(0), P(1), P(0.5), Wd()
    a = r.down(C, p0[0], p0[1] - 6); b = r.down(C, p1[0], p1[1] + 6); r.wait(400)
    c = r.down(C, pm[0] + w * 0.6, pm[1]); r.wait(200)
    r.move(C, c, lerp([pm[0] + w * 0.6, pm[1]], [pm[0] + w * 0.6 + 90, pm[1]], 30), 25); r.wait(400)
    r.up(C, c); r.up(C, b); r.up(C, a); r.wait(600)
    s1 = S(); g1 = rings()
    res, ta, v = fit_push(s1['off'], 3, 0.5)
    print('bulge (both ends pinned): t', ta, 'v', v, 'res', res)
    o1 = op(PUSH, (ta, 3), (10 * v[0], -10 * v[1]))
    cases['bulge'] = {'ops': [o1], 'state': s1, 'rings': g1}
    p0 = P(0); pm = P(0.6)
    a = r.down(C, p0[0], p0[1] - 6); r.wait(300)
    c = r.down(C, pm[0], pm[1]); r.move(C, c, lerp(pm, [pm[0] - 80, pm[1]], 25), 25); r.wait(300); r.up(C, c); r.up(C, a); r.wait(600)
    s2 = S()
    d = [[s2['off'][i][0] - s1['off'][i][0], s2['off'][i][1] - s1['off'][i][1]] for i in range(N + 1)]
    res2, ta2, v2 = fit_push(d, 1, 0.6)
    print('bend (bottom pinned): t', ta2, 'v', v2, 'res', res2)
    cases['bulge_bend'] = {'ops': [o1, op(PUSH, (ta2, 1), (10 * v2[0], -10 * v2[1]))], 'state': s2, 'rings': rings()}

def neck():
    setup()
    pm, w = P(0.5), Wd()
    a = r.down(C, pm[0] - w * 0.7, pm[1]); b = r.down(C, pm[0] + w * 0.7, pm[1]); r.wait(300)
    multi([(a, [pm[0] - w * 0.7, pm[1]], [pm[0] - w * 0.7 + 10, pm[1]]), (b, [pm[0] + w * 0.7, pm[1]], [pm[0] + w * 0.7 - 10, pm[1]])], 20, 30)
    r.wait(300); r.up(C, a); r.up(C, b); r.wait(500)
    s1 = S(); g1 = rings()
    tc, k, res = fit_gauss(s1['scl'], [1] * (N + 1)); print('neck (waist): tc', tc, 'k', k, 'res', res)
    o1 = op(NECK, (tc,), (k,))
    cases['neck'] = {'ops': [o1], 'state': s1, 'rings': g1}
    pm = P(0.75)
    a = r.down(C, pm[0] - w * 0.7, pm[1]); b = r.down(C, pm[0] + w * 0.7, pm[1]); r.wait(300)
    multi([(a, [pm[0] - w * 0.7, pm[1]], [pm[0] - w * 0.7 - 30, pm[1]]), (b, [pm[0] + w * 0.7, pm[1]], [pm[0] + w * 0.7 + 30, pm[1]])], 20, 30)
    r.wait(300); r.up(C, a); r.up(C, b); r.wait(500)
    s2 = S()
    tc2, k2, res2 = fit_gauss(s2['scl'], s1['scl']); print('neck (belly): tc', tc2, 'k', k2, 'res', res2)
    cases['neck_belly'] = {'ops': [o1, op(NECK, (tc2,), (k2,))], 'state': s2, 'rings': rings()}

def bendpt():
    setup()
    p = P(0.35); top = P(1)
    a = r.down(C, *p); r.wait(500)
    b = r.down(C, top[0], top[1] + 5); r.wait(150)
    r.move(C, b, lerp([top[0], top[1] + 5], [top[0] + 120, top[1] + 40], 35), 25); r.wait(400); r.up(C, b); r.up(C, a); r.wait(600)
    s = S(); off = s['off']
    k0 = next(i for i in range(N + 1) if abs(off[i][0]) + abs(off[i][1]) > 1e-9) - 1
    tip = off[N]
    dirp = [1 if tip[0] > 0 else -1, 0, 0] if abs(tip[0]) > abs(tip[1]) else [0, 0, 1 if tip[1] > 0 else -1]
    dn = nat(dirp)
    print('bend from a point: k0', k0, 'th', s['bendTot'], 'dir', dirp)
    cases['bendpt'] = {'ops': [op(BEND, (k0 / N,), (s['bendTot'], dn[0], dn[1]))], 'state': s, 'rings': rings()}

def taper():
    setup()
    p = P(0.3); top = P(1)
    a = r.down(C, *p); r.wait(500)
    b = r.down(C, top[0] - 7, top[1]); c = r.down(C, top[0] + 7, top[1] + 2); r.wait(200)
    multi([(b, [top[0] - 7, top[1]], [top[0] - 2, top[1]]), (c, [top[0] + 7, top[1] + 2], [top[0] + 2, top[1] + 2])], 20, 30)
    r.wait(400); r.up(C, b); r.up(C, c); r.up(C, a); r.wait(600)
    s = S(); scl = s['scl']; k = scl[N]
    fits = [((i / N) - (scl[i] - 1) / (k - 1)) / (1 - (scl[i] - 1) / (k - 1)) for i in range(N + 1) if 0.2 < (scl[i] - 1) / (k - 1) < 0.8]
    t = sum(fits) / len(fits)
    print('taper: t', t, 'k', k, 'spread', max(fits) - min(fits))
    cases['taper'] = {'ops': [op(TAPER, (t,), (k,))], 'state': s, 'rings': rings()}

def stretch():
    setup()
    p0, p1 = P(0), P(1)
    a = r.down(C, p0[0], p0[1] - 5); b = r.down(C, p1[0], p1[1] + 5); r.wait(300)
    multi([(b, [p1[0], p1[1] + 5], [p1[0], p1[1] - 90])], 30, 25)
    r.wait(400); r.up(C, b); r.up(C, a); r.wait(600)
    s = S(); k = s['Lc'] / 6
    print('stretch: Lc', s['Lc'], 'k', k)
    cases['stretch'] = {'ops': [op(STRETCH, (), (k,))], 'state': s, 'rings': rings()}

def wave():
    setup((0.7, 0.35, 11))
    r.W('V', ax=60, ay=760)
    pts = []
    for k in range(7): pts += lerp([320 + (22 if k % 2 else -22), 260 + k * 45], [320 + (-22 if k % 2 else 22), 260 + (k + 1) * 45], 6)[:-1]
    r.drag(C, pts, dt=18); r.wait(400)
    s = S(); wv = s['wave']
    print('wave', wv)
    cases['wave'] = {'ops': [op(WAVE, (), (wv['n'], wv['a']))], 'state': s, 'rings': rings()}

ALL = [spin, bulge, neck, bendpt, taper, stretch, wave]
sel = sys.argv[1:]
for f in ALL:
    if not sel or f.__name__ in sel: f()
r.close()
for name, c in cases.items():
    json.dump({'source': 'solidsketch-sky.html, v_box.py gesture', 'case': name, **c}, open(f'../../tests/sky/golden/k3_{name}.json', 'w'))
if not sel:
    with open('../../sscore/src/sky_golden_k3.inc', 'w') as g:
        g.write('// generated by tools/sky-golden/g_k3.py from reference/sky/solidsketch-sky.html (v_box.py gestures); do not edit\n')
        g.write('// per case: ops rows {type, region[4], p[8], axis t[3]}; rings rows {s, a, b, x, y, z} (native mm, column 10 x 10 x 60)\n')
        g.write('struct K3Golden { const char *name; int nops; const double (*ops)[16]; int n; const double (*ring)[6]; };\n')
        for name, c in cases.items():
            g.write(f'static const double kK3Ops_{name}[][16] = {{' + ', '.join('{' + ', '.join('%.17g' % x for x in o) + '}' for o in c['ops']) + '};\n')
            g.write(f'static const double kK3Ring_{name}[][6] = {{\n' + ',\n'.join('{' + ', '.join('%.12g' % x for x in q) + '}' for q in c['rings']) + '};\n')
        g.write('static const K3Golden kK3[] = {\n' + ',\n'.join(f'{{"{n}", {len(c["ops"])}, kK3Ops_{n}, {len(c["rings"])}, kK3Ring_{n}}}' for n, c in cases.items()) + '};\n')
