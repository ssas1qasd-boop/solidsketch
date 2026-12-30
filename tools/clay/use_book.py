"""The pictures of the program in use for the map book: map_book.py with USE=<folder of pictures>.
<folder>/<step>/shots.json  [[title, words, [[file, caption, box or null], ...]], ...]  the commands, 'points' marks where the points are moved
<folder>/<step>/how.json    [[file, caption, null], ...]   one point from the touch to the end
<folder>/<step>/p<k>.jpg, pts.json   the k-th point of the step (order of the touches) while its arrow is pulled"""
import os, json
PT = 2.54 / 72 * 1.32   # the height of a line of one point, cm
from PIL import Image
CROP = (0, 512, 1080, 2300)          # the part of the screen that is shown
class Use:
    def __init__(s, folder, book): s.d, s.b, s.told = folder, book, {}   # told: how many of the step's commands are in the book
    about = 'صور الشاشة في هذا الملف مأخوذة من SolidSketch أثناء العمل. الدائرة الحمراء هي موضع الإصبع، والمربع الأزرق حول الزر المطلوب. قبل النقاط صور كل أمر وقائمته، وبعد كل مربع صفحة فيها صورة لكل نقطة وسهمها يُسحب.'
    def at(s, n):
        f = f'{s.d}/film.json'; q = json.load(open(f)).get(str(n)) if os.path.exists(f) else None
        if not q: return ''
        t = int(q[1]); return f'في فيديو اللمس: الجزء {q[0]}، عند ' + (f'{t // 3600}:' if t >= 3600 else '') + f'{t // 60 % 60:02d}:{t % 60:02d}'
    def has(s, n): return os.path.exists(f'{s.d}/{n}/shots.json')
    def pic(s, f): return Image.open(f).size, open(f, 'rb').read()
    def put(s, p, f, x, y, w):
        (a, c), data = s.pic(f); h = w * c / a; s.b.DOC.jpeg(f, data, a, c); p.image(f, x, y, w, h); p.rect(x, y, w, h, line='#6b7280', lw=.03); return h
    def pairs(s, n, title, words, shots, k, of):
        """Two big pictures of the screen a page."""
        b = s.b; gap = .3; w = (b.PW - gap) / 2
        for i in range(0, len(shots), 2):
            m = -(-len(shots) // 2); p = b.new_page(None, title if not i else None); y0 = b.head(p, [(title, 18, '#ffffff', 1), (words + (f' الصفحة {i // 2 + 1} من {m}.' if m > 1 else ''), 13, b.YELT, 0)]) + .15
            for j, (f, t, box, *z) in enumerate(shots[i:i + 2]):
                x = b.W - b.M - w - j * (w + gap); num = str(i + j + 1); t = b.say(t)
                cz = next((z / 2 for z in range(29, 17, -1) if len(p.doc.wrap(t, z / 2, w - 1.2, 1)) * z / 2 * PT <= 1.62), 9); p.text(x + .1, y0 + .1, w - 1.2, t, cz, b.NAVY, 1); p.rect(x + w - .85, y0 + .05, .8, .8, b.NAVY); p.one(x + w - .45, y0 + .45, num, 15, '#ffffff', 1, 'center')
                y = y0 + 1.75; h = s.put(p, f, x, y, w); q = w / (CROP[2] - CROP[0])
                if box: m = 8; p.rect(x + (box[0] - m) * q, y + (box[1] - CROP[1] - m) * q, (box[2] - box[0] + 2 * m) * q, (box[3] - box[1] + 2 * m) * q, line=b.BOX, lw=.1)
                if z and z[0]:   # the button close up
                    g, zx, zy, zw, zh = z[0]; y += h + .2; s.put(p, g, x, y, w); q = w / zw; m = 6
                    if not box: continue
                    X0, Y0, X1, Y1 = max(box[0] - m, zx + 3), max(box[1] - m, zy + 3), min(box[2] + m, zx + zw - 3), min(box[3] + m, zy + zh - 3); p.rect(x + (X0 - zx) * q, y + (Y0 - zy) * q, (X1 - X0) * q, (Y1 - Y0) * q, line=b.BOX, lw=.12)
    def commands(s, n, rest):
        """The step's commands up to the points; rest: all that are left."""
        S = json.load(open(f'{s.d}/{n}/shots.json')); a = s.told.get(n, 0); b = len(S) if rest else next((i for i, x in enumerate(S) if x[0] == 'points'), len(S)); s.told[n] = b
        for t, words, shots in S[a:b]:
            if t != 'points': s.pairs(n, t, words, shots, 0, 0)
    def how(s, n):
        if os.path.exists(f'{s.d}/{n}/how.json'): s.pairs(n, f'الخطوة {n} · كيف تتحرك نقطة واحدة', 'اضغط على النقطة، ثم اسحب سهم كل محور بمسافته، ثم اتركها.', json.load(open(f'{s.d}/{n}/how.json')), 0, 0)
    def still(s, p, x, y, w):
        """A point that was in its place already: no arrow was pulled, so there is no picture."""
        h = w * 383 / 468; p.rect(x, y, w, h, '#eef2f7'); p.text(x + .3, y + h / 2 - .7, w - .6, 'النقطة في موضعها، والفرق أقل من 0.02 مم، فلا حاجة إلى سحبها.', 13, s.b.NAVY, 1); return h
    def cell(s, n, tag, ci, ids, num, d, gi):
        """The points of one square, each as its arrow is pulled in the program."""
        b = s.b; J = json.load(open(f'{s.d}/{n}/pts.json')); first = J['start'][gi]; J = J['ids']; gap = .22; w = (b.PW - 2 * gap) / 3
        for i in range(0, len(ids), 12):
            p = b.new_page(('use', *tag, ci) if not i else None, f'المربع {ci + 1} في البرنامج' if not i else None); y0 = b.head(p, [(f'الخطوة {n} · المربع {ci + 1} في البرنامج', 20, '#ffffff', 1), ('صورة لكل نقطة وسهمها يُسحب، وتحتها رقمها في الجدول ومسافاتها بالمليمتر. أما الرقم المكتوب على الشاشة فهو ترتيب اللمس.', 13, b.YELT, 0)]) + .12
            for j, v in enumerate(ids[i:i + 12]):
                v = int(v); k = J.index(v, first) + 1 if v in J[first:] else 0; assert k, (n, gi, v); x = b.W - b.M - w - j % 3 * (w + gap); y = y0 + j // 3 * (w * 425 / 520 + .98); h = s.put(p, f'{s.d}/{n}/p{k}.jpg', x, y, w) if os.path.exists(f'{s.d}/{n}/p{k}.jpg') else s.still(p, x, y, w)
                p.rect(x, y + h, w, .78, '#eef2f7'); t = str(num[v]); a = b.DOC.width(t, 14, 1) + .3; p.rect(x + w - a, y + h, a, .78, b.NAVY); p.one(x + w - a / 2, y + h + .39, t, 14, '#ffffff', 1, 'center')
                z_ = 11.5; m = [(c, b.D2(e), z) for c, e, z in zip('XYZ', d[j + i], ('#c81e28', '#1e8c3c', '#1e50d2')) if b.D2(e) != '0']; xx = x + .08
                while sum(b.DOC.width(f'{c} {e}', z_, 1) + .13 for c, e, _ in m) > w - a - .1: z_ -= .25
                for c, e, z in m: t = f'{c} {e}'; p.one(xx, y + h + .39, t, z_, z, 1); xx += b.DOC.width(t, z_, 1) + .13
