"""Large pictures of the cage and its points for the steps PDF (book.py), from the film's own numbers.
python3 close_ups.py <points binary> <folder of its replay> <out folder> [steps]   writes pNNN-MM.jpg and points.json {step: [[page's pictures: {t: title, s: sentence, f: file, k: key}], ...]}"""
import sys, os, re, json, subprocess, collections
import numpy as np
from PIL import Image, ImageDraw, ImageFont
HERE = os.path.dirname(os.path.abspath(__file__)); BIN, ST, OUT = sys.argv[1:4]; ONLY = set(map(int, sys.argv[4].split(','))) if len(sys.argv) > 4 else None
os.makedirs(OUT, exist_ok=True); TMP = OUT + '/raw'; os.makedirs(TMP, exist_ok=True)
AR = str.maketrans('0123456789,', '٠١٢٣٤٥٦٧٨٩٬'); N = lambda n: f'{n:,}'.translate(AR); L = lambda t: f'\u200e{t}\u200e'
PT = lambda n: N(n) + (' نقط' if 3 <= n % 100 <= 10 else ' نقطة')
EV = collections.defaultdict(list)
for l in open(ST + '/events.txt'): a = l.split(); EV[int(a[0])].append((a[1], int(a[2]), int(a[3]), int(a[4]), [int(x) for x in a[5:]]))
MEM = {}
def cage(k):
    if k not in MEM:
        L_ = open(f'{ST}/s{k:04d}.cage').read().split('\n'); n, m, e, lv = map(int, L_[0].split()); v = np.array([list(map(float, x.split())) for x in L_[1:n + 1]])
        f = [list(map(int, x.split()))[1:] for x in L_[n + 1:n + m + 1]]; cr = [tuple(map(int, x.split()[:2])) for x in L_[n + m + 1:n + m + e + 1]]
        es = set((min(a, b), max(a, b)) for q in f for a, b in zip(q, q[1:] + q[:1])); vn = np.zeros_like(v)
        for q in f:
            c = v[q].mean(0); w = np.roll(v[q], -1, 0); nn = np.cross(v[q] - c, w - c).sum(0); vn[q] += nn / (np.linalg.norm(nn) + 1e-12)
        MEM[k] = dict(v=v, f=f, cr=cr, e=np.array(sorted(es)), n=vn / (np.linalg.norm(vn, axis=1)[:, None] + 1e-12), l=lv)
    return MEM[k]
unit = lambda a: np.array(a, float) / np.linalg.norm(a)
FRONT = (np.array([1., 0, 0]), np.array([0, 0, 1.]), 'front'); TOP = (np.array([1., 0, 0]), np.array([0, 1., 0]), 'plan'); NOSE = (np.array([0, -1., 0]), np.array([0, 0, 1.]), '')
def eye(az, el): a, e = np.radians([az, el]); n = np.array([np.cos(e) * np.cos(a), np.cos(e) * np.sin(a), np.sin(e)]); r = unit(np.cross([0, 0, 1.], n)); return r, np.cross(n, r), ''
ISO = eye(-60, 28); SIDE = eye(-82, 25)
SHEET = {}
for n, w, cu, cv in (('front', 316.992, 150.531, 17.442), ('plan', 327.999, 156.034, 0)):
    g = np.asarray(Image.open(f'{HERE}/set/{n}.png').convert('RGBA')).astype(float); ink = (255 - g[..., :3].mean(2)) * g[..., 3] / 255
    q = np.zeros(g.shape, 'uint8'); q[..., :3] = (214, 40, 110); q[..., 3] = (ink * .6).astype('uint8'); SHEET[n] = (Image.fromarray(q), w, cu, cv)
a_, *b_ = SHEET['plan']; SHEET['under'] = (a_.transpose(Image.FLIP_TOP_BOTTOM), *b_); UNDER = (np.array([1., 0, 0]), np.array([0, -1., 0]), 'under')  # the plan seen from below
YEL, GRN, WHT, RED, DARK = (255, 200, 0), (40, 170, 70), (255, 255, 255), (225, 30, 40), (20, 30, 40)
W, A = 1440, .52; H = round(W * A)
JOBS, DRAWS, PAGES = [], [], collections.OrderedDict()
D1 = lambda x: f'{x:.1f}'.replace('.', '٫').translate(AR)
def flat(P, view): return np.c_[P @ view[0], P @ view[1]]
def fit(Q, pad=.1, least=0):
    """The window (u0, v1, width, height in mm) round flat points, always in the picture's shape."""
    a, b = Q.min(0), Q.max(0); m = (a + b) / 2; w = max((b[0] - a[0]) * (1 + 2 * pad), (b[1] - a[1]) * (1 + 2 * pad) / A, least); return m[0] - w / 2, m[1] + w * A / 2, w, w * A
def whole(ks, view, pad=.05): return fit(np.vstack([flat(cage(k)['v'], view) for k in ks]), pad)
def near(k0, k1, view, ids, px=58, most=99, pad=.1, cut=None):
    """Windows on the points [ids] of k0 and where they are in k1, near enough that neighbours stand about [px] pixels apart; as many as they need."""
    c = cage(k0); n = np.cross(view[0], view[1]); ids = np.array(ids); f = c['n'] @ n > -.05 if cut is None else c['v'] @ n <= cut; J = ids[f[ids]] if f[ids].any() else ids
    X, Y = flat(c['v'], view), flat(cage(k1)['v'][:len(c['v'])], view); m = np.zeros(len(X), bool); m[J] = True; e = c['e']; e = e[(m[e[:, 0]] | m[e[:, 1]]) & f[e].all(1)]; d = np.linalg.norm(X[e[:, 0]] - X[e[:, 1]], axis=1)
    q = np.percentile(d[d > .08 * np.median(d)], 25) if len(d) else 1; w = W / px * q; allp = fit(np.vstack([X[J], Y[J]]), pad, w / 2.2)
    if allp[2] <= 1.12 * w: return [allp]
    mv = np.linalg.norm(Y[J] - X[J], axis=1) + 1e-6; left = np.ones(len(J), bool); out = []
    while left.any():
        P = X[J]; x0 = P[left, 0].min(); col = left & (P[:, 0] <= x0 + .78 * w); y0 = P[col, 1].max(); g = col & (P[:, 1] >= y0 - .74 * w * A); t = fit(P[g], 0, w)
        ins = left & (P[:, 0] > t[0] + .03 * w) & (P[:, 0] < t[0] + .97 * w) & (P[:, 1] < t[1] - .03 * w * A) & (P[:, 1] > t[1] - .97 * w * A); ins |= g; left &= ~ins; out.append((mv[ins].sum(), t, ins.sum()))
    top = max(o[0] for o in out); keep = [o for o in out if o[0] > .06 * top and o[2] > 2] or out; best = sorted(keep, key=lambda o: -o[0])[:most]; return [o[1] for o in sorted(best, key=lambda o: (round(o[1][0] / w, 1), -o[1][1]))]
def job(k, view, win, w, h, cut, level):
    lv = min(1 if len(cage(k)['f']) > 1800 else 3, cage(k)['l'] if level is None else level); JOBS.append(f'{ST}/s{k:04d}.cage {lv} {w} {h} {" ".join(f"{x:.9g}" for x in (*view[0], *view[1], win[0], win[1], w / win[2]))} {1e9 if cut is None else cut:.6g} {TMP}/{len(JOBS)}.raw'); return len(JOBS) - 1
def pic(t, s, k, view, win, k2=None, moving=(), moved=(), faces=(), crease=False, cut=None, dots=True, level=None, wave=None, sheet=True, force=False, small=False, **more):
    """One picture with its title and sentence. k2: the state the points go to (arrows)."""
    f = f'p{STEP:03d}-{COUNT[0]:03d}.jpg'; COUNT[0] += 1; i = job(k, view, win, W, H, cut, level); ids = np.array(sorted(moving), int); mini = None; sc = nth = 1; T = None
    if k2 is not None:
        T = cage(k2)['v']; d = np.linalg.norm(flat(T[ids], view) - flat(cage(k)['v'][ids], view), axis=1) * W / win[2]; X = flat(cage(k)['v'][ids], view); on = (X[:, 0] > win[0]) & (X[:, 0] < win[0] + win[2]) & (X[:, 1] < win[1]) & (X[:, 1] > win[1] - win[3])
        q = np.percentile(d[on], 97) if on.any() else 0; sc = max([1] + [a for a in (2, 5, 10, 20, 50, 100) if q * a <= 150]) if q > .2 else 1; nth = next(x for x in (1, 2, 3, 4, 6, 8) if on.sum() / x <= (45 if sc == 1 and q > 130 else 150) or x == 8)
        if sc > 1: s += f' السهم مرسوم أطول من الحقيقي {"مرتين" if sc == 2 else N(sc) + (" مرات" if sc <= 10 else " مرة")} عشان يبان.'
        if nth > 1: s += f' سهم واحد لكل {"نقطتين" if nth == 2 else N(nth) + " نقط"}.'
    b = whole([k], view, .04)
    if win[2] < .62 * b[2] or small:
        Q = flat(cage(k)['v'], view); r = min(210, 330 * np.ptp(Q[:, 1]) / np.ptp(Q[:, 0]) + 24); mw = np.ptp(Q[:, 0]) * 1.08; mh = mw * r / 330; h = max(np.ptp(Q[:, 1]) * 1.08, mh); mw = h * 330 / r; c = (Q.min(0) + Q.max(0)) / 2; mb = (c[0] - mw / 2, c[1] + h / 2, mw, h); mini = (job(k, view, mb, 330, round(r), None, level), mb, round(r))
    DRAWS.append(dict(f=f, i=i, k=k, view=view, win=win, T=T, sc=sc, nth=nth, moving=set(moving), moved=set(moved), faces=faces, crease=crease, cut=cut, dots=dots, wave=wave, force=force, sheet=sheet and bool(view[2]), mini=mini, **more))
    key = ''.join(x for x, y in (('y', len(moving)), ('g', len(moved)), ('w', dots), ('a', k2 is not None), ('f', len(faces)), ('c', crease), ('p', sheet and bool(view[2])), ('m', cut is not None)) if y); return dict(t=t, s=s, f=f, k=key)
def raw(i, w, h): b = open(f'{TMP}/{i}.raw', 'rb').read(); return Image.fromarray(np.frombuffer(b[:3 * w * h], 'uint8').reshape(h, w, 3)).convert('RGBA'), np.frombuffer(b[3 * w * h:], 'float32').reshape(h, w)
FONT = '/mnt/project-files/spacecraft-pdf/generator/fonts/ArB.ttf'
def paint(D):
    im, z = raw(D['i'], W, H); k, view, win, cut, moving, moved = (D[x] for x in ('k', 'view', 'win', 'cut', 'moving', 'moved')); S = W / win[2]
    c = cage(k); r, u, name = view; n = np.cross(r, u); v = c['v']; X = np.c_[(v @ r - win[0]) * S, (win[1] - v @ u) * S]; dp = v @ n
    if D['sheet']:
        a, w, cu, cv = SHEET[name]; h = w * a.size[1] / a.size[0]; x0, y0 = win[0] - (cu - w / 2), (cv + h / 2) - win[1]; q = a.size[0] / w
        im.alpha_composite(a.transform((W, H), Image.AFFINE, (win[2] * q / W, 0, x0 * q, 0, win[3] * q / H, y0 * q), Image.BICUBIC, fillcolor=(0, 0, 0, 0)))
    xi, yi = X[:, 0].round().astype(int), X[:, 1].round().astype(int); ins = (xi >= 0) & (xi < W) & (yi >= 0) & (yi < H); zz = np.full(len(v), -1e9); zn = zz.copy()
    Q = np.array([z[(yi[ins] + a).clip(0, H - 1), (xi[ins] + b).clip(0, W - 1)] for a in (-3, 0, 3) for b in (-3, 0, 3)]); zz[ins] = Q.max(0); zn[ins] = np.where(Q > -1e8, Q, 1e9).min(0); mv = np.zeros(len(v), bool); mv[list(moving)] = True; body = np.ptp(v, axis=0).max()
    if cut is None: see = ((dp >= zz - .012 * body) | ((c['n'] @ n > .1) & (dp >= zz - .05 * body))) & (c['n'] @ n > -.35) | ((zz > -1e8) & (dp >= zn - .0015 * body))
    else: see = (dp <= cut + 1e-3 * body) & ((dp >= zz - .02 * body) | mv)
    if D['force']: see = see | mv
    o = Image.new('RGBA', (W, H), (0, 0, 0, 0)); d = ImageDraw.Draw(o)
    for q in D['faces']:
        q = c['f'][q]
        if see[q].mean() > .6 or not ins[q].any(): d.polygon([tuple(X[j]) for j in q], fill=(255, 205, 40, 190), outline=(200, 140, 0, 255))
    im.alpha_composite(o); d = ImageDraw.Draw(im); E = c['e'][see[c['e'][:, 0]] & see[c['e'][:, 1]]]; ln = np.linalg.norm(X[E[:, 0]] - X[E[:, 1]], axis=1); on = ((X[E] > -50) & (X[E] < (W + 50, H + 50))).all((1, 2)); ln = ln[on & (ln > 1)]
    med = np.median(ln) if len(ln) else 80; lo = np.percentile(ln, 25) if len(ln) else 80; wd = 3 if med > 40 else 2 if med > 14 else 1
    for a, b in E: d.line([*X[a], *X[b]], fill=(22, 48, 62), width=wd)
    if D['crease']:
        for a, b in c['cr']:
            if see[a] and see[b]: d.line([*X[a], *X[b]], fill=(15, 35, 150), width=9 if med > 40 else 6 if med > 20 else 4)
    R = float(np.clip(min(med * .2, lo * .3), 2.5, 13)); ids = np.where(see & ins)[0]
    if D['dots'] and med > 8:
        for j in sorted(ids, key=lambda j: (j in moving, dp[j])):
            m = j in moving; q = R * (1.35 if m else 1); col = YEL if m else GRN if j in moved else WHT; x, y = X[j]; d.ellipse([x - q, y - q, x + q, y + q], fill=col, outline=DARK, width=3 if q > 9 else 2 if q > 4.5 else 1)
    if D['T'] is not None:
        t = 7 if med > 45 else 5 if med > 25 else 3
        for j in ids:
            if j not in moving or j % D['nth']: continue
            p = X[j]; g = np.array([(D['T'][j] - v[j]) @ r, -(D['T'][j] - v[j]) @ u]) * S * D['sc']; m = np.linalg.norm(g)
            if m < 12: continue
            g /= m; q = p + g * m; w = np.array([-g[1], g[0]]); hd = min(3.4 * t, m * .6); d.line([*p, *(q - g * hd * .7)], fill=RED, width=t); d.polygon([tuple(q), tuple(q - g * hd + w * hd * .5), tuple(q - g * hd - w * hd * .5)], fill=RED)
    if D['wave']:
        a, b = X[D['wave'][0]], X[D['wave'][1]]; m = (a + b) / 2; rr = max(np.linalg.norm(a - b) / 2 + 36, 70); d.ellipse([m[0] - rr, m[1] - rr * .62, m[0] + rr, m[1] + rr * .62], outline=RED, width=8); F = ImageFont.truetype(FONT, 46); t = 'هنا التموج'; w = d.textlength(t, font=F, direction='rtl'); y = m[1] + rr * .62 + 12
        y = y if y + 70 < H else m[1] - rr * .62 - 82; x = min(max(m[0] - w / 2, 24), W - w - 24); d.rounded_rectangle([x - 18, y, x + w + 18, y + 68], 14, fill=RED); d.text((x, y + 2), t, font=F, fill='white', direction='rtl')
    if D.get('over'): D['over'](d, lambda p: np.array([(p @ r - win[0]) * S, (win[1] - p @ u) * S]))
    if D['mini']:
        i, mb, h = D['mini']; s, _ = raw(i, 330, h); q = 330 / mb[2]; e = ImageDraw.Draw(s); e.rectangle([(win[0] - mb[0]) * q, (mb[1] - win[1]) * q, (win[0] + win[2] - mb[0]) * q, (mb[1] - win[1] + win[3]) * q], outline=RED, width=5); P = X[ids]
        if 'dot' in D: a, b = (D['dot'] @ r - mb[0]) * q, (mb[1] - D['dot'] @ u) * q; e.ellipse([a - 7, b - 7, a + 7, b + 7], fill=YEL, outline=DARK, width=2)
        x, y = min(((14, 14), (W - 344, 14), (14, H - h - 14), (W - 344, H - h - 14)), key=lambda p: ((P[:, 0] > p[0] - 10) & (P[:, 0] < p[0] + 340) & (P[:, 1] > p[1] - 10) & (P[:, 1] < p[1] + h + 10)).sum()); d.rectangle([x - 5, y - 5, x + 334, y + h + 4], fill='white', outline=DARK, width=2); im.paste(s.convert('RGB'), (x, y))
    im.convert('RGB').save(f'{OUT}/{D["f"]}', quality=78, optimize=True, progressive=True)
ids_of = lambda ev: sorted({i if i >= 0 else -1 - i for e in ev for i in e[4]})
def told(puts): a, b = len(ids_of(puts)), len({i for e in puts for i in e[4] if i >= 0}); return PT(a) + (f': {N(b)} مكتوبة، والباقي مرايتها على الناحية التانية' if a > b else '')
def far(k0, k1, ids): return D1(np.linalg.norm(cage(k1)['v'][ids] - cage(k0)['v'][ids], axis=1).max())
CMD = ' الأمر: Points › X Y Z.'
def page(*p): PAGES[STEP].append(list(p))
def singles(l):
    for i in range(0, len(l), 2): PAGES[STEP].append(l[i:i + 2])
def pair(t, s, s2, k0, k1, view, win, ids, moved=(), win2=None, after=None, **kw):
    """The same window before (arrows) and after the points moved."""
    a = pic(f'{t}: قبل', s, k0, view, win, k2=k1, moving=ids, moved=moved, **kw); kw = {**kw, **(after or {})}; page(a, pic(f'{t}: بعد' + ('، في مكانها الجديد' if win2 else ''), s2, k1, view, win2 or win, moving=ids, moved=moved, **kw))
def windows(t, s, s2, k0, k1, view, ids, moved=(), **kw):
    n = {x: kw.pop(x) for x in ('px', 'most') if x in kw}; w = near(k0, k1, view, ids, cut=kw.get('cut'), **n)
    J = np.array(ids); X, Y = (flat(cage(k)['v'][J], view) for k in (k0, k1))
    for i, x in enumerate(w):  # points that leave the window are followed to where they land
        m = (X[:, 0] > x[0]) & (X[:, 0] < x[0] + x[2]) & (X[:, 1] < x[1]) & (X[:, 1] > x[1] - x[3]); y = Y[m]; out = (y[:, 0] < x[0]) | (y[:, 0] > x[0] + x[2]) | (y[:, 1] > x[1]) | (y[:, 1] < x[1] - x[3]); w2 = None
        if len(y) and out.mean() > .3: c = np.median(y, 0); w2 = (c[0] - x[2] / 2, c[1] + x[3] / 2, x[2], x[3])
        pair(t + (f'، حتة {N(i + 1)} من {N(len(w))}' if len(w) > 1 else ''), s, s2, k0, k1, view, x, ids, moved, win2=w2, **kw)
SIZES = lambda k: f'{PT(len(cage(k)["v"]))} و{N(len(cage(k)["f"]))} وش'
CM = {s['n']: s['cmds'] for s in json.load(open(f'{HERE}/steps.json'))}; num = lambda t: [float(x) for x in re.findall(r'-?\d+(?:\.\d+)?', t)]
def render():
    """Every queued picture: the C++ part shades the bodies, then the cage goes on top."""
    open(TMP + '/jobs.txt', 'w').write('\n'.join(JOBS) + '\n'); subprocess.run([BIN, 'draw', TMP + '/jobs.txt'], check=True)
    for D in DRAWS: D.get('paint', paint)(D)
    for i in range(len(JOBS)): os.remove(f'{TMP}/{i}.raw')
    print(len(DRAWS), 'pictures', sum(os.path.getsize(f'{OUT}/{D["f"]}') for D in DRAWS) // 1000, 'kB')
if __name__ == '__main__':
    for STEP in sorted(EV):
        if ONLY and STEP not in ONLY: continue
        ev = EV[STEP]; op = [e[0] for e in ev]; PAGES[STEP] = []; COUNT = [0]; puts = [e for e in ev if e[0] == 'put']; first, last = ev[0], ev[-1]; get = lambda o: next(e for e in ev if e[0] == o)
        if 'start' in op and ('outline' in op or 'bridge' in op):  # a round disc with its rings, then into its place
            act = [e for e in ev if e[0] in ('outline', 'bevel', 'inset', 'bridge', 'put')]; pre = act[0][1]; V = eye(-60, 50); done = get('crease')[2]; new = lambda e: range(len(cage(e[1])['v']), len(cage(e[2])['v'])); q = act[0][4]; t = last[2]; P = []
            P.append(pic('القرص قبل الشغل', f'أسطوانة قصيرة بمقاسها، {SIZES(pre)}. الأصفر هو الوش المتحدد. الأمر: Faces.', pre, V, whole([pre], V), faces=q))
            if 'bevel' in op:
                b = [e for e in ev if e[0] == 'bevel']; B = [num(c) for c in CM[STEP] if c.startswith('Bevel')]; mid = float((cage(done)['v'] @ np.cross(FRONT[0], FRONT[1])).mean()); say = lambda j: f'الأمر: Bevel › Height {B[j][0]:g} وOutline {B[j][1]:g}.'
                P.append(pic('بعد Outline وأول Bevel', f'حلقة جديدة من {PT(24)} خرجت لبره وبقت أعرض من القرص. {say(0)}', b[0][2], V, whole([b[0][2]], V), moving=new(b[0]), force=True)); singles(P); P = []
                for j in range(1, len(b)):
                    k = b[j][2]; c = cage(k)['v']; r = list(new(b[j])); z = np.array(r + [i for a in range(max(0, j - 2), j) for i in new(b[a])]); cx = c[:, 0].mean(); rx = np.abs(c[z][:, 0] - cx).max(); rim = z[c[z][:, 0] > cx + .55 * rx]; w = fit(flat(c[rim], FRONT), .25, 9); h, o = B[j]
                    P.append(pic(f'Bevel {N(j + 1)} من {N(len(b))}، قطاع في الحرف', f'الحلقة الصفرا الجديدة {"طلعت" if h > 0 else "نزلت"} {abs(h):g} مم و{"وسعت" if o > 0 else "ضاقت"} {abs(o):g} مم عن اللي قبلها. {say(j)}', k, FRONT, w, moving=r, moved=[i for a in range(j) for i in new(b[a])], cut=mid))
                singles(P); P = [pic('الشكل بعد كل الـ Bevel', f'{SIZES(b[-1][2])}، والحلقات نازلة واحدة جوه التانية.', b[-1][2], V, whole([b[-1][2]], V)), pic('نفس الشكل مقطوع من النص', 'الرمادي هو المقطع، والحلقات باينة من الجنب.', b[-1][2], FRONT, whole([b[-1][2]], FRONT), cut=mid)]; singles(P); P = []
            else:
                i, p, h = get('inset'), puts[0], get('bridge'); I = ids_of([p]); g = list(new(i)); wn = near(i[2], h[2], V, g, px=95, most=1)[0]; val = next(num(c)[0] for c in CM[STEP] if c.startswith('Inset'))
                P.append(pic('بعد Inset', f'حلقة نقط جديدة جوه الحرف بمسافة {val:g} مم، على الوشين. الأمر: Inset › {val:g}.', i[2], V, whole([i[2]], V), moving=g, faces=q, force=True)); singles(P)
                page(pic('Inset من قريب', f'الأصفر هو الحلقة الجديدة، {PT(len(g))} فوق وتحت.', i[2], V, wn, moving=g, faces=q, force=True), pic('بعد Bridge من نفس المكان', 'الوشين اتوصلوا ببعض، فالنص اتفتح. الأمر: Bridge.', h[2], V, wn, moving=g))
                pair('كل نقطة لرقمها', f'{PT(len(I))} بتتظبط على مكانها، وأبعد نقطة بتتحرك {far(p[1], p[2], I)} مم.{CMD}', 'الحلقة بقت بمقاسها النهائي.', p[1], p[2], V, near(p[1], p[2], V, I, px=95, most=1)[0], I); P = []
            P.append(pic('الحواف الحادة', 'الخطوط الزرقا بتفضل حادة بعد Smooth. الأمر: Edges ثم Sharp.', done, V, whole([done], V), crease=True)); side = cage(t)['v'][:, 1].mean() > 1
            P.append(pic('القرص في مكانه', f'اتلف واتحط بأرقام Turn وX وY وZ. ' + ('ده على الناحية البعيدة، والخطوط الوردي للمحرك القريب اللي قدامه.' if side else 'الخطوط الوردي هي الرسمة.'), t, FRONT, fit(flat(cage(t)['v'], FRONT), .35, 46), level=1)); singles(P); continue
        if 'start' in op:
            k0, k1 = ev[0][2], last[2]; ball = STEP == 4; c = cage(k0); n = len(c['v']); cmd = [x for x in CM[STEP] if x.startswith('Clay')][0].replace('\u200e', ''); P = []
            P.append(pic('الكرة أول ما بدأت، بشبكتها' if ball else 'الأسطوانة أول ما بدأت، بشبكتها', (f'شبكة {N(8)} في {N(8)} على كل ناحية من الست، ' if ball else '') + f'{SIZES(k0)}، وقبل أي حركة. الأمر: {cmd}.', k0, FRONT if ball else ISO, whole([k0], FRONT if ball else ISO), sheet=False))
            if ball or n > 600: g = near(k0, k0, ISO, np.arange(n), px=70, most=1)[0]; P.append(pic('الشبكة من قريب', 'كل تقاطع خطين فيه نقطة، والنقط دي هي اللي بتتحرك.', k0, ISO, g, sheet=False))
            P.append(pic('بعد كتابة المقاس والمكان', 'كل النقط اتحركت مع بعض، والشكل خد طول وارتفاع الجزء على رسمة Front. الأوامر: Size X وSize Y وSize Z، وبعدهم X وY وZ.', k1, FRONT, whole([k1], FRONT)))
            P.append(pic('نفس الشكل من فوق', 'العرض على رسمة Plan.', k1, TOP, whole([k1], TOP)))
            if n > 600: P.append(pic('من قريب على الرسمة', 'النقط لسه في صفوفها قبل ما كل حلقة تروح مكانها.', k1, FRONT, near(k1, k1, FRONT, np.arange(n), px=60, most=1)[0]))
            singles(P); continue
        if 'extrude' in op:  # hollowed
            i, x = get('inset'), [e for e in ev if e[0] == 'extrude']; F = i[4]; f0 = cage(i[1]); q = sorted({j for a in F for j in f0['f'][a]}); rest = {j for a, g in enumerate(f0['f']) if a not in set(F) for j in g}; rim = [j for j in q if j in rest]
            fn = unit(sum(np.cross(f0['v'][f0['f'][a]] - f0['v'][f0['f'][a]].mean(0), np.roll(f0['v'][f0['f'][a]], -1, 0) - f0['v'][f0['f'][a]].mean(0)).sum(0) for a in F)); V = eye(np.degrees(np.arctan2(fn[1], fn[0])) - 22, np.degrees(np.arcsin(fn[2])) + 14); w = fit(flat(f0['v'][q], V), .08); a = puts[0]; I = ids_of([a]); new = np.arange(len(f0['v']), 10 ** 6); val = [num(c)[0] for c in CM[STEP] if c.startswith(('Inset', 'Extrude'))]
            page(pic('الفتحة مقفولة، قبل Inset', f'{PT(len(rim))} على حافتها، والأصفر هو الوش المتحدد. الأمر: Faces.', i[1], V, w, faces=F), pic('بعد Inset', f'حلقة جديدة جوه الحافة بمسافة {val[0]:g} مم. الأمر: Inset › {val[0]:g}.', i[2], V, w, faces=F))
            windows('حلقة الفتحة', f'{PT(len(I))} بتتحرك لشكل الفتحة اللي في الرسمة، وأبعد نقطة بتمشي {far(a[1], a[2], I)} مم.{CMD}', 'الحافة سابت بره، والفتحة خدت شكلها.', a[1], a[2], V, I, px=44, most=2)
            S = [next(p for p in puts if p[1] == e[2]) for e in x]; lastk = last[2]; mid = -float(cage(lastk)['v'][len(f0['v']):][:, 1].mean())
            for j, (e, p) in enumerate(zip(x, S)):
                I = ids_of([p]); T = np.array(I); vis = T[-cage(e[2])['v'][T][:, 1] <= mid]; z = fit(np.vstack([flat(cage(e[2])['v'][vis], FRONT), flat(cage(p[2])['v'][vis], FRONT)]), .22, 14)
                pair(f'Extrude {N(j + 1)} من {N(len(x))}، مقطوع من النص', f'{PT(len(I))} جداد نزلوا لجوه {abs(val[j + 1]):g} مم، ورايحين على مكانهم في الجوف. الأوامر: Extrude › {val[j + 1]:g} وبعده Points › X Y Z.', 'الأخضر هو الجوف لحد هنا، والرمادي هو المقطع.', e[2], p[2], FRONT, z, I, np.arange(len(f0['v']), len(cage(e[1])['v'])), cut=mid)
                if len(I) > 40: windows(f'Extrude {N(j + 1)} من {N(len(x))} من قريب', 'نفس النقط في المقطع قبل ما تتحرك.', 'نفس النقط على مكانها في الجوف.', e[2], p[2], FRONT, I, np.arange(len(f0['v']), len(cage(e[1])['v'])), cut=mid, px=46, most=2)
            w2 = whole([lastk], FRONT); page(pic('الجوف بعد أول Extrude', 'الجزء كله مقطوع من النص. الرمادي هو المقطع، والأخضر نقط الجوف.', S[0][2], FRONT, w2, cut=mid, moved=new[:4000]), pic(f'الجوف بعد {N(len(x))} Extrude', f'{PT(len(cage(S[-1][2])["v"]) - len(f0["v"]))} اتضافوا جوه، والجوف كمل لآخره.', S[-1][2], FRONT, w2, cut=mid, moved=new[:4000]))
            page(pic('الحواف الحادة وبعدها Smooth', 'الفتحة من قدام، والخطوط الزرقا هي الحادة. الأوامر: Edges ثم Sharp ثم Smooth.', lastk, V, w, crease=True, dots=False)); continue
        if puts and 'divide' in op:
            d = get('divide'); I = ids_of(puts); k1 = puts[-1][2]; w = whole([d[1]], FRONT); fin = STEP == 61
            page(pic('قبل Divide all', f'{SIZES(d[1])}.', d[1], FRONT, w), pic('بعد Divide all', f'كل خط بقى خطين والشكل زي ما هو: {SIZES(d[2])}. الأمر: Divide all.', d[2], FRONT, w)); so = set()
            for g, p in enumerate(puts):
                J = ids_of([p]); S = f'{told([p])}. بتتحرك من مكانها بعد التقسيم لمكانها المظبوط على الرسمة، وأبعد نقطة بتمشي {far(p[1], p[2], J)} مم.{CMD}'
                windows(f'المجموعة {N(g + 1)} من {N(len(puts))}', S, 'النقط الصفرا بقت على مكانها، والأخضر اتظبط قبلها.', p[1], p[2], FRONT, J, set(so), px=50, most=2 if STEP == 7 else 1)
                if not fin: windows(f'المجموعة {N(g + 1)} من فوق', f'نفس النقط على رسمة Plan.', 'العرض اتظبط هو كمان.', p[1], p[2], TOP, J, set(so), px=50, most=1)
                so |= set(J)
            page(pic('الجزء كله بعد الخطوة', f'اتحركت {told(puts)}.', k1, FRONT, w, moved=I), pic('ومن فوق', 'نفس الجزء على رسمة Plan.', k1, TOP, whole([k1], TOP), moved=I)); continue
        if puts:
            I = ids_of(puts); k0, k1 = puts[0][1], puts[-1][2]; so = set(); hull = STEP == 6; R = sorted([i for i in {a for e in cage(k0)['cr'] for a in e} if cage(k0)['v'][i][1] <= 1e-6], key=lambda i: cage(k0)['v'][i][0]) if hull else []
            def wave(done): return next(((a, b) for a, b in zip(R, R[1:]) if a in done and b not in done), None)
            if not hull: page(pic('الشبكة كلها: قبل', f'هتتحرك {told(puts)}، من الأسطوانة لقطاعات الرسمة.{CMD}', k0, FRONT, whole([k0, k1], FRONT), k2=k1, moving=I), pic('الشبكة كلها: بعد', 'كل حلقة راحت على قطاعها. الصفحات اللي جاية حلقة حلقة.', k1, FRONT, whole([k0, k1], FRONT), moved=I))
            for g, p in enumerate(puts):
                J = ids_of([p]); a, b = p[1], p[2]; f = far(a, b, J)
                if hull:
                    m = so | set(J); s = f'{told([p])}. بتتحرك من مكانها على الكرة لحدود الرسمة، وأبعد نقطة بتمشي {f} مم.{CMD}'; s2 = 'القطاع ده نزل على الرسمة. التموج هو الفرق بين قطاع اتحرك وقطاع جنبه لسه مكانه.' if wave(m) else 'القطاعات كلها بقت على الرسمة، والتموج راح.'
                    ws = near(a, b, FRONT, J, px=58)
                    for i, x in enumerate(ws):
                        here = lambda q: q if q and all(x[0] < cage(a)['v'][j][0] < x[0] + x[2] for j in q) else None; T = f'المجموعة {N(g + 1)} من {N(len(puts))}' + (f'، حتة {N(i + 1)} من {N(len(ws))}' if len(ws) > 1 else ''); pair(T, s, s2, a, b, FRONT, x, J, set(so), crease=True, wave=here(wave(so)), after=dict(wave=here(wave(m))))
                    windows(f'المجموعة {N(g + 1)} من فوق', 'نفس النقط على رسمة Plan، عشان العرض يبان.', 'العرض بقى على خط الرسمة.', a, b, TOP, J, set(so), px=58)
                else:
                    T = f'{"الحلقة" if len(J) > 20 or STEP != 59 else "المجموعة"} {N(g + 1)} من {N(len(puts))}'; s = f'{told([p])}. من مكانها على الأسطوانة لقطاع الرسمة، وأبعد نقطة بتمشي {f} مم.{CMD}'; s2 = 'الحلقة خدت شكل القطاع، والأخضر اللي قبلها خلص.'; nn = np.cross(SIDE[0], SIDE[1]); U = np.array(J); U = U[cage(a)['n'][U] @ nn > -.05]; U = U if len(U) else np.array(J); z = fit(np.vstack([flat(cage(a)['v'][U], SIDE), flat(cage(b)['v'][U], SIDE)]), .12)
                    pair(T, s, s2, a, b, SIDE, z, J, set(so))
                    if len(J) > 40: windows(T + ' من قريب', 'نفس الحلقة في المكان اللي بيتحرك أكتر.', 'نفس المكان بعد الحركة.', a, b, SIDE, J, set(so), px=46, most=3 if len(J) > 60 else 1)
                so |= set(J)
            page(pic('الجزء كله بعد الخطوة', f'اتحركت {told(puts)}.', k1, FRONT, whole([k1], FRONT), moved=I, crease=hull), pic('ومن فوق', 'نفس الجزء على رسمة Plan.', k1, TOP, whole([k1], TOP), moved=I)); continue
        if 'crease' in op:
            k = last[2]; n = len(get('crease')[4]) // 2; V = FRONT if STEP == 5 else ISO; cr = sorted({a for e in cage(k)['cr'] for a in e}); s = f'{N(n)} حافة بالأزرق هتفضل حادة، والباقي بينعم مع Smooth. الأوامر: Edges ثم Sharp.'
            page(pic('الحواف الحادة', s, k, V, whole([k], V), crease=True), pic('الحواف الحادة من قريب', 'الخط الأزرق ماشي على النقط اللي على الحرف.', k, V, near(k, k, V, cr, px=70, most=1)[0], crease=True)); continue
        del PAGES[STEP]
    render(); json.dump(PAGES, open(OUT + '/points.json', 'w'), ensure_ascii=False)
