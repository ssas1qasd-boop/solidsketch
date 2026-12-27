"""What the clay build takes from the drawing set, once: the three views cut from sheet 2 as line drawings, the import pages of the
openings and seams, and the drawn steps of those (tools/clay/set). python3 prepare.py <drawing set folder>"""
import sys, os, subprocess, tempfile, numpy as np
from PIL import Image, ImageFilter as F
from up import load
SET = sys.argv[1]; OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'set'); T = tempfile.mkdtemp()
# sheet 2 is 1 : 2. Each view: where it stands on the sheet (paper mm), and the numbers its black outline spans on the plane
VIEWS = {'plan': ((23, 120, 187, 226), (0, 301.4), (-100.6, 100.6)), 'front': ((23, 32, 181.5, 88.5), (0, 301.4), (-33.3, 69.2)), 'side': ((303, 32, 408, 88.5), (-100.6, 100.6), (-33.3, 69.2))}
subprocess.run(['pdftoppm', '-r', '300', '-f', '2', '-l', '2', '-png', SET + '/spacecraft-drawings.pdf', T + '/s'], check=True)
im = np.asarray(Image.open(T + '/' + os.listdir(T)[0]).convert('RGB')).astype(int); k = 300 / 25.4; mm = k / 2; places = []
for name, (b, u, v) in VIEWS.items():
    x0, y0, x1, y1 = [int(q * k) for q in b]; a = im[y0:y1, x0:x1]; hue = a.max(2) - a.min(2)
    ink = (a.max(2) < 90) & (hue < 40); cx = np.flatnonzero(ink.sum(0) > 2); cy = np.flatnonzero(ink.sum(1) > 2)
    g = Image.fromarray(np.uint8(a.mean(2))); line = np.asarray(g.filter(F.MaxFilter(11)).filter(F.MinFilter(11))).astype(int) - np.asarray(g) > 24   # thin dark lines, not the shading
    Image.fromarray(np.uint8(np.where(line, 0, 255))).convert('1').save(f'{OUT}/{name}.png', optimize=True)
    w, h = a.shape[1] / mm, a.shape[0] / mm; mx, my = (cx[0] + cx[-1]) / 2 / mm, (cy[0] + cy[-1]) / 2 / mm
    print(name, 'outline', round((cx[-1] - cx[0]) / mm, 2), 'x', round((cy[-1] - cy[0]) / mm, 2), 'against', round(u[1] - u[0], 2), 'x', round(v[1] - v[0], 2))
    places.append(f'views add {name} {name}.png\nviews set {len(places)} {w:.3f} {(u[0] + u[1]) / 2 - mx + w / 2:.3f} {(v[0] + v[1]) / 2 + my - h / 2:.3f}')
open(OUT + '/views.txt', 'w').write('\n'.join(places) + '\n')
S = load(SET + '/generator/v2/ship.pkl'); R = S['rec']; a = next(i for i, r in enumerate(R) if 'Front window' in r); b = next(i for i, r in enumerate(R) if 'Upper engine profile 1' in r)
R = R[a:b]; i = R.index('chip Page ›'); R = R[:i] + R[i + 1:]                    # the import pages start at the first of them
open(OUT + '/marks.txt', 'w').write('\n'.join(R).replace('fold 0\nchip Change plane\n', 'chip Line\nfold 0\nchip Change plane\n', 1) + '\n')  # after Clay no sketch tool is open: Line opens its chips
no = [p['no'] for p in S['pages'] if p['en'].startswith(('Front window', 'Rear hull seam'))]; print('pages', no, 'marks', sum(r.startswith('say') for r in R))
subprocess.run(['pdfseparate', '-f', str(no[0]), '-l', str(no[1]), SET + '/spacecraft-import-1to1.pdf', T + '/p%03d.pdf'], check=True)
subprocess.run(['pdfunite'] + sorted(T + '/' + f for f in os.listdir(T) if f.startswith('p')) + [OUT + '/pages.pdf'], check=True)
