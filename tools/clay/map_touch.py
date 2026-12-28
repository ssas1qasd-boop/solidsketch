"""The film by hand, the whole build in the map book's order: before each step the whole ship with a box on the place to work on, then the work from near, all of it by touch.
Every point is picked by a finger, pulled by its X, Y and Z arrows and let go (the app's "touch shape", HandShaper.kt); buttons, numbers, faces and edges are touched too.
python3 map_touch.py <points binary> <folder of its replay> <work folder> [minutes a part]      cuts the build into parts of about so long: hand/<part>.txt (emulator plan clay-hand-<part>), hand/<part>.json (captions by 'mark'), hand/parts.json
python3 map_touch.py <points binary> <folder of its replay> <work folder> step <n>             one step alone: hand/s<n>.txt"""
import sys, os, json, re
BIN, ST, WORK = sys.argv[1:4]; ARG = sys.argv[4:]; HERE = os.path.dirname(os.path.abspath(__file__)); sys.argv = ['close_ups.py', BIN, ST, WORK]
import close_ups as C, fusha as T, numpy as np
SEC = dict(axis=.95, look=1.7, view=1.2)   # seconds: an arrow pulled, a point taken and let go once, a flight to the next place (measured on step 6)
film = open(HERE + '/film.txt').read().split('\n'); S = {s['n']: s for s in json.load(open(HERE + '/steps.json'))}; TITLE = {n: T.step(n, s['ar']) for n, s in S.items()}; f = lambda v: ' '.join(f'{x:.2f}' for x in v); unit = C.unit
UP, HULL = (-.5, -.72, .5), (150, -15, 8); R = lambda *a: np.array(a, float)
STEP, cur = {}, None                                        # step -> (its lines in the film)
for i, l in enumerate(film):
    if l.startswith('say '): cur = int(l[4:].split('/')[0]); STEP[cur] = []
    if cur and l: STEP[cur].append(l)
def fly(c, d, w, ms):
    """Look at c from direction d with w mm across the screen, the work in the free space under the caption."""
    d = unit(np.array(d, float)); D = w / .3727; u = unit(R(0, 0, 1) - d[2] * d); o = u * .0587 * D; c = np.array(c, float) + o; return f'fly {f(c + d * D)} {f(c)} 45 {ms}'
LASTSTEP = {4: 8, 9: 12, 43: 47, 48: 50, 51: 53, 54: 57, 58: 61, **{n: n for n in range(62, 102)}}
def body_end(n): a = max(k for k in LASTSTEP if k <= n); return C.cage(C.EV[LASTSTEP[a]][-1][2])['v'], a
FEAT = {}
for n, ls in STEP.items():
    for l in ls:
        if l.startswith('taps '): q = R(*[[float(x) for x in t.split(',')[:2]] for t in l.split()[1:]]); m = re.search(r'([yz]) = (\d+)', S[n]['ar']); FEAT[n] = (m[1], float(m[2]), q.min(0), q.max(0))
def area(n):
    """The place step n works on, as boxes: [x0 y0 z0 x1 y1 z1]."""
    if n in C.EV: v, a = body_end(n); return [*(v.min(0) - 2), *(v.max(0) + 2)]
    q = max((k for k in FEAT if k <= n), default=None)
    if 13 <= n <= 42 and q:
        ax, _, lo, hi = FEAT[q]; return [lo[0] - 3, -103, lo[1] - 3, hi[0] + 3, 103, hi[1] + 3] if ax == 'y' else [lo[0] - 3, lo[1] - 3, -30, hi[0] + 3, hi[1] + 3, 74]
    if n == 102: v = body_end(47)[0] * [1, -1, 1]; return [*(v.min(0) - 2), *(v.max(0) + 2)]
    if n == 103: v = body_end(57)[0]; return [*(v.min(0) - 2), *(v.max(0) + 2)]
    return None
WHERE = lambda n: 'منطقة العمل' + (': البدن' if n < 9 else ': الكابينة' if n < 13 else '')
EXACT = {7, 8}                                              # the hull on its lines, measured on the sample of step 7
class Part:
    def __init__(s): s.out, s.cap, s.t, s.n = [], {}, 0., 0
    def add(s, *l): s.out += l
    def mark(s, big, small=''):
        big, small = T.clean(big), T.clean(small); assert not re.search(T.STREET, big + ' ' + small), (big, small); s.n += 1; s.cap[f'm{s.n}'] = [s.step, big, small]; s.add(f'mark m{s.n}')
def moving(e): a, z = C.cage(e[1]), C.cage(e[2]); ids = [i for i in e[4] if i >= 0]; return a, z, ids, [i for i in ids if abs(z['v'][i] - a['v'][i]).max() >= .005]
def cost(a, z, go): d = abs(z['v'][go] - a['v'][go]) >= .005; return float(d.sum() * SEC['axis'] + (1 + d[:, 2] * d[:, :2].any(1) * .6).sum() * SEC['look'] + len(go) / 6 * SEC['view']) if len(go) else 0.
def pieces(n):
    """Step n as a list of (seconds, how it is filmed, the film's own lines for a replay that starts after it)."""
    P = []; title = TITLE[n]; sl = STEP[n][1:]; clay = n in C.EV; puts = [e for e in C.EV.get(n, []) if e[0] == 'put']; ALL = sum(len(moving(e)[3]) for e in puts); word = ('الحلقة', T.rings) if n in (10, 47, 57) else ('الجزء', T.parts); k = done = 0; buf = []; note = None; first = True
    def intro(p):
        p.step = f'الخطوة {n} من {len(S)} · {T.clean(title[0])}'; p.add(*(['clay points', 'clay none'] if clay and n not in LASTSTEP else []), 'ui-panel 0', 'ui-views 0', 'hide', 'zone off', fly(HULL, UP, 345, 900), 'wait 300', f'say {n}/{len(S)}|{T.clean(title[0])}|{S[n]["en"]}'); p.mark('الشكل العام قبل الخطوة', title[1]); b = area(n); p.add(*([f'zone {f(b)} {WHERE(n)}'] if b else []), 'wait 2400', 'zone off')
    P.append((6., intro, []))
    def chunk(lines, words):
        """A run of the film's own lines, touched on the panel, under one caption."""
        def go(p):
            p.step = f'الخطوة {n} من {len(S)} · {T.clean(title[0])}'; p.add('ui-panel 1', 'ui-views ' + ('0' if clay or n in (102, 103, 106) else '1')); by = False
            for w, l in lines:
                if w: p.mark(w[0], w[1])
                q = l.split(' ')
                if l.startswith('byhand'): continue
                if not by and q[0] not in ('fly', 'cam', 'wait'): p.add('touch off', 'byhand 1 1'); by = True
                if q[0] == 'clay' and q[1] in ('faces', 'edges') and len(q) > 2:
                    p.add('clay none', f'clay {q[1]}', 'ui-panel 0', *(['touch loops ' + ' '.join(q[2:]), 'ui-panel 1', 'touch off', 'chip Loop', 'ui-panel 0'] if q[1] == 'edges' and loops(n) else []), 'touch pick ' + ' '.join(q[2:]), 'ui-panel 1', 'touch off')
                elif l == 'clay both y' and n == 4: p.add(l)
                else: p.add(l)
            p.add('byhand 0', 'hide', 'wait 500')
        return go
    def flush():
        nonlocal buf
        if any(not re.match('fly|cam|wait', l) for _, l in buf): P.append((sum(6 if l.startswith('taps') else 15 if ' faces ' in l or ' edges ' in l else 2.5 for _, l in buf), chunk(buf, title), [l for _, l in buf if not re.match('byhand|fly|cam|wait', l)]))
        buf = []
    for l in sl:
        if l.startswith('note '): note = T.cmd(l[5:]); continue
        if not l.startswith('clay put'):
            if l.startswith('expect') or l.startswith('byhand'): buf.append((None, l)) if l.startswith('expect') else None; continue
            buf.append(((note, title[1]) if note else None, l)); note = None; continue
        note = None; flush(); e = puts[k]; k += 1; a, z, ids, go = moving(e); i, d0 = k, done; done += len(go)
        def shape(p, e=e, a=a, z=z, ids=ids, go=go, i=i, d0=d0):
            p.step = f'الخطوة {n} من {len(S)} · {T.clean(title[0])}'; q = np.vstack([a['v'][ids], z['v'][ids]]); lo, hi = q.min(0), q.max(0); m = a['v']; near = (lo + hi) / 2; wide = max(hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]); w = min(345, max(1.9 * np.ptp(m[:, 0]), 40)); head = f'{word[0]} {i} من {len(puts)}' if len(puts) > 1 else 'النقاط'; pad = max(.6, wide * .03); two = len(ids) < len(e[4]) or any(j < 0 for j in e[4])
            if two and a['v'][ids][:, 1].max() < 1: hi = R(hi[0], max(hi[1], -lo[1]), hi[2])
            p.add('clay points', 'clay none', 'ui-panel 0', 'ui-views 0', fly((m.min(0) + m.max(0)) / 2, UP, w, 900)); p.mark(head, f'المربع هو موضع العمل. تتحرك {T.points(len(go))} باللمس، نقطة بعد نقطة.'); p.add(f'zone {f([*(lo - pad), *(hi + pad)])} {head}', 'wait 1500', 'zone off', 'touch on')
            p.mark(f'{head} · باللمس', 'نلمس النقطة، ونسحب سهمها إلى الدائرة الوردية، ثم نلمسها لنتركها.')
            if go: p.add(f'touch shape {d0 + 1} {ALL} ' + ' '.join(f'{j} {x:.4f} {y:.4f} {h:.4f}' for j, (x, y, h) in zip(go, z['v'][go])), 'wait 400')
            if n in (6, 7, 8, 12):
                v = z['v']; x0, x1 = v[ids, 0].min(), v[ids, 0].max(); q = v[(v[:, 0] >= x0 - 1) & (v[:, 0] <= x1 + 1)]; mx = (x0 + x1) / 2; w = max((x1 - x0) * 1.6, 30); y = q[:, 1].min(); l2, h2 = q[:, 2].min(), q[:, 2].max()
                p.add('clay points ' + ' '.join(map(str, ids))); p.mark(f'{head} · على الرسم Plan', 'حافة البدن على خط الرسم الأحمر.' if n in EXACT else 'النقاط في مواضعها فوق الرسم.'); p.add(fly((mx, y + w * .3, q[q[:, 1].argmin(), 2]), (0, -.004, 1), w, 700), 'flat top', 'wait 1300'); p.mark(f'{head} · على الرسم Front', 'النقاط في مواضعها فوق الرسم.'); w = max((x1 - x0) * 1.6, (h2 - l2) * 1.2 / 1.35, 30); p.add(fly((mx, 0, (l2 + h2) / 2), (0, -1, .004), w, 700), 'flat front', 'wait 1300')
            else: p.mark(head, f'وصلت {T.points(len(go))} إلى موضعها.'); w = min(345, max(1.7 * np.ptp(z['v'][:, 0]), 1.7 * np.ptp(z['v'][:, 1]), 30)); p.add(fly((z['v'].min(0) + z['v'].max(0)) / 2, UP, w, 800), 'wait 900')
            p.add('clay none')
        P.append((cost(a, z, go) + (9 if n in (6, 7, 8, 12) else 6), shape, [l]))
    flush()
    if n in (8, 12, 47, 50, 53, 57, 61) or n in range(62, 102): P.append((3., lambda p: (p.add('ui-panel 0', 'ui-views 0', fly(HULL, UP, 345, 900)), p.mark('الشكل العام بعد الخطوة', title[1]), p.add('wait 1500')), []))
    return P
LOOP = {}
def loops(n): return n in LOOPS
LOOPS = {n for n, ls in STEP.items() for l in ls if l.startswith('clay edges') and len(l.split()) > 2}
def write(name, todo, setup):
    """One part: what was built before it at once and off the film, then its pieces."""
    p = Part(); p.step = ''; p.add('byhand 0', *(setup or ['clear-all']))
    for _, go, _ in todo: go(p)
    p.add('mark stop', 'byhand 0', 'zone off', 'ui-panel 1'); os.makedirs(HERE + '/hand', exist_ok=True); open(HERE + f'/hand/{name}.txt', 'w').write('\n'.join(p.out) + '\n'); json.dump(dict(cap=p.cap), open(HERE + f'/hand/{name}.json', 'w'), ensure_ascii=False, indent=0); return len(p.out)
FULL = {n: pieces(n) for n in S}; raw = lambda ps: [l for _, _, ls in ps for l in ls if not l.startswith(('expect',))]
if ARG and ARG[0] == 'step':
    n = int(ARG[1]); print(write(f's{n}', FULL[n], [l for k in range(1, n) for l in raw(FULL[k])]), 'lines', round(sum(t for t, _, _ in FULL[n]) / 60, 1), 'min')
else:
    most = float(ARG[0] if ARG else 120) * 60; seq = [(n, q) for n in S for q in FULL[n]]; parts, now, t = [], [], 0.
    for x in seq:
        if now and t + x[1][0] > most: parts.append(now); now, t = [], 0.
        now.append(x); t += x[1][0]
    parts.append(now); before = []; info = []
    for i, q in enumerate(parts, 1): L = write(str(i), [x for _, x in q], before); before = before + raw([x for _, x in q]); info.append(dict(part=i, steps=[q[0][0], q[-1][0]], minutes=round(sum(x[0] for _, x in q) / 60, 1), lines=L)); print(info[-1])
    json.dump(info, open(HERE + '/hand/parts.json', 'w')); print(round(sum(q['minutes'] for q in info) / 60, 1), 'hours')
