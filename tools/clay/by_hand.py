"""Step 6 told as a hand works: every typed point on its own page, taken and pulled by its arrows, Z then X then Y, with the distance of each.
Each page shows the line of the drawings that the point goes after, and the next one the body's section before and after against the drawing's.
python3 by_hand.py <points binary> <folder of its replay> <picture folder> <step pictures> <facts.json> <out-%d-of-%d.pdf> <hull.npy: the drawings' hull as triangles> [groups]"""
import sys, os, json, subprocess
from multiprocessing import Pool
ARG = sys.argv[1:8]; GROUPS = [int(x) for x in sys.argv[8].split(',')] if len(sys.argv) > 8 else range(1, 11); PARTS = ((1, 2, 3), (4, 5, 6), (7, 8), (9, 10))
sys.argv = ['close_ups.py', *ARG[:3]]; import close_ups as C
sys.argv = ['book.py', ARG[3], ARG[4], '', ARG[5]]; import book as B
import numpy as np
from PIL import ImageDraw, ImageFont
STEP = 6; C.STEP = STEP; C.COUNT = [0]; AX = {0: ('X', (215, 40, 45)), 1: ('Y', (20, 140, 60)), 2: ('Z', (40, 80, 220))}; F = lambda n: ImageFont.truetype(B.TT[1], n)
WORD = {(2, 1): ('نطلّعها', 'لفوق'), (2, -1): ('ننزّلها', 'لتحت'), (0, 1): ('نسحبها', 'ناحية الديل'), (0, -1): ('نسحبها', 'ناحية المقدمة'), (1, 1): ('نسحبها', 'ناحية النص'), (1, -1): ('نسحبها', 'لبره')}
COL = {0: 'الأحمر', 1: 'الأخضر', 2: 'الأزرق'}
def state(k, v, new):
    """The cage of state [k] with its points at [v], as state [new]."""
    q = open(f'{C.ST}/s{k:04d}.cage').read().split('\n'); q[1:len(v) + 1] = [' '.join(f'{x:.7f}' for x in p) for p in v]; open(f'{C.ST}/s{new:04d}.cage', 'w').write('\n'.join(q))
def arrows(a, path, b):
    """Draws the point at [a], its pulls [(axis, mm, order)] end to end and the green ring where it lands."""
    def over(d, pr):
        O = lambda p, R, **k: d.ellipse([p[0] - R, p[1] - R, p[0] + R, p[1] + R], **k); O(pr(b), 22, outline=(40, 170, 70), width=8); p = a.copy(); seg = []; box = [(*(pr(a) - 52), *(pr(a) + 52)), (*(pr(b) - 26), *(pr(b) + 26)), (C.W - 350, 0, C.W, 10)]
        for k, mm, n in path:
            q = p.copy(); q[k] += mm; x, y = pr(p), pr(q); u = y - x; m = np.linalg.norm(u); u = u / (m + 1e-9)
            if m < 46: y = x + u * 46; m = 46
            h = min(36, m * .6); e = np.array([-u[1], u[0]]); d.line([*x, *(y - u * h * .6)], fill=AX[k][1], width=13); d.polygon([tuple(y), tuple(y - u * h + e * h * .6), tuple(y - u * h - e * h * .6)], fill=AX[k][1]); seg.append((k, mm, n, x, y)); box.append((*(np.minimum(x, y) - 20), *(np.maximum(x, y) + 20))); p = q
        O(pr(a), 23, fill=C.YEL, outline=C.DARK, width=4); O(pr(a), 48, outline=(255, 160, 0), width=7)
        for k, mm, n, x, y in seg:  # each label beside its arrow, clear of the rest
            t = f'{n}   {AX[k][0]}  {mm:+.1f} mm'; f = F(44); w = d.textlength(t, font=f) + 34; h = 66; m = (x + y) / 2; best = None
            for dx, dy in [(s * (w / 2 + g), t_) for g in (34, 80, 150) for s in (1, -1) for t_ in (0, -60, 60, -130, 130)] + [(t_, s * (h / 2 + g)) for g in (32, 80, 140) for s in (1, -1) for t_ in (0, -120, 120)]:
                r = (m[0] + dx - w / 2, m[1] + dy - h / 2, m[0] + dx + w / 2, m[1] + dy + h / 2); bad = sum(max(0, min(r[2], o[2]) - max(r[0], o[0])) * max(0, min(r[3], o[3]) - max(r[1], o[1])) for o in box) + 1e5 * (r[0] < 12 or r[1] < 12 or r[2] > C.W - 12 or r[3] > C.H - 12) + np.hypot(dx, dy)
                if best is None or bad < best[0]: best = (bad, r)
            r = best[1]; d.rounded_rectangle(r, 12, fill=AX[k][1]); d.text(((r[0] + r[2]) / 2, (r[1] + r[3]) / 2), t, font=f, fill='white', anchor='mm'); box.append(r)
    return over
def numbers(v, ids):
    def over(d, pr):
        used = []
        for n, i in enumerate(ids, 1):
            x, y = pr(v[i]); t = str(n); f = F(34); w = d.textlength(t, font=f); d.ellipse([x - 13, y - 13, x + 13, y + 13], fill=C.YEL, outline=C.DARK, width=3); best = None
            for dx, dy in [(s * (w / 2 + 24), 0) for s in (-1, 1)] + [(a * 30, s * 36) for s in (-1, 1) for a in (0, 1, -1)] + [(s * (w / 2 + 60), b * 30) for s in (-1, 1) for b in (0, 1, -1)]:
                r = (x + dx - w / 2 - 5, y + dy - 19, x + dx + w / 2 + 5, y + dy + 19); bad = sum(max(0, min(r[2], o[2]) - max(r[0], o[0])) * max(0, min(r[3], o[3]) - max(r[1], o[1])) for o in used) + 1e4 * (r[0] < 0 or r[1] < 0 or r[2] > C.W or r[3] > C.H)
                if best is None or bad < best[0]: best = (bad, r)
            r = best[1]; used += [r, (x - 13, y - 13, x + 13, y + 13)]; d.rounded_rectangle(r, 7, fill=(24, 30, 42)); d.text(((r[0] + r[2]) / 2, (r[1] + r[3]) / 2), t, font=f, fill='white', anchor='mm')
    return over
def window(k, view, i, a, b):
    P = C.flat(np.array([a, b]), view); X = C.flat(C.cage(k)['v'], view); e = C.cage(k)['e']; e = e[(e == i).any(1)]; q = np.linalg.norm(X[e[:, 0]] - X[e[:, 1]], axis=1); ex, ey = np.ptp(P, axis=0); w = max(2.6 * ex, 2.1 * ey / C.A, 4 * np.median(q), 20); m = P.mean(0); return m[0] - w / 2, m[1] + w * C.A / 2, w, w * C.A
T_ = np.load(ARG[6]); PROF = (1, 3, 8, 18, 35, 60, 97, 140, 195, 245, 275, 291, 298)  # the hull's profiles, sheets 15 to 27
INK, DIM, WAS, NOW = (235, 0, 100), (150, 25, 90), (255, 140, 0), (20, 150, 60)
for n_, (im, *q_) in list(C.SHEET.items()):
    a_ = np.asarray(im).copy(); a_[..., 3] = (a_[..., 3] * 1.1).astype('uint8'); a_[..., :3] = (150, 25, 90); C.SHEET[n_] = (C.Image.fromarray(a_), *q_)
def section(x):
    """The drawings' hull cut at [x]: segments (y, z)."""
    o = []; d = T_[:, :, 0] < x
    for q in T_[d.any(1) & ~d.all(1)]:
        h = [(p + (r - p) * (x - p[0]) / (r[0] - p[0]))[1:] for p, r in zip(q, q[[1, 2, 0]]) if (p[0] < x) != (r[0] < x)]
        if len(h) == 2: o.append(h)
    return np.array(o)
def outlines():
    X = np.r_[.2:4:20j, 4:297:200j, 297:301.3:20j]; up, lo, wide = [], [], []
    for x in X:
        s = section(x); q = s.reshape(-1, 2); wide.append((x, q[:, 0].min(), 0)); m = s[(s[:, 0, 0] <= 0) != (s[:, 1, 0] <= 0)]
        z = [a[1] + (b[1] - a[1]) * (0 - a[0]) / (b[0] - a[0]) for a, b in m]; up.append((x, 0, max(z))); lo.append((x, 0, min(z)))
    w = np.array(wide); return dict(up=np.array(up), lo=np.array(lo), wide=np.vstack([w, (w * [1, -1, 1])[::-1]]))
def gap(S, p):
    """From [p] to the nearest place of the section [S]."""
    a, b = S[:, 0], S[:, 1]; d = b - a; t = np.clip(((p - a) * d).sum(1) / ((d ** 2).sum(1) + 1e-12), 0, 1); q = a + d * t[:, None]; k = np.linalg.norm(q - p, axis=1).argmin(); return np.linalg.norm(q[k] - p), q[k]
def cuts(jobs):
    f = f'{C.TMP}/cuts.txt'; open(f, 'w').write(''.join(f'{C.ST}/s{k:04d}.cage 3 {x:.9g} {i} {C.TMP}/c{n}.bin\n' for n, (k, x, i) in enumerate(jobs))); subprocess.run([C.BIN, 'cut', f], check=True); o = [np.fromfile(f'{C.TMP}/c{n}.bin') for n in range(len(jobs))]
    for n in range(len(jobs)): os.remove(f'{C.TMP}/c{n}.bin')
    return [(a[:3], a[3:].reshape(-1, 2, 2)) for a in o]
def where(x):
    k = int(np.abs(np.array(PROF) - x).argmin())
    if abs(PROF[k] - x) < .6: return f'بروفايل البدن {k + 1} من 13، صفحة {15 + k}'
    k = int(np.searchsorted(PROF, x)); return f'قطاع البدن عند X = {x:.0f}، بين بروفايل {k} (صفحة {14 + k}) وبروفايل {k + 1} (صفحة {15 + k})' if 0 < k < 13 else f'طرف البدن عند X = {x:.1f}، {"قبل بروفايل 1، صفحة 15" if k == 0 else "بعد بروفايل 13، صفحة 27"}'
def curve(d, pts, c, w):
    for a, b in zip(pts, pts[1:]): d.line([*a, *b], fill=c, width=w)
    for a in pts: d.ellipse([a[0] - w / 2 + .5, a[1] - w / 2 + .5, a[0] + w / 2 - .5, a[1] + w / 2 - .5], fill=c)
def follow(kind, OUTL, sec, x, side):
    """The drawing's lines over a view; the one the point goes after thick and bright."""
    def over(d, pr):
        for n in ('up', 'lo') if side else ('wide',):
            hot = (kind == 'mid' and side) or (kind == 'edge' and not side); curve(d, [pr(p) for p in OUTL[n]], INK if hot else DIM, 9 if hot else 4)
        if kind == 'sec':
            for a, b in sec: curve(d, [pr(np.array([x, *a])), pr(np.array([x, *b]))], INK, 9)
    return over
def both(*f): return lambda d, pr: [g(d, pr) for g in f]
AF = lambda n: ImageFont.truetype(C.FONT, n)
def section_pic(name, x, S, was, now, a, b, near):
    """The section at the point's station: the drawing's line, the body before and after, and the point."""
    f = f'{name}.jpg'; im = C.Image.new('RGB', (C.W * 2, C.H * 2), (236, 240, 245)); d = ImageDraw.Draw(im); q = S.reshape(-1, 2); q = q[q[:, 0] <= 3]; q = np.vstack([q, a[1:], b[1:]]); w = C.fit(q * [-1, 1], .07, 26); k = 2 * C.W / w[2]; pr = lambda p: np.array([(-p[0] - w[0]) * k, (w[1] - p[1]) * k])
    x0, y0 = pr((0, 0)); d.line([x0, 0, x0, 2 * C.H], fill=(185, 195, 208), width=3)
    for G_, c, t in ((S, INK, 22), (was, WAS, 12), (now, NOW, 12)):
        for u, v in G_: curve(d, [pr(u), pr(v)], c, t)
    A, B_ = pr(a[1:]), pr(b[1:]); O = lambda p, R, **z: d.ellipse([p[0] - R, p[1] - R, p[0] + R, p[1] + R], **z); d.line([*A, *B_], fill=(60, 70, 90), width=8)
    O(A, 30, fill=C.YEL, outline=C.DARK, width=6); O(B_, 30, fill=C.GRN, outline=C.DARK, width=6); im = im.resize((C.W, C.H), C.Image.LANCZOS); d = ImageDraw.Draw(im)
    rows = [(INK, 'خط الرسمة'), (WAS, 'الجسم قبل السحب'), (NOW, 'الجسم بعد السحب'), (C.YEL, 'النقطة قبل'), (C.GRN, 'النقطة بعد')]; h = 50 * len(rows) + 16; g = np.vstack([S.reshape(-1, 2), was.reshape(-1, 2)]); P = np.array([pr(p) / 2 for p in np.vstack([g, a[1:], b[1:]])])
    bx, by = min(((X, Y) for X in (14, (C.W - 330) // 2, C.W - 344) for Y in (14, C.H - h - 14, (C.H - h) // 2)), key=lambda p: ((P[:, 0] > p[0] - 12) & (P[:, 0] < p[0] + 342) & (P[:, 1] > p[1] - 12) & (P[:, 1] < p[1] + h + 12)).sum())
    d.rounded_rectangle([bx, by, bx + 330, by + h], 12, fill='white', outline=(150, 160, 175), width=2)
    for n, (c, t) in enumerate(rows): Y = by + 34 + 50 * n; (d.line([bx + 268, Y, bx + 314, Y], fill=c, width=11) if n < 3 else d.ellipse([bx + 279, Y - 12, bx + 303, Y + 12], fill=c, outline=C.DARK, width=3)); d.text((bx + 252, Y), t, font=AF(31), fill=(24, 30, 42), anchor='rm', direction='rtl')
    im.save(f'{C.OUT}/{f}', quality=84, optimize=True); return dict(f=f)
puts = [e for e in C.EV[STEP] if e[0] == 'put']; total = sum(i >= 0 for e in puts for i in e[4]); LAST = puts[-1][2]; OUTL = outlines(); al = lambda L: [i if i >= 0 else ~i for i in L]
def group(g):
    """The pictures and facts of one group's pages."""
    e = puts[g - 1]; C.JOBS, C.DRAWS, C.COUNT = [], [], [1000 * g]; C.TMP = f'{C.OUT}/raw{g}'; os.makedirs(C.TMP, exist_ok=True); new = 6000 + 200 * g; k0, k1 = e[1], e[2]; v0, v1 = C.cage(k0)['v'], C.cage(k1)['v']; typed = [i for i in e[4] if i >= 0]; twin = {}
    at = sum(i >= 0 for q in puts[:g - 1] for i in q[4]); dn = [i for q in puts[:g - 1] for i in al(q[4])]; ring = {i for q in C.cage(k0)['cr'] for i in q}; PG = []
    for i in (~j for j in e[4] if j < 0): twin[min(typed, key=lambda t: np.abs(v0[t] * [1, -1, 1] - v0[i]).sum())] = i
    st = {}
    for i in sorted(typed, key=lambda i: v1[i][0]): st[i] = next((s for s in st.values() if abs(s - v1[i][0]) < 2.5), v1[i][0])
    ids = sorted(typed, key=lambda i: (st[i], -v1[i][2])); say = f'المجموعة {g} من {len(puts)}'; line = follow('', OUTL, (), 0, True), follow('', OUTL, (), 0, False)
    PG.append(('group', say, len(ids), [C.pic('', '', k0, view, C.fit(C.flat(v0[ids], view), .22), moved=dn, crease=True, small=True, over=both(o, numbers(v0, ids)), force=True) for view, o in zip((C.FRONT, C.TOP), line)]))
    end = cuts([(LAST, 150, i) for i in ids]); land = {i: q[0] for i, q in zip(ids, end)}; v = v0.copy(); seq = []; state(k0, v, new)
    for i in ids:
        a, b = v[i].copy(), v1[i]; v[i] = b
        if i in twin: v[twin[i]] = v1[twin[i]]
        state(k0, v, new + 1); seq.append((i, a, b, new)); new += 1
    assert np.abs(v - v1).max() < 1e-3
    X = {i: float(np.clip(land[i][0], .4, 301)) for i in ids}; W0 = cuts([(k, X[i], i) for i, _, _, k in seq]); W1 = cuts([(k + 1, X[i], i) for i, _, _, k in seq]); WE = cuts([(LAST, X[i], i) for i in ids])
    for n, (i, a, b, k) in enumerate(seq, 1):
        D = b - a; path = [(q, D[q]) for q in (2, 0, 1) if abs(D[q]) >= .05]; path = [(q, mm, j) for j, (q, mm) in enumerate(path, 1)]; low = a[2] < v0[:, 2].mean() - 1 and C.cage(k)['n'][i][2] < -.05; top = C.UNDER if low else C.TOP; x = X[i]; S = section(x)
        kind = 'edge' if i in ring else 'mid' if abs(b[1]) < 1e-6 else 'sec'; near = land[i][1:]; _, on = gap(S, near); near_side = S[(S[:, :, 0] <= .01).all(1) & ((S[:, :, 1].mean(1) < land_z(S)) if low else (S[:, :, 1].mean(1) >= land_z(S)))]
        win = window(k, C.FRONT, i, a, b); wide = (win[0] - win[2] * .3, win[1] + win[3] * .3, win[2] * 1.6, win[3] * 1.6)
        pics = [C.pic('', '', k, view, window(k, view, i, a, b), moved=dn, crease=True, small=True, dot=a, over=both(follow(kind, OUTL, S if q == 1 else near_side, x, q == 1), arrows(a, [r for r in path if r[0] != q], b)), force=True) for view, q in ((C.FRONT, 1), (top, 2))]
        pics.append(section_pic(f'g{g:02d}-{n:02d}', x, S, W0[n - 1][1], W1[n - 1][1], a, b, on)); dn = dn + [i] + ([twin[i]] if i in twin else [])
        pics.append(C.pic('', '', k + 1, C.FRONT, wide, moving=[i], moved=dn, crease=True, small=True, dot=b, over=follow(kind, OUTL, S, x, True), force=True))
        PG.append(('point', say, n, len(ids), at + n, i, path, b, [dict(f=p['f']) for p in pics], low, i in twin, [q for q in (2, 0, 1) if abs(D[q]) < .05], kind, x, [gap(q[n - 1][1], on)[0] for q in (W0, W1, WE)], a))
    PG.append(('end', say, [C.pic('', '', k1, view, C.whole([k1], view), moved=al([i for q in puts[:g] for i in q[4]]), crease=True, over=o) for view, o in zip((C.FRONT, C.TOP), line)], g)); C.render(); return PG
def land_z(S): q = S.reshape(-1, 2); return q[q[:, 0].argmin()][1]
os.environ['OMP_NUM_THREADS'] = '1'
with Pool(4) as pool: ALL = dict(zip(GROUPS, pool.map(group, GROUPS, 1)))
P = None
M, PW, CM, LEAD = B.M, B.PW, B.CM, B.LEAD
def bar(y, rows, c=B.DARK, pad=.12):
    """[(text, size, colour, bold)] in a dark bar; returns where it ends."""
    rows = [(t, next((q for q in range(z, 10, -1) if B.width(t, q, b) < PW - 1), 11), k, b) for t, z, k, b in rows]; h = sum(CM(z) * LEAD for _, z, _, _ in rows) + 2 * pad; P.bar(M, y, PW, h, c); u = y + pad
    for t, z, k, b in rows: u += P.text(M + .4, u, PW - .8, t, z, k, b, n=1)
    return y + h
def two(y, a, b, pics):
    for rows, q in zip((a, b), pics): y = bar(y, rows); y += P.pic(f'{C.OUT}/{q["f"]}', M, y, PW) + .12
    return y
def text(head, L):
    P.page(head); y = M + P.text(M + .4, M, PW - .8, head, 24, B.NAVY, 1) + .4
    for t in L: y += P.text(M + .4, y, PW - .8, t, 17) + .35
def fits(t, z, k): return next((q for q in range(z, 10, -1) if B.lines(t, q, PW - .9) <= k), 11)
def para(y, title, t, c=B.DARK, k=2):
    """A picture's bar: its title, then its sentence on up to [k] lines."""
    z = fits(t, 15, k); n = B.lines(t, z, PW - .9); h = CM(18) * LEAD + n * CM(z) * LEAD + .22; P.bar(M, y, PW, h, c); P.text(M + .4, y + .08, PW - .8, title, 18, '#ffffff', 1, n=1); P.text(M + .4, y + .1 + CM(18) * LEAD, PW - .8, t, z, B.YEL, n=n); return y + h
def shot(y, q): return y + P.pic(f'{C.OUT}/{q["f"]}', M, y, PW) + .12
def intro(i, n, gs):
    P.page('البداية'); cnt = sum(j >= 0 for g in gs for j in puts[g - 1][4]); y = bar(M, [('خطوة 6 نقطة نقطة', 32, '#ffffff', 1), ('البدن: كل نقطة نمسكها، ونسحبها على الأسهم لخط الرسمة', 18, B.YEL, 1), (f'الجزء {i} من {n} · المجموعات من {gs[0]} إلى {gs[-1]} · {cnt} نقطة من {total}', 16, '#ffffff', 0)], B.NAVY, .4); P.pic(f'{ARG[3]}/step-006.jpg', 1.5, y + .3, 18)
    text('إزاي تعملها بإيدك', ['1. افتح Clay على الجسم، وخليك على Points.', '2. دوس على النقطة. لونها بيبقى أصفر، وبتطلع عليها تلات أسهم.', '3. اسحب السهم: الأحمر X (قدام وورا)، والأخضر Y (جوه وبره)، والأزرق Z (فوق وتحت). السهم بيمشي 0.1 مم في كل خطوة.', '4. أو اكتب المكان على طول: دوس على X أو Y أو Z في اللوحة واكتب الرقم.', '5. Both sides شغالة على Y، فالنقطة اللي زيها على الناحية التانية بتتحرك معاها لوحدها.', '6. لو عاوز نقطتين مع بعض، دوس على الاتنين وبعدين اسحب، وDeselect بيسيبهم.', 'بإيدك هتجرب وتقرب لحد ما الجسم ييجي على خط الرسمة. هنا المسافة محسوبة من مساقط الـ PDF وقطاعاته قبل السحب، عشان كده كل سهم بيتسحب مرة واحدة.'])
    text('إزاي تقرا الصفحات', ['كل نقطة ليها صفحتين: الأولى نمسكها ونسحبها، والتانية الجسم قبل وبعد على خط الرسمة.', 'الخط الأحمر التقيل هو خط الرسمة اللي النقطة رايحة عشانه، ومكتوب اسمه وصفحته في PDF الرسومات. باقي خطوط الرسمة لونها غامق ورفيع.', 'النقطة نفسها بتقف بره الخط شوية. الجسم الناعم اللي تحتها هو اللي بييجي على الخط، وده اللي بيبان في صورة القطاع. والفرق الصغير اللي بيفضل بعد الخطوة بتقفله الخطوتين 7 و8.', 'النقطة الصفرا في مكانها دلوقتي، والدايرة الخضرا هي المكان اللي هتوصله. رقم الترتيب ومسافة السهم مكتوبين جنبه.', 'الشبكة في كل صورة هي حالتها في اللحظة دي: النقط اللي خلصت خضرا، والبيضا لسه.', 'المسافات متقربة لأقرب 0.1 مم، والمكان المظبوط مكتوب تحت. والسهم اللي مسافته 0.0 مش مرسوم.', 'في الفيديو، كل مجموعة نقط راحت مكانها بأمر واحد مسجل. الصفحات دي نفس الحركات بالظبط، مفكوكة نقطة نقطة، ومرسومة من أرقام البناء نفسها مش من شاشة البرنامج.'])
def pages(q):
    if q[0] == 'group':
        _, say, n, pics = q; P.page(f'{say}: ترقيم النقط'); two(bar(M, [(f'{say}: {n} نقطة', 22, '#ffffff', 1), ('الأرقام هي ترتيب الصفحات اللي جاية', 15, B.YEL, 0)], B.NAVY) + .1, [('من الجنب، على رسمة Front', 18, '#ffffff', 1)], [('من فوق، على رسمة Plan', 18, '#ffffff', 1), ('النقط اللي تحت الجسم بتبان في صفحتها من تحت.', 14, B.YEL, 0)], pics); return
    if q[0] == 'end': _, say, pics, g = q; P.page(f'{say}: بعد ما خلصت'); two(bar(M, [(f'{say}: البدن كله بعد ما خلصت', 22, '#ffffff', 1)], B.NAVY) + .1, [('على رسمة Front', 18, '#ffffff', 1), ('الأخضر هو كل النقط اللي وصلت مكانها لحد هنا.', 14, B.YEL, 0)], [('على رسمة Plan', 18, '#ffffff', 1)], pics); return
    _, say, n, of, at, i, path, b, pics, low, tw, zero, kind, x, (g0, g1, ge), a = q; P.page(f'{say} · نقطة {n}'); D = dict((k, mm) for k, mm, _ in path)
    go = lambda k: f'{WORD[(k, 1 if D[k] > 0 else -1)][0]} بالسهم {COL[k]} {AX[k][0]} مسافة {abs(D[k]):.1f} مم {WORD[(k, 1 if D[k] > 0 else -1)][1]}'; no = lambda k: f'السهم {COL[k]} {AX[k][0]} مسافته 0.0، فمش محتاجينه'
    s1 = 'نمسك النقطة الصفرا، ' + '، وبعدين '.join(go(k) for k in (2, 0) if k in D) + '.' if (2 in D or 0 in D) else 'نمسك النقطة الصفرا. من الجنب مكانها مظبوط.'; s1 += ''.join(f' {no(k)}.' for k in (2, 0) if k in zero and (2 in D or 0 in D))
    s2 = (go(1) + '، فتوصل للدايرة الخضرا.') if 1 in D else no(1) + '، فالنقطة وصلت.'
    L = {'edge': 'حد البدن في رسمة Plan', 'mid': 'خط النص في القطاع الطولي، صفحة 06', 'sec': where(x)}[kind]; head = (f'{say} · النقطة {n} من {of}', 22, '#ffffff', 1); sub = f'النقطة {at} من {total} · رقمها في الشبكة {i}'
    y = bar(M, [head, (f'الخط المطلوب: {L}', 14, B.YEL, 1)], B.NAVY) + .1; y = shot(para(y, 'من الجنب', s1), pics[0]); y = shot(para(y, 'من تحت' if low else 'من فوق', s2), pics[1])
    bar(y, [(f'مكانها بعد السحب:  X › {b[0]:.2f}  ·  Y › {b[1]:.2f}  ·  Z › {b[2]:.2f} mm', 15, '#ffffff', 1)] + ([('والنقطة اللي زيها على الناحية التانية اتحركت معاها.', 12, B.YEL, 0)] if tw else []), B.NAVY)
    P.page(f'{say} · نقطة {n}: قبل وبعد'); y = bar(M, [head, (sub, 13, B.YEL, 0)], B.NAVY) + .1; f = lambda t: f'{t:.1f}'
    r = f'المسافة بين الجسم وخط الرسمة هنا كانت {f(g0)} مم' + (f' وبقت {f(g1)} مم.' if f(g1) != f(g0) else ' ولسه زي ما هي.') + (' بعدت لحظة، والنقط اللي جنبها هي اللي هترجعها.' if g1 > g0 + .1 else '') + (f' ولما الخطوة كلها تخلص بتبقى {f(ge)} مم.' if f(ge) != f(g1) else '')
    y = shot(para(y, 'القطاع قبل وبعد', f'{where(x)}. {r}', k=3), pics[2]); shot(para(y, 'الجسم بعد السحب', 'نفس المكان من الجنب من مسافة أبعد: النقطة وصلت، والجسم الناعم اتشد معاها.'), pics[3])
BK = []; use = [[g for g in p if g in ALL] for p in PARTS]; use = [p for p in use if p]
for i, gs in enumerate(use, 1):
    P = B.Part(); intro(i, len(use), gs); BK.append(P)
    for g in gs:
        for q in ALL[g]: pages(q)
B.write(BK, ARG[5]); pt = [q for g in ALL for q in ALL[g] if q[0] == 'point']
json.dump([dict(n=q[4], id=q[5], start=list(map(float, q[15])), end=list(map(float, q[7])), pull={AX[k][0]: float(m) for k, m, _ in q[6]}, line=q[12], x=q[13], gap=list(map(float, q[14]))) for q in pt], open(C.OUT + '/hand.json', 'w'))
g = np.array([q[14] for q in pt]); print(len(pt), 'points; closer', int((g[:, 1] < g[:, 0] - .05).sum()), 'same', int((abs(g[:, 1] - g[:, 0]) <= .05).sum()), 'farther', int((g[:, 1] > g[:, 0] + .05).sum()), '; gap mean %.2f -> %.2f, at the end %.2f (worst %.2f)' % (*g.mean(0), g[:, 2].max()))
