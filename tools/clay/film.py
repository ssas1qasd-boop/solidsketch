"""The build as a film: recipe.txt with every step numbered and explained, the finger on the panel's own buttons, the view on the work.
Writes film.txt (the replay, emulator plan clay-film) and steps.json (the same steps for steps_pdf.py). python3 film.py"""
import os, re, json, numpy as np
HERE = os.path.dirname(os.path.abspath(__file__))
L = open(HERE + '/recipe.txt').read().split('\n')[:-1]
V = lambda v: f'\u200e{v}\u200e'  # a value keeps its order inside Arabic
EN = {'hull': 'Hull', 'canopy': 'Canopy', 'nacelle': 'Upper engine', 'duct': 'Intake hollow', 'bed': 'Room for the lining', 'lining': 'Intake lining', 'fin': 'Tail fin'}
for k, a in (('0', 'Front engine, near side'), ('1', 'Rear engine, near side'), ('2', 'Tail engine'), ('0m', 'Front engine, far side'), ('1m', 'Rear engine, far side')):
    EN['pod_' + k] = a; EN['well_' + k] = a + ': its floor'
    for n in range(6): EN[f'ring{n}_{k}'] = f'{a}: ring {n + 1}'
MAT = 'Chrome, Brushed steel, Gold, Matte black, Red plastic, White plastic, Glow, Graphite, Blue glass, Bright white'.split(', ')  # MatRules.NAMES

def tell(a):
    """What one line of the replay does, with the app's own names: (group for the PDF, words)."""
    c = a[0]; k = a[1:] if c == 'clay' else a; n = len(k) - 1
    pts = lambda n: f'{n} نقطة' if n > 10 or n == 1 else f'{n} نقط'
    if c == 'pdf': return None
    if c == 'views':
        if k[1] == 'add': return f'Views › Add drawing › {k[2].capitalize()}'
        if k[1] == 'set': return f'Views › Width {V(k[3])}، ‏Across {V(k[4])}، ‏Up {V(k[5])}'
        return 'Views › ' + k[1].capitalize()
    if c == 'box': return f'Rectangle {V(k[1] + " x " + k[2])} على Top، وبعده Extrude {V(k[3])} مم'
    if c == 'clay':
        o = k[0]; ax = k[1].upper() if n else ''
        if o == 'start': return f'Clay › Ball › {V(k[3])}' if k[2] == 'ball' else f'Clay › Cylinder › {V(k[3] + " x " + k[4])}'
        if o == 'both': return 'Both sides Y: قفل' if k[1] == 'off' else 'Both sides Y: الناحيتين مع بعض'
        if o in ('points', 'edges', 'faces'):
            if not n: return o.capitalize()
            return {'points': f'Points: اختيار {pts(n)}', 'edges': f'Edges: اختيار {n // 2} حافة', 'faces': f'Faces: اختيار {n} وش'}[o]
        if o == 'all': return 'All: كل النقط'
        if o == 'size': return f'Size {ax} › {V(k[2])} مم'
        if o == 'at': return f'{ax} › {V(k[2])} مم'
        if o == 'turn': return f'Turn {ax} › {V(k[2] + "°")}'
        if o == 'put': return f'Points › X Y Z: {pts(n // 4)}، كل واحدة لمكانها'
        if o in ('extrude', 'inset', 'outline'): return f'{o.capitalize()} › {V(k[1])} مم'
        if o == 'bevel': return f'Bevel › Height {V(k[1])}، ‏Outline {V(k[2])}، ‏OK'
        if o == 'crease': return 'Sharp: الحافة تبقى حادة'
        if o == 'smooth': return f'Smooth {k[1]}'
        return {'bridge': 'Bridge: فتحة من الوش للوش', 'divide': 'Divide all: النقط بتزيد 4 مرات', 'apply': 'Apply'}[o]
    if c == 'chip':
        b = ' '.join(k[1:]).rstrip('*')
        return {'Image': 'Image: صفحة الرسمة على المستوى', 'Page ›': 'Page ›: الصفحة اللي بعدها', 'Curve': 'Curve: منحنى من نقط', 'Project': 'Project: إسقاط الشكل على الجسم'}.get(b, b)
    if c == 'type': b, v = ' '.join(k[1:]).split('='); return f'{b} › {V(v)}' + ('' if '%' in b else ' مم')
    if c == 'taps': return f'Curve: {len(k) - 1} نقطة على خط الرسمة، وآخر لمسة على أول نقطة بتقفله'
    if c == 'tapbody': return f'لمستين على {"الكابينة" if k[1] == "canopy" else "البدن"}: الجسم كله اتحدد'
    if c == 'mirror2': return f'Mirror › Y: {EN[k[2]]}'
    if c == 'bool': return f'Subtract: Hull − {EN[k[3].rstrip("2")]}'
    if c == 'paint2': return f'Material › {MAT[int(k[1])]}'
    return None

WHY = [  # what a step is for, by its caption
    ('كرة بمقاس الجزء', 'نبدأ بكرة شبكتها 8 أجزاء، ونكتب الطول والعرض والارتفاع والمكان من الرسمة.'),
    ('أسطوانة بمقاس الجزء', 'نبدأ بأسطوانة، ونكتب مقاسها ومكانها من الرسمة.'),
    ('خط النص', 'الحواف اللي على خط نص البدن بتاخد Sharp، فالخط يفضل حاد بعد التنعيم.'),
    ('محطة ورا محطة', 'كل مجموعة نقط بتروح لمكانها على القطاع بتاعها، من المقدمة للديل.'),
    ('نقسم الشبكة', 'Divide all بيزود النقط والشكل زي ما هو، وبعدها كل نقطة بتتظبط أدق على الرسمة.'),
    ('كل قطاع على مكانه', 'كل حلقة نقط بتروح لمكانها على القطاع بتاعها في الرسمة.'),
    ('الحواف الحادة', 'الحواف اللي لازم تفضل حادة بتاخد Sharp، وبعدها Smooth بينعّم الباقي.'),
    ('بيفرّغ', 'Inset بيسيب حافة، وExtrude بالسالب بينزل لجوه درجة درجة، وكل درجة بتتظبط على الرسمة.'),
    ('أداة Bevel', 'قرص بيتشكل على جنب، وكل Bevel بيعمل حلقة لبره أو لجوه، وبعدين بيتلف ويروح لمكانه.'),
    ('قاع ', 'قرص بيتعمله Inset من الوشين، وBridge بيفتحه، وبعدين بيتلف ويروح لمكانه.'),
    ('حلقة ', 'قرص بيتعمله Inset من الوشين، وBridge بيفتحه، وبعدين بيتلف ويروح لمكانه.'),
    ('على مستوى', 'صفحة الرسمة بمقاسها الحقيقي على المستوى، وCurve بيمشي على الخط نقطة نقطة، وMake profile بيخليه شكل.'),
    ('Groove', 'الشكل بيتسقط على الجسم، وGroove بيعمل مجرى رفيع على خطه، على الناحيتين.'),
    ('Opening', 'الشكل بيتسقط على الجسم، وOpening بيحفر جواه بالعمق المكتوب، على الناحيتين.'),
    ('Mirror', 'الناحية التانية من المحرك العلوي وبطانته وتجويفه، بالانعكاس حوالين نص المركبة.'),
    ('Subtract', 'بنطرح من البدن مكان المدخلين، فالمدخل يبقى مجوف بجد.'),
]
steps = []  # {ar, en, lines}
def new(ar, en, lines=None, why=''): steps.append(dict(ar=ar, en=en, lines=lines or [], why=why or next((w for k, w in WHY if k in ar), '')))
first = next(i for i, l in enumerate(L) if l.startswith('say '))
head = L[:first]; views = [l for l in head if l.startswith('views')]
for i, (ar, en) in enumerate((('مسقط Plan', 'The Plan drawing on the Top plane'), ('مسقط Front', 'The Front drawing on the Front plane'), ('مسقط Side', 'The Side drawing on the Side plane'))):
    eye = [(150, -20, 1050), (150, -1050, 12), (-900, 0, 12)][i]
    new(f'استيراد {ar} على المستوى بتاعه', en, ([l for l in head if not l.startswith('views')] if i == 0 else []) + ['fly ' + ' '.join(map(str, eye)) + f' {150 if i < 2 else 0} 0 12 45 900'] + views[2 * i:2 * i + 2] + ['wait 1200'],
        'الرسمة بتتحط على المستوى بمقاسها الحقيقي 1:1، وبنشكّل المجسم عليها.')
pend = ''
for l in L[first:]:
    if l.startswith('say '):
        p = l[4:].split('|'); p = p[1:] if len(p) == 3 else p
        if p[0].startswith('المركبة خلصت'): break
        m = re.match(r'(\w+): (.*)', p[1]); en = f'{EN[m[1]]}: {m[2]}' if m and m[1] in EN else p[1]
        ar = p[0] + (': قرص مفتوح من النص' if re.match('(حلقة|قاع) ', p[0]) else '')
        new(ar, en)
    else: steps[-1]['lines'].append(l)
# the drawings come back before the next body, not at the end of the last seam; the drawing's page and the sketch go with it
i = next(i for i, s in enumerate(steps) if 'views show 0' in s['lines']); s = steps[i]
s['lines'] = [l for l in s['lines'] if not l.startswith('views')] + ['chip Image*', 'chip Remove image', 'ui-close']
steps[i + 1]['lines'][:0] = [f'views show {n}' for n in range(3)]
i = next(i for i, s in enumerate(steps) if 'views hide 0' in s['lines']); steps[i]['lines'] = [l for l in steps[i]['lines'] if l != 'view iso']
UP = 0.42  # the work sits above the middle of the screen, clear of the panel
def aim(e, c, ms=900):
    e, c = np.array(e, float), np.array(c, float); f = c - e; d = np.linalg.norm(f); f /= d; u = np.array([0, 0, 1.]) - f[2] * f; n = np.linalg.norm(u)
    u = u / n if n > .05 else np.array([0, 1., 0]) * np.sign(-f[2]); o = -u * UP * d / 5.6
    return 'fly ' + ' '.join(f'{q:.3f}' for q in (*(e + o), *(c + o))) + f' 45 {ms}'
SIDE = np.array([-60., -60.])  # a disc is shaped beside the ship's nose, then goes to its place
for s in steps:
    X = s['lines']
    if X and X[0].startswith('views show'): j = 3
    else: j = 0
    if any(l.startswith('clay') for l in X) and X[j].startswith('cam'):
        v = [float(q) for q in X[j].split()[1:7]]; place = aim(v[:3], v[3:6]); X[j] = place
        if 'clay turn' in ' '.join(X):
            t = next(i for i, l in enumerate(X) if l.startswith('clay turn'))
            for i in range(t):
                a = X[i].split()
                if a[:3] == ['clay', 'at', 'x']: X[i] = f'clay at x {float(a[3]) + SIDE[0]:g}'
                if a[:3] == ['clay', 'at', 'y']: X[i] = f'clay at y {float(a[3]) + SIDE[1]:g}'
                if a[:2] == ['clay', 'put']:
                    q = a[2:]
                    for b in range(0, len(q), 4): q[b + 1] = f'{float(q[b + 1]) + SIDE[0]:.4f}'.rstrip('0').rstrip('.'); q[b + 2] = f'{float(q[b + 2]) + SIDE[1]:.4f}'.rstrip('0').rstrip('.')
                    X[i] = 'clay put ' + ' '.join(q)
            w = max(float(l.split()[3]) for l in X if l.startswith('clay size x')); z = float(next(l for l in X if l.startswith('clay at z')).split()[3])
            c = np.array([*SIDE, z]); X[j] = aim(c + np.array([-.5, -.72, .62]) * w * 4.1, c); X.insert(t, place)
new('مقارنة بالمساقط: من فوق ومن قدام ومن الجنب', 'On its drawings: from the top, the front and the side',
    ['ui-close', 'drop', 'hide', 'ui-fold 0', 'fly 150 -0.5 1000 150 0 10 45 1200', 'wait 2600', 'fly 150 -1000 12 150 0 12 45 1200', 'wait 2600', 'fly -720 0 12 150 0 12 45 1400', 'wait 2600'],
    'المركبة على المساقط التلاتة: الخط الوردي هو الرسمة.')
new('حفظ الملف بصيغة .ss', 'Save model as .ss', ['note ⋮ › Save model as .ss…', 'save clay-ship.ss', 'wait 1800'], 'كل الأجسام والمساقط في ملف واحد، ويتفتح تاني من Open model.')
turn = [f'fly {150 - 900 * np.cos(a):.2f} {-900 * np.sin(a):.2f} 330 150 0 12 45 1150 1' for a in np.radians(np.arange(40, 401, 24))]
new('المركبة خلصت: من كل النواحي', 'The finished ship, from every side',
    [f'views hide {n}' for n in range(3)] + ['fly -390 -640 420 150 0 10 45 1200', 'wait 900'] + turn + ['wait 500'] +
    ['fly -70.429 -340.249 -58.375 150 26 5 105 1600', 'wait 2200', 'fly 60 -150 80 190 -48 26 55 1600', 'wait 2400', 'fly -420 -290 110 150 0 12 60 1400', 'wait 1800', 'fly 60 -420 -940 150 0 0 45 1800', 'wait 2400',
     'fly 150 960 12 150 0 12 45 1800', 'wait 1500', 'fly -390 -640 420 150 0 10 45 1800', 'wait 2500'], 'دورة كاملة حوالين المركبة، وبعدها المدخل المجوف والمحركات من تحت.')
N = len(steps); out = []; doc = []; seen = set()
for i, s in enumerate(steps):
    kind = re.sub(r'^(حلقة|قاع).*', r'\1', s['ar']); kind = 'Bevel' if 'Bevel' in kind else re.sub(r'^.*(على مستوى|Project).*$', r'\1', kind)
    slow = kind not in seen; seen.add(kind)
    out += [f'say {i + 1}/{N}|{s["ar"]}|{s["en"]}', f'byhand 1 {1 if slow else 1.6 if "Project" in kind or "مستوى" in kind else 2.6}']
    a0 = len(out) + 1; cm = []; last = None
    for l in s['lines']:
        w = tell(l.split(' '))
        if w: cm.append(w)
        if w and w != last: out.append('note ' + w); last = w
        out.append(l)
    doc.append(dict(n=i + 1, ar=s['ar'], en=s['en'], why=s['why'], cmds=cm, lines=[a0, len(out)]))
open(HERE + '/film.txt', 'w').write('\n'.join(out) + '\n')
json.dump(doc, open(HERE + '/steps.json', 'w'), ensure_ascii=False, indent=0)
b = [i for i, d in enumerate(doc) if not d['why']]; print(N, 'steps', len(out), 'lines; no reason given:', [doc[i]['ar'] for i in b])
