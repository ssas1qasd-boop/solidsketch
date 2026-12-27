"""The whole clay build as one replay: the views on their planes, every body shaped (ship.cpp's recipe), the openings and seams, the
hollow intake let into the hull, the far side, colours, checks. python3 build.py <recipe of the shapes> <finished bodies folder>"""
import sys, os, glob, numpy as np
HERE = os.path.dirname(os.path.abspath(__file__)); SET = HERE + '/set/'
shapes = open(sys.argv[1]).read().split('\n'); BOD = sys.argv[2]
def read(f): return np.loadtxt(f).reshape(-1, 3, 3)
def volume(T): return abs(np.einsum('ij,ij->i', T[:, 0], np.cross(T[:, 1], T[:, 2])).sum() / 6)
out = ['pdf pages.pdf'] ; now = None; k = 0
def look(T, i, low):
    """Where the finger's work is seen from: over the shoulder, square on Plan, square on Front, in turn."""
    lo, hi = T.reshape(-1, 3).min(0), T.reshape(-1, 3).max(0); c = (lo + hi) / 2; r = np.linalg.norm(hi - lo) / 2; d = r * 3.1
    e = [np.array([-.55, -.72, -.55 if low else .5]), np.array([0, -.02, -1 if low else 1.]), np.array([0, -1., 0.])][i % 3]; e = c + e / np.linalg.norm(e) * d
    return 'cam ' + ' '.join(f'{q:.3f}' for q in (*e, *c)) + ' 45'
names = [l.split()[2] for l in shapes if l.startswith('name last ')]; at = iter(names); part = None
COL = {'hull': 0, 'canopy': 0, 'nacelle': 0, 'lining': 7, 'fin': 0, 'well': 8}
for e, c in (('0', 9), ('1', 9), ('2', 1), ('0m', 1), ('1m', 1)): COL['pod_' + e] = c
def colour(n):
    if n in COL: return COL[n]
    if n.startswith('well'): return 8
    if n.startswith('ring'): return 6 if n[4] in '03' else 3
    return 0
for l in shapes:
    if not l: continue
    if l == 'clear-all': out += [l] + open(SET + 'views.txt').read().split('\n')[:-1]; continue
    if l.startswith('say '):
        if now is None or k == -1: part = next(at); now = read(f'{BOD}/{part}.txt'); k = 0
        out += [l, look(now, k, part[:3] in ('pod', 'wel', 'rin'))]; k += 1; continue
    out.append(l)
    if l.startswith('name last '):
        out += [f'expect {part} {volume(now):.3f} 0.2', f'paint2 {colour(part)} {part}'] if part != 'duct' else [f'expect {part} {volume(now):.3f} 0.2']; k = -1
S = lambda ar, en: out.append(f'say {ar}|{en}')
i = next(i for i, l in enumerate(out) if l == 'name last nacelle'); i = max(j for j in range(i) if out[j].startswith('say المحرك العلوي: أسطوانة') or 'nacelle: a cylinder' in out[j])
# the openings and seams go on hull and canopy while nothing else stands in the finger's way
out[i:i] = ['view iso'] + [f'views hide {n}' for n in range(3)] + open(SET + 'marks.txt').read().split('\n')[:-1] + [f'views show {n}' for n in range(3)]
S('Mirror للناحية التانية: المحرك وبطانته وتجويفه', 'Mirror: the upper engine, its lining and its hollow'); out.append('cam -120 -300 190 150 0 10 45')
for n in ('nacelle', 'lining', 'duct'): out.append(f'mirror2 {n}2 {n}')
out += ['paint2 0 nacelle2', 'paint2 7 lining2']
S('Subtract: مكان المدخلين المجوفين في البدن', 'Subtract: room for both hollow intakes in the hull')
out += ['bool subtract hull duct', 'bool subtract hull duct2', 'bool subtract hull lining keep', 'bool subtract hull lining2 keep']
S('المركبة خلصت: كل النواحي', 'The finished ship, from every side')
out += ['cam -264 -639 249 150 0 5 24', 'wait 1500', 'cam -70.429 -340.249 -58.375 150 26 -31 45', 'wait 1500', 'cam -190 -130 62 170 -48 24 40', 'wait 1500', 'cam 60 -190 -420 150 0 0 45', 'wait 1500']
open(HERE + '/recipe.txt', 'w').write('\n'.join(out) + '\n'); print(len(out), 'steps,', len(names), 'bodies')
