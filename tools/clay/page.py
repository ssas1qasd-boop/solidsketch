"""The results page: page.py <tint.bin> <numbers.json> <pictures folder> <out.html>. One file, everything inside (three.js from cdnjs)."""
import base64, gzip, io, json, os, sys
from PIL import Image
H = os.path.dirname(os.path.abspath(__file__)); b64 = lambda b: base64.b64encode(b).decode()
data = b64(gzip.compress(open(sys.argv[1], 'rb').read(), 9)); N = json.load(open(sys.argv[2]))
L = [l.split() for l in open(H + '/set/views.txt')]; names = [w[2] for w in L if w[1] == 'add']; views = {}
for w in L:
    if w[1] == 'set': k = names[int(w[2])]; a = Image.open(f'{H}/set/{k}.png'); d, u, v = map(float, w[3:6]); views[k] = [d, d * a.height / a.width, u, v]
def ink(f):  # the drawing's lines alone, thin file
    a = Image.open(f).convert('L'); a.thumbnail((1800, 1800)); o = Image.new('LA', a.size, 0); o.putalpha(a.point(lambda x: 255 - x)); s = io.BytesIO(); o.save(s, 'PNG', optimize=True); return s.getvalue()
inks = {k: b64(ink(f'{H}/set/{k}.png')) for k in ('plan', 'front', 'side')}
pics = {}
for f in sorted(os.listdir(sys.argv[3])):
    a = Image.open(sys.argv[3] + '/' + f).convert('RGB'); a.thumbnail((720, 1600)); s = io.BytesIO(); a.save(s, 'JPEG', quality=82); pics[f.split('.')[0]] = b64(s.getvalue())
t = open(H + '/page.html').read()
for k, x in {'DATA': json.dumps(data), 'INKS': json.dumps(inks), 'VIEWS': json.dumps(views), 'NUM': json.dumps(N, ensure_ascii=False), 'PICS': json.dumps(pics)}.items(): t = t.replace('/*' + k + '*/0', x)
open(sys.argv[4], 'w').write(t); print(len(t) // 1024, 'KB')
