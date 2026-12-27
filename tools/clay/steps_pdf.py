"""steps.json as a PDF: every step's picture, why, and its SolidSketch commands in order. python3 steps_pdf.py <pictures: step-001.jpg...> <facts.json> <out.pdf> [folder of points.py]
LibreOffice sets the Arabic. facts.json: rows of [label, value] for the first page."""
import sys, os, re, json, html, base64, subprocess, tempfile, shutil
from PIL import Image
HERE = os.path.dirname(os.path.abspath(__file__)); PICS, FACTS, OUT = sys.argv[1:4]; PTS = sys.argv[4] if len(sys.argv) > 4 else ''
S = json.load(open(PICS + '/steps.json' if os.path.exists(PICS + '/steps.json') else HERE + '/steps.json')); F = json.load(open(FACTS)); T = tempfile.mkdtemp()
E = html.escape; AR = str.maketrans('0123456789', '٠١٢٣٤٥٦٧٨٩')
def rich(t):  # commands and numbers keep their own order and stand out
    ltr = lambda x: f'<span dir="ltr" lang="en">\u200e{x}\u200e</span>'; t = re.sub('(?<=[0-9]\u200e) مم|(?<=[0-9]) مم(?= *$)', ' mm', t) if '›' in t or 'Extrude' in t else t
    return ''.join(ltr(x) if i % 2 else x for i, x in enumerate(E(t).split('\u200e')))
def sig(t): return re.sub(r'[\d.,-]+', '#', re.sub('نقطة|نقط', 'ن', t))
def nums(t): return re.findall(r'\u200e([^\u200e]*)\u200e', t)
def join(c):
    """Numbers typed one after another in the same panel share a row."""
    k = lambda t: 'size' if re.match('Size [XYZ] ›|[XYZ] ›', t) else 'turn' if t.startswith('Turn') else 'pick' if t in ('Points', 'All: كل النقط') else ''
    out = []
    for t in c:
        if out and k(t) and out[-1][0] == k(t) and out[-1][1] < (6 if k(t) == 'size' else 3) and not (k(t) == 'size' and out[-1][1] == 2 and out[-1][2].startswith('Size')): out[-1][1] += 1; out[-1][2] += '  ·  ' + t
        else: out.append([k(t), 1, t])
    return [t for _, _, t in out]
def rows(c):
    """The commands in order; what repeats is one row that says how often, with every typed number."""
    c = join(c); out = []; i = 0
    while i < len(c):
        best = (1, 1)
        for p in (1, 2, 3):
            k = 1
            while i + (k + 1) * p <= len(c) and [sig(x) for x in c[i + k * p:i + (k + 1) * p]] == [sig(x) for x in c[i:i + p]]: k += 1
            if k * p > 2 and k > 1 and (nums(c[i]) or re.search('نقط|وش|حافة', c[i]) or c[i] == c[i + p]) and k * p > best[0] * best[1]: best = (p, k)
        p, k = best
        if k == 1: out.append(rich(c[i])); i += 1; continue
        cells = []
        for q in range(p):
            g = c[i + q:i + p * k:p]
            m = [re.search(r'(\d+) (نقط|وش|حافة)', x) for x in g]
            if len(set(g)) == 1 and 'X Y Z' not in g[0]: cells.append(rich(g[0])); continue
            if 'X Y Z' in g[0]: cells.append(f'Points › X Y Z: كل نقطة لمكانها، المجموع {sum(int(x[1]) for x in m):,} نقطة')
            elif all(m): cells.append(rich(re.sub(r'\d+ (نقطة|نقط|وش|حافة)', '', g[0]).strip()) + f' ({"، ".join(x[1] for x in m)})')
            else:
                name = re.sub(r'\u200e[^\u200e]*\u200e', '…', g[0]); v = ' · '.join('\u200e' + ' / '.join(nums(x)) + '\u200e' for x in g)
                cells.append(E(name) + f'<br><font size="1" color="#4b5563"><span dir="ltr">{E(v)}</span></font>')
        out.append(f'<b>{k} مرات</b>: ' + ' ← '.join(cells) if k < 11 else f'<b>{k} مرة</b>: ' + ' ← '.join(cells)); i += p * k
    return out
P = lambda t, z=2, c='#1a1d24', x='', gap=3: f'<p dir="rtl" align="right" style="margin:0 0 {gap}pt 0;{x}"><font face="DejaVu Sans" size="{z}" color="{c}">{t}</font></p>'
def pic(n, w):
    f = f'{PICS}/step-{n:03d}.jpg'
    if not os.path.exists(f): return ''
    a, b = Image.open(f).size; d = base64.b64encode(open(f, 'rb').read()).decode()
    return f'<img src="data:image/jpeg;base64,{d}" width="{w}" height="{round(w * b / a)}">'
G = json.load(open(PTS + '/points.json')) if PTS else {}
DOT = lambda c, t, s='●': f'<font color="{c}">{s}</font>&nbsp;{t}&nbsp;&nbsp;&nbsp; '
KEY = DOT('#ffc800', 'بتتحرك دلوقتي') + DOT('#35c45a', 'اتحركت') + DOT('#ffffff', 'لسه ما اتحركتش') + DOT('#ff4b55', 'السهم: رايحة فين', '➜') + DOT('#ff6fa5', 'خطوط الرسمة', '━')
def points(n):
    """The step's pictures of the cage and its points; a before and its after stay on one page."""
    out = []
    for g in G.get(str(n), []):
        t = ''
        for cap, files in g['rows']:
            w = 672 // len(files) - (4 if len(files) > 1 else 0); im = ''.join(f'<td align="center" width="{100 // len(files)}%"><img src="data:image/jpeg;base64,{base64.b64encode(open(PTS + "/" + f, "rb").read()).decode()}" width="{w}" height="{round(w * (lambda s: s[1] / s[0])(Image.open(PTS + "/" + f).size))}"></td>' for f in files)
            t += f'<tr bgcolor="#e8edf5"><td colspan="{len(files)}">{P("<b>" + E(cap.replace("\u200e", "")) + "</b>", 2, gap=0)}</td></tr><tr>{im}</tr>'
        if g['key']: t += f'<tr bgcolor="#1a2230"><td>{P(KEY, 2, "#ffffff", gap=0)}</td></tr>'
        out.append(f'<table dir="rtl" width="100%" border="0" cellspacing="0" style="page-break-inside:avoid;margin-bottom:8pt">{t}</table><p style="margin:0;font-size:4pt">&nbsp;</p>')
    return ''.join(out)
H = ['<html dir="rtl"><head><meta charset="utf-8"><style>@page{size:21cm 29.7cm;margin:1.4cm 1.5cm} td{padding:2.5pt;vertical-align:top}</style></head><body dir="rtl">']
H.append(P('<b>المركبة الفضائية: خطوات البناء في SolidSketch</b>', 6) + P('المسار التاني: تشكيل زي الصلصال، من كرة وأسطوانات وأقراص على مساقط الـ PDF', 3, '#4b5563'))
H.append(f'<p align="center">{pic(0, 300)}</p>')
H.append('<table dir="rtl" width="100%" border="0" cellspacing="0">' + ''.join(f'<tr bgcolor="{"#f3f4f6" if i % 2 == 0 else "#ffffff"}"><td width="45%">{P(E(a))}</td><td>{P("<b>" + rich(b) + "</b>")}</td></tr>' for i, (a, b) in enumerate(F['rows'])) + '</table>')
H.append('<p style="page-break-before:always">&nbsp;</p>' + P('<b>إزاي تقرا الملف</b>', 4))
for t in F['how'] + (['صور الشبكة والنقط اللي تحت الخطوات مرسومة من أرقام نقط البناء نفسها، مش لقطات من شاشة البرنامج.'] if G else []): H.append(P(rich(t), 2, x="margin-bottom:%dpt" % (1 if G else 6), gap=0 if G else 3))
H.append(P('<b>الأوامر ومكانها</b>', 4, x='margin-top:10pt') + '<table dir="rtl" width="100%" border="0" cellspacing="0">' + ''.join(
    f'<tr bgcolor="{"#e5e7eb" if i == 0 else "#f9fafb" if i % 2 else "#ffffff"}">' + ''.join(f'<td width="{w}%">{P(rich(x) if i else "<b>" + E(x) + "</b>", 2, gap=0)}</td>' for x, w in zip(r, (24, 52, 24))) + '</tr>' for i, r in enumerate(F['commands'])) + '</table>')
H.append('<p style="page-break-before:always">&nbsp;</p>')
for s in S:
    r = rows([x.replace(' على Top، وبعده Extrude', ' (Top) › Extrude') for x in s['cmds']] or F.get('cmds', {}).get(str(s['n']), [])); g = 0 if len(r) > 12 else 3
    c = ''.join(f'<tr><td width="7%">{P(str(i + 1).translate(AR), 1, "#6b7280", gap=g)}</td><td>{P(x, gap=g)}</td></tr>' for i, x in enumerate(r))
    H.append(f'<table dir="rtl" width="100%" border="0" cellspacing="0" style="page-break-inside:avoid;margin-bottom:10pt"><tr bgcolor="#1f3a5f"><td colspan="2">' +
             P(f'<b>خطوة {s["n"]} من {len(S)} · {rich(s["ar"])}</b>', 3, '#ffffff') + f'<p dir="ltr" align="left" style="margin:0"><font face="DejaVu Sans" size="1" color="#c9d6e6">{E(s["en"])}</font></p></td></tr>'
             f'<tr><td width="66%">{P(rich(s["why"]), 2, "#374151", "margin-bottom:5pt")}<table dir="rtl" width="100%" border="0" cellspacing="0">{c}</table>'
             + P(f'الوقت في الفيديو: {s["at"]}' if s.get('at') else '', 1, '#6b7280') + f'</td><td width="34%" align="center">{pic(s["n"], 200)}</td></tr></table><p style="margin:0;font-size:5pt">&nbsp;</p>' + points(s['n']))
H.append('</body></html>')
open(f'{T}/steps.html', 'w').write('\n'.join(H))
subprocess.run(['soffice', '--headless', '--infilter=HTML (StarWriter)', '--convert-to', 'pdf:writer_pdf_Export', '--outdir', T, f'{T}/steps.html'], check=True, stdout=subprocess.DEVNULL, timeout=280)
shutil.copy(f'{T}/steps.pdf', OUT); print(OUT, os.path.getsize(OUT), 'bytes'); shutil.rmtree(T)
