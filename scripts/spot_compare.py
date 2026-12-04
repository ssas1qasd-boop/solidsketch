#!/usr/bin/env python3
"""AI plan Phase 1 spot check: the emulator's ai-measure lines (plans spot-replay, spot-chat-a, spot-chat-b) against the host
build (tests/ai/spot/<id>.truth.json): body count, each truth body matched to a different body (box ± 0.05 mm, z ± 0.05 mm,
volume ± 0.5 %). Usage: python3 scripts/spot_compare.py <emulator-out dir>... > docs/ai/SPOT-CHECK.md"""
import json, os, re, sys
root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
spot = os.path.join(root, 'tests/ai/spot')
ids = open(os.path.join(spot, 'list.txt')).read().split()
got = {}   # (mode, id) -> (measure detail, chat detail)
for d in sys.argv[1:]:
    for line in open(os.path.join(d, 'steps.md'), encoding='utf-8'):
        c = [x.strip() for x in line.split('|')]
        if len(c) < 6: continue
        m = re.match(r'([RC]) (\S+) (measure|chat|replay)$', c[2])
        if not m: continue
        k = (m.group(1), m.group(2)); e = got.setdefault(k, {})
        e[m.group(3)] = (c[3], c[5])
B = re.compile(r'(\S+ \d+) bbox ([\d.]+) x ([\d.]+) x ([\d.]+) z (-?[\d.]+)\.\.(-?[\d.]+) volume ([\d.]+)')
def check(truth, detail):
    bodies = [(m.group(1), sorted(map(float, m.group(2, 3, 4))), float(m.group(5)), float(m.group(6)), float(m.group(7))) for m in B.finditer(detail)]
    want = truth['check']
    if len(bodies) != len(want): return f"bodies {len(bodies)}, host {len(want)}" + (f": {', '.join(b[0] + ' vol ' + str(b[4]) for b in bodies)}" if bodies else '')
    free = list(bodies); bad = []
    for w in want:
        wb = sorted(w['bbox']); hit = None
        for b in free:
            if all(abs(x - y) <= 0.05 for x, y in zip(b[1], wb)) and abs(b[2] - w['z'][0]) <= 0.05 and abs(b[3] - w['z'][1]) <= 0.05 and abs(b[4] - w['volume']) <= w['volume'] * 0.005:
                hit = b; break
        if hit: free.remove(hit)
        else:
            near = min(free, key=lambda b: abs(b[4] - w['volume']))
            bad.append(f"{w['name']}: host box {w['bbox']} z {w['z']} vol {w['volume']}; app {near[0]} box {near[1]} z [{near[2]}, {near[3]}] vol {near[4]}")
    return '; '.join(bad)
fams = []
for i in ids:
    f = i.rsplit('-', 1)[0]
    if f not in fams: fams.append(f)
res = {}
for i in ids:
    t = json.load(open(os.path.join(spot, i + '.truth.json')))
    for mode in 'RC':
        e = got.get((mode, i))
        if e is None or 'measure' not in e: res[(mode, i)] = None; continue
        why = check(t, e['measure'][1])
        if mode == 'R' and e.get('replay', ('ok',))[0] != 'ok': why = 'replay failed: ' + e['replay'][1][:200] + ('; ' + why if why else '')
        if mode == 'C' and 'chat' in e: why = (why + ' · ' if why else '') + ('' if not why else 'answer: ' + re.sub(r'.*bot: ', '', e['chat'][1])[:160])
        res[(mode, i)] = why
print('# Phase 1 spot check: app on the emulator vs the host build\n')
_sd = (open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '../tests/ai/spot/seed.txt')).read().split() if os.path.exists(os.path.join(os.path.dirname(os.path.abspath(__file__)), '../tests/ai/spot/seed.txt')) else ['20261204', '10'])
print(f'{_sd[1]} random samples per family (scripts/spot_pick.py, seed {_sd[0]}). **Replay** = the sample\'s calls.jsonl on the editor\'s own AI host')
print('(no model): the app\'s geometry against the host\'s. **Chat** = the sample\'s PDF in the chat, "Model the part in the attached drawing.",')
print('real Gemma 4 E2B CPU build on the CI runner. Pass = same body count, each host body matched (box and z ± 0.05 mm, volume ± 0.5 %).\n')
print('| Family | Replay pass | Chat pass |\n|---|---|---|')
for f in fams:
    r = [res[('R', i)] for i in ids if i.rsplit('-', 1)[0] == f]; c = [res[('C', i)] for i in ids if i.rsplit('-', 1)[0] == f]
    def cnt(x): return 'not run' if all(v is None for v in x) else f"{sum(1 for v in x if v == '')}/{sum(1 for v in x if v is not None)}"
    print(f'| {f} | {cnt(r)} | {cnt(c) if f != "deepcad" else "– (sketchExtrude is not in the model\'s tool list)"} |')
print('\n## Differences\n\n| Sample | Mode | Difference |\n|---|---|---|')
for i in ids:
    for mode in 'RC':
        v = res[(mode, i)]
        if v: print(f"| {i} | {'replay' if mode == 'R' else 'chat'} | {v.replace('|', '/')} |")
