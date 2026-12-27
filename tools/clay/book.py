"""The steps as large pages: at most two pictures to a page, one above the other, readable on a phone. python3 book.py <step pictures: step-001.jpg...> <facts.json> <close_ups.py folders, comma apart> <out-%d-of-%d.pdf> [first steps of the parts, comma apart]
Each part is an Impress file with everything placed by hand; LibreOffice turns the parts into PDF side by side."""
import sys, os, re, json, glob, shutil, zipfile, subprocess, tempfile
from xml.sax.saxutils import escape as E
from PIL import Image, ImageDraw, ImageFont
HERE = os.path.dirname(os.path.abspath(__file__)); PICS, FACTS, PTS, OUT = sys.argv[1:5]; FROM = list(map(int, (sys.argv[5] if len(sys.argv) > 5 else '1').split(',')))
S = json.load(open(PICS + '/steps.json' if os.path.exists(PICS + '/steps.json') else HERE + '/steps.json')); F = json.load(open(FACTS)); G = {}
for d in filter(None, PTS.split(',')):
    for n, pages in json.load(open(d + '/points.json')).items(): G[int(n)] = [[{**p, 'f': f'{d}/{p["f"]}'} for p in g] for g in pages]
AR = str.maketrans('0123456789', '٠١٢٣٤٥٦٧٨٩'); TT = [glob.glob(f'/usr/share/fonts/**/DejaVuSans{b}.ttf', recursive=True)[0] for b in ('', '-Bold')]; D = ImageDraw.Draw(Image.new('L', (8, 8))); FT = {}
CM = lambda pt: pt * 2.54 / 72; LEAD = 1.32; W, H, M = 21, 29.7, .4; PW = W - 2 * M
def width(t, pt, b): f = FT.setdefault(b, ImageFont.truetype(TT[b], 100)); return CM(D.textlength(t, font=f, direction='rtl') * pt / 100)
def lines(t, pt, w, b=0):
    n = 1; x = 0; sp = width(' ', pt, b)
    for q in t.split():
        q = width(q, pt, b)
        if x and x + sp + q > w * .97: n += 1; x = q
        else: x += (sp if x else 0) + q
    return n
class Part:
    """One PDF: pages of placed text, bars and pictures."""
    def __init__(s): s.pages, s.st, s.im = [], {}, {}
    def style(s, kind, *a): return s.st.setdefault((kind, *a), f'{kind}{len(s.st)}')
    def page(s, name): s.pages.append([name, []]); s.y = M
    def put(s, x): s.pages[-1][1].append(x)
    def bar(s, x, y, w, h, c): s.put(f'<draw:rect draw:style-name="{s.style("r", c)}" svg:x="{x:.3f}cm" svg:y="{y:.3f}cm" svg:width="{w:.3f}cm" svg:height="{h:.3f}cm"/>')
    def text(s, x, y, w, t, pt, c='#1a1d24', b=0, al='right', n=None):
        """[t] is a string or [(string, colour)]; returns its height."""
        runs = [(t, c)] if isinstance(t, str) else t; n = n or lines(''.join(q for q, _ in runs), pt, w, b); h = n * CM(pt) * LEAD
        p = ''.join(f'<text:span text:style-name="{s.style("t", pt, k, b)}">{E(q)}</text:span>' for q, k in runs)
        s.put(f'<draw:frame draw:style-name="{s.style("f")}" svg:x="{x:.3f}cm" svg:y="{y:.3f}cm" svg:width="{w:.3f}cm" svg:height="{h:.3f}cm"><draw:text-box><text:p text:style-name="{s.style("p", al)}">{p}</text:p></draw:text-box></draw:frame>'); return h
    def pic(s, f, x, y, w):
        a, b = Image.open(f).size; k = s.im.setdefault(f, f'Pictures/{len(s.im):04d}.jpg'); s.put(f'<draw:frame draw:style-name="{s.style("f")}" svg:x="{x:.3f}cm" svg:y="{y:.3f}cm" svg:width="{w:.3f}cm" svg:height="{w * b / a:.3f}cm"><draw:image xlink:href="{k}" xlink:type="simple"/></draw:frame>'); return w * b / a
    def save(s, f):
        NS = ' '.join(f'xmlns:{a}="urn:oasis:names:tc:opendocument:xmlns:{b}:1.0"' for a, b in dict(office='office', style='style', text='text', draw='drawing', presentation='presentation', svg='svg-compatible', fo='xsl-fo-compatible', manifest='manifest').items()) + ' xmlns:xlink="http://www.w3.org/1999/xlink"'
        def st(k, n):
            if k[0] == 'r': return f'<style:style style:name="{n}" style:family="graphic"><style:graphic-properties draw:stroke="none" draw:fill="solid" draw:fill-color="{k[1]}"/></style:style>'
            if k[0] == 'f': return f'<style:style style:name="{n}" style:family="graphic"><style:graphic-properties draw:stroke="none" draw:fill="none" draw:auto-grow-height="false" draw:auto-grow-width="false" fo:wrap-option="wrap" fo:padding-top="0cm" fo:padding-bottom="0cm" fo:padding-left="0cm" fo:padding-right="0cm" draw:textarea-vertical-align="top"/></style:style>'
            if k[0] == 'p': return f'<style:style style:name="{n}" style:family="paragraph"><style:paragraph-properties fo:text-align="{k[1]}" style:writing-mode="{"lr-tb" if k[1] in ("left", "center") else "rl-tb"}" fo:line-height="100%" fo:margin-top="0cm" fo:margin-bottom="0cm"/></style:style>'
            w = 'bold' if k[3] else 'normal'; return f'<style:style style:name="{n}" style:family="text"><style:text-properties fo:color="{k[2]}" ' + ' '.join(f'{p}font-size{q}="{k[1]}pt" style:font-name{q}="D" {p}font-weight{q}="{w}"' for p, q in (('fo:', ''), ('style:', '-asian'), ('style:', '-complex'))) + '/></style:style>'
        ff = '<office:font-face-decls><style:font-face style:name="D" svg:font-family="\'DejaVu Sans\'"/></office:font-face-decls>'; body = ''.join(f'<draw:page draw:name="{E(n, {chr(34): ""})}" draw:master-page-name="M">{"".join(x)}</draw:page>' for n, x in s.pages)
        X = '<?xml version="1.0" encoding="UTF-8"?>'; z = zipfile.ZipFile(f, 'w', zipfile.ZIP_DEFLATED); z.writestr('mimetype', 'application/vnd.oasis.opendocument.presentation', zipfile.ZIP_STORED)
        z.writestr('content.xml', f'{X}<office:document-content {NS} office:version="1.2">{ff}<office:automatic-styles>{"".join(st(k, n) for k, n in s.st.items())}</office:automatic-styles><office:body><office:presentation>{body}</office:presentation></office:body></office:document-content>')
        z.writestr('styles.xml', f'{X}<office:document-styles {NS} office:version="1.2">{ff}<office:styles/><office:automatic-styles><style:style style:name="Mdp" style:family="drawing-page"><style:drawing-page-properties draw:background-size="border" draw:fill="none"/></style:style><style:page-layout style:name="L"><style:page-layout-properties fo:margin-top="0cm" fo:margin-bottom="0cm" fo:margin-left="0cm" fo:margin-right="0cm" fo:page-width="{W}cm" fo:page-height="{H}cm" style:print-orientation="portrait"/></style:page-layout></office:automatic-styles><office:master-styles><style:master-page style:name="M" style:page-layout-name="L" draw:style-name="Mdp"/></office:master-styles></office:document-styles>')
        for a, b in s.im.items(): z.write(a, b, zipfile.ZIP_STORED)
        z.writestr('META-INF/manifest.xml', f'{X}<manifest:manifest {NS} manifest:version="1.2"><manifest:file-entry manifest:full-path="/" manifest:media-type="application/vnd.oasis.opendocument.presentation"/>' + ''.join(f'<manifest:file-entry manifest:full-path="{n}" manifest:media-type="{t}"/>' for n, t in [('content.xml', 'text/xml'), ('styles.xml', 'text/xml')] + [(b, 'image/jpeg') for b in s.im.values()]) + '</manifest:manifest>'); z.close()
NAVY, DARK, YEL, GREY = '#1f3a5f', '#181e2a', '#ffc85a', '#4b5563'
KEYS = dict(y=('●', '#ffc800', 'بتتحرك دلوقتي'), g=('●', '#35c45a', 'اتحركت قبل كده'), w=('●', '#ffffff', 'لسه مكانها'), a=('➜', '#ff4b55', 'رايحة فين'), f=('■', '#ffcd28', 'الوش المتحدد'), c=('━', '#7d9bff', 'حافة حادة'), p=('━', '#ff6fa5', 'خطوط الرسمة'), m=('■', '#a0a5b2', 'المقطع'))
clean = lambda t: t.replace('\u200e', '').replace('\u200f', '')
def pictures(p, s, i, g):
    """Up to two pictures, one above the other, each under its title and sentence."""
    p.page(f'خطوة {s["n"]} · {i + 1}'); y = M; p.text(M, y, PW * .8, f'خطوة {s["n"]} من {len(S)} · {part(s["ar"])}', 13, NAVY, 1, n=1); p.text(M, y, PW * .18, f'{i + 1} / {len(G[s["n"]])}', 13, GREY, 0, 'left', 1); y += .75
    for q in g:
        t, b = clean(q['t']), clean(q['s']); z = next((z for z in (15, 14, 13, 12) if lines(b, z, PW - .8) <= (2 if z > 13 else 3)), 12); n = lines(b, z, PW - .8); a = next(a for a in (21, 19, 17, 15, 13) if width(t, a, 1) < PW - .8 or a == 13); h = CM(a) * LEAD + n * CM(z) * LEAD + .35
        p.bar(M, y, PW, h, DARK); u = y + .12; u += p.text(M + .4, u, PW - .8, t, a, '#ffffff', 1, n=1) + .05; p.text(M + .4, u, PW - .8, b, z, YEL, n=n); y += h; y += p.pic(q['f'], M, y, PW) + .3
    k = [c for c in KEYS if any(c in q['k'] for q in g)]; r = [x for c in k for x in ((KEYS[c][0] + ' ', KEYS[c][1]), (KEYS[c][2] + '     ', '#ffffff'))]; T = ''.join(q for q, _ in r).rstrip(); z = 15 if width(T, 15, 0) < PW - .9 else 14; n = lines(T, z, PW - .6); h = n * CM(z) * LEAD + .3; p.bar(M, y, PW, h, DARK); p.text(M + .3, y + .15, PW - .6, r, z, n=n)
part = lambda t: clean(t).split(':')[0] if ':' in t and len(t.split(':')[0]) < 60 else ' '.join(clean(t).split()[:7])
def commands(p, s, r, y):
    """Every command on its own line, on as many pages as they take."""
    p.text(M + .4, y, PW - .8, 'الأوامر بالترتيب', 18, NAVY, 1); y += .95
    for i, t in enumerate(r):
        h = lines(clean(t), 16, PW - 2.2) * CM(16) * LEAD + .16
        if y + h > H - M: p.page(f'خطوة {s["n"]}: باقي الأوامر'); y = M; p.bar(M, y, PW, 1.15, NAVY); p.text(M + .4, y + .2, PW - .8, f'خطوة {s["n"]} من {len(S)} · باقي الأوامر', 18, '#ffffff', 1, n=1); y += 1.4
        if i % 2 == 0: p.bar(M, y, PW, h, '#eef2f7')
        p.text(W - M - 1.5, y + .08, 1.2, str(i + 1).translate(AR), 14, GREY, n=1); p.text(M + .4, y + .08, PW - 2.2, t, 16, n=lines(clean(t), 16, PW - 2.2)); y += h
def step(p, s):
    p.page(f'خطوة {s["n"]}: {clean(s["ar"])}'); t = clean(s['ar']); n = lines(t, 24, PW - 1, 1); h = .2 + CM(17) * LEAD + n * CM(24) * LEAD + lines(s['en'], 13, PW - 1) * CM(13) * LEAD + .3; p.bar(M, M, PW, h, NAVY); y = M + .2
    y += p.text(M + .5, y, PW - 1, f'خطوة {s["n"]} من {len(S)}', 17, YEL, 1); y += p.text(M + .5, y, PW - 1, t, 24, '#ffffff', 1); p.text(M + .5, y, PW - 1, s['en'], 13, '#c9d6e6', 0, 'left'); y = M + h + .3
    y += p.text(M + .4, y, PW - .8, clean(s['why']), 17, '#374151') + .15; y += (p.text(M + .4, y, PW - .8, f'الوقت في الفيديو: {clean(s["at"])}', 15, GREY) + .25) if s.get('at') else 0
    r = [re.sub('(?<=[0-9]\u200e) مم|(?<=[0-9]) مم(?= *$)', ' mm', x.replace(' على Top، وبعده Extrude', ' (Top) › Extrude').replace('، \u200f', ' · ')) for x in s['cmds']] or F.get('cmds', {}).get(str(s['n']), []); f = f'{PICS}/step-{s["n"]:03d}.jpg'; a, b = Image.open(f).size; need = .95 + sum(lines(clean(t), 16, PW - 2.2) * CM(16) * LEAD + .16 for t in r); room = H - M - y - .4
    w = min(PW, max(13.5, (room - need) * a / b) if need < room - 13.5 * b / a else PW, room * a / b); y += p.pic(f, (W - w) / 2, y, w) + .4
    if y + min(need, 4) > H - M: p.page(f'خطوة {s["n"]}: الأوامر'); y = M; p.bar(M, y, PW, 1.15, NAVY); p.text(M + .4, y + .2, PW - .8, f'خطوة {s["n"]} من {len(S)} · {part(s["ar"])}', 18, '#ffffff', 1, n=1); y += 1.5
    commands(p, s, r, y)
    for i, g in enumerate(G.get(s['n'], [])): pictures(p, s, i, g)
def cover(p, i, n, a, b):
    p.page('البداية'); p.bar(M, M, PW, 5.2, NAVY); p.text(M + .6, M + .5, PW - 1.2, 'المركبة الفضائية: خطوات البناء في SolidSketch', 25, '#ffffff', 1); p.text(M + .6, M + 3, PW - 1.2, f'النسخة الكبيرة · الجزء {i} من {n} · الخطوات من {a} إلى {b}', 18, YEL, 1); y = 6.1
    if i > 1: p.pic(f'{PICS}/step-000.jpg', 1.5, y, 18); return
    y += p.pic(f'{PICS}/step-000.jpg', 4, y, 13) + .5
    for j, (q, v) in enumerate(F['rows']):
        k = lines(clean(q), 15, 10.6); m = lines(clean(v), 15, 8.2, 1); h = max(k, m) * CM(15) * LEAD + .3
        if y + h > H - M: p.page('الأرقام'); y = M
        if j % 2 == 0: p.bar(M, y, PW, h, '#eef2f7')
        p.text(W - M - 11, y + .15, 10.6, clean(q), 15, n=k); p.text(M + .4, y + .15, 8.2, v, 15, b=1, n=m); y += h
    p.page('إزاي تقرا الملف'); y = M + p.text(M + .4, M, PW - .8, 'إزاي تقرا الملف', 24, NAVY, 1) + .3
    for t in ['كل خطوة بتبدأ بصفحة فيها صورتها من الفيديو والأوامر، وبعدها صور الشبكة والنقط من قريب: صورتين بالكتير في الصفحة، واحدة فوق التانية، وفوق كل صورة إيه اللي بيتحرك ورايح فين والأمر.', 'النقط الصفرا هي اللي بتتحرك في الخطوة، والأخضر اتحركت قبلها، والأبيض لسه مكانها. السهم الأحمر بيقول النقطة رايحة فين. الصورة الصغيرة في الركن بتوري المكان على الجسم كله.', 'صور الشبكة والنقط مرسومة من أرقام نقط البناء نفسها، مش لقطات من شاشة البرنامج.'] + F['how']:
        k = lines(clean(t), 16, PW - .8); h = k * CM(16) * LEAD + .32
        if y + h > H - M: p.page('إزاي تقرا الملف (2)'); y = M
        p.text(M + .4, y, PW - .8, t, 16, n=k); y += h
    p.page('الأوامر ومكانها'); y = M + p.text(M + .4, M, PW - .8, 'الأوامر ومكانها', 24, NAVY, 1) + .3
    for j, r in enumerate(F['commands']):
        cw = (5.6, 9.6, 3.9); k = [lines(clean(t), 14, q, 0 if c else 1) for c, (t, q) in enumerate(zip(r, cw))]; h = max(k) * CM(14) * LEAD + .18
        if y + h > H - M: p.page('الأوامر ومكانها (2)'); y = M
        if j == 0 or j % 2: p.bar(M, y, PW, h, NAVY if j == 0 else '#eef2f7')
        x = W - M - .2
        for c, (t, q, z) in enumerate(zip(r, cw, k)): x -= q; p.text(x, y + .14, q, t, 14, '#ffffff' if j == 0 else '#1a1d24', 0 if c else 1, n=z); x -= .2
        y += h
def write(parts, out):
    """The parts as PDFs, three at a time; [out] takes the part's number and how many there are."""
    from concurrent.futures import ThreadPoolExecutor
    T = tempfile.mkdtemp(); opt = 'pdf:impress_pdf_Export:{"UseLosslessCompression":{"type":"boolean","value":"false"},"Quality":{"type":"long","value":"85"},"ReduceImageResolution":{"type":"boolean","value":"false"}}'
    def pdf(r):
        i, p = r; f = f'{T}/part{i}.odp'; p.save(f); subprocess.run(['soffice', f'-env:UserInstallation=file://{T}/u{i}', '--headless', '--convert-to', opt, '--outdir', T, f], check=True, capture_output=True)
        o = out.replace('%d', str(i), 1).replace('%d', str(len(parts)), 1); shutil.move(f[:-3] + 'pdf', o); return f'{o}: {len(p.pages)} pages, {os.path.getsize(o) / 1e6:.1f} MB'
    with ThreadPoolExecutor(3) as ex: print(*ex.map(pdf, enumerate(parts, 1)), sep='\n')
def main():
    P = []; only = set(map(int, os.environ['ONLY'].split(','))) if os.environ.get('ONLY') else None
    for i, a in enumerate(FROM):
        b = FROM[i + 1] - 1 if i + 1 < len(FROM) else len(S); p = Part(); cover(p, i + 1, len(FROM), a, b); P.append(p)
        for s in S:
            if a <= s['n'] <= b and (not only or s['n'] in only): step(p, s)
    write(P, OUT)
if __name__ == '__main__': main()
