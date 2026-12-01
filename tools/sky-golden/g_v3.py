# M10 Loft / faces step (owner 2026-12-01): golden data from reference/sky/solidsketch-sky-v3.html, the gestures of
# videos 46-50 (tools/sky-golden/v3/v_*.py are the recording scripts). Each case writes tests/sky/golden/v3/<case>.json
# like g_sketch.py: the pointer sequence, the camera after each step, the HTML's state (__rv.getState) and its solid in
# native coordinates (proto (x, y, z) -> native (x, -z, y), mm).
#   python3 tools/sky-golden/g_v3.py [case ...]
import json, os, sys, time
HERE = os.path.dirname(os.path.abspath(__file__))
os.environ.setdefault('SKY_HTML', os.path.join(HERE, '../../reference/sky/solidsketch-sky-v3.html'))
os.environ['SKY_TRACE'] = '1'
sys.path.insert(0, HERE)
from lib import *

OUT = os.path.join(HERE, '../../tests/sky/golden/v3')
os.makedirs(OUT, exist_ok=True)


def nat(p): return [p[0], -p[2], p[1]]


def solid(r):
    F = r.ev('__rv.faces()')
    vol = 0.0; lo = [1e18] * 3; hi = [-1e18] * 3
    for f in F:
        q = f['q']; n = f['n']
        for v in q:
            w = nat(v)
            for i in range(3): lo[i] = min(lo[i], w[i]); hi[i] = max(hi[i], w[i])
        for i in range(1, len(q) - 1):
            a, b, c = q[0], q[i], q[i + 1]
            ab = [b[k] - a[k] for k in range(3)]; ac = [c[k] - a[k] for k in range(3)]
            cr = [ab[1] * ac[2] - ab[2] * ac[1], ab[2] * ac[0] - ab[0] * ac[2], ab[0] * ac[1] - ab[1] * ac[0]]
            if cr[0] * n[0] + cr[1] * n[1] + cr[2] * n[2] < 0: b, c = c, b
            vol += (a[0] * (b[1] * c[2] - b[2] * c[1]) - a[1] * (b[0] * c[2] - b[2] * c[0]) + a[2] * (b[0] * c[1] - b[1] * c[0])) / 6
    return {'faces': len(F), 'volume': vol, 'min': lo if F else None, 'max': hi if F else None}


class Case:
    def __init__(self, r, name):
        self.r = r; self.name = name; r.load(); r.trace = []; r.t0 = time.time(); self.views = []; self.marks = []
        self.view()
    def t(self): return int((time.time() - self.r.t0) * 1000)
    def view(self):
        v = self.r.ev('__rv.view()'); v['t'] = self.t(); self.views.append(v)
    def W(self, k): self.r.write('rc', k, ax=60, ay=770); self.view()
    def drag(self, pts, dt=16, hold=0): self.r.drag('rc', pts, dt, hold); self.r.wait(150); self.view()
    def mark(self, what):
        self.r.wait(300)
        self.marks.append({'t': self.t(), 'what': what, 'state': self.r.ev('__rv.getState()'), 'solid': solid(self.r),
                           'secs': self.r.ev('__rv.secScr()'),
                           'status': self.r.ev("document.getElementById('rst').textContent")})
        self.view()
    def save(self):
        json.dump({'w': W, 'h': H, 'events': self.r.trace, 'views': self.views, 'marks': self.marks}, open(f'{OUT}/{self.name}.json', 'w'))
        print(self.name, len(self.r.trace), 'events', [(m['what'], round(m['solid']['volume'], 3), m['status'][:60]) for m in self.marks], self.r.errs[-2:])


def lerp(a, b, n): return [[a[0] + (b[0] - a[0]) * k / n, a[1] + (b[1] - a[1]) * k / n] for k in range(n + 1)]
def cen(P): return [sum(p[0] for p in P) / len(P), sum(p[1] for p in P) / len(P)]


CASES = {}
def case(f): CASES[f.__name__] = f; return f


@case
def v48_move_sketch_loft(r):
    """video 48 (v_vase.py): a square; O circle beside it; M V: the circle free on its level over the square; M V: lifted
    along z; Y: one body through both."""
    c = Case(r, 'v48_move_sketch_loft')
    c.W('R'); c.drag(lerp([150, 560], [250, 545], 8), dt=10); c.mark('rect')
    c.W('O'); cc = [320, 640]
    c.drag([cc] + [[cc[0] + k * 2.2, cc[1] + k * 0.3] for k in range(1, 20)], dt=30, hold=120); c.mark('circle')
    S = r.ev('__rv.secScr()'); c0 = cen(S[-1]); c1 = cen(S[0])
    c.W('M'); c.W('V')
    mid = [(c0[0] + c1[0]) / 2 + 25, (c0[1] + c1[1]) / 2 - 35]
    c.drag(lerp(c0, mid, 12) + lerp(mid, c1, 12), dt=40, hold=120); c.mark('moved')
    c.W('M'); c.W('V')
    S = r.ev('__rv.secScr()'); c0 = cen(S[-1])
    c.drag([c0] + [[c0[0], c0[1] - k * 5] for k in range(1, 40)], dt=40, hold=120); c.mark('lifted')
    c.W('Y'); r.wait(900); c.mark('loft')
    c.save()



@case
def v46_tilt_loft(r):
    """video 46 (v_tilt.py): a rectangle, C copies it, Y drag up: a straight loft; hold one edge of the top (the hinge),
    a second finger drags the far side up: the top tilts (snaps 15 deg steps, +-75)."""
    c = Case(r, 'v46_tilt_loft')
    RA, RB = [150, 520], [270, 505]
    c.W('R'); c.drag(lerp(RA, RB, 8), dt=10); c.mark('rect')
    c.W('C'); m = [(RA[0] + RB[0]) / 2, (RA[1] + RB[1]) / 2]
    c.drag(lerp(m, [m[0] + 70, m[1] + 50], 14) + lerp([m[0] + 70, m[1] + 50], m, 14), dt=24, hold=100); c.mark('copy')
    c.W('Y'); c.drag(lerp([340, 660], [340, 440], 35), dt=26); r.wait(400); c.mark('loft')
    r.ev("__rv.fit()"); r.wait(900); c.view()
    T = r.ev("""(()=>{const s=__rv.getState();const t=s.extra[0].p.map(q=>[q[0],s.loft,q[2]]);return t.map(q=>__rv.proj(q));})()""")
    K = len(T); mids = [[(T[k][0] + T[(k + 1) % K][0]) / 2, (T[k][1] + T[(k + 1) % K][1]) / 2] for k in range(K)]
    h = min(range(K), key=lambda k: mids[k][0]); o = (h + 2) % K
    a = r.down('rc', *mids[h]); r.wait(1300)
    b = r.down('rc', *mids[o]); r.wait(200)
    x0, y0 = mids[o]
    r.move('rc', b, [[x0, y0 - k * 3] for k in range(1, 34)], dt=40); r.wait(700)
    r.move('rc', b, [[x0, y0 - 99 - k * 3] for k in range(1, 16)], dt=45); r.wait(900)
    r.up('rc', b, x0, y0 - 144); r.wait(200); r.up('rc', a, *mids[h]); r.wait(500); c.mark('tilted')
    c.save()



def tilted_loft(r, c):
    """v_face.py / v_ex.py setup: a rectangle, C, Y up, the top tilted (hinge left edge, far edge 93 px up)."""
    RA, RB = [150, 520], [270, 505]
    c.W('R'); c.drag(lerp(RA, RB, 8), dt=10)
    c.W('C'); m = [(RA[0] + RB[0]) / 2, (RA[1] + RB[1]) / 2]
    c.drag(lerp(m, [m[0] + 70, m[1] + 50], 14) + lerp([m[0] + 70, m[1] + 50], m, 14), dt=10, hold=100)
    c.W('Y'); c.drag(lerp([340, 660], [340, 500], 25), dt=12); r.wait(300)
    r.ev("__rv.fit()"); r.wait(600); c.view()
    T = r.ev("__rv.topScr()"); K = len(T)
    mids = [[(T[k][0] + T[(k + 1) % K][0]) / 2, (T[k][1] + T[(k + 1) % K][1]) / 2] for k in range(K)]
    h = min(range(K), key=lambda k: mids[k][0]); o = (h + 2) % K
    a = r.down('rc', *mids[h]); r.wait(300); b = r.down('rc', *mids[o]); r.wait(100)
    x0, y0 = mids[o]; r.move('rc', b, [[x0, y0 - k * 3] for k in range(1, 32)], dt=12); r.wait(200)
    r.up('rc', b, x0, y0 - 93); r.up('rc', a, *mids[h]); r.wait(400)
    r.ev("__rv.fit()"); r.wait(700); c.mark('tilted')
    c.W('O'); T = r.ev("__rv.topScr()"); cx = sum(p[0] for p in T) / len(T); cy = sum(p[1] for p in T) / len(T)
    c.drag([[cx, cy]] + [[cx + k * 1.4, cy + k * 0.2] for k in range(1, 28)], dt=45, hold=150); r.wait(900); c.mark('face circle')


@case
def v47_draw_on_face(r):
    """video 47 (v_face.py): on the tilted loft, O on the top face = a circle in the face's plane; Y drag up: the neck
    lofts from the whole face to the circle along the face's normal."""
    c = Case(r, 'v47_draw_on_face'); tilted_loft(r, c)
    c.W('Y'); c.drag(lerp([340, 640], [340, 470], 34), dt=40); r.wait(700); c.mark('neck')
    c.save()


@case
def v49_extrude_on_face(r):
    """video 49 (v_ex.py): the same circle on the tilted face; Ex drag up: a boss square to the face."""
    c = Case(r, 'v49_extrude_on_face'); tilted_loft(r, c)
    c.W('Ex'); c.drag(lerp([340, 640], [340, 520], 30), dt=40); r.wait(700); c.mark('boss')
    c.save()



@case
def v50_face_select(r):
    """video 50 (v_facesel.py): a straight loft; anchor held + double tap on a side face (blue); Ex drag: the face moves
    out along its normal; double tap the top; M V drag: the top slides in its plane."""
    c = Case(r, 'v50_face_select')
    RA, RB = [150, 520], [270, 505]
    c.W('R'); c.drag(lerp(RA, RB, 8), dt=10)
    c.W('C'); m = [(RA[0] + RB[0]) / 2, (RA[1] + RB[1]) / 2]
    c.drag(lerp(m, [m[0] + 70, m[1] + 50], 14) + lerp([m[0] + 70, m[1] + 50], m, 14), dt=10, hold=100)
    c.W('Y'); c.drag(lerp([340, 660], [340, 520], 22), dt=12); r.wait(300)
    r.ev("__rv.fit()"); r.wait(700); c.mark('loft')
    def pick(kind):
        F = [f for f in r.ev("__rv.faceScr()") if f['front'] and f['kind'] == kind]
        if kind == 'side': F.sort(key=lambda f: -f['c'][0])
        return F[0]['c']
    def select(p):
        a = r.down('rc', 60, 770); r.wait(500)
        for _ in range(2):
            i = r.down('rc', *p); r.wait(60); r.up('rc', i, p[0], p[1]); r.wait(120)
        r.wait(700); r.up('rc', a, 60, 770); r.wait(500); c.view()
    select(pick('side')); c.mark('side selected')
    c.W('Ex'); c.drag(lerp([330, 640], [330, 560], 26), dt=45); r.wait(800); c.mark('pushed')
    r.ev("__rv.fit()"); r.wait(600); c.view()
    select(pick('top')); c.mark('top selected')
    c.W('M'); c.W('V'); p = pick('top')
    c.drag([p] + [[p[0] - k * 2.2, p[1] + k * 0.3] for k in range(1, 30)], dt=45, hold=100); r.wait(800); c.mark('moved')
    c.save()


r_ = Rec()
for name in (sys.argv[1:] or CASES):
    CASES[name](r_)
r_.close()
