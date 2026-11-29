# M10 K1 golden data: the noisy letter set of t_rec.py (same seed and noise) plus scribbles, each with the HTML's answer
# from __ink.recognise. Writes tests/sky/golden/letters.json for the native recogniser test (SkyLettersTest).
import random, json, math, os
from lib import *
random.seed(7)
def noisy(k, sc):
    out = []
    for st in G[k]:
        pts = [[150+sc*p[0]+random.uniform(-.05,.05)*sc, 400+sc*p[1]+random.uniform(-.05,.05)*sc] for p in st]
        out.append(dense(pts, 4))
    return out
def scribble():
    out = []
    for _ in range(random.randint(1, 3)):
        x, y = random.uniform(100, 300), random.uniform(300, 500); st = [[x, y]]
        for _ in range(random.randint(2, 6)):
            x += random.uniform(-80, 80); y += random.uniform(-80, 80); st.append([x, y])
        out.append(dense(st, 4))
    return out
r = Rec(); cases = []
for k in G:
    for _ in range(20):
        s = noisy(k, random.uniform(60, 140)); cases.append({'want': k, 'strokes': s})
for _ in range(200): cases.append({'want': None, 'strokes': scribble()})
for c in cases: c['strokes'] = [[[round(x, 2), round(y, 2)] for x, y in st] for st in c['strokes']]
for c in cases: c['html'] = r.ev(f"__ink.recognise({json.dumps(c['strokes'])})")
r.close()
os.makedirs('../../tests/sky/golden', exist_ok=True)
with open('../../tests/sky/golden/letters.json', 'w') as f: json.dump({'source': 'reference/sky/solidsketch-sky.html __ink.recognise', 'cases': cases}, f, separators=(',', ':'))
print(len(cases), 'cases;', sum(c['html'] == c['want'] for c in cases[:-200]), 'letters right in the HTML;',
      sum(c['html'] is not None for c in cases[-200:]), 'scribbles read as a letter')
