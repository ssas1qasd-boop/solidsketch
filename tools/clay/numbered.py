"""Every step that types points, after step 6: the points numbered on close-ups over the drawing, before and after, and how far each is pulled in X, Y and Z.
python3 numbered.py <points binary> <folder of its replay> <picture folder> <step pictures> <facts.json> <out-%d-of-%d.pdf> <parts: 7+8,10+12,...> [only these steps]"""
import sys, os, json
from multiprocessing import Pool
ARG = sys.argv[1:8]; PARTS = [[int(x) for x in p.split('+')] for p in ARG[6].split(',')]; ONLY = {int(x) for x in sys.argv[8].split(',')} if len(sys.argv) > 8 else None
os.environ['OMP_NUM_THREADS'] = '1'
sys.argv = ['close_ups.py', *ARG[:3]]; import close_ups as C
sys.argv = ['book.py', ARG[3], ARG[4], '', ARG[5]]; import book as B
import numpy as np
from PIL import Image, ImageFont
INK = (235, 0, 100); F = lambda n: ImageFont.truetype(B.TT[1], n); R = lambda *a: np.array(a, float)
s_ = Image.open(C.HERE + '/set/side.png').convert('RGBA'); g_ = np.asarray(s_).astype(float); q_ = np.zeros(g_.shape, 'uint8'); q_[..., 3] = ((255 - g_[..., :3].mean(2)) * g_[..., 3] / 255).astype('uint8'); C.SHEET['side'] = (Image.fromarray(q_), 211.104, 0, 17.442)
for n, (im, *q) in list(C.SHEET.items()): a = np.asarray(im).copy(); a[..., :3] = INK; a[..., 3] = np.minimum(255, a[..., 3] * (1 if n == 'side' else 1.6) * .85).astype('uint8'); C.SHEET[n] = (Image.fromarray(a), *q)
a, w, u, v = C.SHEET['front']; C.SHEET['back'] = (a.transpose(Image.FLIP_LEFT_RIGHT), w, -u, v); a, w, u, v = C.SHEET['side']; C.SHEET['nose'] = (a.transpose(Image.FLIP_LEFT_RIGHT), w, -u, v)
FRONT, TOP, UNDER = C.FRONT, C.TOP, C.UNDER; BACK = (R(-1, 0, 0), R(0, 0, 1), 'back'); NOSE = (R(0, -1, 0), R(0, 0, 1), 'nose'); TAIL = (R(0, 1, 0), R(0, 0, 1), 'side'); eyeof = lambda v: np.cross(v[0], v[1])
NAME = {'front': 'من الجنب', 'back': 'من الجنب التاني', 'plan': 'من فوق', 'under': 'من تحت', 'nose': 'من قدام', 'side': 'من ورا', '': 'من ناحية الفتحة'}
SRC = lambda s: 'بروفايلات البدن، صفحات 15 لحد 27' if s < 9 else 'بروفايلات الكابينة، صفحات 28 لحد 35' if s < 13 else 'بروفايلات المحرك العلوي، صفحات 51 لحد 57' if s < 48 else 'قطاعات تجويف المدخل، صفحات 58 لحد 64' if s < 54 else 'قطاعات بطانة المدخل، صفحات 65 لحد 70' if s < 58 else 'بروفايلات الزعنفة، صفحات 71 لحد 74' if s < 62 else 'بروفايلات المحركات السفلية، صفحات 75 لحد 79'
RINGS = {10, 44, 49, 52, 55}; HOLLOW = {47, 57}
def tiles(X, Y, w):
    """Windows [w] mm wide that between them hold every point of X, with where it goes (Y) in view when that fits; [(window, indices)]."""
    left = np.ones(len(X), bool); out = []; h = w * C.A
    while left.any():
        P = X[left]; x0 = P[:, 0].min(); col = left & (X[:, 0] <= x0 + .84 * w); y0 = X[col, 1].max(); g = col & (X[:, 1] >= y0 - .8 * h); Q = X[g]; m = (Q.min(0) + Q.max(0)) / 2; mv = np.median(Y[g] - X[g], 0); room = R(w, h) * .43 - np.ptp(Q, axis=0) / 2; m = m + np.clip(mv / 2, -np.maximum(room, 0), np.maximum(room, 0))
        ins = left & (abs(X[:, 0] - m[0]) < .47 * w) & (abs(X[:, 1] - m[1]) < .46 * h) | g; left &= ~ins; out.append(((m[0] - w / 2, m[1] + h / 2, w, h), np.where(ins)[0]))
    return out
def labels(v, num, ring=None, col=C.YEL):
    def over(d, pr):
        if ring is not None:
            p = [pr(q) for q in ring]
            for a, b in zip(p, p[1:] + p[:1]): d.line([*a, *b], fill=INK, width=7)
        used = [(*(pr(v[i]) - 11), *(pr(v[i]) + 11)) for i in num]; f = F(30)
        for i, n in num.items():
            x, y = pr(v[i]); d.ellipse([x - 11, y - 11, x + 11, y + 11], fill=col, outline=C.DARK, width=3); t = str(n); w = d.textlength(t, font=f); best = None
            for g in (20, 44, 74, 108):
                for a in range(0, 360, 30):
                    c, s = np.cos(np.radians(a)), np.sin(np.radians(a)); X, Y = x + c * (g + w / 2), y + s * (g + 8); r = (X - w / 2 - 4, Y - 16, X + w / 2 + 4, Y + 16); bad = sum(max(0, min(r[2], o[2]) - max(r[0], o[0])) * max(0, min(r[3], o[3]) - max(r[1], o[1])) for o in used) + 1e4 * (r[0] < 2 or r[1] < 2 or r[2] > C.W - 2 or r[3] > C.H - 2) + g
                    if best is None or bad < best[0]: best = (bad, r, (X, Y))
                if best[0] < g + 30: break
            _, r, (X, Y) = best; used.append(r)
            if np.hypot(X - x, Y - y) > 46 + w / 2: d.line([x, y, X, Y], fill=C.DARK, width=2)
            d.rounded_rectangle(r, 6, fill=(24, 30, 42)); d.text((X, Y), t, font=f, fill='white', anchor='mm')
    return over
def step(s):
    """The pictures and tables of one step: [(group, windows)]."""
    C.STEP = s; C.JOBS, C.DRAWS, C.COUNT = [], [], [0]; C.TMP = f'{C.OUT}/raw{s}'; os.makedirs(C.TMP, exist_ok=True); puts = [e for e in C.EV[s] if e[0] == 'put']; so = []; OUT = []
    for g, e in enumerate(puts, 1):
        k0, k1 = e[1], e[2]; c0, c1 = C.cage(k0), C.cage(k1); v0, v1 = c0['v'], c1['v'][:len(c0['v'])]; ids = np.array([i for i in e[4] if i >= 0]); tw = len(e[4]) > len(ids); all_ = len(ids); ids = ids[abs(v1[ids] - v0[ids]).max(1) >= .005]; ring = None; disc = s > 62
        if not len(ids): so = so + [i if i >= 0 else ~i for i in e[4]]; OUT.append((g, len(puts), 0, tw, [], all_)); continue
        if s in RINGS: plan = [(NOSE, ids)]
        elif s in HOLLOW:
            f = c0['v'][ids]; m = f.mean(0); n = np.linalg.svd(f - m)[2][2]; body = v0.mean(0); n = n if n @ (R(-1, 0, 0) if s == 47 else m - body) > 0 else -n; plan = [(C.eye(np.degrees(np.arctan2(n[1], n[0])), np.degrees(np.arcsin(np.clip(n[2], -1, 1)))), ids)]
        else:
            V = (TOP, UNDER) if disc else (FRONT, TOP, UNDER, NOSE, TAIL) if tw else (FRONT, BACK, TOP, UNDER, NOSE, TAIL); w = np.array([1.15 if x[2] in ('front', 'back') else .8 if x[2] in ('nose', 'side') else 1 for x in V]); b = np.argmax((c0['n'][ids] @ np.array([eyeof(x) for x in V]).T) * w, 1); plan = [(x, ids[b == j]) for j, x in enumerate(V) if (b == j).any()]
        n = 0; T = []
        for view, I in plan:
            X, Y = C.flat(v0[I], view), C.flat(v1[I], view); D = np.linalg.norm(X[:, None] - X[None], axis=2) + 1e9 * np.eye(len(I)); near = D.min(1) if len(I) > 1 else R(20); near = near[near > .15 * np.median(near)]; near = near if len(near) else R(6); whole = np.ptp(C.flat(v0, view), axis=0).max(); wide = float(np.clip(C.W / 62 * np.percentile(near, 30), 6, whole * 1.15)); one = C.fit(np.vstack([X, Y]), .1); one = one if one[2] >= 12 else (one[0] - (12 - one[2]) / 2, one[1] + (12 - one[2]) * C.A / 2, 12, 12 * C.A)
            if s in RINGS or s in HOLLOW and len(I) > 30:
                q = np.argsort(np.arctan2(*(X - X.mean(0)).T[::-1])); W = []
                for J in np.array_split(q, -(-len(q) // 20)): f = C.fit(np.vstack([X[J], Y[J]]), .12); f = f if f[2] >= 8 else (f[0] - (8 - f[2]) / 2, f[1] + (8 - f[2]) * C.A / 2, 8, 8 * C.A); W.append((f, J))
            else: W = [(one, np.arange(len(I)))] if one[2] <= wide * 1.15 else tiles(X, Y, wide)
            for win, J in W:
                K = I[J]; P = X[J]
                if s in RINGS | HOLLOW: K = K[np.argsort(np.arctan2(*(P - X.mean(0)).T[::-1]))]
                else: K = K[np.lexsort((-P[:, 1], np.round(P[:, 0] / (win[2] / 14))))]
                num = {int(i): n + j for j, i in enumerate(K, 1)}; n += len(K); kw = dict(moved=so, crease=True, small=True, force=True, sheet=not disc and s not in HOLLOW | RINGS); cut = lambda v: {}
                if s in RINGS or s in HOLLOW: order = np.argsort(np.arctan2(*(Y - Y.mean(0)).T[::-1])); ring = v1[I[order]] if s in RINGS else None; ax = eyeof(view); kw['level'] = 0; cut = lambda v: dict(cut=float((v[I] @ ax).max()) + .02)
                a = C.pic('', '', k0, view, win, k2=k1, moving=[int(i) for i in K], over=labels(v0, num, ring), **kw, **cut(v0)); y = C.flat(v1[K], view); out = (abs(y[:, 0] - win[0] - win[2] / 2) > win[2] / 2) | (abs(y[:, 1] - win[1] + win[3] / 2) > win[3] / 2); w2 = win
                if out.mean() > .25: m = (y.min(0) + y.max(0)) / 2; q = max(win[2], C.fit(y, .1)[2]); w2 = (m[0] - q / 2, m[1] + q * C.A / 2, q, q * C.A)
                b = C.pic('', '', k1, view, w2, moving=[int(i) for i in K], over=labels(v1, num, ring, C.GRN), **kw, **cut(v1)); T.append((NAME[view[2]], a['s'], w2 is not win, [a['f'], b['f']], [(num[int(i)], *(v1[i] - v0[i])) for i in K]))
        so = so + [i if i >= 0 else ~i for i in e[4]]; OUT.append((g, len(puts), len(ids), tw, T, all_))
    C.render(); return OUT
if __name__ == '__main__':
    todo = [s for p in PARTS for s in p if not ONLY or s in ONLY]; big = sorted(todo, key=lambda s: -sum(len(e[4]) for e in C.EV[s] if e[0] == 'put'))
    with Pool(4) as pool: ALL = dict(zip(big, pool.map(step, big, 1)))
    json.dump({s: ALL[s] for s in todo}, open(C.OUT + '/numbered.json', 'w'), default=float)
    M, PW, CM, LEAD, H = B.M, B.PW, B.CM, B.LEAD, B.H; S = {s['n']: s for s in B.S}; TOTAL = sum(i >= 0 for s in C.EV for e in C.EV[s] if e[0] == 'put' and s != 6 for i in e[4]); BK = []
    use = [[s for s in p if s in ALL] for p in PARTS]; use = [p for p in use if p]
    for j, part in enumerate(use, 1):
        p = B.Part(); BK.append(p); st = dict(y=99.0, head='')
        def bar(rows, c=B.DARK, need=0):
            rows = [(t, next((q for q in range(z, 10, -1) if B.width(t, q, b) < PW - 1), 11), k, b) for t, z, k, b in rows]; h = sum(CM(z) * LEAD for _, z, _, _ in rows) + .2
            if st['y'] + h + need > H - M: page()
            p.bar(M, st['y'], PW, h, c); u = st['y'] + .1
            for t, z, k, b in rows: u += p.text(M + .4, u, PW - .8, t, z, k, b, n=1)
            st['y'] += h
        def page(): p.page(st['head']); st['y'] = M
        def shot(f): st['y'] += p.pic(f'{C.OUT}/{f}', M, st['y'], PW) + .15
        def table(r):
            RH = CM(14) * LEAD + .03; half = PW / 2 - .1; cols = (1.5, 2.8, 2.8, 2.8)
            while r:
                if st['y'] + 3 * RH > H - M: page()
                room = int((H - M - st['y']) / RH) - 1; k = min(room, -(-len(r) // 2)); now, r = r[:2 * k], r[2 * k:]
                for side in (0, 1):
                    q = now[k * side:k * side + k]; x0 = M + PW - half - side * (half + .2)
                    if not q: continue
                    p.bar(x0, st['y'], half, RH, B.NAVY); x = x0 + half
                    for t, w, c in zip(('نقطة', 'X مم', 'Y مم', 'Z مم'), cols, ('#ffffff', '#ff8a8a', '#7fe0a0', '#9db8ff')): x -= w; p.text(x, st['y'] + .03, w, t, 14, c, 1, 'center', 1)
                    for n, row in enumerate(q, 1):
                        y = st['y'] + n * RH; x = x0 + half
                        if n % 2: p.bar(x0, y, half, RH, '#eef2f7')
                        for t, w, c, b in zip((str(row[0]), *(f'{d:+.2f}' if abs(d) >= .005 else '0' for d in row[1:])), cols, ('#1a1d24', '#c4202a', '#0f7a37', '#2446c8'), (1, 0, 0, 0)): x -= w; p.text(x, y + .02, w, '\u200e' + t, 14, c, b, 'center', 1)
                st['y'] += (k + 1) * RH
            st['y'] += .3
        cnt = sum(g[5] for s in part for g in ALL[s]); st['head'] = 'البداية'; page(); bar([('باقي الخطوات: كل نقطة ومسافتها', 28, '#ffffff', 1), (f'الجزء {j} من {len(use)} · ' + (f'خطوة {part[0]}' if len(part) == 1 else f'الخطوات من {part[0]} إلى {part[-1]}') + f' · {cnt:,} نقطة من {TOTAL:,}', 17, B.YEL, 1)], B.NAVY); st['y'] += .3
        for t in ('كل مجموعة نقط ليها صورة قبل وصورة بعد من نفس المكان، والنقط عليها أرقام، وتحتهم جدول بمسافة كل نقطة في X وY وZ. النقطة اللي كانت في مكانها ومسافتها صفر مش مرسومة، وعددها مكتوب فوق.', 'تعمل النقطة بإيدك كده: افتح Clay، وخليك على Points، ودوس على النقطة، واسحب السهم الأحمر X والأخضر Y والأزرق Z بالمسافة اللي في الجدول.', 'الموجب في X ناحية الديل، وفي Y ناحية الجنب البعيد، وفي Z لفوق. والسالب عكسه.', 'السهم في البرنامج بيمشي 0.1 مم في كل خطوة، والجدول برقمين بعد العلامة. لو عاوز المكان بالظبط، دوس على X أو Y أو Z في اللوحة واكتبه.', 'الخط الأحمر التقيل هو خط الرسمة. وفي الحلقات هو المكان النهائي للحلقة، محسوب من قطاعات الرسمة.', 'الأصفر النقط قبل السحب، والأخضر بعده. والسهم الأحمر الرفيع بيقول النقطة رايحة فين، ولو مرسوم أطول من الحقيقي مكتوب فوق الصورة.', 'في الفيديو، كل مجموعة نقط راحت مكانها بأمر واحد مسجل. هنا نفس الحركات بأرقامها، ومرسومة من أرقام البناء نفسها مش من شاشة البرنامج.'):
            st['y'] += p.text(M + .4, st['y'], PW - .8, t, 17) + .35
        for s in part:
            name = B.clean(S[s]['ar'])
            for g, of, n, tw, T, al in ALL[s]:
                if not n: continue
                st['head'] = f'خطوة {s} · المجموعة {g} من {of}'; page()
                bar([(f'خطوة {s} · المجموعة {g} من {of} · {n} نقطة اتحركت', 21, '#ffffff', 1), (name, 13, '#ffffff', 0), (f'المطلوب من: {SRC(s)}' + ('. والناحية التانية معاها.' if tw else '.') + (f' ({al - n} كانت في مكانها.)' if al > n else ''), 13, B.YEL, 0)], B.NAVY); st['y'] += .12
                for m, (view, note, moved, pics, rows) in enumerate(T):
                    a, b = rows[0][0], rows[-1][0]; one = f'النقطة {a}' if a == b else f'النقط من {a} إلى {b}'; ph = PW * C.A
                    bar([(f'قبل: {one}، {view}', 16, '#ffffff', 1)] + ([(note.strip(), 13, B.YEL, 0)] if note.strip() else []), need=2 * ph + 1.2); shot(pics[0]); bar([(f'بعد: {one}' + ('، في مكانها الجديد' if moved else ''), 16, '#ffffff', 1)], need=ph); shot(pics[1]); table(rows)
    B.write(BK, ARG[5]); seen = {s: sum(len(t[4]) for g in ALL[s] for t in g[4]) + sum(g[5] - g[2] for g in ALL[s]) for s in ALL}; want = {s: sum(i >= 0 for e in C.EV[s] if e[0] == 'put' for i in e[4]) for s in ALL}; print('every typed point accounted for:', seen == want, sum(seen.values()), 'did not move', sum(g[5] - g[2] for s in ALL for g in ALL[s]), 'windows', sum(len(g[4]) for s in ALL for g in ALL[s]))
