#!/usr/bin/env python3
"""AI plan Phase 1 spot check (owner 2026-12-04): 10 random samples per family (seed 20261204) from the host factory
(tests/ai/factory/<family>/<nnn>/) copied to tests/ai/spot/<family>-<nnn>.{pdf,calls.jsonl,truth.json} for the emulator
plans spot-replay / spot-chat-a / spot-chat-b, and tests/ai/spot/list.txt. Run after scripts/ai_factory.sh 200."""
import os, random, shutil, sys
root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
fac = os.path.join(root, 'tests/ai/factory'); out = os.path.join(root, 'tests/ai/spot')
fams = ['plate', 'flange', 'stepped_shaft', 'bushing', 'bolt_nut', 'l_bracket', 'crank_shaft', 'deepcad']
os.makedirs(out, exist_ok=True)
for f in os.listdir(out): os.remove(os.path.join(out, f))
ids = []
for fam in fams:
    have = sorted(d for d in os.listdir(os.path.join(fac, fam)) if os.path.isfile(os.path.join(fac, fam, d, 'truth.json')))
    if len(have) < 10: sys.exit(f'PROBLEM: {fam} has {len(have)} samples; run scripts/ai_factory.sh 200 first')
    for n in sorted(random.Random(f'20261204-{fam}').sample(have, 10)):
        i = f'{fam}-{n}'; ids.append(i); src = os.path.join(fac, fam, n)
        shutil.copy(os.path.join(src, 'drawing.pdf'), os.path.join(out, i + '.pdf'))
        shutil.copy(os.path.join(src, 'calls.jsonl'), os.path.join(out, i + '.calls.jsonl'))
        shutil.copy(os.path.join(src, 'truth.json'), os.path.join(out, i + '.truth.json'))
open(os.path.join(out, 'list.txt'), 'w').write('\n'.join(ids) + '\n')
print('OK', len(ids), 'samples in tests/ai/spot')
