#!/usr/bin/env python3
"""AI plan Phase 1 spot check (owner 2026-12-04, round 2 rules) from the host factory (tests/ai/factory/<family>/<nnn>/):
- replay.txt: EVERY sample (calls.jsonl + truth.json in tests/ai/spot/files/), replayed on the emulator without a model;
- chat.txt: [per] random samples per family (seed [seed]; never the development samples 000-009 nor round 1's picks, seed
  20261204, 10 per family), their drawing.pdf too, for the chat with the real Gemma.
Usage: spot_pick.py [seed] [per]. Run after scripts/ai_factory.sh 200. Plans: spot-replay-<k>of<n>, spot-chat-<family>-<k>of<n>."""
import os, random, shutil, sys
root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
fac = os.path.join(root, 'tests/ai/factory'); out = os.path.join(root, 'tests/ai/spot'); files = os.path.join(out, 'files')
fams = ['plate', 'flange', 'stepped_shaft', 'bushing', 'bolt_nut', 'l_bracket', 'crank_shaft', 'deepcad']
seed = sys.argv[1] if len(sys.argv) > 1 else '20261205'; per = int(sys.argv[2]) if len(sys.argv) > 2 else 30
if os.path.isdir(out): shutil.rmtree(out)
os.makedirs(files)
rep, chat = [], []
for fam in fams:
    have = sorted(d for d in os.listdir(os.path.join(fac, fam)) if os.path.isfile(os.path.join(fac, fam, d, 'truth.json')))
    if len(have) < 200 and fam != 'deepcad': sys.exit(f'PROBLEM: {fam} has {len(have)} samples; run scripts/ai_factory.sh 200 first')
    r1 = set(random.Random(f'20261204-{fam}').sample(have, 10))
    pool = [d for d in have if d not in r1 and int(d) >= 10]
    pick = set(random.Random(f'{seed}-{fam}').sample(pool, per))
    for n in have:
        i = f'{fam}-{n}'; src = os.path.join(fac, fam, n); rep.append(i)
        for ext in ('calls.jsonl', 'truth.json'): shutil.copy(os.path.join(src, ext), os.path.join(files, f'{i}.{ext}'))
        if n in pick: chat.append(i); shutil.copy(os.path.join(src, 'drawing.pdf'), os.path.join(files, i + '.pdf'))
open(os.path.join(out, 'replay.txt'), 'w').write('\n'.join(rep) + '\n')
open(os.path.join(out, 'chat.txt'), 'w').write('\n'.join(chat) + '\n')
open(os.path.join(out, 'seed.txt'), 'w').write(f'{seed} {per}\n')
print('OK', len(rep), 'replay samples,', len(chat), 'chat samples in tests/ai/spot, seed', seed)
