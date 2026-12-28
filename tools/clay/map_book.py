"""The steps as a map: before each step the whole shape with the part to work on boxed, then that part, then its small squares one by one.
python3 map_book.py <points binary> <folder of its replay> <work folder> <facts.json> <film's steps.json> <out.pdf> <steps, comma apart>"""
import sys, os, json, re, io, subprocess, collections
from concurrent.futures import ThreadPoolExecutor
BIN, ST, WORK, FACTS, STEPS, OUT, WHICH = sys.argv[1:8]; sys.argv = ['close_ups.py', BIN, ST, WORK]
import close_ups as C
from pdfbook import Doc, pt, LEAD
import numpy as np
from PIL import Image
HERE = os.path.dirname(os.path.abspath(__file__)); FD = '/usr/share/fonts/truetype/dejavu/DejaVuSans'; DOC = Doc([(FD + '.ttf', 'DVS'), (FD + '-Bold.ttf', 'DVSB')]); W, H, M = DOC.W, DOC.H, .4; PW = W - 2 * M
NAVY, DARK, YELT, GREY = '#1f3a5f', '#181e2a', '#ffc85a', '#4b5563'; INK, RED, YEL, GRN, WHT, EDGE, BOX = (235, 0, 100), (225, 30, 40), (255, 200, 0), (40, 170, 70), (255, 255, 255), (20, 30, 40), (20, 70, 215)
S = {s['n']: s for s in json.load(open(STEPS))}; LINES = {n: [(o, np.array(q)) for o, q in v] for n, v in json.load(open(HERE + '/set/lines.json')).items()}; clean = lambda t: t.replace('\u200e', '').replace('\u200f', '')
LINES['under'] = [(o, q * [1, -1]) for o, q in LINES['plan']]; LINES['nose'] = [(o, q * [-1, 1]) for o, q in LINES['side']]
R = lambda *a: np.array(a, float); FRONT, TOP, UNDER = C.FRONT, C.TOP, C.UNDER; NOSE = (R(0, -1, 0), R(0, 0, 1), 'nose'); TAIL = (R(0, 1, 0), R(0, 0, 1), 'side')
NAME = {'front': 'من الجنب', 'plan': 'من فوق', 'under': 'من تحت', 'nose': 'من قدام', 'side': 'من ورا'}; SHEET = {'front': 'رسمة Front', 'plan': 'رسمة Plan', 'under': 'رسمة Plan', 'nose': 'رسمة Side', 'side': 'رسمة Side'}
SRC = lambda s: 'بروفايلات البدن، صفحات 15 لحد 27'
JOBS = []; PX = 50  # raster pixels to a cm of page: only the soft shading is a picture, every line and point is drawn as such
def state(c, name):
    """A cage as the C++ side reads it, written once."""
    f = f'{WORK}/{name}.cage'
    if not os.path.exists(f):
        a = open(c['src']).read().split('\n'); n = len(c['v']); open(f, 'w').write('\n'.join([a[0]] + [' '.join(f'{x:.6g}' for x in p) for p in c['v']] + a[n + 1:]))
    return f
def load(k): c = dict(C.cage(k)); c['src'] = c['file'] = f'{ST}/s{k:04d}.cage'; return c
def moved(c, to, ids, name): d = dict(c); d['v'] = c['v'].copy(); d['v'][ids] = to['v'][ids]; d['file'] = state(d, name); return d
def window(view, Q, asp, pad=.08, least=0):
    """The window (u0, v1, width, height) mm of shape [asp] = height / width round flat points."""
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
class Pic:
    """One view of a cage at a place on a page. show(...) draws; at() turns the space into the page."""
    def __init__(s, p, c, view, win, x, y, w, body=True):
        s.p, s.c, s.view, s.win, s.x, s.y, s.w = p, c, view, win, x, y, w; s.h = w * win[3] / win[2]; s.k = w / win[2]; s.px = max(60, round(w * PX)); s.py = round(s.px * win[3] / win[2]); s.n = np.cross(view[0], view[1])
        lv = min(1 if len(c['f']) > 1800 else 3, c['l']); line = f'{c["file"]} {lv} {s.px} {s.py} {" ".join(f"{q:.9g}" for q in (*view[0], *view[1], win[0], win[1], s.px / win[2]))} 1e+09'; s.i = next((i for i, l in enumerate(JOBS) if l == line), None) if len(JOBS) < 1 else None
        s.i = SEEN.setdefault(line, len(JOBS)); JOBS.append(line) if s.i == len(JOBS) else None
    def at(s, Q): return np.c_[s.x + (Q[:, 0] - s.win[0]) * s.k, s.y + (s.win[1] - Q[:, 1]) * s.k]
    def pts(s, V): return s.at(C.flat(V, s.view))
    def show(s, grid=True, dots=(), sheet=True, force=(), lw=.03, r=.1, extra=None):
        """dots: [(ids, colour, radius)]; later ones on top. extra(p, seen) draws more inside the frame."""
        def go(p):
            im, z = RAW[s.i]; key = f'j{s.i}'
            if key not in DOC.images: b = io.BytesIO(); im.save(b, 'JPEG', quality=82, optimize=True, progressive=True); DOC.jpeg(key, b.getvalue(), *im.size)
            p.raw(f'q {s.x:.3f} {s.y:.3f} {s.w:.3f} {s.h:.3f} re W n'); p.image(key, s.x, s.y, s.w, s.h); c = s.c; v = c['v']; X = s.pts(v); dp = v @ s.n; q = s.px / s.w; xi, yi = ((X[:, 0] - s.x) * q).round().astype(int), ((X[:, 1] - s.y) * q).round().astype(int); ins = (xi >= 0) & (xi < s.px) & (yi >= 0) & (yi < s.py)
            zz = np.full(len(v), -1e9); zn = zz.copy(); Q = np.array([z[(yi[ins] + a).clip(0, s.py - 1), (xi[ins] + b).clip(0, s.px - 1)] for a in (-2, 0, 2) for b in (-2, 0, 2)]); zz[ins] = Q.max(0); zn[ins] = np.where(Q > -1e8, Q, 1e9).min(0); body = np.ptp(v, axis=0).max(); nn = c['n'] @ s.n
            see = ((dp >= zz - .012 * body) | ((nn > .1) & (dp >= zz - .05 * body))) & (nn > -.35) | ((zz > -1e8) & (dp >= zn - .0015 * body)); see[list(force)] = True
            if sheet and s.view[2]:
                key_ = ('sheet', s.view[2], round(s.x, 3), round(s.y, 3), round(s.w, 3), *np.round(s.win, 3))
                def lines(p):
                    for o, l in LINES[s.view[2]]:
                        l = s.at(l)
                        if l[:, 0].max() < s.x or l[:, 0].min() > s.x + s.w or l[:, 1].max() < s.y or l[:, 1].min() > s.y + s.h: continue
                        p.line(simple(l), INK, .075 if o else .045)
                p.form(DOC.form(key_, lines))
            if grid:
                E = c['e'][see[c['e'][:, 0]] & see[c['e'][:, 1]]]; on = ((X[E].max(1) > (s.x, s.y)) & (X[E].min(1) < (s.x + s.w, s.y + s.h))).all(1); p.raw(f'0.086 0.188 0.243 RG {lw:.3f} w ' + ' '.join(f'{a[0]:.3f} {a[1]:.3f} m {b[0]:.3f} {b[1]:.3f} l' for a, b in X[E[on]]) + ' S')
                cr = [(a, b) for a, b in c['cr'] if see[a] and see[b]]
                if cr: p.raw(f'0.06 0.14 0.59 RG {lw * 2:.3f} w ' + ' '.join(f'{X[a][0]:.3f} {X[a][1]:.3f} m {X[b][0]:.3f} {X[b][1]:.3f} l' for a, b in cr) + ' S')
            for ids, col, rad in dots:
                p.dots([X[j] for j in ids if see[j] and s.x - .3 < X[j][0] < s.x + s.w + .3 and s.y - .3 < X[j][1] < s.y + s.h + .3], rad, col, lw=.035 if rad > .07 else 0)
            if extra: extra(p, X)
            p.raw('Q'); p.rect(s.x, s.y, s.w, s.h, line='#6b7280', lw=.02)
        s.p.late(go); return s
SEEN = {}; RAW = {}
def render():
    """Every queued view, shaded by the C++ part, four at a time."""
    JW = [l.split() for l in JOBS]; n = len(JOBS)
    def part(t):
        f = f'{WORK}/jobs{t}.txt'; open(f, 'w').write('\n'.join(f'{JOBS[i]} {WORK}/{i}.raw' for i in range(t, n, 4)) + '\n'); subprocess.run([BIN, 'draw', f], check=True)
    with ThreadPoolExecutor(4) as ex: list(ex.map(part, range(min(4, n))))
    for i in range(n): w, h = int(JW[i][2]), int(JW[i][3]); b = open(f'{WORK}/{i}.raw', 'rb').read(); RAW[i] = Image.fromarray(np.frombuffer(b[:3 * w * h], 'uint8').reshape(h, w, 3)), np.frombuffer(b[3 * w * h:], 'float32').reshape(h, w); os.remove(f'{WORK}/{i}.raw')
def head(p, rows, c=NAVY, y=M, side=0):
    """A bar of text lines [(text, size, colour, bold)]; returns the height below it."""
    q = [(t, z, k, b, DOC.wrap(t, z, PW - .8 - (2.6 if c == NAVY else 0), b)) for t, z, k, b in rows]; h = sum(len(L) * pt(z) * LEAD for _, z, _, _, L in q) + .25; p.rect(M, y, PW, h, c); u = y + .12
    for t, z, k, b, _ in q: e = 2.6 if c == NAVY else 0; u += p.text(M + .4 + e, u, PW - .8 - e, t, z, k, b)
    return y + h
def split(view, X, Y, ids, asp, wide, most=12, gap=1.05):
    """The squares: point sets small enough to number clearly and to list under their own pictures. [wide]: cm of the picture."""
    J = np.arange(len(ids))
    def go(J, depth=0):
        P = np.vstack([X[J], Y[J]]); w = window(view, P, asp, .12, 7); k = wide / w[2]; ok = len(J) <= most
        if ok and len(J) > 1: D = np.linalg.norm(X[J][:, None] - X[J][None], axis=2) + 1e9 * np.eye(len(J)); ok = np.median(D.min(1)) * k >= gap
        if ok or len(J) == 1 or w[2] <= 7.01: return [J]
        s = np.ptp(X[J], axis=0) / (1, asp); a = int(s[1] > s[0]); o = J[np.argsort(X[J][:, a], kind='stable')]
        if a: o = o[::-1]
        v = X[o][:, a]; m = len(o) / 2; g = [(abs(v[i] - v[i - 1]) - .02 * abs(i - m) * np.ptp(v) / len(o), i) for i in range(max(1, int(m * .6)), min(len(o), int(m * 1.4) + 1))]; i = max(g)[1] if g else 1; return go(o[:i]) + go(o[i:])
    return go(J)
def tags(num, X, taken=(), z=14):
    """Numbers beside their points, clear of the points and of each other."""
    def draw(p, frame):
        q = pt(z); used = [(X[i][0] - .2, X[i][1] - .2, X[i][0] + .2, X[i][1] + .2) for i in num] + list(taken); x0, y0, x1, y1 = frame
        for i, n in num.items():
            t = str(n); w = DOC.width(t, z, 1) / 2 + .1; h = q * .5 + .06; best = None
            for g in (.32, .62, 1.0, 1.4):
                for a in range(0, 360, 30):
                    c, s = np.cos(np.radians(a)), np.sin(np.radians(a)); x, y = X[i][0] + c * (g + w * .8), X[i][1] + s * (g + .1); r = (x - w, y - h, x + w, y + h); bad = sum(max(0, min(r[2], o[2]) - max(r[0], o[0])) * max(0, min(r[3], o[3]) - max(r[1], o[1])) for o in used) * 40 + 1e3 * (r[0] < x0 or r[1] < y0 or r[2] > x1 or r[3] > y1) + g * .3
                    if best is None or bad < best[0]: best = bad, r, x, y
                if best[0] < g * .3 + .05: break
            _, r, x, y = best; used.append(r)
            if np.hypot(x - X[i][0], y - X[i][1]) > .5 + w: p.line([X[i], (x, y)], EDGE, .03)
            p.rect(r[0], r[1], r[2] - r[0], r[3] - r[1], '#181e2a'); p.one(x, y, t, z, '#ffffff', 1, 'center')
    return draw
def box(p, b, c, lw=.09): p.rect(b[0], b[1], b[2] - b[0], b[3] - b[1], line=c, lw=lw)
def over(b, m=.12): return b[0] - m, b[1] - m, b[2] + m, b[3] + m
def ext(Q): return (*Q.min(0), *Q.max(0))
def flag(p, x, y, t, c, z=13, al='center', tc='#ffffff'):
    w = DOC.width(t, z, 1) + .24; h = pt(z) * 1.3; x0 = x - w * dict(left=0, center=.5, right=1)[al]; p.rect(x0, y - h / 2, w, h, c); p.one(x0 + w / 2, y, t, z, tc, 1, 'center'); return x0, y - h / 2, w, h
def foot(p): p.late(lambda q: q.one(M + .3, M + .55, f'صفحة {DOC.pages.index(q) + 1}', 13, '#c9d6e6', 0))
def step(n):
    ev = C.EV[n]; s = S[n]; puts = [e for e in ev if e[0] == 'put']; first, last = load(ev[0][1]), load(ev[-1][2]); start = load(puts[0][1]); V = start['v']; name = clean(s['ar']); G = []
    for e in puts:
        a, b = load(e[1]), load(e[2]); typed = [i for i in e[4] if i >= 0]; go = [i for i in typed if abs(b['v'][i] - a['v'][i]).max() >= .005]; twin = dict(zip(typed, [~i for i in e[4] if i < 0])) if len(e[4]) == 2 * len(typed) else {}; G.append(dict(a=a, b=b, ids=np.array(go), still=len(typed) - len(go), every=sorted({i if i >= 0 else ~i for i in e[4]})))
    al = np.concatenate([g['ids'] for g in G]); total = sum(len(g['ids']) + g['still'] for g in G); foot_ = []
    # where each point is best seen
    VS = (FRONT, TOP, UNDER, NOSE, TAIL); wt = R(1.15, 1, 1, .8, .8)
    for g in G: b = np.argmax((g['a']['n'][g['ids']] @ np.array([np.cross(x[0], x[1]) for x in VS]).T) * wt, 1); g['by'] = [(x, g['ids'][b == j]) for j, x in enumerate(VS) if (b == j).any()]
    done = lambda i: [q for g in G[:i] for q in g['every']]
    # 1. the whole shape, and the box
    p = DOC.page(('step', n), f'خطوة {n}: {name}'); y = head(p, [(f'خطوة {n} من {len(S)}: {name}', 21, '#ffffff', 1), (clean(s['why']), 13, YELT, 0)]) + .1
    B = lambda c, view, asp, pad=.05: window(view, C.flat(c['v'], view), asp, pad)
    def big(c, view, y, asp, t, mark=None, **kw):
        y = head(p, [(t, 15, '#ffffff', 1)], DARK, y); q = Pic(p, c, view, B(c, view, asp), M, y, PW); q.show(**kw) if not mark else q.show(**kw, extra=lambda p, X: mark(p, q)); return y + q.h + .15
    def mark(p, q): b = over(ext(q.pts(first['v'][[i for i in range(len(first['v'])) if first['v'][i, 1] < 1]])) , .1); box(p, b, BOX, .13); flag(p, (b[0] + b[2]) / 2, b[1] + .45, 'هنشتغل هنا', BOX, 15)
    y = big(first, FRONT, y, .29, 'الشكل العام قبل الخطوة، من الجنب على رسمة Front', mark, grid=False); y = big(first, TOP, y, .62, 'الشكل العام قبل الخطوة، من فوق على رسمة Plan. الناحية التانية بتتحرك معاها', mark, grid=False)
    cmds = [f'{clean(t)}' for t in s['cmds']]; runs = []
    for t in cmds:
        k = re.sub(r'\d+ نقطة', '', t)
        if runs and runs[-1][1] == k: runs[-1][2] += 1
        else: runs.append([t, k, 1])
    y = head(p, [('الأوامر بالترتيب', 15, '#ffffff', 1)], DARK, y) + .1
    for i, (t, k, m) in enumerate(runs, 1): y += p.text(M + .3, y, PW - .6, f'{i}. ' + (t if m == 1 else f'Points › X Y Z: {total} نقطة، كل واحدة لمكانها، على {m} حتة' if k.startswith('Points') else f'{t} ({m} مرات)'), 14)
    if s.get('at'): p.text(M + .3, y, PW - .6, f'الوقت في الفيديو: {clean(s["at"])}', 13, GREY)
    foot(p)
    # 2. commands before the points
    for e in ev:
        if e[0] != 'divide': continue
        a, b = load(e[1]), load(e[2]); p = DOC.page(None, 'Divide all: الشبكة قبل وبعد', 1); y = head(p, [(f'خطوة {n} · الأمر الأول: Divide all', 21, '#ffffff', 1), (f'كل مربع بيتقسم 4، والشكل زي ما هو. النقط كانت {len(a["v"])} وبقت {len(b["v"])}. دوس Clay، وبعدها Divide all.', 14, YELT, 0)]) + .1
        for c, t in ((a, 'قبل'), (b, 'بعد')):
            y = head(p, [(f'{t}: {len(c["v"])} نقطة', 15, '#ffffff', 1)], DARK, y); q = Pic(p, c, C.ISO, B(c, C.ISO, .56, .03), M, y, PW); q.show(dots=[(range(len(c['v'])), WHT, .09)], sheet=False); y += q.h + .15
        foot(p)
    # 3. the map of the pieces
    p = DOC.page(('map', n), f'خريطة الخطوة: {len(G)} حتة', 1); y = head(p, [(f'خطوة {n} · الخريطة: {len(G)} حتة بالترتيب', 21, '#ffffff', 1), (f'بنبدأ من المقدمة ونمشي للديل. كل مربع حتة، ورقمه هو ترتيبها. {len(al)} نقطة هتتحرك' + (f'، و{total - len(al)} في مكانها من الأول.' if total > len(al) else '.'), 14, YELT, 0)]) + .1
    X0 = [V[g['ids'], 0].min() for g in G]; X1 = [V[g['ids'], 0].max() for g in G]; cutx = [min(V[:, 0].min(), X0[0])] + [(a + b) / 2 for a, b in zip(X1, X0[1:])] + [max(V[:, 0].max(), X1[-1])]
    def slabs(q, cur=None, words=True):
        """The pieces on a whole view: done ones green, the present one red, the ones to come dark."""
        def f(p, X):
            Y = X[V[:, 1] < 1]; t, b = Y[:, 1].min() - .1, Y[:, 1].max() + .1
            for i in range(len(G)):
                u = q.at(np.array([[cutx[i], 0], [cutx[i + 1], 0]]))[:, 0]; c = '#28aa46' if cur is not None and i < cur else '#1446d7'
                if cur is not None and i < cur: p.rect(u[0], t, u[1] - u[0], b - t, c, a=.45)
                if cur is None or i != cur: p.rect(u[0], t, u[1] - u[0], b - t, line=EDGE if cur is not None else c, lw=.03 if cur is not None else .06)
                if words: flag(p, (u[0] + u[1]) / 2, (t + .45) if i % 2 else (t + 1.15), str(i + 1), c, 14); p.link(u[0], t, u[1] - u[0], b - t, ('piece', n, i))
            if cur is not None: u = q.at(np.array([[cutx[cur], 0], [cutx[cur + 1], 0]]))[:, 0]; p.rect(u[0], t, u[1] - u[0], b - t, line=BOX, lw=.1)
        return f
    for view, asp, t in ((FRONT, .29, 'من الجنب، على رسمة Front'), (TOP, .6, 'من فوق، على رسمة Plan')): y = head(p, [(t, 15, '#ffffff', 1)], DARK, y); q = Pic(p, start, view, B(start, view, asp), M, y, PW); q.show(grid=False, extra=slabs(q)); y += q.h + .15
    per = 8; cw = PW / per; y += .05
    for i in range(len(G)):
        x = W - M - (i % per + 1) * cw; yy = y + i // per * 1.55; p.rect(x + .05, yy, cw - .1, 1.45, '#eef2f7'); p.one(x + cw / 2, yy + .4, f'حتة {i + 1}', 14, '#1a1d24', 1, 'center'); p.late(lambda q, i=i, x=x, yy=yy: q.one(x + cw / 2, yy + 1.0, f'صفحة {DOC.no(("piece", n, i))}', 12, '#2446c8', 0, 'center')); p.link(x, yy, cw, 1.45, ('piece', n, i))
    foot(p); used = set(); rows_ = 0
    for gi, g in enumerate(G):
        a, b = g['a'], g['b']; cells = []; X = {}
        for view, ids in g['by']:
            u, v = C.flat(a['v'][ids], view), C.flat(b['v'][ids], view)
            for J in split(view, u, v, ids, .45, PW): cells.append((view, ids[J]))
        num = {}; order = []
        for view, ids in cells:
            f = C.flat(a['v'][ids], view); k = max(np.ptp(f[:, 1]) / 6, .5); o = ids[np.lexsort((f[:, 0], -np.round(f[:, 1] / k)))]
            for i in o: num[int(i)] = len(num) + 1
            order.append((view, o))
        # the piece: where it is, then its squares
        p = DOC.page(('piece', n, gi), f'حتة {gi + 1}: {len(g["ids"])} نقطة', 1); y = head(p, [(f'خطوة {n} · الحتة {gi + 1} من {len(G)}', 21, '#ffffff', 1), (f'من X = {cutx[gi]:.0f} لحد {cutx[gi + 1]:.0f} مم · {len(g["ids"])} نقطة هتتحرك · المطلوب من: {SRC(n)}' + (f' · {g["still"]} في مكانها' if g['still'] else ''), 13, YELT, 0)]) + .1
        mw = PW / 2 - .1; q = Pic(p, a, FRONT, B(a, FRONT, .42), M, y, mw); q.show(grid=False, extra=slabs(q, gi, False)); q2 = Pic(p, a, TOP, B(a, TOP, .42, .02), M + mw + .2, y, mw); q2.show(grid=False, extra=slabs(q2, gi, False)); y += q.h + .1
        p.text(M, y, PW, 'الأخضر خلص، والمربع الأزرق هو الحتة دي.' if gi else 'المربع الأزرق هو الحتة دي.', 12, GREY); y += .6
        by = collections.OrderedDict()
        for ci, (view, ids) in enumerate(order): by.setdefault(view[2], (view, []))[1].append((ci, ids))
        # the views side by side when they are narrow, else under one another
        P = [(view, C.flat(np.vstack([a['v'][np.concatenate([i for _, i in l])], b['v'][np.concatenate([i for _, i in l])]]), view), l) for view, l in by.values()]; room = H - .7 - y; best = None
        for col in range(1, len(P) + 1):
            nr = -(-len(P) // col); cw_ = (PW - .2 * (col - 1)) / col; ch = room / nr - .75; k = min(min(cw_ / (np.ptp(f[:, 0]) * 1.24 + .5), ch / (np.ptp(f[:, 1]) * 1.24 + .5)) for _, f, _ in P)
            if best is None or k > best[0]: best = k, col, nr, cw_, ch
        _, col, nr, cw_, ch = best
        for i, (view, f, l) in enumerate(P):
            x = W - M - (i % col + 1) * cw_ - .2 * (i % col); yy = y + i // col * (ch + .75); p.rect(x, yy, cw_, .65, DARK); p.text(x + .15, yy + .07, cw_ - .3, f'{NAME[view[2]]}، على {SHEET[view[2]]}', 13, '#ffffff', 1, 'center', 1); q = Pic(p, a, view, window(view, f, ch / cw_, .12, 5), x, yy + .65, cw_)
            def cellsof(p, X, l=l, gi=gi, q=q):
                bs = [over(ext(X[ids]), .28) for _, ids in l]; used_ = []; cross = lambda a, b: max(0, min(a[2], b[2]) - max(a[0], b[0])) * max(0, min(a[3], b[3]) - max(a[1], b[1]))
                for b_ in bs: box(p, b_, BOX, .08)
                for (ci, ids), b_ in zip(l, bs):
                    t1, t2 = f'مربع {ci + 1}', f'ص {DOC.no(("cell", n, gi, ci))}'; w = max(DOC.width(t1, 13, 1), DOC.width(t2, 11, 1)) / 2 + .16; mx, my = (b_[0] + b_[2]) / 2, (b_[1] + b_[3]) / 2
                    def cost(c):
                        r = [(c[0] - w, c[1] - .3, c[0] + w, c[1] + .3), (c[2] - w, c[3] - .26, c[2] + w, c[3] + .26)]; return sum(10 * cross(a, o) for a in r for o in bs + used_) + sum(50 for a in r if a[0] < q.x or a[1] < q.y or a[2] > q.x + q.w or a[3] > q.y + q.h), r
                    side = [(x_, y_ - .28, x_, y_ + .28) for x_ in (b_[2] + w + .08, b_[0] - w - .08) for y_ in (my, b_[1] + .6, b_[3] - .6)]; c = min([(mx + w, y_, mx - w, y_) for y_ in (b_[1] - .32, b_[3] + .32)] + side + [(mx, b_[1] - .32, mx, b_[3] + .28)], key=lambda c: cost(c)[0]); used_ += cost(c)[1]
                    flag(p, c[0], c[1], t1, BOX, 13); flag(p, c[2], c[3], t2, '#181e2a', 11); p.link(b_[0], b_[1] - .3, b_[2] - b_[0], b_[3] - b_[1] + .6, ('cell', n, gi, ci))
            q.show(dots=[(done(gi), GRN, .1), ([j for j in range(len(V)) if j not in used], WHT, .08), ([int(i) for _, h in l for i in h], YEL, .15)], extra=cellsof, force=num)
        foot(p); now = a; past = []
        for ci, (view, ids) in enumerate(order):
            ev_ = {t: h for t, h in zip([i for i in puts[gi][4] if i >= 0], [~i for i in puts[gi][4] if i < 0])} if len([i for i in puts[gi][4] if i < 0]) == len([i for i in puts[gi][4] if i >= 0]) else None
            pair = [int(i) for i in ids] + [q for q in TWIN(V, ids) if q in g['every']]; nxt = moved(now, b, pair, f's{n}g{gi}c{ci}'); u, v = C.flat(now['v'][ids], view), C.flat(nxt['v'][ids], view); win = window(view, np.vstack([u, v]), .45, .13, 7); d = np.linalg.norm(v - u, axis=1) * PW / win[2]; m = np.percentile(d, 97); sc = max([1] + [t for t in (2, 5, 10, 20, 50) if m * t <= 1.8]); lo, hi = num[int(ids[0])], num[int(ids[-1])]
            p = DOC.page(('cell', n, gi, ci), f'مربع {ci + 1}، {NAME[view[2]]}: النقط {lo} لحد {hi}', 2); y = head(p, [(f'خطوة {n} · الحتة {gi + 1} · مربع {ci + 1} من {len(order)}', 20, '#ffffff', 1)]) + .1
            # the small maps: the whole, and the piece
            q = Pic(p, a, view, B(a, view, .42, .03), M, y, 7.4); h0 = q.h; bb = np.array([[win[0], win[1]], [win[0] + win[2], win[1] - win[3]]])
            def here(p, X, q=q, bb=bb): r = q.at(bb); r = ext(r); box(p, r, BOX, .1)
            old = [int(i) for g_ in G[:gi] for i in g_['ids']] + past
            q.show(grid=False, dots=[(old, GRN, .05)], extra=here)
            f = [f for v_, f, _ in P if v_[2] == view[2]][0]; qa = Pic(p, a, view, window(view, f, h0 / 4.6, .15, 5), M + 7.55, y, 4.6); mine = [(cj, i) for vw, l in P_(by) if vw[2] == view[2] for cj, i in l]
            def where(p, X, ci=ci, mine=mine):
                for cj, i in mine: b_ = over(ext(X[i]), .1); p.rect(b_[0], b_[1], b_[2] - b_[0], b_[3] - b_[1], '#28aa46' if cj < ci else None, BOX if cj == ci else EDGE, .1 if cj == ci else .03, a=.55 if cj < ci else None)
            qa.show(dots=[(list(num), YEL, .06)], extra=where, force=num, lw=.015)
            tx = M + 12.35; tw = W - M - tx; t = p.text(tx, y, tw, f'{NAME[view[2]]}، على {SHEET[view[2]]}', 15, NAVY, 1); t += p.text(tx, y + t, tw, f'النقط من {lo} لحد {hi}. دوس على النقطة، واسحب سهمها بالمسافة اللي في الجدول.' if hi > lo else f'النقطة {lo}. دوس عليها، واسحب سهمها بالمسافة اللي في الجدول.', 12); p.text(tx, y + t, tw, 'السهم الأحمر هنا بطوله الحقيقي.' if sc == 1 else f'السهم الأحمر مكبّر {dict([(2, "مرتين"), (5, "5 مرات"), (10, "10 مرات")]).get(sc, f"{sc} مرة")} عشان يبان.', 12, GREY); y += h0 + .15
            y = head(p, [('قبل: النقط الصفرا لسه في مكانها القديم', 14, '#ffffff', 1)], DARK, y); base = [(old, GRN, .1), ([j for j in range(len(V)) if j not in set(old) | set(map(int, ids))], WHT, .1)]; mn = {int(i): num[int(i)] for i in ids}
            def arrows(p, X, ids=ids, v=v, u=u, sc=sc, q0=[None], mn=mn):
                q = q0[0]; T = []
                for i, e in zip(ids, v - u):
                    g_ = R(e[0], -e[1]) * q.k * sc; m = np.linalg.norm(g_)
                    if m < .12: continue
                    a_ = X[i]; t_ = a_ + g_; g_ /= m; w = R(-g_[1], g_[0]); hd = min(.42, m * .6); p.line([a_, t_ - g_ * hd * .7], RED, .09); p.poly([t_, t_ - g_ * hd + w * hd * .42, t_ - g_ * hd - w * hd * .42], RED); T += [(*(a_ + (t_ - a_) * f - .1), *(a_ + (t_ - a_) * f + .1)) for f in np.linspace(.3, 1, max(2, int(m / .25)))]
                for i in ids: p.dot(*X[i], .17, YEL)
                tags(mn, X, T)(p, (q.x, q.y, q.x + q.w, q.y + q.h))
            q = Pic(p, now, view, win, M, y, PW); arrows.__defaults__[4][0] = q; q.show(dots=base, force=ids, extra=arrows, lw=.035); y += q.h + .1
            y = head(p, [('بعد: كل نقطة وصلت مكانها', 14, '#ffffff', 1)], DARK, y); q = Pic(p, nxt, view, win, M, y, PW); q.show(dots=base + [(ids, GRN, .17)], force=ids, lw=.035, extra=lambda p, X, q=q, mn=mn: [p.dot(*X[i], .17, GRN, (255, 200, 0), .06) for i in mn] and tags(mn, X)(p, (q.x, q.y, q.x + q.w, q.y + q.h))); y += q.h + .12
            k = -(-len(ids) // 2); RH = .57; half = PW / 2 - .1; cols = (1.9, 2.67, 2.67, 2.67)
            for side in range(1 if len(ids) == 1 else 2):
                now_ = ids[k * side:k * side + k]; x0 = W - M - half - side * (half + .2); x = x0 + half; p.rect(x0, y, half, RH, NAVY)
                for t, w, c in zip(('نقطة', 'X مم', 'Y مم', 'Z مم'), cols, ('#ffffff', '#ff8a8a', '#7fe0a0', '#9db8ff')): x -= w; p.one(x + w / 2, y + RH / 2, t, 13, c, 1, 'center')
                for r_, i in enumerate(now_, 1):
                    yy = y + r_ * RH; x = x0 + half; dd = b['v'][i] - a['v'][i]; rows_ += 1
                    if r_ % 2: p.rect(x0, yy, half, RH, '#eef2f7')
                    for t, w, c, bo in zip((str(num[int(i)]), *(f'{e:+.2f}' if abs(e) >= .005 else '0' for e in dd)), cols, ('#1a1d24', '#c4202a', '#0f7a37', '#2446c8'), (1, 0, 0, 0)): x -= w; p.one(x + w / 2, yy + RH / 2, '\u200e' + t if 0 else t if t[0] not in '+-' else '\u200e' + t, 15, c, bo, 'center')
            y += (k + 1) * RH; low.append(y); foot(p); now = nxt; past += [int(i) for i in ids]
        used |= set(num)
        err.append(abs(now['v'] - b['v']).max())
    # 4. the shape after it
    p = DOC.page(('end', n), 'الشكل العام بعد الخطوة', 1); y = head(p, [(f'خطوة {n} · الشكل العام بعد الخطوة', 21, '#ffffff', 1), (f'{len(al)} نقطة وصلت مكانها.', 14, YELT, 0)]) + .1
    for view, asp, t in ((FRONT, .29, 'من الجنب، على رسمة Front'), (TOP, .64, 'من فوق، على رسمة Plan')): y = head(p, [(t, 15, '#ffffff', 1)], DARK, y); q = Pic(p, last, view, B(last, view, asp), M, y, PW); q.show(dots=[(range(len(last['v'])), GRN, .06)], lw=.018); y += q.h + .15
    foot(p); return rows_, len(al)
P_ = lambda by: by.values(); low = []; err = []
def TWIN(V, ids):
    """The points on the other side that go with these."""
    out = []
    for i in ids:
        if abs(V[i, 1]) < 1e-6: continue
        d = np.abs(V - V[i] * [1, -1, 1]).sum(1); j = int(d.argmin())
        if d[j] < 1e-2 and j != i: out.append(j)
    return out
if __name__ == '__main__':
    for n in map(int, WHICH.split(',')): print('step', n, 'rows in tables / points that moved:', *step(n))
    print(len(DOC.pages), 'pages', len(JOBS), 'shaded views; lowest table ends at', round(max(low), 2), 'of', H, 'cm; far from the build at the pieces\' ends', max(err)); render(); DOC.save(OUT); print(OUT, round(os.path.getsize(OUT) / 1e6, 1), 'MB')
