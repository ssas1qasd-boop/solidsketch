# M10 K1 golden traces: the pointer sequences of lib.py's write() (hold a finger, write the letter with another one),
# on the box scene, with the HTML's reading of the writer's strokes. One file per letter in tests/sky/golden/traces/
# (the JVM test SkyInkTest) and one replay file with several letters for the emulator (sky replay).
import json, os
os.environ['SKY_TRACE'] = '1'
from lib import *
OUT = '../../tests/sky/golden/traces'; os.makedirs(OUT, exist_ok=True)
def strokes_of(tr):
    anchor = tr[0]['id']; st = {}; order = []
    for e in tr:
        if e['id'] == anchor: continue
        if e['type'] == 'down': st[e['id']] = [[e['x'], e['y']]]; order.append(e['id'])
        elif e['type'] == 'move': st[e['id']].append([e['x'], e['y']])
    return [st[i] for i in order if len(st[i]) > 1]
r = Rec(); r.trace = []; r.t0 = time.time()
for k in G:
    r.write('c', k)
    tr = r.trace; html = r.ev(f"__ink.recognise({json.dumps(strokes_of(tr))})")
    r.save_trace(f'{OUT}/{k}.json', want=k, html=html)
    print(k, html)
r.trace = []; r.t0 = time.time()
for k in ['H', 'H', 'T', 'F', 'R', 'Ex', 'P', 'L', 'M', 'V', 'Q']:
    r.write('c', k)
r.save_trace(f'{OUT}/replay_k1.json', letters=['H', 'H', 'T', 'F', 'R', 'Ex', 'P', 'L', 'M', 'V', 'Q'])
r.close()
