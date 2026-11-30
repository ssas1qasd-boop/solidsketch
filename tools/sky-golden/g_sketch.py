# M10 K6 golden data: the sketch scene (block 3) driven with simulated fingers, as in videos 22-34: the letters are
# written with two fingers (lib.py write), the gestures are drags / taps / circles on the sketch canvas 'rc'. Each case
# writes tests/sky/golden/k6/<case>.json: the pointer sequence (for the JVM replay through SkyInk + SkyCommands +
# SkySketch on the HTML's own camera), the camera after each step, the HTML's state (__rv.getState) and the solid it
# builds (__rv.faces: volume, box) in native coordinates (proto (x, y, z) -> native (x, -z, y), 1 unit = 1 mm: the
# sketch scene's labels and its STL say mm).
#   SKY_HTML=/abs/path/solidsketch-sky.html CHROME=... python3 g_sketch.py [case ...]
import json, math, os, sys, time
os.environ['SKY_TRACE'] = '1'
from lib import *

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../tests/sky/golden/k6')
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
    def P(self, x, z):  # screen point of the ground point (proto x, 0, z)
        s = self.r.ev(f'__rv.proj([{x},0,{z}])'); return [s[0], s[1]]
    def W(self, k): self.r.write('rc', k); self.view()
    def drag(self, pts, dt=16, hold=0): self.r.drag('rc', pts, dt, hold); self.r.wait(150); self.view()
    def tap(self, p): i = self.r.down('rc', *p); self.r.wait(60); self.r.up('rc', i, *p); self.r.wait(450)
    def mark(self, what):
        self.r.wait(200); self.marks.append({'t': self.t(), 'what': what, 'state': self.r.ev('__rv.getState()'), 'solid': solid(self.r),
                                             'status': self.r.ev("document.getElementById('rst').textContent")})
        self.view()
    def save(self):
        json.dump({'w': W, 'h': H, 'events': self.r.trace, 'views': self.views, 'marks': self.marks}, open(f'{OUT}/{self.name}.json', 'w'))
        print(self.name, len(self.r.trace), 'events', [(m['what'], round(m['solid']['volume'], 3)) for m in self.marks], self.r.errs[-2:])

def line(a, b, n=24): return [[a[0] + (b[0] - a[0]) * k / n, a[1] + (b[1] - a[1]) * k / n] for k in range(n + 1)]

def rect(c, a, b):  # R, then drag the rectangle from ground corner a to b (proto x, z)
    c.W('R'); c.drag(line(c.P(*a), c.P(*b))); c.mark('rect')

def circles(c, pin, cen, rad, turns, slide=None, n=None):
    """hold the pin finger on the axis point, circle a second finger around cen; slide: the pin's screen end point"""
    r = c.r
    a = r.down('rc', *pin); r.wait(300)
    n = n or int(48 * abs(turns))
    b = r.down('rc', cen[0] + rad, cen[1]); r.wait(40)
    for k in range(1, n + 1):
        t = 2 * math.pi * turns * k / n
        r.E('rc', 'pointermove', b, cen[0] + rad * math.cos(t), cen[1] + rad * math.sin(t))
        if slide: r.E('rc', 'pointermove', a, pin[0] + (slide[0] - pin[0]) * k / n, pin[1] + (slide[1] - pin[1]) * k / n)
        r.wait(16)
    r.up('rc', b, cen[0] + rad * math.cos(2 * math.pi * turns), cen[1] + rad * math.sin(2 * math.pi * turns)); r.wait(150)
    r.up('rc', a, *(slide or pin)); r.wait(400); c.view()

CASES = {}
def case(f): CASES[f.__name__] = f; return f

@case
def v22_rectangle(r):
    c = Case(r, 'v22_rectangle'); rect(c, (0, 0), (10, -11)); c.save()

@case
def v23_extrude(r):
    c = Case(r, 'v23_extrude'); rect(c, (0, 0), (10, -11))
    c.W('Ex'); c.drag(line([300, 620], [300, 470], 30)); c.mark('extrude'); c.save()

def axis_case(name):
    c = Case(r_, name); rect(c, (0, 0), (10, -11))
    c.W('L'); c.drag(line(c.P(-6, 6), c.P(22, 6), 30)); c.mark('axis')
    return c

@case
def v24_revolve(r):
    c = axis_case('v24_revolve')
    pin = c.P(4, 6); ctr = c.P(5, 6)
    circles(c, pin, [ctr[0], ctr[1] - 40], 110, 1.0); c.mark('revolve')
    circles(c, pin, [ctr[0], ctr[1] - 40], 110, -0.25); c.mark('revolve back a quarter')
    c.save()

@case
def v25_helical(r):
    c = axis_case('v25_helical')
    pin = c.P(4, 6); ctr = c.P(5, 6); end = c.P(4 + 34, 6)
    circles(c, pin, [ctr[0], ctr[1] - 40], 120, 2.5, slide=end, n=150); c.mark('helical')
    c.save()

@case
def v26_copy_rectangle(r):
    c = Case(r, 'v26_copy_rectangle'); rect(c, (0, 0), (10, -11))
    c.W('C'); c.drag(line(c.P(5, -5), c.P(30, -5), 30)); c.mark('copy'); c.save()

@case
def v27_mirror_2d(r):
    c = Case(r, 'v27_mirror_2d'); rect(c, (0, 0), (10, -11))
    c.W('M'); c.W('L'); c.drag(line(c.P(15, 8), c.P(15, -20), 30)); c.mark('mirror'); c.save()

@case
def v28_sweep(r):
    c = Case(r, 'v28_sweep'); rect(c, (0, 0), (3, -3))
    c.W('W'); c.W('L')
    pts = [c.P(-10 + 2 * k, 15 + 8 * math.sin(k / 3)) for k in range(26)]
    c.drag([[p[0], p[1]] for p in pts], dt=20); c.mark('sweep'); c.save()

@case
def v29_loft(r):
    c = Case(r, 'v29_loft'); rect(c, (0, 0), (10, -11))
    c.W('C'); c.drag(line(c.P(5, -5), c.P(5, -25), 30)); c.mark('copy')
    c.W('Y'); c.drag(line([300, 640], [300, 520], 30)); c.mark('loft'); c.save()

@case
def v31_circle(r):
    c = Case(r, 'v31_circle'); c.W('O'); c.drag(line(c.P(5, -5), c.P(12, -5), 30)); c.mark('circle')
    c.W('Ex'); c.drag(line([300, 620], [300, 500], 30)); c.mark('extrude'); c.save()

@case
def v32_polyline(r):
    c = Case(r, 'v32_polyline'); c.W('P'); c.W('L')
    pts = [c.P(0, 0), c.P(16, 0), c.P(16, -8), c.P(8, -4), c.P(0, -12)]
    for p in pts: c.tap(p)
    c.tap(pts[0]); c.mark('polyline')
    c.W('Ex'); c.drag(line([300, 620], [300, 500], 30)); c.mark('extrude'); c.save()

@case
def v33_hexagon(r):
    c = Case(r, 'v33_hexagon'); c.W('6'); c.drag(line(c.P(5, -5), c.P(13, -9), 30)); c.mark('hexagon')
    c.W('Ex'); c.drag(line([300, 620], [300, 500], 30)); c.mark('extrude'); c.save()

@case
def v34_square(r):
    c = Case(r, 'v34_square'); c.W('4'); c.drag(line(c.P(5, -5), c.P(12, -11), 30)); c.mark('square')
    c.W('Ex'); c.drag(line([300, 620], [300, 500], 30)); c.mark('extrude'); c.save()

r_ = Rec()
for name in (sys.argv[1:] or CASES):
    CASES[name](r_)
r_.close()
