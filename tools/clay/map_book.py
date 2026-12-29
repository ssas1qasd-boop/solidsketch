"""The whole build as a map: before each step the whole ship with the part to work on boxed, then that part, then its small squares one by one.
python3 map_book.py <points binary> <folder of its replay> <work folder> <folder of step pictures with steps.json> <out.pdf> [steps, comma apart] [volume size, MB]
Every step is made by its own process: once to count its pages, once for real; the parent joins them into one book and its volumes."""
import sys, os, json, re, io, subprocess, collections, pickle, time, zlib
from multiprocessing import Pool
BIN, ST, WORK, FILM, OUT = sys.argv[1:6]; ONLY = [int(x) for x in sys.argv[6].split(',')] if len(sys.argv) > 6 and sys.argv[6] else None; VOL = float(sys.argv[7]) if len(sys.argv) > 7 else 30
os.environ['OMP_NUM_THREADS'] = '1'; sys.argv = ['close_ups.py', BIN, ST, WORK]
import close_ups as C, fusha as T
from fusha import L, points, count, squares, rings, parts
from pdfbook import Doc, pt, LEAD, nick
import numpy as np
from PIL import Image
HERE = os.path.dirname(os.path.abspath(__file__)); FD = '/usr/share/fonts/truetype/dejavu/DejaVuSans'; new_doc = lambda: Doc([(FD + '.ttf', 'DVS'), (FD + '-Bold.ttf', 'DVSB')]); DOC = new_doc(); W, H, M = DOC.W, DOC.H, .4; PW = W - 2 * M
NAVY, DARK, YELT, GREY = '#1f3a5f', '#181e2a', '#ffc85a', '#4b5563'; INK, RED, YEL, GRN, WHT, EDGE, BOX, DONE = (235, 0, 100), (225, 30, 40), (255, 200, 0), (40, 170, 70), (255, 255, 255), (20, 30, 40), (20, 70, 215), (25, 35, 95)
S = {s['n']: s for s in json.load(open(FILM + '/steps.json'))}; TITLE = {n: T.step(n, s['ar']) for n, s in S.items()}; R = lambda *a: np.array(a, float); D2 = lambda x: f'{x:+.2f}' if abs(x) >= .005 else '0'
LINES = {n: [(o, np.array(q)) for o, q in v] for n, v in json.load(open(HERE + '/set/lines.json')).items()}
LINES['under'] = [(o, q * [1, -1]) for o, q in LINES['plan']]; LINES['nose'] = [(o, q * [-1, 1]) for o, q in LINES['side']]; LINES['back'] = [(o, q * [-1, 1]) for o, q in LINES['front']]
FRONT, TOP, UNDER = C.FRONT, C.TOP, C.UNDER; BACK = (R(-1, 0, 0), R(0, 0, 1), 'back'); NOSE = (R(0, -1, 0), R(0, 0, 1), 'nose'); TAIL = (R(0, 1, 0), R(0, 0, 1), 'side'); HIGH = (*C.eye(-60, 50)[:2], ''); ISO = (*C.eye(-60, 28)[:2], '')
NAME = {'front': 'من الجانب', 'back': 'من الجانب الآخر', 'plan': 'من الأعلى', 'under': 'من الأسفل', 'nose': 'من الأمام', 'side': 'من الخلف', '': 'من جهة الفتحة'}; SHEET = {'front': 'الرسم Front', 'back': 'الرسم Front معكوسًا', 'plan': 'الرسم Plan', 'under': 'الرسم Plan معكوسًا', 'nose': 'الرسم Side', 'side': 'الرسم Side'}
RINGS = {10}; FAR = {44, 49, 52, 55}; HOLLOW = {47, 57}; OPEN = {n for n in S if 'قرص مفتوح' in S[n]['ar']}; BEVEL = {n for n in S if 'Bevel' in S[n]['ar']}
unit = C.unit; nof = lambda v: np.cross(v[0], v[1]); PX = 50; COUNTING = False
from use_book import Use
USE = Use(os.environ['USE'], sys.modules[__name__]) if os.environ.get('USE') else None   # with pictures of the program in use
# ---------------------------------------------------------------- the pictures: only the soft shading is a raster
JOBS, SEEN, RAW, TEMP = [], {}, {}, []
def job(f, lv, px, py, view, win, cut):
    line = f'{f} {lv} {px} {py} {" ".join(f"{q:.9g}" for q in (*view[0], *view[1], win[0], win[1], px / win[2]))} {1e9 if cut is None else cut:.6g}'
    if line not in SEEN: SEEN[line] = len(JOBS); JOBS.append(line)
    return line
def flush(last=False):
    """Shade what the finished pages need, finish them, and forget the big pictures."""
    if COUNTING: JOBS.clear(); SEEN.clear(); return
    todo = [l for l in JOBS if l not in RAW]
    if todo:
        f = f'{WORK}/jobs{os.getpid()}'; open(f + '.txt', 'w').write('\n'.join(f'{l} {f}-{i}.raw' for i, l in enumerate(todo)) + '\n'); subprocess.run([BIN, 'draw', f + '.txt'], check=True)
        for i, l in enumerate(todo): w, h = map(int, l.split()[2:4]); b = open(f'{f}-{i}.raw', 'rb').read(); RAW[l] = Image.fromarray(np.frombuffer(b[:3 * w * h], 'uint8').reshape(h, w, 3)), np.frombuffer(b[3 * w * h:], 'float32').reshape(h, w); os.remove(f'{f}-{i}.raw')
    DOC.settle([p for p in DOC.pages if p.ops]); JOBS.clear()
    for l in list(RAW):
        if last or int(l.split()[2]) > 450: del RAW[l]
    SEEN.clear(); old = TEMP if last else TEMP[:-2]; [os.path.exists(f) and os.remove(f) for f in old]; TEMP[:] = [] if last else TEMP[-2:]   # the last two are still in use
def new_page(key=None, mark=None, depth=2):
    if len(JOBS) > 100: flush()
    return DOC.page(key, mark, depth)
def load(k): c = dict(C.cage(k)); c['file'] = c['src'] = f'{ST}/s{k:04d}.cage'; return c
def moved(c, to, ids, name):
    d = dict(c); d['v'] = c['v'].copy(); d['v'][ids] = to['v'][ids]; d['file'] = f'{WORK}/{name}.cage'
    if not COUNTING: a = open(c['src']).read().split('\n'); n = len(c['v']); open(d['file'], 'w').write('\n'.join([a[0]] + [' '.join(f'{x:.6g}' for x in p) for p in d['v']] + a[n + 1:])); TEMP.append(d['file'])
    return d
def window(view, Q, asp, pad=.08, least=0):
    """The window (u0, v1, width, height) mm of shape asp = height / width round flat points."""
    a, b = Q.min(0), Q.max(0); m = (a + b) / 2; w = max((b[0] - a[0]) * (1 + 2 * pad), (b[1] - a[1]) * (1 + 2 * pad) / asp, least); return m[0] - w / 2, m[1] + w * asp / 2, w, w * asp
def simple(l, tol=.012):
    """A line without the points that change nothing one can see (Douglas and Peucker)."""
    keep = np.zeros(len(l), bool); keep[[0, -1]] = True; todo = [(0, len(l) - 1)]
    while todo:
        a, b = todo.pop()
        if b - a < 2: continue
        d = l[b] - l[a]; m = np.hypot(*d); q = l[a + 1:b] - l[a]; e = abs(d[0] * q[:, 1] - d[1] * q[:, 0]) / m if m > 1e-9 else np.hypot(*q.T); i = int(e.argmax())
        if e[i] > tol: keep[a + 1 + i] = True; todo += [(a, a + 1 + i), (a + 1 + i, b)]
    return l[keep]
class Frame:
    """A view at a place on a page; at() turns mm into the page."""
    def __init__(s, p, view, win, x, y, w): s.p, s.view, s.win, s.x, s.y, s.w = p, view, win, x, y, w; s.h = w * win[3] / win[2]; s.k = w / win[2]; s.px = max(60, round(w * PX)); s.py = round(s.px * win[3] / win[2]); s.n = nof(view)
    def at(s, Q): Q = np.atleast_2d(Q); return np.c_[s.x + (Q[:, 0] - s.win[0]) * s.k, s.y + (s.win[1] - Q[:, 1]) * s.k]
    def pts(s, V): return s.at(C.flat(np.atleast_2d(V), s.view))
    def sheet(s, p, c=INK):
        def lines(p):
            for o, l in LINES[s.view[2]]:
                l = s.at(l)
                if l[:, 0].max() < s.x or l[:, 0].min() > s.x + s.w or l[:, 1].max() < s.y or l[:, 1].min() > s.y + s.h: continue
                p.line(simple(l), c, .075 if o else .045)
        p.form(DOC.form(('sheet', s.view[2], round(s.x, 3), round(s.y, 3), round(s.w, 3), *np.round(s.win, 3), c), lines))
    def clip(s, p): p.raw(f'q {s.x:.3f} {s.y:.3f} {s.w:.3f} {s.h:.3f} re W n')
    def end(s, p): p.raw('Q'); p.rect(s.x, s.y, s.w, s.h, line='#6b7280', lw=.02)
class Pic(Frame):
    """A cage in a frame."""
    def __init__(s, p, c, view, win, x, y, w, cut=None, level=None):
        super().__init__(p, view, win, x, y, w); s.c, s.cut = c, cut; s.job = job(c['file'], min(1 if len(c['f']) > 1800 else 3, c['l'] if level is None else level), s.px, s.py, view, win, cut)
    def show(s, grid=True, dots=(), sheet=True, force=(), lw=.03, extra=None, crease=True, faces=()):
        """dots: [(ids, colour, radius)], later ones on top. extra(p, X) draws more inside the frame."""
        def go(p):
            im, z = RAW[s.job]
            if nick(s.job) not in DOC.images: b = io.BytesIO(); im.save(b, 'JPEG', quality=80, optimize=True, progressive=True); DOC.jpeg(s.job, b.getvalue(), *im.size)
            s.clip(p); p.image(s.job, s.x, s.y, s.w, s.h); c = s.c; v = c['v']; X = s.pts(v)
            if sheet and s.view[2]: s.sheet(p)
            if grid or dots or faces:
                dp = v @ s.n; q = s.px / s.w; xi, yi = ((X[:, 0] - s.x) * q).round().astype(int), ((X[:, 1] - s.y) * q).round().astype(int); ins = (xi >= 0) & (xi < s.px) & (yi >= 0) & (yi < s.py)
                zz = np.full(len(v), -1e9); zn = zz.copy(); Q = np.array([z[(yi[ins] + a).clip(0, s.py - 1), (xi[ins] + b).clip(0, s.px - 1)] for a in (-2, 0, 2) for b in (-2, 0, 2)]); zz[ins] = Q.max(0); zn[ins] = np.where(Q > -1e8, Q, 1e9).min(0); body = np.ptp(v, axis=0).max(); nn = c['n'] @ s.n; mv = np.zeros(len(v), bool); mv[list(force)] = True
                see = (((dp >= zz - .012 * body) | ((nn > .1) & (dp >= zz - .05 * body))) & (nn > -.35) | ((zz > -1e8) & (dp >= zn - .0015 * body))) if s.cut is None else (dp <= s.cut + 1e-3 * body) & ((dp >= zz - .02 * body) | mv); see |= mv
            for f in faces:
                f = c['f'][f]
                if see[f].mean() > .6: p.poly(X[f], (255, 205, 40))
            if grid:
                E = c['e'][see[c['e'][:, 0]] & see[c['e'][:, 1]]]; on = ((X[E].max(1) > (s.x, s.y)) & (X[E].min(1) < (s.x + s.w, s.y + s.h))).all(1); p.raw(f'0.086 0.188 0.243 RG {lw:.3f} w ' + ' '.join(f'{a[0]:.2f} {a[1]:.2f} m {b[0]:.2f} {b[1]:.2f} l' for a, b in X[E[on]]) + ' S')
                cr = [(a, b) for a, b in c['cr'] if see[a] and see[b] and (np.maximum(X[a], X[b]) > (s.x, s.y)).all() and (np.minimum(X[a], X[b]) < (s.x + s.w, s.y + s.h)).all()] if crease else []
                if cr: p.raw(f'0.06 0.14 0.59 RG {.12 if crease == 2 else lw * 2:.3f} w ' + ' '.join(f'{X[a][0]:.2f} {X[a][1]:.2f} m {X[b][0]:.2f} {X[b][1]:.2f} l' for a, b in cr) + ' S')
            for ids, col, rad in dots: p.dots([X[j] for j in ids if see[j] and s.x - .3 < X[j][0] < s.x + s.w + .3 and s.y - .3 < X[j][1] < s.y + s.h + .3], rad, col, lw=.035 if rad > .07 else 0)
            if extra: extra(p, X)
            s.end(p)
        s.p.late(go); return s
# ---------------------------------------------------------------- the whole ship as it stands at a step
FINAL = [(a, C.EV[b][-1][2]) for a, b in ((4, 8), (9, 12), (43, 47), (48, 50), (51, 53), (54, 57), (58, 61), *((n, n) for n in range(62, 102)))]   # the step a body starts at, its last cage
LASTSTEP = {4: 8, 9: 12, 43: 47, 48: 50, 51: 53, 54: 57, 58: 61, **{n: n for n in range(62, 102)}}
def built(n): return sum(LASTSTEP[a] < n for a, _ in FINAL)
SHIPWIN = {}
for v in (FRONT, BACK, TOP, UNDER): q = np.vstack([l for _, l in LINES[v[2]]]); SHIPWIN[v[2]] = window(v, q, np.ptp(q[:, 1]) * 1.05 / (np.ptp(q[:, 0]) * 1.03), .015)
SW, SPX = PW, 1010; BVIEW = {v[2]: v for v in (FRONT, BACK, TOP, UNDER)}
def mirrored(k):
    a = open(f'{ST}/s{k:04d}.cage').read().split('\n'); n, m = map(int, a[0].split()[:2]); f = f'{WORK}/mirror{k}.cage'
    open(f, 'w').write('\n'.join([a[0]] + [f'{x} {-float(y):.9g} {z}' for x, y, z in (l.split()[:3] for l in a[1:n + 1])] + [' '.join([l.split()[0], *l.split()[1:][::-1]]) for l in a[n + 1:n + m + 1]] + a[n + m + 1:])); return f
def bases(name):
    """The bodies done so far, seen from one side, kept after each one: grey, with their depth."""
    view, win = BVIEW[name], SHIPWIN[name]; py = round(SPX * win[3] / win[2]); fs = [f'{ST}/s{k:04d}.cage' for _, k in FINAL] + [mirrored(FINAL[i][1]) for i in (2, 5)]; j = f'{WORK}/base-{name}'
    open(j + '.txt', 'w').write('\n'.join(f'{f} {2 if i else 1} {SPX} {py} {" ".join(f"{q:.9g}" for q in (*view[0], *view[1], win[0], win[1], SPX / win[2]))} 1e+09 {j}-{i}.raw' for i, f in enumerate(fs)) + '\n'); subprocess.run([BIN, 'draw', j + '.txt'], check=True); im = np.full((py, SPX, 3), 0, 'uint8'); z = np.full((py, SPX), -1e9, 'float32'); n = SPX * py
    for i in range(-1, len(fs)):
        if i >= 0:
            b = open(f'{j}-{i}.raw', 'rb').read(); c = np.frombuffer(b[:3 * n], 'uint8').reshape(py, SPX, 3); q = np.frombuffer(b[3 * n:], 'float32').reshape(py, SPX); os.remove(f'{j}-{i}.raw')
            if i < 0 or FINAL[min(i, 46)][0] in (48, 51) and i < 47: q = np.full_like(q, -1e9)      # the hollow and the room are there to be taken away
            g = c.astype(float).mean(2, keepdims=True); c = (g * .8 + 62).clip(0, 255) * [.97, 1, 1.02]; m = q > z; im = np.where(m[..., None], c.clip(0, 255), im).astype('uint8'); z = np.where(m, q, z)
        else: im[:] = (236, 239, 244)
        np.savez_compressed(f'{WORK}/ship-{name}-{i + 1}.npz', im=im, z=z)
FEATURE = {}   # the shapes drawn on the drawing: step -> (view name, points, corners)
def features():
    n = 0
    for l in open(HERE + '/film.txt'):
        if l.startswith('say '): n = int(l[4:].split('/')[0])
        if l.startswith('taps '): q = [t.split(',') for t in l.split()[1:]]; P = np.array([[float(x) for x in t[:2]] for t in q]); FEATURE[n] = ('front' if 'y = ' in S[n]['ar'] else 'plan', P, [len(t) > 2 for t in q])
features()
def curve(P, corner):
    """The app's line through the tapped points, closed: straight at corners, smooth between (Catmull and Rom)."""
    n = len(P); out = []
    for i in range(n):
        a, b = P[i], P[(i + 1) % n]; ta = (b - P[i - 1]) / 2 if not corner[i] else None; tb = (P[(i + 2) % n] - a) / 2 if not corner[(i + 1) % n] else None
        if ta is None and tb is None: out.append(a[None]); continue
        ta = 1.5 * (b - a) - tb / 2 if ta is None else ta; tb = 1.5 * (b - a) - ta / 2 if tb is None else tb; t = np.linspace(0, 1, 13)[:-1, None]; out.append((2 * t**3 - 3 * t**2 + 1) * a + (t**3 - 2 * t**2 + t) * ta + (3 * t**2 - 2 * t**3) * b + (t**3 - t**2) * tb)
    q = np.vstack(out); return np.vstack([q, q[:1]])
OUTLINE = {n: curve(P, c) for n, (_, P, c) in FEATURE.items()}
class Ship(Frame):
    """The whole ship before step n, with the body in work over it."""
    def __init__(s, p, n, name, x, y, w, cage=None, k=None): super().__init__(p, BVIEW[name], SHIPWIN[name], x, y, w); s.px, s.py = SPX, round(SPX * s.win[3] / s.win[2]); s.num, s.k_, s.name = n, built(n) if k is None else k, name; s.job = job(cage['file'], min(2, cage['l']) if len(cage['f']) < 1800 else 1, s.px, s.py, s.view, s.win, None) if cage else None
    def show(s, boxes=(), extra=None, small=False):
        def go(p):
            key = ('ship', s.name, s.k_, s.job, small)
            if nick(key) not in DOC.images:
                d = np.load(f'{WORK}/ship-{s.name}-{s.k_}.npz'); im, z = d['im'], d['z']
                if s.job: c, q = RAW[s.job]; c = np.asarray(c); on = q > -1e8; hid = on & (q < z); im = np.where(on[..., None], np.where(hid[..., None], im * .35 + c * .65, c), im).astype('uint8')
                i = Image.fromarray(im); i = i.resize((380, round(380 * s.py / s.px)), Image.LANCZOS) if small else i; b = io.BytesIO(); i.save(b, 'JPEG', quality=80, optimize=True, progressive=True); DOC.jpeg(key, b.getvalue(), *i.size)
            s.clip(p); p.image(key, s.x, s.y, s.w, s.h); s.sheet(p); flip = R(-1, 1) if s.name in ('back', 'under') else R(1, 1)
            for m, (nm, _, _) in FEATURE.items():
                if m < s.num and {'front': 'front', 'back': 'front', 'plan': 'plan'}.get(s.name) == nm:
                    for a in ((1, -1) if nm == 'plan' else (1,)): p.line(simple(s.at(OUTLINE[m] * (flip if s.name == 'back' else 1) * [1, a])), DONE, .06)
            for b, t in boxes: b = s.at(np.array(b)); r = over((*b.min(0), *b.max(0)), .12); box(p, r, BOX, .12); w = DOC.width(t, 14, 1) + .24 if t else 0; cx = min(max((r[0] + r[2]) / 2, s.x + w / 2 + .05), s.x + s.w - w / 2 - .05); t and flag(p, cx, r[1] - .36 if r[1] - s.y > .75 else r[3] + .36 if s.y + s.h - r[3] > .75 else r[1] + .4, t, BOX, 14)
            if extra: extra(p)
            s.end(p)
        s.p.late(go); return s
SHIPH = {n: PW * w[3] / w[2] for n, w in SHIPWIN.items()}
# ---------------------------------------------------------------- pieces of a page
def head(p, rows, c=NAVY, y=M):
    """A bar of text lines [(text, size, colour, bold)]; returns the height below it."""
    e = 2.6 if c == NAVY else 0; q = [(t, z, k, b, DOC.wrap(t, z, PW - .8 - e, b)) for t, z, k, b in rows]; h = sum(len(l) * pt(z) * LEAD for _, z, _, _, l in q) + .25; p.rect(M, y, PW, h, c); u = y + .12
    for t, z, k, b, _ in q: say(t); u += p.text(M + .4 + e, u, PW - .8 - e, t, z, k, b)
    if e: p.late(lambda q: q.one(M + .3, y + .55, f'صفحة {DOC.number(q)}', 13, '#c9d6e6', 0))
    return y + h
SAID = set(); say = lambda t: SAID.add(re.sub(r'\d+(\.\d+)?', '#', T.clean(t))) or t
def bar(p, y, t): return head(p, [(t, 14.5, '#ffffff', 1)], DARK, y)
def note(p, y, t, z=13, c='#1a1d24', b=0, x=None, w=None): say(t); return y + p.text(M + .15 if x is None else x, y, PW - .3 if w is None else w, t, z, c, b)
def box(p, b, c, lw=.09): p.rect(b[0], b[1], b[2] - b[0], b[3] - b[1], line=c, lw=lw)
def over(b, m=.12): return b[0] - m, b[1] - m, b[2] + m, b[3] + m
def ext(Q): return (*Q.min(0), *Q.max(0))
def flag(p, x, y, t, c, z=13, tc='#ffffff'): say(t); w = DOC.width(t, z, 1) + .24; h = pt(z) * 1.3; p.rect(x - w / 2, y - h / 2, w, h, c); p.one(x, y, t, z, tc, 1, 'center')
def picture(p, y, f, w=PW, most=99, crop=None):
    """A picture out of the app; returns the height below it."""
    i = Image.open(f).convert('RGB'); i = i.crop(crop) if crop else i; h = w * i.size[1] / i.size[0]
    if h > most: w, h = w * most / h, most
    if not COUNTING and nick(f) not in DOC.images: j = i.resize((900, round(900 * i.size[1] / i.size[0])), Image.LANCZOS); b = io.BytesIO(); j.save(b, 'JPEG', quality=78, optimize=True, progressive=True); DOC.jpeg(f, b.getvalue(), *j.size)
    x = M + (PW - w) / 2; p.image(f, x, y, w, h); p.rect(x, y, w, h, line='#6b7280', lw=.02); return y + h
def table(p, y, heads, rows, cols, colors, sides=2, z=15, RH=.57):
    """Rows in one or two columns, right one first; returns the height below."""
    k = -(-len(rows) // sides); RH = min(RH, (H - .35 - y) / (k + 1)); half = (PW - .2 * (sides - 1)) / sides; f = half / sum(cols)
    for s in range(sides):
        q = rows[k * s:k * s + k]
        if not q: continue
        x0 = W - M - half - s * (half + .2); x = x0 + half; p.rect(x0, y, half, RH, NAVY)
        for t, w, c in zip(heads, cols, colors[0]): x -= w * f; p.one(x + w * f / 2, y + RH / 2, say(t), 13, c, 1, 'center')
        for i, r in enumerate(q, 1):
            yy = y + i * RH; x = x0 + half
            if i % 2: p.rect(x0, yy, half, RH, '#eef2f7')
            for j, (t, w, c) in enumerate(zip(r, cols, colors[1])): x -= w * f; p.one(x + w * f / 2, yy + RH / 2, '\u200e' + t if t[:1] in '+-' else t, z, c, int(j == 0), 'center')
    return y + (k + 1) * RH
XYZ = (('نقطة', 'X مم', 'Y مم', 'Z مم'), (1.9, 2.67, 2.67, 2.67), (('#ffffff', '#ff8a8a', '#7fe0a0', '#9db8ff'), ('#1a1d24', '#c4202a', '#0f7a37', '#2446c8')))
def commands(n):
    lots = rings if n in RINGS | HOLLOW else parts
    """The step's commands, repeats folded."""
    q = [T.cmd(t) for t in S[n]['cmds']]; out = []; i = 0; key = lambda t: re.sub(r'-?\d[\d.,]*', '#', re.sub('نقاط|نقطة', 'ن', T.clean(t)))
    while i < len(q):
        for k in (1, 2, 3):
            m = 1
            while [key(x) for x in q[i + m * k:i + (m + 1) * k]] == [key(x) for x in q[i:i + k]] and i + (m + 1) * k <= len(q): m += 1
            if m >= 3 or k == 1 and m == 2 and q[i] == q[i + 1]: break
        else: out.append(q[i]); i += 1; continue
        same = len({tuple(q[i + a * k:i + a * k + k]) for a in range(m)}) == 1
        for j in range(k):
            t = q[i + j]
            if t.startswith('Points › X') and not same or t.startswith('Points › X') and m > 2: tot = sum(int(re.search(r'(\d+) ن', T.clean(q[i + a * k + j]))[1]) for a in range(m)); t = f'Points › X Y Z: {points(tot)} في {IN(lots(m))}، كل نقطة إلى موضعها'
            elif t.startswith('Bevel') and not same: t = f'Bevel › Height وOutline: {rings(m)}، والقيم في الجدول'
            else: t = f'{t} ({T.times(m)})'
            out.append(t)
        i += m * k
    return out
def list_commands(p, y, n):
    q = commands(n); z = 14
    if not q: return y
    lh = pt(z) * LEAD; two = len(q) > 7; k = -(-len(q) // 2) if two else len(q); w = PW / 2 - .3 if two else PW - .6; hs = [sum(len(DOC.wrap(f'{i}. {t}', z, w)) for i, t in enumerate(q, 1) if (i - 1) // k == s) * lh for s in (0, 1)]
    if y + max(hs) + 1.7 > H - .4: p = new_page(None, 'الأوامر بالترتيب'); y = head(p, [(f'الخطوة {n} · الأوامر بالترتيب', 21, '#ffffff', 1)]) + .15
    else: y = bar(p, y, 'الأوامر بالترتيب') + .1
    for s in (0, 1) if two else (0,):
        u = y
        for i, t in list(enumerate(q, 1))[k * s:k * s + k]: say(t); u += p.text(W - M - .3 - w - s * (w + .3), u, w, f'{i}. {t}', z)
    y += max(hs) + .1; at = USE.at(n) if USE else f'الوقت في الفيديو: {T.at(S[n]["at"])}' if S[n].get('at') else ''; return note(p, y, at, 13, GREY) if at else y
def cover(n, boxes, cage=None, views=('front', 'plan'), text='الشكل العام قبل الخطوة', extra=None):
    """The step's first page: the whole ship as it stands, the part to work on boxed, and the commands. boxes: {view: [(corners in the drawing, words)]}"""
    a, b = TITLE[n]; p = new_page(('step', n), f'الخطوة {n}: {a}', 0); y = head(p, [(f'الخطوة {n} من {len(S)}: {a}', 20, '#ffffff', 1), (b, 13, YELT, 0)]) + .1
    for v in views: y = bar(p, y, f'{text}، {NAME[v]}، على {SHEET[v]}'); q = Ship(p, n, v, M, y, PW, cage).show(boxes.get(v, ()), extra and extra(v)); y += q.h + .12
    list_commands(p, y, n); USE and USE.has(n) and USE.commands(n, False); return p
def corners(V, name, half=False): Q = C.flat(np.atleast_2d(V), BVIEW[name]); return np.array([Q.min(0), Q.max(0)])
HERE_ = 'منطقة العمل'
def tags(num, X, taken=(), z=14):
    """Numbers beside their points, clear of the points and of each other."""
    def draw(p, fr):
        q = pt(z); used = [(X[i][0] - .2, X[i][1] - .2, X[i][0] + .2, X[i][1] + .2) for i in num] + list(taken); x0, y0, x1, y1 = fr
        for i, n in num.items():
            if not (x0 - .1 < X[i][0] < x1 + .1 and y0 - .1 < X[i][1] < y1 + .1): continue
            t = str(n); w = DOC.width(t, z, 1) / 2 + .1; h = q * .5 + .06; best = None; U = np.array(used)
            for g in (.32, .62, 1.0, 1.4):
                for a in range(0, 360, 30):
                    c, s = np.cos(np.radians(a)), np.sin(np.radians(a)); x, y = X[i][0] + c * (g + w * .8), X[i][1] + s * (g + .1); r = (x - w, y - h, x + w, y + h); bad = float((np.maximum(0, np.minimum(r[2], U[:, 2]) - np.maximum(r[0], U[:, 0])) * np.maximum(0, np.minimum(r[3], U[:, 3]) - np.maximum(r[1], U[:, 1]))).sum()) * 40 + 1e3 * (r[0] < x0 or r[1] < y0 or r[2] > x1 or r[3] > y1) + g * .3
                    if best is None or bad < best[0]: best = bad, r, x, y
                if best[0] < g * .3 + .05: break
            _, r, x, y = best; used.append(r)
            if np.hypot(x - X[i][0], y - X[i][1]) > .5 + w: p.line([X[i], (x, y)], EDGE, .03)
            p.rect(r[0], r[1], r[2] - r[0], r[3] - r[1], '#181e2a'); p.one(x, y, t, z, '#ffffff', 1, 'center')
    return draw
ASP = .45
def frames(view, x, y, least=7):
    """The window before and the window after for points going from x to y: one for both when they stay near, else one at each end."""
    a, b = window(view, x, ASP, .12, least), window(view, np.vstack([x, y]), ASP, .13, least)
    if b[2] <= max(1.7 * a[2], least * 1.3): return b, b
    c = window(view, y, ASP, .12, least); w = max(a[2], c[2]); f = lambda q: (q[0] + q[2] / 2 - w / 2, q[1] - q[3] / 2 + w * ASP / 2, w, w * ASP); return f(a), f(c)
def split(view, X, Y, ring=None, most=12, gap=1.05, least=7):
    """The squares: point sets small enough to number clearly and to list under their own pictures. ring: the order round a closed line."""
    def ok(J):
        if len(J) == 1: return True
        w = frames(view, X[J], Y[J], least)[0][2]; D = np.linalg.norm(X[J][:, None] - X[J][None], axis=2) + 1e9 * np.eye(len(J)); return w <= least + .01 and len(J) <= (16 if least > 5 else most) or len(J) <= most and np.median(D.min(1)) * PW / w >= gap or len(J) <= 3
    if ring is not None:
        half = lambda J: [J] if ok(J) else half(J[:(len(J) + 1) // 2]) + half(J[(len(J) + 1) // 2:])
        return [q for J in np.array_split(ring, -(-len(ring) // most)) for q in half(J)]
    def go(J):
        if ok(J): return [J]
        s = np.ptp(X[J], axis=0) / (1, ASP); a = int(s[1] > s[0]); o = J[np.argsort(X[J][:, a], kind='stable')]; o = o[::-1] if a else o; v = X[o][:, a]; m = len(o) / 2; g = [(abs(v[i] - v[i - 1]) - .02 * abs(i - m) * np.ptp(v) / len(o), i) for i in range(max(1, int(m * .6)), min(len(o), int(m * 1.4) + 1))]; i = max(g)[1] if g else 1; return go(o[:i]) + go(o[i:])
    return go(np.arange(len(X)))
def twins(V, ids):
    """The points on the other side that go with these."""
    out = []
    for i in ids:
        if abs(V[i, 1]) < 1e-6: continue
        d = np.abs(V - V[i] * [1, -1, 1]).sum(1); j = int(d.argmin())
        if d[j] < 1e-2 and j != i: out.append(j)
    return out
B = lambda c, view, asp, pad=.05: window(view, C.flat(c['v'], view), asp, pad)
def fit_h(c, view, w, most, pad=.05): q = C.flat(c['v'], view); return min(np.ptp(q[:, 1]) / np.ptp(q[:, 0]) * 1.06, most / w)
# ---------------------------------------------------------------- the points of a step
def pieces(n, puts, mode):
    """Every typed point: the map of the step's pieces, each piece with its squares, each square with its table. mode: slab, ring, hole, disc"""
    G = []; low = 0; rows_ = 0; least = 2.2 if mode == 'disc' else 7
    for e in puts:
        a, b = load(e[1]), load(e[2]); typed = [i for i in e[4] if i >= 0]; go = [i for i in typed if abs(b['v'][i] - a['v'][i]).max() >= .005]; two = len(e[4]) > len(typed); G.append(dict(a=a, b=b, ids=np.array(go, int), still=len(typed) - len(go), every=sorted({i if i >= 0 else ~i for i in e[4]}), typed=typed, two=two))
    two = G[0]['two']; total = sum(len(g['typed']) for g in G); go = sum(len(g['ids']) for g in G); start, last = G[0]['a'], G[-1]['b']; many = len(G) > 1; done = lambda i: [q for g in G[:i] for q in g['every']]; V6 = (TOP, UNDER) if mode == 'disc' else (FRONT, TOP, UNDER, NOSE, TAIL) if two else (FRONT, BACK, TOP, UNDER, NOSE, TAIL); wt = R(*(1.15 if x[2] in ('front', 'back') else .8 if x[2] in ('nose', 'side') else 1 for x in V6)); mid = None
    for g in G:
        X = g['a']['v'][g['ids']]
        if not len(X): g['by'] = []; continue
        if mode == 'ring': g['by'] = [(NOSE, g['ids'])]
        elif mode == 'hole':
            f = g['b']['v'][g['typed']]; m = f.mean(0); q = np.linalg.svd(f - m)[2][2]; q = q if q @ (R(-1, 0, 0) if n == 47 else m - g['a']['v'].mean(0)) > 0 else -q; g['by'] = [((*C.eye(np.degrees(np.arctan2(q[1], q[0])), np.degrees(np.arcsin(np.clip(q[2], -1, 1))))[:2], ''), g['ids'])]
        else: b = np.argmax((g['a']['n'][g['ids']] @ np.array([nof(x) for x in V6]).T) * wt, 1); g['by'] = [(x, g['ids'][b == j]) for j, x in enumerate(V6) if (b == j).any()]
    word = 'الحلقة' if mode in ('ring', 'hole') else 'الجزء'; pl = rings if mode in ('ring', 'hole') else parts
    if mode == 'hole': mid = -float(last['v'][len(start['v']) - 65:, 1].mean()) if len(last['v']) > len(start['v']) else None
    # the loops of rings, or the slabs along the ship
    if mode in ('ring', 'hole'):
        for g in G:
            e = g['b']['e']; m = np.zeros(len(g['b']['v']), bool); m[g['every']] = True; E = e[m[e].all(1)]; nb = collections.defaultdict(list); [(nb[a].append(b), nb[b].append(a)) for a, b in E]; hub = {i for i in nb if len(nb[i]) > 4}; nb = {i: [j for j in nb.get(i, []) if j not in hub] for i in g['every'] if i not in hub}; loop = [next(iter(nb))] if nb else []
            ends = [i for i in nb if len(nb[i]) == 1]; loop = [ends[0]] if ends else loop; seen = set(loop)
            while loop:
                q = [j for j in nb[loop[-1]] if j not in seen]
                if not q: break
                loop.append(q[0]); seen.add(q[0])
            g['loop'] = loop + (loop[:1] if len(loop) > 2 and loop[0] in nb[loop[-1]] else [])
    else:
        c = [(b['b']['v'][b['typed'], 0].min(), b['b']['v'][b['typed'], 0].max()) for b in G]; vx = np.r_[start['v'][:, 0], last['v'][:, 0]]; cutx = [min(vx.min(), c[0][0])] + [(p[1] + q[0]) / 2 for p, q in zip(c, c[1:])] + [max(vx.max(), c[-1][1])]
    U = last['v']; side = U[:, 1] < 1 if two else np.ones(len(U), bool)
    def slabs(q, cur=None, words=True):
        """The pieces on a view of the body: done green, present boxed, to come thin."""
        def f(p, X):
            if mode == 'disc' or q.view[2] in ('nose', 'side', ''): return
            Y = q.pts(U[side]); t, b = Y[:, 1].min() - .1, Y[:, 1].max() + .1; w0 = max(DOC.width('88', 13, 1) + .2, .1); wide = np.diff(sorted(q.pts(np.array([[x, 0, 0] for x in cutx]))[:, 0])).min() if mode == 'slab' else 0; lev = 1 if wide > w0 else 2 if wide * 2 > w0 else 3
            for i, g in enumerate(G):
                old, now = cur is not None and i < cur, i == cur
                if mode == 'slab':
                    u = sorted(q.pts(np.array([[cutx[i], 0, 0], [cutx[i + 1], 0, 0]]))[:, 0]); c = GRN if old else BOX
                    if old: p.rect(u[0], t, u[1] - u[0], b - t, '#28aa46', a=.45)
                    elif not now: p.rect(u[0], t, u[1] - u[0], b - t, line=EDGE if cur is not None else c, lw=.03 if cur is not None else .06)
                    if words: flag(p, sum(u) / 2, t + .45 + i % max(lev, 2) * .7, str(i + 1), c, 13); p.link(u[0], t, u[1] - u[0], b - t, ('piece', n, puts[0][1], i))
                elif len(g['loop']) > 1:
                    l = q.pts(g['b']['v'][g['loop']]); p.line(l, GRN if old else BOX if now or cur is None else EDGE, .1 if now else .05)
            if mode == 'slab' and cur is not None: u = sorted(q.pts(np.array([[cutx[cur], 0, 0], [cutx[cur + 1], 0, 0]]))[:, 0]); p.rect(u[0], t, u[1] - u[0], b - t, line=BOX, lw=.1)
            if mode in ('ring', 'hole') and words:
                Z = [q.pts(g['b']['v'][g['loop']]) for g in G]; xs = [z[z[:, 1].argmin()] for z in Z]; o = np.argsort([x[0] for x in xs]); lim = [-1e9] * 6; top = q.y + .35
                for i in o:
                    r = next((r for r in range(6) if lim[r] < xs[i][0] - .45), 5); lim[r] = xs[i][0] + .45; y_ = top + r * .62; p.line([(xs[i][0], y_), xs[i]], BOX, .025); flag(p, xs[i][0], y_, str(i + 1), BOX, 12); p.link(xs[i][0] - .4, y_ - .3, .8, .6, ('piece', n, puts[0][1], int(i)))
        return f
    vA, vB = (FRONT, TOP); cutA = dict(cut=mid) if mode == 'hole' else {}; still = f' و{points(total - go)} في موضعها من البداية.' if total > go else ''
    if many:
        p = new_page(('map', n), f'خريطة الخطوة: {pl(len(G))}', 1); y = head(p, [(f'الخطوة {n} · الخريطة: {pl(len(G))} بالترتيب', 21, '#ffffff', 1), (({'slab': 'نبدأ من المقدمة ونتجه إلى الذيل.', 'ring': 'كل خط أزرق حلقة نقاط في موضعها النهائي.', 'hole': 'نبدأ من حافة الفتحة ونتجه إلى الداخل، حلقة بعد حلقة. الصورة العليا مقطوعة من الوسط.'}[mode]) + f' الرقم هو ترتيب العمل. تتحرك {points(go)}.' + still, 14, YELT, 0)]) + .1
        gh = -(-len(G) // 8) * 1.55; room = H - .5 - y - gh - 2.2; wh = [(v, np.ptp(C.flat(last['v'], v)[:, 1]) / np.ptp(C.flat(last['v'], v)[:, 0])) for v in (vA, vB)]; tall = sum(r for _, r in wh) * PW * 1.1
        for v, r in wh:
            extra = {'ring': .25, 'hole': .25}.get(mode, 0); asp = max(.2, min(r * 1.08 + extra, (room * r / sum(x for _, x in wh)) / PW)); y = bar(p, y, f'{NAME[v[2]]}، على {SHEET[v[2]]}'); w = window(v, np.vstack([C.flat(last['v'], v), C.flat(start['v'], v)]), asp, .04); q = Pic(p, last if mode in ('ring', 'hole') else start, v, w, M, y, PW, **(cutA if v is FRONT else {})); q.show(grid=False, extra=slabs(q)); y += q.h + .12
        y += .05; cw = PW / 8
        for i, g in enumerate(G):
            x = W - M - (i % 8 + 1) * cw; yy = y + i // 8 * 1.5; p.rect(x + .05, yy, cw - .1, 1.4, '#eef2f7'); p.one(x + cw / 2, yy + .4, say(f'{word} {i + 1}'), 13.5, '#1a1d24', 1, 'center'); p.late(lambda q, i=i, x=x, yy=yy: q.one(x + cw / 2, yy + .97, f'صفحة {DOC.no(("piece", n, puts[0][1], i))}', 12, '#2446c8', 0, 'center')); p.link(x, yy, cw, 1.4, ('piece', n, puts[0][1], i))
    used = set()
    for gi, g in enumerate(G):
        a, b = g['a'], g['b']; V = a['v']; tag = (n, puts[0][1], gi); where = f'{word} {gi + 1} من {len(G)}' if many else 'نقاط الخطوة'; sh = mode == 'slab'
        if not len(g['ids']):
            used |= set(g['every']); continue
        cells = []; num = {}
        for view, ids in g['by']:
            u, v = C.flat(V[ids], view), C.flat(b['v'][ids], view); ring = None
            if mode in ('ring', 'hole'): ring = np.argsort(-np.unwrap(np.arctan2(*(v - v.mean(0)).T[::-1]))); pos = {j: k for k, j in enumerate(g['loop'])}; ring = np.array(sorted(range(len(ids)), key=lambda k: pos.get(ids[k], 1e6 + k))) if len(pos) > .8 * len(ids) else ring
            todo = [ring]
            if mode == 'disc': rad = np.hypot(*(u - C.flat(V, view).mean(0)).T); an = np.arctan2(*(u - C.flat(V, view).mean(0)).T); o = np.argsort(rad); cut_ = np.split(o, np.where(np.diff(rad[o]) > .15 * rad.max())[0] + 1); todo = [np.array(sorted(c, key=lambda k: an[k])) for c in cut_]
            for J in [J for q in todo for J in split(view, u, v, q, least=least)]:
                o = ids[J]
                if ring is None and mode != 'disc': f = C.flat(V[o], view); k = max(np.ptp(f[:, 1]) / 6, .5); o = o[np.lexsort((f[:, 0], -np.round(f[:, 1] / k)))]
                for i in o: num[int(i)] = len(num) + 1
                cells.append((view, o))
        lvl = dict(level=0) if mode in ('ring', 'hole') else {}; cutof = lambda c, view: dict(cut=float((c['v'][g['every']] @ nof(view)).max()) + .02) if mode in ('ring', 'hole') else {}
        final = b['v'][g['loop']] if mode in ('ring', 'hole') else None; ink = (lambda q: (lambda p: p.line(q.pts(final), INK, .075))) if mode in ('ring', 'hole') else (lambda q: (lambda p: None))
        # the piece: where it is, then its squares
        p = new_page(('piece', *tag), f'{where}: {points(len(g["ids"]))}', 1); x_ = f'من {L(f"{cutx[gi]:.0f}")} إلى {L(f"{cutx[gi + 1]:.0f}")} مم على المحور X · ' if sh else ''; y = head(p, [(f'الخطوة {n} · {where}', 21, '#ffffff', 1), (f'{x_}تتحرك {points(len(g["ids"]))} في {IN(squares(len(cells)))} · المصدر: {T.SRC(n)}' + (f' · {points(g["still"])} في موضعها' if g['still'] else ''), 13, YELT, 0)]) + .1
        if mode != 'disc':
            mw = PW / 2 - .1; r = min(.5, max(fit_h(last, v, mw, 9) for v in (vA, vB)) + (.04 if sh else 0)); q = Pic(p, a if sh else b, vA, B(last, vA, r), M, y, mw, **cutA); q.show(grid=False, extra=slabs(q, gi, False)); q2 = Pic(p, a if sh else b, vB, B(last, vB, r, .02), M + mw + .2, y, mw); q2.show(grid=False, extra=slabs(q2, gi, False)); y += q.h + .08
            y = note(p, y, (f'الأخضر اكتمل، ' if gi else '') + (('والمربع' if gi else 'المربع') + (' الأزرق هو موضع هذا الجزء بعد التحريك.' if n in FAR else ' الأزرق هو هذا الجزء.')) + (' ويتحرك الجانب الآخر معه.' if two else '') if sh else (f'الأخضر اكتمل، ' if gi else '') + ('والخط الأزرق هو هذه الحلقة.' if gi else 'الخط الأزرق هو هذه الحلقة.'), 12, GREY) + .1
        by = collections.OrderedDict()
        for ci, (view, ids) in enumerate(cells): by.setdefault(view[2], (view, []))[1].append((ci, ids))
        P = [(view, C.flat(np.vstack([V[np.concatenate([i for _, i in l])], *([] if not sh else [b['v'][np.concatenate([i for _, i in l])]])]), view), l) for view, l in by.values()]; room = H - .5 - y; best = None
        for col in range(1, len(P) + 1):
            nr = -(-len(P) // col); cw_ = (PW - .2 * (col - 1)) / col; ch = room / nr - .75; k = min(min(cw_ / (np.ptp(f[:, 0]) * 1.24 + .5), ch / (np.ptp(f[:, 1]) * 1.24 + .5)) for _, f, _ in P)
            if best is None or k > best[0]: best = k, col, nr, cw_, ch
        _, col, nr, cw_, ch = best; ch = min(ch, max(np.ptp(f[:, 1]) * 1.24 + .5 for _, f, _ in P) * best[0] * 1.6 + 2)
        for i, (view, f, l) in enumerate(P):
            x = W - M - (i % col + 1) * cw_ - .2 * (i % col); yy = y + i // col * (ch + .75); p.rect(x, yy, cw_, .65, DARK); p.text(x + .1, yy + .07, cw_ - .2, say(NAME[view[2]] + (f'، على {SHEET[view[2]]}' if sh and col < 4 else '')), 13, '#ffffff', 1, 'center', 1); q = Pic(p, a, view, window(view, f, ch / cw_, .14, 5), x, yy + .65, cw_, **cutof(a, view), **lvl)
            def cellsof(p, X, l=l, tag=tag, q=q, ink=ink):
                ink(q)(p); bs = [over(ext(X[ids]), .28) for _, ids in l]; used_ = []; cross = lambda a, b: max(0, min(a[2], b[2]) - max(a[0], b[0])) * max(0, min(a[3], b[3]) - max(a[1], b[1]))
                for b_ in bs: box(p, b_, BOX, .08)
                for (ci, ids), b_ in zip(l, bs):
                    t1, t2 = f'مربع {ci + 1}', f'ص {DOC.no(("cell", *tag, ci))}'; w = max(DOC.width(t1, 13, 1), DOC.width(t2, 11, 1)) / 2 + .16; mx, my = (b_[0] + b_[2]) / 2, (b_[1] + b_[3]) / 2
                    def cost(c): r = [(c[0] - w, c[1] - .3, c[0] + w, c[1] + .3), (c[2] - w, c[3] - .26, c[2] + w, c[3] + .26)]; return sum(10 * cross(a, o) for a in r for o in bs + used_) + sum(50 for a in r if a[0] < q.x or a[1] < q.y or a[2] > q.x + q.w or a[3] > q.y + q.h), r
                    side = [(x_, y_ - .28, x_, y_ + .28) for x_ in (b_[2] + w + .08, b_[0] - w - .08) for y_ in (my, b_[1] + .6, b_[3] - .6)]; c = min([(mx + w, y_, mx - w, y_) for y_ in (b_[1] - .32, b_[3] + .32)] + side + [(mx, b_[1] - .32, mx, b_[3] + .28)], key=lambda c: cost(c)[0]); used_ += cost(c)[1]
                    flag(p, c[0], c[1], t1, BOX, 13); flag(p, c[2], c[3], t2, '#181e2a', 11); p.link(b_[0], b_[1] - .3, b_[2] - b_[0], b_[3] - b_[1] + .6, ('cell', *tag, ci))
            fresh = [j for j in range(len(V)) if j not in used]; q.show(dots=[(sorted(used), GRN, .1), (fresh, WHT, .08), ([int(i) for _, h in l for i in h], YEL, .15)], extra=cellsof, force=list(num), sheet=sh)
        now = a; past = []; USE and USE.has(n) and not gi and USE.how(n)
        for ci, (view, ids) in enumerate(cells):
            pair = [int(i) for i in ids] + ([q for q in twins(V, ids) if q in g['every']] if g['two'] else []); nxt = moved(now, b, pair, f's{n}k{puts[0][1]}g{gi}c{ci}'); u, v = C.flat(now['v'][ids], view), C.flat(nxt['v'][ids], view); win, win2 = frames(view, u, v, least); away = win is not win2; d = np.linalg.norm(v - u, axis=1) * PW / win[2]; m = np.percentile(d, 97); sc = max([1] + [t for t in (2, 5, 10, 20, 50) if m * t <= 1.8]); lo, hi = num[int(ids[0])], num[int(ids[-1])]
            p = new_page(('cell', *tag, ci), f'المربع {ci + 1}، {NAME[view[2]]}: ' + (f'النقاط من {lo} إلى {hi}' if hi > lo else f'النقطة {lo}')); y = head(p, [(f'الخطوة {n} · {where.split(" من ")[0]} · المربع {ci + 1} من {len(cells)}', 20, '#ffffff', 1)]) + .1; bb = np.array([[win[0], win[1]], [win[0] + win[2], win[1] - win[3]]])
            if mode in ('ring', 'hole'): q = Pic(p, b, vA, B(last, vA, .42, .03), M, y, 7.4, **cutA); q.show(grid=False, extra=slabs(q, gi, False))
            else:
                q = Pic(p, a, view, B(a, view, .42, .03), M, y, 7.4)
                def here(p, X, q=q, bb=bb, s=slabs(q, gi, False) if mode == 'slab' else None): (s and gi and s(p, X)); box(p, ext(q.at(bb)), RED if s else BOX, .1)
                q.show(grid=False, extra=here, sheet=sh)
            h0 = q.h; _, f, mine = next(x for x in P if x[0][2] == view[2]); qa = Pic(p, a, view, window(view, f, h0 / 4.6, .15, 5), M + 7.55, y, 4.6, **cutof(a, view), **lvl)
            def where_(p, X, ci=ci, mine=mine, q=qa, ink=ink):
                ink(q)(p)
                for cj, i in mine: b_ = over(ext(X[i]), .1); p.rect(b_[0], b_[1], b_[2] - b_[0], b_[3] - b_[1], '#28aa46' if cj < ci else None, BOX if cj == ci else EDGE, .1 if cj == ci else .03, a=.55 if cj < ci else None)
            qa.show(dots=[(list(num), YEL, .06)], extra=where_, force=list(num), lw=.015, sheet=sh)
            tx = M + 12.35; tw = W - M - tx; t = p.text(tx, y, tw, say(NAME[view[2]] + (f'، على {SHEET[view[2]]}' if sh else '')), 14.5, NAVY, 1); t += p.text(tx, y + t, tw, say((f'النقاط من {lo} إلى {hi}. اضغط على كل نقطة' if hi > lo else f'النقطة {lo}. اضغط عليها') + '، واسحب سهمها بمسافتها في الجدول.'), 12); p.text(tx, y + t, tw, say((('الأسهم بطولها الحقيقي.' if sc == 1 else f'الأسهم مكبّرة {T.times(sc)}.') + ' الخط الوردي هو الموضع النهائي.') if mode in ('ring', 'hole') else 'الأسهم الحمراء بطولها الحقيقي.' if sc == 1 else f'الأسهم الحمراء مكبّرة {T.times(sc)} لتظهر.'), 11.5, GREY); y += h0 + .15
            y = bar(p, y, 'قبل: النقاط الصفراء في موضعها قبل التحريك'); base = [([*used, *past], GRN, .1), ([j for j in range(len(V)) if j not in used and j not in set(past) | set(map(int, ids))], WHT, .1)]; mn = {int(i): num[int(i)] for i in ids}
            q = Pic(p, now, view, win, M, y, PW, **cutof(now, view), **lvl)
            def arrows(p, X, ids=ids, u=u, v=v, sc=sc, q=q, mn=mn, ink=ink):
                K = []; ink(q)(p)
                for i, e in zip(ids, v - u):
                    g_ = R(e[0], -e[1]) * q.k * sc; m = np.linalg.norm(g_)
                    if m < .12: continue
                    a_ = X[i]; t_ = a_ + g_; g_ /= m; w = R(-g_[1], g_[0]); hd = min(.42, m * .6); p.line([a_, t_ - g_ * hd * .7], RED, .07); p.poly([t_, t_ - g_ * hd + w * hd * .42, t_ - g_ * hd - w * hd * .42], RED); K += [(*(a_ + (t_ - a_) * f - .1), *(a_ + (t_ - a_) * f + .1)) for f in np.linspace(.3, 1, max(2, min(12, int(m / .25))))]
                p.dots([X[i] for i in ids], .17, YEL, lw=.03); tags(mn, X, K)(p, (q.x, q.y, q.x + q.w, q.y + q.h))
            q.show(dots=base, force=list(map(int, ids)), extra=arrows, lw=.035, sheet=sh); y += q.h + .1; y = bar(p, y, 'بعد: النقاط في موضعها الجديد، والصورة منقولة إليه' if away else 'بعد: وصلت كل نقطة إلى موضعها'); q = Pic(p, nxt, view, win2, M, y, PW, **cutof(nxt, view), **lvl)
            q.show(dots=base, force=list(map(int, ids)), lw=.035, sheet=sh, extra=lambda p, X, q=q, mn=mn, ink=ink: [ink(q)(p), p.dots([X[i] for i in mn], .2, YEL, lw=.03), p.dots([X[i] for i in mn], .12, GRN, lw=0), tags(mn, X)(p, (q.x, q.y, q.x + q.w, q.y + q.h))]); y += q.h + .12
            r = [(str(num[int(i)]), *(D2(e) for e in b['v'][i] - a['v'][i])) for i in ids]; rows_ += len(r); BOOK.setdefault(n, []).extend((int(puts[gi][1]), int(i), *(float(e) for e in b['v'][i] - a['v'][i])) for i in ids); y = table(p, y, *(XYZ[0], r, XYZ[1], XYZ[2]), sides=1 if len(ids) == 1 else 2); low = max(low, y); USE and USE.has(n) and USE.cell(n, tag, ci, ids, num, b['v'][ids] - a['v'][ids], gi); now = nxt; past += pair
        used |= set(g['every']); far = abs(now['v'][g['ids']] - b['v'][g['ids']]).max(); assert far < 1e-9, (n, gi, far)
    USE and USE.has(n) and USE.commands(n, True)
    assert rows_ == go, (n, rows_, go); LOW.append((low, n)); return start, last, go
BOOK, LOW = {}, []
IN = lambda t: re.sub(r'ان$', 'ين', t)   # after a word like 'in'
def after(n, start, last, go):
    p = new_page(('end', n), 'الشكل بعد الخطوة', 1); y = head(p, [(f'الخطوة {n} · الشكل بعد الخطوة', 21, '#ffffff', 1), (f'وصلت {points(go)} إلى موضعها.', 14, YELT, 0)]) + .1; f = [(v, fit_h(last, v, PW, 99)) for v in (FRONT, TOP)]; room = (H - y - 2.4) / PW; k = min(1, room / sum(r for _, r in f))
    for v, r in f: y = bar(p, y, f'{NAME[v[2]]}، على {SHEET[v[2]]}'); q = Pic(p, last, v, B(last, v, r * k, .03), M, y, PW); q.show(dots=[(range(len(last['v'])), GRN, .06)], lw=.018); y += q.h + .12
# ---------------------------------------------------------------- the kinds of steps
get = lambda ev, o: next(e for e in ev if e[0] == o)
def sizes_table(p, y, n):
    v = collections.OrderedDict()
    for t in map(T.clean, S[n]['cmds']):
        m = re.fullmatch(r'(Size [XYZ]|[XYZ]) › (-?[\d.]+) مم', t)
        if m and len(v) < 6: v[m[1]] = m[2]
    r = [(a, v.get(f'Size {a}', ''), v.get(a, '')) for a in 'XYZ']; return table(p, y, ('المحور', 'المقاس (Size) مم', 'الموضع مم'), r, (1, 2, 2), (('#ffffff',) * 3, ('#1a1d24',) * 3), sides=1)
def t_import(n):
    v = {1: 'plan', 2: 'front', 3: 'side'}[n]; view = {'plan': TOP, 'front': FRONT, 'side': TAIL}[v]; a, b = TITLE[n]; p = new_page(('step', n), f'الخطوة {n}: {a}', 0); y = head(p, [(f'الخطوة {n} من {len(S)}: {a}', 20, '#ffffff', 1), (b, 13, YELT, 0)]) + .1; q_ = np.vstack([l for _, l in LINES[v]])
    y = bar(p, y, f'الرسم {v.capitalize()} كما يظهر على مستواه'); w = window(view, q_, min(.66, np.ptp(q_[:, 1]) / np.ptp(q_[:, 0]) * 1.08), .04); q = Frame(p, view, w, M, y, PW); p.rect(M, y, PW, q.h, '#eceff4'); q.clip(p); q.sheet(p); q.end(p); y += q.h + .1; y = note(p, y, 'الخط الوردي هو خط الرسم، وعليه يُبنى كل ما يأتي.') + .1; y = bar(p, y, 'صورة من البرنامج'); y = picture(p, y, f'{FILM}/step-{n:03d}.jpg', most=9.5) + .1; list_commands(p, y, n)
def near_views(V): return ('front', 'plan') if V[:, 2].mean() > 0 else ('back' if V[:, 1].mean() > 1 else 'front', 'under')
def t_start(n):
    ev = C.EV[n]; a, b = load(ev[0][2]), load(ev[-1][2]); vs = near_views(b['v']); cover(n, {v: [(corners(b['v'], v), HERE_)] for v in vs}, views=vs, text='المركبة قبل الخطوة')
    p = new_page(None, 'من الشكل البسيط إلى أبعاد الجسم', 1); y = head(p, [(f'الخطوة {n} · من الشكل البسيط إلى أبعاد الجسم', 21, '#ffffff', 1), (f'{points(len(a["v"]))} و{len(a["f"])} وجه. تتحرك كل النقاط معًا بكتابة الأبعاد والموضع.', 14, YELT, 0)]) + .1
    y = bar(p, y, 'الشكل عند البداية: كل تقاطع خطين نقطة'); q = Pic(p, a, ISO, B(a, ISO, .42, .04), M, y, PW); q.show(dots=[(range(len(a['v'])), WHT, .08)], sheet=False); y += q.h + .1
    for v in (FRONT, TOP): y = bar(p, y, f'بعد كتابة الأبعاد والموضع، {NAME[v[2]]}، على {SHEET[v[2]]}'); q = Pic(p, b, v, B(b, v, .34 if n > 8 else .29, .12), M, y, PW); q.show(dots=[(range(len(b['v'])), WHT, .07)]); y += q.h + .1
    sizes_table(p, y, n)
def t_crease(n):
    ev = C.EV[n]; k = load(ev[-1][2]); before = load(ev[0][1]); cr = sorted({i for e in k['cr'] for i in e}); m = len(get(ev, 'crease')[4]) // 2; boxes = {v: [(corners(k['v'][cr], v), HERE_)] for v in ('front', 'plan')}; cover(n, boxes, before); V = FRONT if n == 5 else ISO
    p = new_page(None, 'الحواف الحادة', 1); y = head(p, [(f'الخطوة {n} · الحواف الحادة', 21, '#ffffff', 1), (f'{T.edges(m)} بالخط الأزرق السميك تبقى حادة، ويُنعَّم بقية السطح. الأوامر: Edges ثم Sharp.', 14, YELT, 0)]) + .1; w = C.near(ev[-1][2], ev[-1][2], V, cr, px=90, most=1)[0]; w = (w[0], w[1] - w[3] / 2 + w[2] * .29, w[2], w[2] * .58)
    y = bar(p, y, 'الجسم كله، والمربع الأزرق هو المكان المكبّر في الأسفل'); r = min(.55, max(.3, fit_h(k, V, PW, 12))); q = Pic(p, k, V, B(k, V, r, .04), M, y, PW); q.show(crease=2, lw=.02, extra=lambda p, X: box(p, ext(q.at(np.array([[w[0], w[1]], [w[0] + w[2], w[1] - w[3]]]))), BOX, .12)); y += q.h + .1; y = bar(p, y, 'الحواف الحادة عن قرب'); q2 = Pic(p, k, V, w, M, y, PW); q2.show(crease=2, dots=[(range(len(k['v'])), WHT, .1), (cr, YEL, .14)])
def t_points(n):
    ev = C.EV[n]; puts = [e for e in ev if e[0] == 'put']; a, z = load(ev[0][1]), load(puts[-1][2]); typed = [i for e in puts for i in e[4] if i >= 0]; Q = np.vstack([z['v'][typed]]); boxes = {v: [(corners(Q, v), HERE_)] for v in ('front', 'plan')}; two = any(i < 0 for e in puts for i in e[4]); cover(n, boxes, a)
    for e in ev:
        if e[0] != 'divide': continue
        b, c = load(e[1]), load(e[2]); p = new_page(None, 'Divide all: الشبكة قبل التقسيم وبعده', 1); y = head(p, [(f'الخطوة {n} · الأمر الأول: Divide all', 21, '#ffffff', 1), (f'ينقسم كل مربع إلى 4، ويبقى الشكل كما هو. كان عدد النقاط {len(b["v"]):,} فأصبح {len(c["v"]):,}. اضغط Clay، ثم Divide all.', 14, YELT, 0)]) + .1; r = min(.6, fit_h(b, ISO, PW, 12.3))
        for x, t in ((b, 'قبل'), (c, 'بعد')): y = bar(p, y, f'{t}: {points(len(x["v"]))}'); q = Pic(p, x, ISO, B(x, ISO, r, .03), M, y, PW); q.show(dots=[(range(len(x['v'])), WHT, .09 if len(x['v']) < 1600 else .055)], sheet=False, lw=.03 if len(x['v']) < 1600 else .02); y += q.h + .15
    if two: pass
    s, l, go = pieces(n, puts, 'ring' if n in RINGS else 'slab'); after(n, s, l, go)
def t_hollow(n):
    ev = C.EV[n]; a, z = load(ev[0][1]), load(ev[-1][2]); i = get(ev, 'inset'); F = i[4]; f0 = load(i[1]); q_ = sorted({j for x in F for j in f0['f'][x]}); boxes = {v: [(corners(f0['v'][q_], v), 'الفتحة')] for v in ('front', 'plan')}; cover(n, boxes, a); fc = f0['v']; fn = unit(sum(np.cross(fc[f0['f'][x]] - fc[f0['f'][x]].mean(0), np.roll(fc[f0['f'][x]], -1, 0) - fc[f0['f'][x]].mean(0)).sum(0) for x in F)); V = (*C.eye(np.degrees(np.arctan2(fn[1], fn[0])) - 22, np.degrees(np.arcsin(fn[2])) + 14)[:2], ''); w = window(V, C.flat(fc[q_], V), .55, .08); b = load(i[2]); mid = -float(z['v'][len(fc):, 1].mean()); val = [C.num(T.clean(c))[0] for c in S[n]['cmds'] if T.clean(c).startswith(('Inset', 'Extrude'))]
    p = new_page(None, 'الفتحة قبل Inset وبعده', 1); y = head(p, [(f'الخطوة {n} · الفتحة قبل Inset وبعده', 21, '#ffffff', 1), (f'يترك Inset حافة بعرض {val[0]:g} مم، ويبقى الوجه الأصفر الداخلي جاهزًا للتفريغ. الأوامر: Faces ثم Inset.', 14, YELT, 0)]) + .1
    for c, t in ((f0, 'قبل: الفتحة مغلقة، والوجه المحدد بالأصفر'), (b, 'بعد: حلقة جديدة داخل الحافة')): y = bar(p, y, t); q = Pic(p, c, V, w, M, y, PW); q.show(faces=F, sheet=False, dots=[(range(len(c['v'])), WHT, .08)]); y += q.h + .12
    puts = [e for e in ev if e[0] == 'put']; s, l, go = pieces(n, puts, 'hole'); p = new_page(('end', n), 'التجويف بعد الخطوة', 1); y = head(p, [(f'الخطوة {n} · التجويف بعد الخطوة', 21, '#ffffff', 1), (f'وصلت {points(go)} إلى موضعها. الصورة العليا مقطوعة من الوسط.', 14, YELT, 0)]) + .1; y = bar(p, y, 'مقطع من الجانب، على الرسم Front'); q = Pic(p, z, FRONT, B(z, FRONT, .5, .05), M, y, PW, cut=mid); q.show(dots=[(range(len(fc), len(z['v'])), GRN, .07)], lw=.02); y += q.h + .12; y = bar(p, y, 'الفتحة من الأمام'); q = Pic(p, z, V, window(V, C.flat(fc[q_], V), .55, .1), M, y, PW); q.show(sheet=False, crease=2, lw=.02)
def t_profile(n):
    v, P, cor = FEATURE[n]; O = OUTLINE[n]; b = np.array([O.min(0), O.max(0)]); t = TITLE[n][0].split('،')[0]; cover(n, {v: [(b, HERE_)]}, views=('front', 'plan') if v == 'plan' else ('front',), text='المركبة قبل الخطوة'); view = BVIEW[v]; ax = 'X وZ' if v == 'front' else 'X وY'
    p = new_page(None, f'نقاط الخط: {points(len(P))}', 1); y = head(p, [(f'الخطوة {n} · نقاط الخط على الرسم', 21, '#ffffff', 1), (f'{t}: {points(len(P))}. اضغط على كل نقطة بالترتيب، والضغطة الثانية على النقطة تجعلها زاوية. الضغطة الأخيرة على النقطة 1 تغلق الخط.', 13.5, YELT, 0)]) + .1; k = -(-len(P) // 2); room = H - y - .5 - (k + 1) * .57 - .8; asp = min(room / PW, .85); y = bar(p, y, 'الخط الأزرق يمر بالنقاط فوق خط الرسم الوردي'); q = Frame(p, view, window(view, O, asp, .12, 8), M, y, PW); p.rect(M, y, PW, q.h, '#eceff4')
    def go(p):
        q.clip(p); q.sheet(p); p.line(q.at(O), BOX, .06); X = q.at(P)
        for x, c in zip(X, cor): p.dot(*x, .15, RED if c else YEL)
        tags({i: i + 1 for i in range(len(P))}, X)(p, (q.x, q.y, q.x + q.w, q.y + q.h)); q.end(p)
    p.late(go); y += q.h + .12; f = lambda x: f'{x:.1f}'
    LOW.append((table(p, y, ('نقطة', 'X مم', 'Z مم' if v == 'front' else 'Y مم', 'زاوية'), [(str(i), f(a[0]), f(a[1]), 'نعم' if c else '') for i, (a, c) in enumerate(zip(P, cor), 1)], (1.6, 2.6, 2.6, 1.8), (('#ffffff', '#ff8a8a', '#9db8ff' if v == 'front' else '#7fe0a0', '#ffffff'), ('#1a1d24', '#c4202a', '#2446c8' if v == 'front' else '#0f7a37', '#c4202a'))), n))
def t_project(n):
    v, P, cor = FEATURE[n - 1]; O = OUTLINE[n - 1]; b = np.array([O.min(0), O.max(0)]); both = [(b, HERE_)] + ([(b * [1, -1], HERE_)] if v == 'plan' else []); cover(n, {v: both}, views=('front', 'plan') if v == 'plan' else ('front',)); gr = 'Groove' in S[n]['ar']; view = BVIEW[v]; k = load(FINAL[0 if 'البدن' in TITLE[n][0].split(':')[0] else 1][1])
    p = new_page(None, 'موضع الشكل على الجسم، ثم النتيجة', 1); y = head(p, [(f'الخطوة {n} · الشكل على الجسم', 21, '#ffffff', 1), (('يحفر Groove مجرى رفيعًا على الخط الأزرق، في الجانبين.' if gr else 'يحفر Opening ما بداخل الخط الأزرق، في الجانبين.'), 14, YELT, 0)]) + .1; y = bar(p, y, f'موضع الشكل على الجسم، {NAME[v]}'); q = Pic(p, k, view, window(view, O, .5, .25, 14), M, y, PW); q.show(grid=False, extra=lambda p, X: p.line(q.at(O), BOX, .11)); y += q.h + .12
    if n > 16: y = bar(p, y, 'النتيجة في البرنامج، والصورة من ملف المركبة المكتمل'); picture(p, y, f'{FILM}/step-{n:03d}.jpg', most=H - y - .4)
    else: y = bar(p, y, 'المركبة بعد الخطوة، والمجرى بالخط الكحلي'); q3 = Ship(p, n + 1, v, M, y, PW).show([(b, '')]); LOW.append((y + q3.h, n))
def place(n, k):
    """The turned disc on the ship."""
    vs = near_views(k['v']); p = new_page(None, 'القرص في موضعه', 1); v = collections.OrderedDict()
    for t in map(T.clean, S[n]['cmds']):
        m = re.fullmatch(r'(Turn [XYZ]|[XYZ]) › (-?[\d.]+)(°| مم)', t)
        if m: v[m[1]] = m[2]
    y = head(p, [(f'الخطوة {n} · القرص في موضعه', 21, '#ffffff', 1), ('يُدار القرص ثم يُنقل كله إلى موضعه بكتابة الأرقام. الأوامر: All، ثم Turn، ثم X وY وZ.', 14, YELT, 0)]) + .1
    for a in vs: y = bar(p, y, f'المركبة بعد الخطوة، {NAME[a]}، على {SHEET[a]}'); q = Ship(p, n, a, M, y, PW, k).show([(corners(k['v'], a), 'القرص')]); y += q.h + .12
    y = table(p, y, ('المحور', 'الدوران (Turn)', 'الموضع مم'), [(a, v[f'Turn {a}'] + '°' if f'Turn {a}' in v else '', v.get(a, '')) for a in 'XYZ'], (1, 2, 2), (('#ffffff',) * 3, ('#1a1d24',) * 3), sides=1) + .15
    if H - y > 6.5: y = bar(p, y, 'صورة من البرنامج'); picture(p, y, f'{FILM}/step-{n:03d}.jpg', most=H - y - .4)
def start_disc(n, pre, faces, name):
    p = new_page(None, 'القرص عند البداية', 1); y = head(p, [(f'الخطوة {n} · القرص عند البداية', 21, '#ffffff', 1), (f'أسطوانة قصيرة بجانب المركبة: {points(len(pre["v"]))}. الوجه المحدد بالأصفر.', 14, YELT, 0)]) + .1; y = bar(p, y, 'الأسطوانة بعد كتابة أبعادها'); q = Pic(p, pre, HIGH, B(pre, HIGH, .62, .06), M, y, PW); q.show(faces=faces, sheet=False, dots=[(range(len(pre['v'])), WHT, .1)]); y += q.h + .15; return p, sizes_table(p, y, n) + .2
def t_bevel(n):
    ev = C.EV[n]; end = load(ev[-1][2]); vs = near_views(end['v']); cover(n, {v: [(corners(end['v'], v), 'موضع القرص')] for v in vs}, views=vs, text='المركبة قبل الخطوة'); act = [e for e in ev if e[0] in ('outline', 'bevel')]; start_disc(n, load(act[0][1]), act[0][4], ''); b = [e for e in ev if e[0] == 'bevel']; VAL = [C.num(T.clean(c)) for c in S[n]['cmds'] if T.clean(c).startswith('Bevel')]; done = load(get(ev, 'crease')[2]); mid = float((done['v'] @ nof(FRONT)).mean()); new = lambda e: list(range(len(C.cage(e[1])['v']), len(C.cage(e[2])['v']))); fin = load(b[-1][2]); assert len(VAL) == len(b)
    p = new_page(('map', n), f'خريطة الخطوة: {rings(len(b))}', 1); y = head(p, [(f'الخطوة {n} · الخريطة: {rings(len(b))} بالترتيب', 21, '#ffffff', 1), ('كل Bevel يضيف حلقة. Height الموجب إلى الأعلى والسالب إلى الأسفل، وOutline الموجب يوسّع والسالب يضيّق.', 13.5, YELT, 0)]) + .1; y = bar(p, y, 'القرص بعد كل الحلقات، مقطوعًا من الوسط'); q = Pic(p, fin, FRONT, B(fin, FRONT, .3, .1), M, y, PW, cut=mid); v = fin['v']; cx = v[:, 0].mean(); Rm = [max((i for i in new(e)), key=lambda i: v[i, 0]) for e in b]; ex = v[Rm]; rim = window(FRONT, C.flat(ex, FRONT), .42, .12, 5)
    q.show(sheet=False, lw=.015, extra=lambda p, X, q=q: box(p, ext(q.at(np.array([[rim[0], rim[1]], [rim[0] + rim[2], rim[1] - rim[3]]]))), BOX, .12)); y += q.h + .12; y = bar(p, y, 'الحافة عن قرب: رقم كل نقطة هو رقم حلقتها'); q2 = Pic(p, fin, FRONT, rim, M, y, PW, cut=mid)
    def nums(p, X): p.dots([X[i] for i in Rm], .13, YEL, lw=.03); tags({i: j for j, i in enumerate(Rm, 1)}, X, z=12)(p, (q2.x, q2.y, q2.x + q2.w, q2.y + q2.h))
    q2.show(sheet=False, lw=.02, force=Rm, extra=nums); y += q2.h + .12; f = lambda x: L(f'{x:g}') if x < 0 else f'{x:g}'; LOW.append((table(p, y, ('حلقة', 'Height مم', 'Outline مم'), [(str(i), f(h), f(o)) for i, (h, o) in enumerate(VAL, 1)], (1.3, 2.6, 2.6), (('#ffffff', '#9db8ff', '#7fe0a0'), ('#1a1d24', '#2446c8', '#0f7a37')), RH=.54), n))
    for j in range(0, len(b), 2):
        p = new_page(None, f'الحلقات من {j + 1} إلى {min(j + 2, len(b))}' if j + 1 < len(b) else f'الحلقة {j + 1}'); y = head(p, [(f'الخطوة {n} · ' + (f'الحلقتان {j + 1} و{j + 2} من {len(b)}' if j + 1 < len(b) else f'الحلقة {j + 1} من {len(b)}'), 20, '#ffffff', 1)]) + .1; q = Pic(p, fin, FRONT, B(fin, FRONT, .2, .1), M, y, 7.4, cut=mid); hold = q; ws = []
        for i in range(j, min(j + 2, len(b))): c = load(b[i][2]); r = new(b[i]); z = np.array(r + [x for a in range(max(0, i - 2), i) for x in new(b[a])]); rx = abs(c['v'][z][:, 0] - cx).max(); m = z[c['v'][z][:, 0] > cx + .55 * rx]; ws.append((i, c, r, window(FRONT, C.flat(c['v'][m], FRONT), .55, .25, 9)))
        hold.show(grid=False, sheet=False, extra=lambda p, X, q=hold, w=ws[0][3]: box(p, ext(q.at(np.array([[w[0], w[1]], [w[0] + w[2], w[1] - w[3]]]))), BOX, .1)); p.text(M + 7.7, y, PW - 7.8, say('الصورة الصغيرة هي القرص المكتمل مقطوعًا، والمربع الأزرق هو المكان المكبّر. الأصفر حلقة جديدة، والأخضر حلقات سابقة.'), 12.5, GREY); y += hold.h + .15
        for i, c, r, w in ws: h, o = VAL[i]; y = bar(p, y, f'الحلقة {i + 1}: Height {f(h)} ({"إلى الأعلى" if h > 0 else "إلى الأسفل"})، وOutline {f(o)} ({"أوسع" if o > 0 else "أضيق"})'); q = Pic(p, c, FRONT, w, M, y, PW, cut=mid); q.show(sheet=False, force=r, dots=[([x for a in range(i) for x in new(b[a])], GRN, .12), (r, YEL, .17)]); y += q.h + .12
    crease_page(n, done); place(n, end)
def crease_page(n, k):
    p = new_page(None, 'الحواف الحادة', 1); y = head(p, [(f'الخطوة {n} · الحواف الحادة', 21, '#ffffff', 1), ('الخطوط الزرقاء السميكة تبقى حادة بعد Smooth. الأوامر: Edges ثم Sharp.', 14, YELT, 0)]) + .1; y = bar(p, y, 'القرص كله'); q = Pic(p, k, HIGH, B(k, HIGH, .6, .05), M, y, PW); cr = sorted({i for e in k['cr'] for i in e}); o = max(cr, key=lambda i: k['v'][i] @ (HIGH[0] * .9 - HIGH[1] * .5)); c = C.flat(k['v'][o][None], HIGH)[0]; w = B(k, HIGH, .6, .05)[2] * .26; w = (c[0] - w * .7, c[1] + w * .3, w, w * .6); q.show(sheet=False, crease=2, lw=.015, extra=lambda p, X: box(p, ext(q.at(np.array([[w[0], w[1]], [w[0] + w[2], w[1] - w[3]]]))), BOX, .12)); y += q.h + .12; y = bar(p, y, 'المربع الأزرق عن قرب'); q2 = Pic(p, k, HIGH, w, M, y, PW); q2.show(sheet=False, crease=2, lw=.03)
def t_open(n):
    ev = C.EV[n]; end = load(ev[-1][2]); vs = near_views(end['v']); cover(n, {v: [(corners(end['v'], v), 'موضع القرص')] for v in vs}, views=vs, text='المركبة قبل الخطوة'); i, h = get(ev, 'inset'), get(ev, 'bridge'); a, b, c = load(i[1]), load(i[2]), load(h[2]); g = list(range(len(a['v']), len(b['v']))); start_disc(n, a, i[4], ''); val = next(C.num(T.clean(x))[0] for x in S[n]['cmds'] if T.clean(x).startswith('Inset'))
    p = new_page(None, 'Inset ثم Bridge', 1); y = head(p, [(f'الخطوة {n} · فتح القرص من الوسط', 21, '#ffffff', 1), (f'يضيف Inset بقيمة {val:g} مم حلقة داخل حافة كل وجه، ثم يصل Bridge بين الوجهين فينفتح الوسط.', 14, YELT, 0)]) + .1
    for x, t, k in ((b, 'بعد Inset: الأصفر هو الحلقة الجديدة على الوجهين', dict(faces=i[4])), (c, 'بعد Bridge: الوسط مفتوح', {})): y = bar(p, y, t); q = Pic(p, x, HIGH, B(x, HIGH, .6, .06), M, y, PW); q.show(sheet=False, dots=[(range(len(x['v'])), WHT, .08), (g, YEL, .12)], **k); y += q.h + .15
    puts = [e for e in ev if e[0] == 'put']; pieces(n, puts, 'disc'); crease_page(n, load(get(ev, 'crease')[2])); place(n, end)
def t_last(n):
    a, b = TITLE[n]; nac = load(FINAL[2][1])['v']; lin = load(FINAL[5][1])['v']; two = [(corners(q * [1, s, 1], 'plan'), t) for q, s, t in ({102: ((nac, 1, 'الأصل'), (nac, -1, 'النسخة المعكوسة')), 103: ((lin, 1, 'المدخل'), (lin, -1, 'المدخل'))}.get(n, ()))]; k = 49 if n > 102 else 47; p = new_page(('step', n), f'الخطوة {n}: {a}', 0); y = head(p, [(f'الخطوة {n} من {len(S)}: {a}', 20, '#ffffff', 1), (b, 13, YELT, 0)]) + .1
    for v in ('front', 'plan'): y = bar(p, y, f'{"الشكل العام قبل الخطوة" if n < 104 else "المركبة كاملة"}، {NAME[v]}، على {SHEET[v]}'); q = Ship(p, n, v, M, y, PW, k=k).show(two if v == 'plan' else [(corners({102: nac, 103: lin}[n], v), HERE_)] if n < 104 else ()); y += q.h + .12
    list_commands(p, y, n); p = new_page(None, 'صورة من البرنامج', 1); y = head(p, [(f'الخطوة {n} · صورة من البرنامج', 21, '#ffffff', 1)]) + .1; y = picture(p, y, f'{FILM}/step-{n:03d}.jpg') + .15
    if n == 106: y = bar(p, y, 'القياس النهائي'); y = table(p, y + .1, ('القياس', 'مم'), [('أبعد نقطة ظاهرة عن الرسم', '0.089'), ('أبعد نقطة في حواف الفتحات والمجاري', '0.050'), ('أبعد فرق في حدود المركبة من الجهات الثلاث', '0.080'), ('أبعد فرق عن الصورة الأصلية (وفرق الرسم نفسه 0.561)', '0.538')], (5, 1), (('#ffffff',) * 2, ('#1a1d24',) * 2), sides=1)
def step(n): (t_import if n < 4 else t_start if n in (4, 9, 43, 48, 51, 54, 58) else t_crease if n in (5, 11, 45, 50, 53, 56, 60) else t_hollow if n in HOLLOW else t_project if n < 43 and n % 2 == 0 and n > 12 else t_profile if n in FEATURE else t_bevel if n in BEVEL else t_open if n in OPEN else t_last if n > 101 else t_points)(n)
# ---------------------------------------------------------------- the book
def front(order):
    p = new_page('front', 'كيف تقرأ هذا الملف', 0); y = head(p, [('تشكيل المركبة في SolidSketch', 27, '#ffffff', 1), (f'{len(S)} خطوة بالترتيب، من الكرة الأولى إلى المركبة المكتملة', 16, YELT, 1)]) + .2; nac = built(103)
    y = bar(p, y, 'المركبة المكتملة، من الجانب'); q = Ship(p, 104, 'front', M, y, PW, k=49).show(); y += q.h + .25
    for t in ('كل خطوة تبدأ بالشكل العام للمركبة كما هي في تلك اللحظة، وعليه مربع أزرق حول منطقة العمل، ومعه الأوامر بالترتيب. أسماء الأوامر مكتوبة بالإنجليزية كما تظهر في البرنامج.', 'ثم تأتي خريطة الخطوة، وفيها الأجزاء مرقمة بترتيب العمل، ومع كل جزء رقم صفحته. اضغط على الجزء لتنتقل إليه.', 'وفي كل جزء مربعات صغيرة مرقمة. اضغط على المربع لتفتح صفحته، وفيها النقاط قبل التحريك وبعده، وجدول المسافات على X وY وZ.', 'لتحريك نقطة بيدك: افتح Clay، واختر Points، واضغط على النقطة، ثم اسحب السهم الأحمر X أو الأخضر Y أو الأزرق Z بالمسافة المكتوبة. ويمكنك كتابة الموضع بدل السحب.', 'الموجب على X يتجه إلى الذيل، وعلى Y إلى الجانب البعيد، وعلى Z إلى الأعلى. والسالب عكسه.', 'الأصفر نقاط ستتحرك، والأخضر نقاط اكتملت، والأبيض نقاط لم يأتِ دورها. والخط الوردي هو خط الرسم، والخط الكحلي فتحة أو مجرى اكتمل.', USE.about if USE else ('في فيديو اللمس حُرِّكت كل نقطة بالإصبع كما في هذه الصور، والأرقام هنا هي أرقام ذلك البناء نفسه.' if USE else 'في الفيديو نُفِّذت حركة كل جزء بأمر مسجل واحد، والأرقام هنا هي أرقام ذلك البناء نفسه.')): y = note(p, y, t, 15.5) + .22
    per = 36
    for i in range(0, len(order), per):
        p = new_page(('list', i), 'فهرس الخطوات' if not i else None, 0); y = head(p, [('فهرس الخطوات', 21, '#ffffff', 1), ('اضغط على الخطوة لتنتقل إليها.', 13, YELT, 0)]) + .15
        for j, n in enumerate(order[i:i + per]):
            yy = y + j * .74
            if j % 2 == 0: p.rect(M, yy, PW, .74, '#eef2f7')
            t = TITLE[n][0]; z = 13
            while DOC.width(t, z) > PW - 4.4: z -= .5
            p.one(W - M - .3, yy + .37, str(n), 13, NAVY, 1, 'right'); p.one(W - M - 1.4, yy + .37, say(t), z, al='right'); p.late(lambda q, n=n, yy=yy: q.one(M + .3, yy + .37, str(DOC.no(('step', n))), 13, '#2446c8', 0)); p.link(M, yy, PW, .74, ('step', n))
def make(a):
    """One step's pages. Counting: how many and where the names are; else the packed pages."""
    global DOC, COUNTING
    n, known, first = a; COUNTING = known is None; DOC = new_doc(); DOC.known, DOC.first = known, first; BOOK.clear(); LOW.clear(); SAID.clear(); JOBS.clear(); SEEN.clear(); RAW.clear(); t = time.time()
    USE and USE.told.clear()
    try: front(ONLY or sorted(S)) if n == 0 else step(n); n and USE and USE.has(n) and USE.commands(n, True); flush(True)
    except Exception as e: import traceback; return n, traceback.format_exc()
    C.MEM.clear()
    if COUNTING: return n, len(DOC.pages), DOC.where, dict(BOOK), list(LOW), set(SAID)
    pickle.dump(DOC.pieces(), open(f'{WORK}/step{n}.pkl', 'wb')); return n, len(DOC.pages), round(time.time() - t, 1)
def bad(r):
    q = [x for x in r if isinstance(x[1], str)]
    if q: print(q[0][0], q[0][1], '\nfailed steps:', [x[0] for x in q]); sys.exit(1)
if __name__ == '__main__':
    os.makedirs(WORK, exist_ok=True); order = ONLY or sorted(S); todo = [0] + order; w = lambda n: -sum(len(e[4]) for e in C.EV.get(n, ()) if e[0] == 'put'); big = sorted(todo, key=w); t0 = time.time()
    if not os.environ.get('JOIN'):
     with Pool(4) as pool:   # JOIN=1: only put the finished steps together again
         r = pool.map(make, [(n, None, 0) for n in big], 1); bad(r); cnt = {x[0]: x for x in r}; first, known, k = {}, {}, 0
         for n in todo: first[n] = k; known.update({a: b + k for a, b in cnt[n][2].items()}); k += cnt[n][1]
         rows = sum(len(v) for x in r for v in x[3].values()); said = set().union(*(x[5] for x in r)); street = sorted(t for t in said if re.search(T.STREET, t)); json.dump({str(a): b for x in r for a, b in x[3].items()}, open(f'{WORK}/rows.json', 'w')); open(f'{WORK}/said.txt', 'w').write('\n'.join(sorted(said)))
         print(k, 'pages', rows, 'rows of points; lowest table', max((y for x in r for y in x[4]), default=0), 'of', H, 'cm; colloquial left:', street, round(time.time() - t0), 's', flush=True)
         if os.environ.get('COUNT'): sys.exit()
         if not os.path.exists(f'{WORK}/ship-under-49.npz'): list(pool.map(bases, list(BVIEW), 1))
         r = []
         for x in pool.imap_unordered(make, [(n, known, first[n]) for n in big], 1): r.append(x); print(*x[:3] if not isinstance(x[1], str) else x, round(time.time() - t0), 's', flush=True)
         bad(r)
    book = new_doc(); first = {}
    for n in todo: first[n] = len(book.pages); book.take(pickle.load(open(f'{WORK}/step{n}.pkl', 'rb')))
    book.save(OUT); mb = lambda f: round(os.path.getsize(f) / 1e6, 1); print(OUT, len(book.pages), 'pages', mb(OUT), 'MB', round(time.time() - t0), 's', flush=True)
    if ONLY: sys.exit()
    # the same pages in volumes: cut before a step where one is near, else before a piece
    big_ = {k: len(v[1]) for k, v in book.images.items()} | {'X' + k: len(zlib.compress(v[1].encode('latin-1'), 6)) for k, v in book.forms.items()}; best = {}
    for d, _, n in book.marks: best[n] = min(d, best.get(n, 9))
    lo = 0; vol = []; seen = set(); w = 0; at = []
    for i, p in enumerate(book.pages): new = (set(p.use[0]) | {'X' + x for x in p.use[1]}) - seen; seen |= new; w += len(p.packed) + 900 + sum(big_[k] for k in new); at.append(w / 1e6)
    while lo < len(book.pages):
        base_ = at[lo - 1] if lo else 0; hi = next((i for i in range(lo, len(at)) if at[i] - base_ > VOL), len(at))
        if hi < len(at): hi = next((n - 1 for d, m in ((0, .7), (1, .5)) for n in range(hi + 1, lo + 1, -1) if best.get(n, 9) <= d and at[n - 2] - base_ > m * VOL), hi)
        vol.append((lo, hi)); lo = hi
    steps = [(first[n], n) for n in order]; st = lambda i: max((n for f_, n in steps if f_ <= i), default=1)
    def one(a): i, (x, y) = a; f_ = f'{OUT[:-4]}-{i:02d}-of-{len(vol)}.pdf'; book.save(f_, x, y); return f'{f_} pages {x + 1}-{y} steps {st(x)}-{st(y - 1)} {mb(f_)} MB'
    for l in map(one, enumerate(vol, 1)): print(l, flush=True)
