"""The new film's replay, in the map book's order: the whole ship with a box on the part, the part from near, its points going to their places, back to the whole.
python3 map_film.py <points binary> <folder of its replay> <work folder> <step>   writes map-film.txt (emulator plan clay-map) and map-film.json (the captions by 'mark')."""
import sys, os, json
BIN, ST, WORK, N = sys.argv[1:4] + [int(sys.argv[4])]; HERE = os.path.dirname(os.path.abspath(__file__)); sys.argv = ['close_ups.py', BIN, ST, WORK]
import close_ups as C, fusha as T, numpy as np
film = open(HERE + '/film.txt').read().split('\n'); S = {s['n']: s for s in json.load(open(HERE + '/steps.json'))}; at = next(i for i, l in enumerate(film) if l.startswith(f'say {N}/')); TITLE = T.step(N, S[N]['ar']); f = lambda v: ' '.join(f'{x:.2f}' for x in v)
out = ['byhand 0'] + [l for l in film[:at] if l and l.split(' ')[0] not in ('say', 'note', 'byhand', 'fly', 'wait')]; cap = {}; unit = C.unit
def mark(k, big, small=''): out.append(f'mark {k}'); cap[k] = [T.clean(big), T.clean(small)]; assert not __import__('re').search(T.STREET, big + ' ' + small), (big, small)
def fly(c, d, w, ms):
    """Look at c from direction d with w mm across the screen, the work in the free space under the caption."""
    d = unit(np.array(d, float)); D = w / .3727; u = np.array([0, 0, 1.]) - d[2] * d; u = unit(u); o = u * .0587 * D; c = np.array(c, float) + o; out.append(f'fly {f(c + d * D)} {f(c)} 45 {ms}')
UP, DOWN = (-.5, -.72, .5), (-.42, -.72, -.5); HULL = (150, -15, 8)
puts = [e for e in C.EV[N] if e[0] == 'put']; end = C.cage(puts[-1][2])['v']; first = C.cage(puts[0][1])
xs = [(C.cage(e[2])['v'][[i for i in e[4] if i >= 0], 0]) for e in puts]; cut = [min(end[:, 0].min(), xs[0].min())] + [(a.max() + b.min()) / 2 for a, b in zip(xs, xs[1:])] + [max(end[:, 0].max(), xs[-1].max())]
def slab(i, v): q = v[(v[:, 0] >= cut[i] - 1e-6) & (v[:, 0] <= cut[i + 1] + 1e-6)]; return [cut[i], q[:, 1].min(), q[:, 2].min(), cut[i + 1], q[:, 1].max(), q[:, 2].max()]
out += ['clay points', 'clay none', 'ui-panel 0', 'ui-views 0', 'hide']; fly(HULL, UP, 345, 700); out += ['wait 900', f'say {N}/{len(S)}|{T.clean(TITLE[0])}|{S[N]["en"]}']
mark('whole', f'الشكل العام قبل الخطوة', TITLE[1]); v = first['v']; out += [f'zone {f(v.min(0))} {f(v.max(0))} منطقة العمل: البدن', 'wait 2600', 'zone off']
b = next(e for e in C.EV[N] if e[0] == 'divide'); n0, n1 = (len(C.cage(k)['v']) for k in b[1:3])
mark('divide', f'Divide all: من {n0:,} إلى {n1:,} نقطة', 'ينقسم كل مربع إلى 4، ويبقى الشكل كما هو.'); out += ['wait 900', 'ui-panel 1', 'wait 300', 'byhand 1 1', 'clay divide', 'byhand 0', 'hide', 'ui-panel 0', 'wait 1500']
OVER = (np.loadtxt(ST + '/canopy.tri').reshape(-1, 3)[:, 0].min(), np.loadtxt(ST + '/fin.tri').reshape(-1, 3)[:, 0].max()); COVERED = 'يقع البدن على خط الرسم حيث لا تغطيه المقصورة أو الذيل أو المحركات.'  # above the hull there the Front's line is the canopy's or the tail's
def square(i, v, go):
    """The part on its two drawings, seen square on: its edge on the Plan's line, its top and bottom on the Front's."""
    x0, x1 = v[go, 0].min(), v[go, 0].max(); q = v[(v[:, 0] >= x0 - 1) & (v[:, 0] <= x1 + 1)]; mx = (x0 + x1) / 2; out.append('clay points ' + ' '.join(map(str, go)))
    w = max((x1 - x0) * 1.6, 30); y = q[:, 1].min(); fly((mx, y + w * .3, q[q[:, 1].argmin(), 2]), (0, -.004, 1), w, 900); out.append('flat top'); mark(f'p{i + 1}a', f'الجزء {i + 1} من {len(puts)} · على الرسم Plan', 'حافة البدن على خط الرسم الأحمر.'); out.append('wait 1700')
    lo, hi = q[:, 2].min(), q[:, 2].max(); w = max((x1 - x0) * 1.6, (hi - lo) * 1.2 / 1.35, 30); fly((mx, 0, (lo + hi) / 2), (0, -1, .004), w, 900); out.append('flat front'); mark(f'p{i + 1}f', f'الجزء {i + 1} من {len(puts)} · على الرسم Front', 'السطح العلوي والسفلي على خطي الرسم.' if x1 < OVER[0] or x0 > OVER[1] else COVERED); out.append('wait 1700')
tot = 0
for i, e in enumerate(puts):
    a, z = C.cage(e[1]), C.cage(e[2]); ids = np.array([q for q in e[4] if q >= 0]); big = np.abs(z['v'][ids] - a['v'][ids]).max(1) >= .005; go = ids; tot += big.sum(); big = set(ids[big].tolist()); top = a['n'][go][:, 2] >= -.12; sl = slab(i, a['v'])
    mark(f'p{i + 1}', f'الجزء {i + 1} من {len(puts)}', f'المربع هو موضع العمل. تتحرك {T.points(len(big))} {"بأمرين مسجلين" if top.any() and (~top).any() else "بأمر مسجل واحد"}.'); out += [f'zone {f(sl)} الجزء {i + 1}', 'wait 2000']
    for part, d, word in ((go[top], UP, 'من الأعلى'), (go[~top], DOWN, 'من الأسفل')):
        if not len(part): continue
        side = 'u' if d is UP else 'd'; A, Z = a['v'][part], z['v'][part]; far = np.linalg.norm(Z - A, axis=1); n = unit(a['n'][part].mean(0) * [1, 1, .9] + np.array([0, -.35, 0])); d = unit(n * .75 + unit(np.array(d)) * .45); r = unit(np.cross([0, 0, 1.], d)); u = np.cross(d, r); q = np.vstack([A, Z]); s = np.c_[q @ r, q @ u, q @ d]; lo, hi = s.min(0), s.max(0); m = (lo + hi) / 2; c = r * m[0] + u * m[1] + d * m[2]; w = max((hi[0] - lo[0]) * 1.25, (hi[1] - lo[1]) * 1.25 / 1.35, 24)
        k = len(big & set(part.tolist())); mark(f'p{i + 1}{side}', f'الجزء {i + 1} من {len(puts)} · {word}', f'{T.points(k)} إلى موضعها على الرسم، وأبعد مسافة {far.max():.1f} مم. الأحمر: موضعها السابق.' if far.max() >= .05 else f'{T.points(k)} إلى موضعها، بحركة أقل من 0.1 مم.')
        out.append('clay points ' + ' '.join(map(str, part))); fly(c, d, w, 1000); out += ['zone off', 'wait 700', 'clay glide 1800 ' + ' '.join(f'{k} {x:.4f} {y:.4f} {h:.4f}' for k, (x, y, h) in zip(part, Z)), 'wait 1100']
    square(i, z['v'], go)
    out.append('clay none'); fly(HULL, UP, 345, 900); out.append('wait 200')
mark('end', 'الشكل بعد الخطوة', f'وصلت {T.points(tot)} إلى موضعها، ويتحرك الجانب الآخر معها.'); out += ['wait 1500']; fly((150, 0, 8), (0, -.004, 1), 345, 1200); out.append('flat top'); mark('plan', 'من الأعلى، على الرسم Plan', 'حافة البدن على خط الرسم الأحمر.'); out += ['wait 1800']; fly((150, 0, 8), (0, -1, .02), 345, 1200); out.append('flat front'); mark('front', 'من الجانب، على الرسم Front', COVERED); out += ['wait 2000']; fly(HULL, UP, 345, 1200); out += ['wait 900', 'mark stop', 'byhand 0', 'clay apply']
open(HERE + '/map-film.txt', 'w').write('\n'.join(out) + '\n'); json.dump(dict(step=f'الخطوة {N} من {len(S)} · {T.clean(TITLE[0])}', cap=cap), open(HERE + '/map-film.json', 'w'), ensure_ascii=False, indent=0); print(len(out), 'lines', len(cap), 'captions', tot, 'points')
