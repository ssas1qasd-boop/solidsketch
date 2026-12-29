"""A small PDF writer for long illustrated books: Arabic and Latin text (HarfBuzz + FriBidi), vector lines, shared pictures, links and bookmarks.
Everything is in centimetres from the page's top left corner. Text and whole drawings may be functions, called when the file is written (page numbers are known then)."""
import ctypes as ct, ctypes.util, zlib, re, unicodedata, hashlib
nick = lambda k: hashlib.md5(repr(k).encode()).hexdigest()[:12]   # pictures and drawings keep one name whichever process made them
hb = ct.CDLL('libharfbuzz.so.0'); fb = ct.CDLL('libfribidi.so.0'); P = ct.c_void_p; U = ct.c_uint
for f, r, a in (('hb_blob_create_from_file', P, [ct.c_char_p]), ('hb_face_create', P, [P, U]), ('hb_font_create', P, [P]), ('hb_face_get_upem', U, [P]), ('hb_buffer_create', P, []), ('hb_buffer_add_utf32', None, [P, P, ct.c_int, U, ct.c_int]),
                ('hb_buffer_set_direction', None, [P, ct.c_int]), ('hb_buffer_guess_segment_properties', None, [P]), ('hb_shape', None, [P, P, P, U]), ('hb_buffer_get_glyph_infos', P, [P, P]), ('hb_buffer_get_glyph_positions', P, [P, P]), ('hb_buffer_destroy', None, [P])):
    getattr(hb, f).restype = r; getattr(hb, f).argtypes = a
class Info(ct.Structure): _fields_ = [('gid', ct.c_uint32), ('mask', ct.c_uint32), ('cluster', ct.c_uint32), ('a', ct.c_uint32), ('b', ct.c_uint32)]
class Pos(ct.Structure): _fields_ = [('xa', ct.c_int32), ('ya', ct.c_int32), ('xo', ct.c_int32), ('yo', ct.c_int32), ('v', ct.c_uint32)]
CM = 72 / 2.54; LEAD = 1.32; pt = lambda z: z / CM   # a point size in cm
class Font:
    def __init__(s, path, name): s.path, s.name, s.used, s.memo = path, name, {}, {}; s.face = hb.hb_face_create(hb.hb_blob_create_from_file(path.encode()), 0); s.font = hb.hb_font_create(s.face); s.em = hb.hb_face_get_upem(s.face)
    def runs(s, t):
        """[(gid, advance, x offset, y offset)] in the order they are drawn, and the width, in ems."""
        t = re.sub(r'(?<![\w.\u200e])([-+])(?=\d)', '\u200e\\1', t)   # the sign of a number stays on its left inside Arabic
        if t in s.memo: return s.memo[t]
        n = len(t); A = (ct.c_uint32 * n)(*map(ord, t)); lev = (ct.c_int8 * n)(); d = ct.c_uint32(0x111)  # FRIBIDI_PAR_RTL
        if n: fb.fribidi_log2vis(A, n, ct.byref(d), None, None, None, lev)
        lv = list(lev); parts = []; i = 0
        while i < n:
            j = i
            while j < n and lv[j] == lv[i]: j += 1
            parts.append((i, j, lv[i])); i = j
        for q in range(max(lv, default=0), 0, -1):  # the bidi rule: turn round every stretch of level q or more
            i = 0
            while i < len(parts):
                j = i
                while j < len(parts) and parts[j][2] >= q: j += 1
                if j > i: parts[i:j] = parts[i:j][::-1]; i = j
                else: i += 1
        out = []; w = 0
        for i, j, q in parts:
            b = hb.hb_buffer_create(); hb.hb_buffer_add_utf32(b, A, n, i, j - i); hb.hb_buffer_guess_segment_properties(b); hb.hb_buffer_set_direction(b, 5 if q % 2 else 4); hb.hb_shape(s.font, b, None, 0); k = U(); I = ct.cast(hb.hb_buffer_get_glyph_infos(b, ct.byref(k)), ct.POINTER(Info)); O = ct.cast(hb.hb_buffer_get_glyph_positions(b, ct.byref(k)), ct.POINTER(Pos))
            cl = sorted({I[x].cluster for x in range(k.value)} | {j}); nx = dict(zip(cl, cl[1:]))
            seen = set()
            for x in range(k.value):
                g, c = I[x].gid, I[x].cluster; u = t[c:nx[c]] if c not in seen else ''; seen.add(c); out.append((g, O[x].xa / s.em, O[x].xo / s.em, O[x].yo / s.em)); w += O[x].xa / s.em
                if g not in s.used or not s.used[g][1]: s.used[g] = (O[x].xa / s.em, u)
            hb.hb_buffer_destroy(b)
        s.memo[t] = out, w; return s.memo[t]
def rgb(c): return ' '.join(f'{int(c[i:i + 2], 16) / 255:.3f}' for i in (1, 3, 5)) if isinstance(c, str) else ' '.join(f'{x / 255:.3f}' for x in c[:3])
class Page:
    def __init__(s, doc, key): s.doc, s.key, s.ops, s.links = doc, key, [], []
    def raw(s, t): s.ops.append(t)
    def late(s, f): s.ops.append(f)                     # f(page) draws when the file is written
    def rect(s, x, y, w, h, c=None, line=None, lw=.05, a=None): s.raw(('q ' + s.doc.alpha(a) if a else '') + (f'{rgb(c)} rg ' if c else '') + (f'{rgb(line)} RG {lw:.3f} w ' if line else '') + f'{x:.3f} {y:.3f} {w:.3f} {h:.3f} re ' + ('B' if c and line else 'f' if c else 'S') + (' Q' if a else ''))
    def line(s, pts, c, lw, dash=None): s.raw(f'{rgb(c)} RG {lw:.3f} w 1 j 1 J {"[%s] 0 d " % dash if dash else ""}' + ' '.join(f'{x:.3f} {y:.3f} {"l" if i else "m"}' for i, (x, y) in enumerate(pts)) + ' S' + (' [] 0 d' if dash else ''))
    def poly(s, pts, c): s.raw(f'{rgb(c)} rg ' + ' '.join(f'{x:.3f} {y:.3f} {"l" if i else "m"}' for i, (x, y) in enumerate(pts)) + ' f')
    def dot(s, x, y, r, c, line=(20, 30, 40), lw=.03):
        k = .5523 * r; s.raw(f'{rgb(c)} rg {rgb(line)} RG {lw:.3f} w {x + r:.3f} {y:.3f} m {x + r:.3f} {y + k:.3f} {x + k:.3f} {y + r:.3f} {x:.3f} {y + r:.3f} c {x - k:.3f} {y + r:.3f} {x - r:.3f} {y + k:.3f} {x - r:.3f} {y:.3f} c {x - r:.3f} {y - k:.3f} {x - k:.3f} {y - r:.3f} {x:.3f} {y - r:.3f} c {x + k:.3f} {y - r:.3f} {x + r:.3f} {y - k:.3f} {x + r:.3f} {y:.3f} c B')
    def one(s, x, y, t, z, c='#1a1d24', b=0, al='left'):
        """One line of text with its middle at height y; x is its left end, middle or right end."""
        f = s.doc.fonts[b]; g, w = f.runs(t); q = pt(z); x -= w * q * dict(left=0, center=.5, right=1)[al]; y += .365 * q; o = []; gap = 0
        if any(h[3] for h in g):
            u = x; o = [f'BT /F{b} {q:.4f} Tf {rgb(c)} rg']
            for i, a, xo, yo in g: o.append(f'1 0 0 -1 {u + xo * q:.3f} {y - yo * q:.3f} Tm <{i:04x}> Tj'); u += a * q
            s.raw(' '.join(o) + ' ET'); return w * q
        for i, a, xo, _ in g:
            real = f.used[i][0]; k = gap + xo
            if abs(k) > 1e-4: o.append(f'{-k * 1000:.0f}')
            o.append(f'<{i:04x}>'); gap = a - real - xo
        s.raw(f'BT /F{b} {q:.4f} Tf {rgb(c)} rg 1 0 0 -1 {x:.3f} {y:.3f} Tm [{" ".join(o)}] TJ ET'); return w * q
    def text(s, x, y, w, t, z, c='#1a1d24', b=0, al='right', most=99, least=9):
        """Wrapped text from height y down; smaller if it would take more than [most] lines. Returns its height."""
        while True:
            L = s.doc.wrap(t, z, w, b)
            if len(L) <= most or z <= least: break
            z -= .5
        for i, q in enumerate(L): s.one(x + w * dict(left=0, center=.5, right=1)[al], y + (i + .5) * pt(z) * LEAD, q, z, c, b, al)
        return len(L) * pt(z) * LEAD
    def dots(s, pts, r, c, line=(20, 30, 40), lw=.03):
        """Many round points at once: strokes of no length with round ends."""
        q = ' '.join(f'{x:.2f} {y:.2f} m {x:.2f} {y:.2f} l' for x, y in pts)
        if q: s.raw(f'1 J ' + (f'{rgb(line)} RG {2 * r + lw:.3f} w {q} S ' if lw else '') + f'{rgb(c)} RG {2 * r - lw:.3f} w {q} S')
    def form(s, key): s.raw(f'/X{nick(key)} Do')
    def image(s, key, x, y, w, h): s.raw(f'q {w:.4f} 0 0 {-h:.4f} {x:.4f} {y + h:.4f} cm /I{nick(key)} Do Q')
    def link(s, x, y, w, h, key): s.links.append((x, y, w, h, key))
class Doc:
    W, H = 21, 29.7
    def __init__(s, fonts): s.fonts = [Font(p, n) for p, n in fonts]; s.pages, s.images, s.where, s.marks, s.al, s.forms = [], {}, {}, [], {}, {}
    def page(s, key=None, mark=None, depth=0):
        p = Page(s, key); s.pages.append(p); n = len(s.pages)
        if key is not None: s.where.setdefault(key, n)
        if mark: s.marks.append((depth, mark, n))
        return p
    known = None; first = 0                             # page numbers of the whole book, when this is a piece of it; how many pages come before it
    def no(s, key): return (s.known or s.where).get(key, 0) if s.known is not None else s.where[key]
    def number(s, p): return s.first + s.pages.index(p) + 1
    def alpha(s, a): s.al[a] = f'{round(a * 100)}'; return f'/G{s.al[a]} gs '
    def width(s, t, z, b=0): return s.fonts[b].runs(t)[1] * pt(z)
    def wrap(s, t, z, w, b=0):
        out = []; cur = ''
        for q in t.split():
            n = (cur + ' ' + q).strip()
            if cur and s.width(n, z, b) > w: out.append(cur); cur = q
            else: cur = n
        return out + [cur] if cur else out or ['']
    def jpeg(s, key, data, w, h): s.images.setdefault(nick(key), (nick(key), data, w, h))
    def form(s, key, make):
        """Lines used on many pages, kept once: make(page-like) draws them."""
        if nick(key) not in s.forms: q = Page(s, None); make(q); s.forms[nick(key)] = nick(key), '\n'.join(q.ops)
        return key
    def settle(s, pages=None):
        """Run what waited for the end, and pack the pages."""
        for p in s.pages if pages is None else pages:
            i = 0
            while i < len(p.ops):
                if callable(p.ops[i]): f = p.ops[i]; tail = p.ops[i + 1:]; p.ops = p.ops[:i]; f(p); p.ops += tail
                else: i += 1
            if p.ops: c = f'{CM:.5f} 0 0 {-CM:.5f} 0 {s.H * CM:.3f} cm\n' + '\n'.join(p.ops); p.use = sorted(set(re.findall(r'/I(\w+) Do', c))), sorted(set(re.findall(r'/X(\w+) Do', c))); p.packed = zlib.compress(c.encode('latin-1'), 9); p.ops = []
    def pieces(s): return dict(pages=[(p.packed, p.use, p.links) for p in s.pages], images=s.images, forms=s.forms, marks=s.marks, where=s.where, al=s.al, used=[f.used for f in s.fonts])
    def take(s, d):
        """Add the pages of another process's book after these."""
        n = len(s.pages); s.images.update(d['images']); s.forms.update(d['forms']); s.al.update(d['al']); s.marks += [(a, t, k + n) for a, t, k in d['marks']]; s.where.update({k: v + n for k, v in d['where'].items()})
        for f, u in zip(s.fonts, d['used']):
            for g, v in u.items():
                if g not in f.used or not f.used[g][1]: f.used[g] = v
        for c, u, l in d['pages']: p = Page(s, None); p.packed, p.use, p.links = c, u, l; s.pages.append(p)
    def save(s, path, lo=0, hi=None):
        """Write the book, or its pages lo to hi as a volume that keeps the whole book's page numbers."""
        s.settle([p for p in s.pages if p.ops]); hi = len(s.pages) if hi is None else hi; P_ = s.pages[lo:hi]; ui = {x for p in P_ for x in p.use[0]}; ux = {x for p in P_ for x in p.use[1]}; marks = [(d, t, n - lo) for d, t, n in s.marks if lo < n <= hi]
        ob = []; add = lambda b: ob.append(b) or len(ob); st = lambda d, b: b'<< %s /Length %d >>\nstream\n' % (d.encode(), len(b)) + b + b'\nendstream'; z = lambda t: zlib.compress(t if isinstance(t, bytes) else t.encode('latin-1'), 9)
        cat = add(b''); tree = add(b''); F = []
        for f in s.fonts:
            raw = open(f.path, 'rb').read(); ff = add(st(f'/Filter /FlateDecode /Length1 {len(raw)}', z(raw)))
            de = add(f'<< /Type /FontDescriptor /FontName /{f.name} /Flags 4 /FontBBox [-1021 -463 1793 1232] /ItalicAngle 0 /Ascent 928 /Descent -236 /CapHeight 729 /StemV 80 /FontFile2 {ff} 0 R >>'.encode())
            wd = ' '.join(f'{g} [{a * 1000:.0f}]' for g, (a, _) in sorted(f.used.items())); cf = add(f'<< /Type /Font /Subtype /CIDFontType2 /BaseFont /{f.name} /CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> /FontDescriptor {de} 0 R /DW 600 /W [{wd}] /CIDToGIDMap /Identity >>'.encode())
            m = [f'<{g:04x}> <{u.encode("utf-16-be").hex()}>' for g, (_, u) in sorted(f.used.items()) if u]; t = '/CIDInit /ProcSet findresource begin 12 dict begin begincmap /CMapName /X def /CMapType 2 def 1 begincodespacerange <0000> <ffff> endcodespacerange\n' + ''.join(f'{len(m[i:i + 100])} beginbfchar\n' + '\n'.join(m[i:i + 100]) + '\nendbfchar\n' for i in range(0, len(m), 100)) + 'endcmap end end'
            F.append(add(f'<< /Type /Font /Subtype /Type0 /BaseFont /{f.name} /Encoding /Identity-H /DescendantFonts [{cf} 0 R] /ToUnicode {add(st("/Filter /FlateDecode", z(t)))} 0 R >>'.encode()))
        im = {n: add(st(f'/Type /XObject /Subtype /Image /Width {w} /Height {h} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode', d)) for n, d, w, h in s.images.values() if n in ui}
        fo = {n: add(st(f'/Type /XObject /Subtype /Form /BBox [0 0 {s.W} {s.H}] /Filter /FlateDecode', z(t))) for n, t in s.forms.values() if n in ux}
        res0 = f'/Font << {" ".join(f"/F{i} {o} 0 R" for i, o in enumerate(F))} >> /ExtGState << {" ".join(f"/G{n} << /ca {a} /CA {a} >>" for a, n in sorted(s.al.items()))} >>'; first = len(ob) + 1; kids = []; refs = [first + 2 * i for i in range(len(P_))]
        for p in P_:
            used, uf = p.use; me = len(ob) + 1; kids.append(me)
            an = ' '.join(f'<< /Type /Annot /Subtype /Link /Border [0 0 0] /Rect [{x * CM:.1f} {(s.H - y - h) * CM:.1f} {(x + w) * CM:.1f} {(s.H - y) * CM:.1f}] /Dest [{refs[s.where[k] - 1 - lo]} 0 R /Fit] >>' for x, y, w, h, k in p.links if lo < s.where.get(k, 0) <= hi)
            add(f'<< /Type /Page /Parent {tree} 0 R /MediaBox [0 0 {s.W * CM:.2f} {s.H * CM:.2f}] /Resources << {res0} /XObject << {" ".join([f"/I{i} {im[i]} 0 R" for i in used] + [f"/X{i} {fo[i]} 0 R" for i in uf])} >> >> /Contents {me + 1} 0 R' .encode() + (f' /Annots [{an}]' if an else '').encode() + b' >>'); add(st('/Filter /FlateDecode', p.packed))
        ob[tree - 1] = f'<< /Type /Pages /Count {len(kids)} /Kids [{" ".join(f"{k} 0 R" for k in kids)}] >>'.encode(); out = ''
        if marks:
            root = len(ob) + 1; T = [dict(id=root + 1 + i, d=d, t=t, n=n, kids=[]) for i, (d, t, n) in enumerate(marks)]; top = []; way = []
            for q in T:
                while way and way[-1]['d'] >= q['d']: way.pop()
                q['up'] = way[-1]['id'] if way else root; (way[-1]['kids'] if way else top).append(q); way.append(q)
            add(f'<< /Type /Outlines /First {top[0]["id"]} 0 R /Last {top[-1]["id"]} 0 R /Count {len(top)} >>'.encode()); sib = {}
            for g in [top] + [q['kids'] for q in T]:
                for a, b in zip(g, g[1:]): sib.setdefault(a['id'], {})['Next'] = b['id']; sib.setdefault(b['id'], {})['Prev'] = a['id']
            for q in T: add((f'<< /Title <feff{q["t"].encode("utf-16-be").hex()}> /Parent {q["up"]} 0 R /Dest [{kids[q["n"] - 1]} 0 R /Fit] ' + ' '.join(f'/{k} {v} 0 R' for k, v in sib.get(q['id'], {}).items()) + (f' /First {q["kids"][0]["id"]} 0 R /Last {q["kids"][-1]["id"]} 0 R /Count {-len(q["kids"])}' if q['kids'] else '') + ' >>').encode())
            out = f' /Outlines {root} 0 R /PageMode /UseOutlines'
        ob[cat - 1] = f'<< /Type /Catalog /Pages {tree} 0 R{out} /PageLabels << /Nums [0 << /S /D /St {lo + 1} >>] >> >>'.encode(); at = []; b = bytearray(b'%PDF-1.5\n%\xe2\xe3\xcf\xd3\n')
        for i, x in enumerate(ob, 1): at.append(len(b)); b += b'%d 0 obj\n' % i + x + b'\nendobj\n'
        n = len(b); b += b'xref\n0 %d\n0000000000 65535 f \n' % (len(ob) + 1) + b''.join(b'%010d 00000 n \n' % a for a in at) + b'trailer << /Size %d /Root %d 0 R >>\nstartxref\n%d\n%%%%EOF\n' % (len(ob) + 1, cat, n); open(path, 'wb').write(b)
