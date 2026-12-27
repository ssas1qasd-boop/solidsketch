"""Pictures of the cage and its points for the steps PDF, from the film's own numbers.
python3 points.py <points binary> <folder of its replay> <out folder> [steps]   writes pNNN-MM.jpg and points.json {step: [{rows: [[caption, [files]], ...], key}, ...]}"""
import sys, os, json, subprocess, collections
import numpy as np
from PIL import Image, ImageDraw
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
YEL, GRN, WHT, RED, DARK = (255, 200, 0), (40, 170, 70), (255, 255, 255), (225, 30, 40), (20, 30, 40)
JOBS, DRAWS = [], []; PAGES = collections.OrderedDict()
def box(ks, view, ids=None, pad=.07, lo=.34, hi=.62, near=None):
    """The window that holds the cages [ks] (or their points [ids]) in this view: u0 v1 width height, mm."""
    r, u, _ = view; P = np.vstack([cage(k)['v'] if ids is None else cage(k)['v'][ids] for k in ks]); a, b = P @ r, P @ u
    w, h = np.ptp(a) * (1 + 2 * pad), np.ptp(b) * (1 + 2 * pad); w = max(w, 1e-3); H = min(max(h / w, lo), hi); w = max(w, h / H)
    return (a.min() + a.max()) / 2 - w / 2, (b.min() + b.max()) / 2 + w * H / 2, w, w * H
def close(k, view, ids, dst, spacing, W=1500, aspect=.5):
    """A window on [ids] where neighbouring points stand [spacing] pixels apart, round the place that moves most among those that face the eye."""
    c = cage(k); r, u, _ = view; n = np.cross(r, u); m = np.zeros(len(c['v']), bool); m[ids] = True; e = c['e'][(m[c['e'][:, 0]] | m[c['e'][:, 1]])]; P = np.c_[c['v'] @ r, c['v'] @ u]
    face = c['n'] @ n > .35; e = e[face[e[:, 0]] & face[e[:, 1]]]; d = np.linalg.norm(P[e[:, 0]] - P[e[:, 1]], axis=1); w = W / spacing * np.median(d[d > 1e-3])
    J = [i for i in ids if face[i]]; mv = np.linalg.norm((dst[J] - c['v'][J]) @ np.c_[r, u], axis=1); near = [mv[(np.abs(P[J] - P[i]) < (w / 2, w * aspect / 2)).all(1)].sum() for i in J]; m = P[J[int(np.argmax(near))]]
    return m[0] - w / 2, m[1] + w * aspect / 2, w, w * aspect
def pic(k, view, win, W=1500, move=None, moving=(), moved=(), faces=(), crease=False, sheet=True, cut=None, dots=True, level=None):
    """One picture; returns its file. move: where every point goes (arrows), with its scale."""
    i = len(JOBS); H = int(W * win[3] / win[2]); lv = min(1 if len(cage(k)['f']) > 1800 else 3, cage(k)['l'] if level is None else level); S = W / win[2]; r, u, _ = view
    JOBS.append(f'{ST}/s{k:04d}.cage {lv} {W} {H} {" ".join(f"{x:.9g}" for x in (*r, *u, win[0], win[1], S))} {1e9 if cut is None else cut:.6g} {TMP}/{i}.raw')
    f = f'p{STEP:03d}-{len([d for d in DRAWS if d[0].startswith(f"p{STEP:03d}")]):02d}.jpg'; DRAWS.append((f, i, k, view, win, W, H, S, move, set(moving), set(moved), faces, crease, sheet, cut, dots)); return f
def paint(D):
    f, i, k, view, win, W, H, S, move, moving, moved, faces, crease, sheet, cut, dots = D; raw = open(f'{TMP}/{i}.raw', 'rb').read(); im = Image.fromarray(np.frombuffer(raw[:3 * W * H], 'uint8').reshape(H, W, 3)).convert('RGBA'); z = np.frombuffer(raw[3 * W * H:], 'float32').reshape(H, W)
    c = cage(k); r, u, name = view; n = np.cross(r, u); v = c['v']; X = np.c_[(v @ r - win[0]) * S, (win[1] - v @ u) * S]; dp = v @ n
    if sheet and name:
        a, w, cu, cv = SHEET[name]; h = w * a.size[1] / a.size[0]; x0, y0 = win[0] - (cu - w / 2), (cv + h / 2) - win[1]; q = a.size[0] / w
        b = a.transform((W, H), Image.AFFINE, (win[2] * q / W, 0, x0 * q, 0, win[3] * q / H, y0 * q), Image.BICUBIC, fillcolor=(0, 0, 0, 0)); im.alpha_composite(b)
    xi, yi = X[:, 0].round().astype(int), X[:, 1].round().astype(int); ins = (xi >= 0) & (xi < W) & (yi >= 0) & (yi < H); zz = np.full(len(v), -1e9); Q = np.array([z[(yi[ins] + a).clip(0, H - 1), (xi[ins] + b).clip(0, W - 1)] for a in (-3, 0, 3) for b in (-3, 0, 3)]); zz[ins] = Q.max(0); zn = zz.copy(); zn[ins] = np.where(Q > -1e8, Q, 1e9).min(0)
    if cut is None: see = ((dp >= zz - .008 * win[2]) | ((c['n'] @ n > .1) & (dp >= zz - .05 * win[2]))) & (c['n'] @ n > -.35) | ((zz > -1e8) & (dp >= zn - .0015 * win[2]))
    else: see = (dp <= cut + 1e-3 * win[2]) & (dp >= zz - .03 * win[2])
    o = Image.new('RGBA', (W, H), (0, 0, 0, 0)); d = ImageDraw.Draw(o)
    for q in faces:
        q = c['f'][q]
        if see[q].mean() > .6: d.polygon([tuple(X[j]) for j in q], fill=(255, 205, 40, 190), outline=(200, 140, 0, 255))
    im.alpha_composite(o); d = ImageDraw.Draw(im); E = c['e'][see[c['e'][:, 0]] & see[c['e'][:, 1]]]; ln = np.linalg.norm(X[E[:, 0]] - X[E[:, 1]], axis=1); on = ((X[E] > -50) & (X[E] < (W + 50, H + 50))).all((1, 2)); ln = ln[on & (ln > 1)]
    med = np.median(ln) if len(ln) else 50; lo = np.percentile(ln, 25) if len(ln) else 50; wd = 2 if med > 18 else 1
    for a, b in E: d.line([*X[a], *X[b]], fill=(30, 60, 75), width=wd)
    if crease:
        for a, b in c['cr']:
            if see[a] and see[b]: d.line([*X[a], *X[b]], fill=(15, 35, 150), width=max(4, 3 * wd))
    R = float(np.clip(min(med * .16, lo * .3), 2.5, 12)); ids = np.where(see & ins)[0]
    if dots and med > 9:
        for j in sorted(ids, key=lambda j: (j in moving, dp[j])):
            m = j in moving; q = R * (1.45 if m else 1); col = YEL if m else GRN if j in moved else WHT; x, y = X[j]; d.ellipse([x - q, y - q, x + q, y + q], fill=col, outline=DARK, width=2 if q > 5 else 1)
    if move is not None:
        T, sc, nth = move
        for j in ids:
            if j not in moving or j % nth: continue
            p = X[j]; g = np.array([(T[j] - v[j]) @ r, -(T[j] - v[j]) @ u]) * S * sc; m = np.linalg.norm(g)
            if m < 9: continue
            g /= m; q = p + g * m; w = np.array([-g[1], g[0]]); hd = min(16, m * .6); t = 4 if med > 25 else 2; d.line([*p, *(q - g * hd * .7)], fill=RED, width=t); d.polygon([tuple(q), tuple(q - g * hd + w * hd * .5), tuple(q - g * hd - w * hd * .5)], fill=RED)
    im.convert('RGB').save(f'{OUT}/{f}', quality=84, optimize=True)
def scale(k, view, ids, dst, win, W=1500):
    """Arrows of tiny moves are drawn longer by a whole number that the caption tells."""
    d = np.linalg.norm((dst[ids] - cage(k)['v'][ids]) @ np.c_[view[0], view[1]], axis=1) * W / win[2]; q = np.percentile(d, 98)
    return max([1] + [s for s in (2, 5, 10, 20, 50) if q * s <= 130])
big = lambda s: '' if s == 1 else f'. الحركة صغيرة، فالسهم مرسوم أطول من الحقيقي {"مرتين" if s == 2 else N(s) + (" مرات" if s <= 10 else " مرة")}'
ids_of = lambda ev: sorted({i if i >= 0 else -1 - i for e in ev for i in e[4]})
def told(puts):  # typed ones, and their twins that Both sides moves
    a, b = len(ids_of(puts)), len({i for e in puts for i in e[4] if i >= 0}); return PT(a) + (f' ({N(b)} مكتوبة، و{N(a - b)} مرايتها من الناحية التانية)' if a > b else '')
def add(cap, *files): PAGES[STEP].append(dict(rows=[[cap, list(files)]], key=False))
def put_pair(k0, k1, view, win, ids, before, after, moved=(), whole=False, near=False, **kw):
    T = cage(k1)['v']; s = scale(k0, view, ids, T, win); q = (cage(k0)['n'][ids] @ np.cross(view[0], view[1]) > .1).sum(); nth = 1 if len(ids) < 400 or near else next(t for t in (1, 2, 3, 4, 6, 8) if q / t <= 300 or t == 8)
    if nth > 1: before += f'. مرسوم سهم لنقطة واحدة من كل {'نقطتين' if nth == 2 else N(nth)} عشان يبانوا'
    PAGES[STEP].append(dict(rows=[[before + big(s), [pic(k0, view, win, move=(T, s, nth), moving=ids, moved=moved, **kw)]], [after, [pic(k1, view, win, moving=() if whole else ids, moved=ids if whole else moved, **kw)]]], key=True))
SIZES = lambda k: f'{PT(len(cage(k)["v"]))} و{N(len(cage(k)["f"]))} وش'
for STEP in sorted(EV):
    if ONLY and STEP not in ONLY: continue
    ev = EV[STEP]; op = [e[0] for e in ev]; PAGES[STEP] = []; puts = [e for e in ev if e[0] == 'put']; first, last = ev[0], ev[-1]
    if 'start' in op and ('outline' in op or 'bridge' in op):  # a round disc with its rings, then into its place
        k0 = ev[0][2]; act = [e for e in ev if e[0] in ('outline', 'bevel', 'inset', 'bridge', 'put')]; pre = act[0][1]; half = 740; V = eye(-60, 50); done = [e for e in ev if e[0] == 'crease'][0][2]
        w = box([pre, done], V, hi=.75, lo=.6); sh = lambda k, **a: pic(k, V, w, W=half, sheet=False, **a)
        if 'bevel' in op:
            b = [e for e in ev if e[0] == 'bevel']; q = act[0][4]; mid = float((cage(done)['v'] @ np.cross(FRONT[0], FRONT[1])).mean()); wc = box([pre, done], FRONT, hi=.75, lo=.6)
            add(f'القرص بعد Size: {SIZES(pre)}، والوش الأصفر متحدد لـ {L("Bevel")}. وجنبه بعد {L("Outline")} وأول {L("Bevel")}', sh(pre, faces=q), sh(b[0][2], faces=q))
            add(f'بعد {N(7)} {L("Bevel")} وبعد {N(len(b))}: كل {L("Bevel")} بيزود حلقة نقط، والمجموع بقى {SIZES(b[-1][2])}', sh(b[6][2], faces=q), sh(b[-1][2], faces=q))
            add(f'نفس الشكل مقطوع من النص: أول {L("Bevel")}، وبعد آخر واحد. الحلقات بتنزل واحدة جوه التانية', *(pic(b[j][2], FRONT, wc, W=half, sheet=False, cut=mid) for j in (0, -1)))
        else:
            i, p = [next(e for e in ev if e[0] == x) for x in ('inset', 'put')]; h = next(e for e in ev if e[0] == 'bridge')
            add(f'القرص بعد Size: {SIZES(pre)}، والوشين متحددين. وجنبه بعد {L("Inset")}: حلقة نقط جديدة جوه', sh(pre, faces=i[4]), sh(i[2], faces=i[4]))
            I = ids_of([p]); T = cage(p[2])['v']; add(f'{L("Bridge")} وصّل الوشين ففتح النص، وبعده كل نقطة راحت لرقمها ({PT(len(I))}) والحواف الحادة بالأزرق', sh(h[2]), sh(done, crease=True))
        t = last[2]; w = box([t], FRONT, pad=.5, lo=.45, hi=.6); g = max(w[2], 60) - w[2]; w = (w[0] - g / 2, w[1] + g * w[3] / w[2] / 2, w[2] + g, (w[2] + g) * w[3] / w[2]); add(f'بعد {L("Turn")} وكتابة المكان: القرص في مكانه' + (' على الناحية البعيدة، والخطوط الوردي اللي قدامه للمحرك القريب' if cage(t)['v'][:, 1].mean() > 1 else ' على الرسمة'), pic(t, FRONT, w, level=1)); continue
    if 'start' in op:
        k0, k1 = ev[0][2], last[2]; ball = 'smooth' in op and STEP == 4; V = FRONT if ball else ISO; w = box([k0], V, pad=.12, hi=.6, lo=.45); c = cage(k0)
        add((f'الكرة أول ما بدأت، قبل أي حركة: مربوطة بشبكة {N(8)} في {N(8)} على كل ناحية من الست، {SIZES(k0)}' if ball else f'الأسطوانة أول ما بدأت، قبل أي حركة: {SIZES(k0)}'), pic(k0, V, w, sheet=False))
        if ball: add('نفس الكرة من زاوية تانية: الشبكة ماسكة كل النواحي', pic(k0, ISO, box([k0], ISO, pad=.12, hi=.6, lo=.45), sheet=False))
        add(f'بعد كتابة المقاس والمكان: كل النقط اتحركت مع بعض، والشبكة خدت طول وارتفاع الجزء على رسمة {L("Front")}', pic(k1, FRONT, box([k1], FRONT)))
        if len(c['v']) > 1200: I = np.arange(len(c['v'])); w = close(k1, FRONT, I, cage(k1)['v'] + (0, 0, 1), 40); add('قريب على حتة من نفس الشبكة عشان كل نقطة تبان', pic(k1, FRONT, w))
        w = box([k1], TOP); add(f'نفس الشبكة من فوق على رسمة {L("Plan")}: العرض', pic(k1, TOP, w)); continue
    if 'extrude' in op:  # hollowed
        i = next(e for e in ev if e[0] == 'inset'); x = [e for e in ev if e[0] == 'extrude']; F = i[4]; f0 = cage(i[1]); q = sorted({j for a in F for j in f0['f'][a]}); rest = {j for a, g in enumerate(f0['f']) if a not in set(F) for j in g}; rim = [j for j in q if j in rest]; fn = unit(sum(np.cross(f0['v'][f0['f'][a]] - f0['v'][f0['f'][a]].mean(0), np.roll(f0['v'][f0['f'][a]], -1, 0) - f0['v'][f0['f'][a]].mean(0)).sum(0) for a in F))
        V = eye(np.degrees(np.arctan2(fn[1], fn[0])) - 22, np.degrees(np.arcsin(fn[2])) + 14); w = box([i[2]], V, ids=q, pad=.18, lo=.5, hi=.62)
        add(f'الفتحة قبل {L("Inset")}: {PT(len(rim))} على حافتها، والوشوش الصفرا متحددة ({N(len(F))})', pic(i[1], V, w, faces=F)); a = puts[0]; add(f'بعد {L("Inset")}: حلقة جديدة جوه، والحافة سابت بره', pic(a[2], V, w, faces=F))
        S = [a[2]] + [p[2] for p in puts[1:]]; lastk = last[2]; new = np.arange(len(cage(i[1])['v']), len(cage(lastk)['v'])); mid = -float(cage(lastk)['v'][new][:, 1].mean()); w = box([lastk], FRONT)
        for j in (1, len(S) // 2, len(S) - 1): add(f'مقطوع من النص عشان الجوه يبان، بعد {L("Extrude")} رقم {N(j)} من {N(len(x))}: النقط الخضرا هي حلقات الجوف، {PT(int((new < len(cage(S[j])["v"])).sum()))}', pic(S[j], FRONT, w, cut=mid, moved=new))
        e, p = x[0], next(p for p in puts if p[1] == x[0][2]); I = ids_of([p]); w = box([i[2]], V, ids=q, pad=.05, lo=.5, hi=.62)
        put_pair(e[2], p[2], V, w, I, f'من قدام الفتحة، بعد أول {L("Extrude")}: الحلقة الجديدة ({PT(len(I))}) والأسهم رايحة على مكانها', 'بعد ما اتحركت. وكل حلقة بعدها بنفس الطريقة لحد آخر الجوف', moved=new)
        add(f'بعد الحواف الحادة (بالأزرق) و{L("Smooth")}: الفتحة من قدام', pic(lastk, V, box([i[2]], V, ids=q, pad=.18, lo=.5, hi=.62), crease=True, dots=False)); continue
    if puts and 'divide' in op:
        d = next(e for e in ev if e[0] == 'divide'); I = ids_of(puts); k1 = puts[-1][2]; T = cage(k1)['v']; w = box([d[1]], FRONT); same = len(cage(d[1])['v'])
        add(f'قبل {L("Divide all")}: {SIZES(d[1])}', pic(d[1], FRONT, w)); add(f'بعد {L("Divide all")}: كل خط بقى خطين، {SIZES(d[2])}', pic(d[2], FRONT, w))
        gap = 62; w = close(d[2], FRONT, I, T, gap); how = f'اتحركت {told(puts)} على {N(len(puts))} مرة'
        put_pair(d[2], k1, FRONT, w, I, f'قريب على حتة منها، قبل ما النقط تتحرك. في الخطوة كلها {how}', 'نفس الحتة بعد ما كل نقطة راحت مكانها', whole=True, near=True)
        w = close(d[2], TOP, I, T, gap); put_pair(d[2], k1, TOP, w, I, f'ومن فوق على رسمة {L("Plan")}، قبل', 'ومن فوق، بعد', whole=True, near=True); continue
    if puts:
        I = ids_of(puts); k0, k1 = puts[0][1], puts[-1][2]; T = cage(k1)['v']
        if STEP == 6:
            done = set()
            for g, p in enumerate(puts):
                J = ids_of([p]); near = [j for j in J if cage(p[1])['v'][j][1] <= .01]; w = box([p[1], p[2]], FRONT, ids=near, pad=.28, lo=.5, hi=.5); w0 = 105.; w = w if w[2] >= w0 else (w[0] - (w0 - w[2]) / 2, w[1] + (w0 - w[2]) / 4, w0, w0 / 2)
                put_pair(p[1], p[2], FRONT, w, J, f'المجموعة {N(g + 1)} من {N(len(puts))}، قبل: {PT(len(J))} بتتحرك، والأسهم رايحة على مكانها الجديد', f'المجموعة {N(g + 1)}، بعد' + ('. التموج هو الفرق بين قطاع اتحرك وقطاع جنبه لسه' if 0 < g < len(puts) - 1 else ''), moved=set(done), crease=True); done |= set(J)
            add(f'البدن كله بعد المجموعات العشرة: اتحركت {told(puts)}', pic(k1, FRONT, box([k1], FRONT), moved=I, crease=True))
        else:
            w = box([k0, k1], FRONT); put_pair(k0, k1, FRONT, w, I, f'الشبكة قبل ما تتحرك، والأسهم رايحة على مكان كل نقطة. اتحركت {told(puts)} على {N(len(puts))} {"مرات" if len(puts) <= 10 else "مرة"}', 'الشبكة بعد ما كل حلقة راحت على قطاعها', whole=True)
            g = max(range(len(puts) // 4 or 1, len(puts) - (len(puts) // 4 or 1)), key=lambda g: np.linalg.norm(cage(puts[g][2])['v'] - cage(puts[g][1])['v'], axis=1).sum()); p = puts[g]; J = ids_of([p]); nn = np.cross(SIDE[0], SIDE[1]); near = [j for j in J if cage(p[1])['n'][j] @ nn > .15]
            if len(J) > 40: mv = np.linalg.norm(cage(p[2])['v'] - cage(p[1])['v'], axis=1); top = max(near, key=lambda j: mv[j]); near = [j for j in near if abs(j - top) <= 11]
            w = box([p[1], p[2]], SIDE, ids=J if len(J) <= 40 else near, pad=.35 if len(J) <= 40 else .3, lo=.55, hi=.62)
            put_pair(p[1], p[2], SIDE, w, J, f'قريب على حلقة واحدة، رقم {N(g + 1)} من {N(len(puts))}، قبل: {PT(len(J))} بتتحرك', 'نفس الحلقة بعد', moved=set(ids_of(puts[:g])))
        w = box([k0, k1], TOP); put_pair(k0, k1, TOP, w, I, f'من فوق على رسمة {L("Plan")}، قبل', 'من فوق، بعد', whole=True); continue
    if 'crease' in op:
        k = last[2]; n = len(next(e for e in ev if e[0] == 'crease')[4]) // 2; add(f'الحواف الحادة بالأزرق ({N(n)} حافة)، والباقي بيفضل ناعم', pic(k, FRONT if STEP == 5 else ISO, box([k], FRONT if STEP == 5 else ISO), crease=True)); continue
    del PAGES[STEP]
open(TMP + '/jobs.txt', 'w').write('\n'.join(JOBS) + '\n'); subprocess.run([BIN, 'draw', TMP + '/jobs.txt'], check=True)
for D in DRAWS: paint(D); os.remove(f'{TMP}/{D[1]}.raw')
json.dump(PAGES, open(OUT + '/points.json', 'w'), ensure_ascii=False); print(len(DRAWS), 'pictures', sum(os.path.getsize(f'{OUT}/{D[0]}') for D in DRAWS) // 1000, 'kB')
