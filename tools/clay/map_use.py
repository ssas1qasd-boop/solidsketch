"""One step for pictures of the program in use: every menu opened and every button touched by the finger, which rests there (Hand.still, log SSTAP); the points go to their places at once (they are in the film).
python3 map_use.py <step> ...   hand/s<step>.txt (map_touch.py ... step <n>) -> hand/u<step>.txt + .json   (emulator plan clay-hand-u<step>)"""
import sys, os, json, re
import numpy as np
HAND = os.path.dirname(os.path.abspath(__file__)) + '/hand/'
MAT = ['Chrome', 'Brushed steel', 'Gold', 'Matte black', 'Red plastic', 'White plastic', 'Glow', 'Graphite', 'Blue glass', 'Bright white']   # MatRules.NAMES
UP = np.array((-.5, -.72, .5)) / np.linalg.norm((-.5, -.72, .5))
def fly(c, w, ms=700):
    D = w / .3727; u = np.array((0, 0, 1)) - UP[2] * UP; c = np.array(c, float) + u / np.linalg.norm(u) * .0587 * D; f = lambda v: ' '.join(f'{x:.2f}' for x in v); return f'fly {f(c + D * UP)} {f(c)} 45 {ms}'
def use(n):
    L = open(f'{HAND}s{n}.txt').read().split('\n'); k = L.index('mark m1'); out = L[:k]; home = None; made = None; late = None
    for pos, l in enumerate(L[k:], k):
        q = l.split(' ')
        if q[0] == 'zone' or q[0] == 'wait' and float(q[1]) > 1000: out.append('wait 600'); continue
        if q[0] == 'fly': home = l
        if q[0] == 'fly' and out[-1] == 'wait 500' and out[-2] == 'clay all': late = l; continue   # the turns are seen where the part is, the way there after X
        if l == 'byhand 1 1': out += [l, 'still 1']; continue
        if l == 'byhand 0': out += ['ui-panel 1', 'clay points', 'wait 500'] * ('clay points' in L[L.index(l, pos):][:5]) + ['still 0', l]; continue   # the points are next: Points by touch too
        if l.startswith('touch shape'): out.append('clay put ' + ' '.join(q[4:])); continue
        if q[0] in ('touch',) and q[1] in ('on', 'off'): out.append(l); continue
        if q[0] == 'box':
            w, d, h = q[1:4]; far = fly((20, 220, 15), 150)
            out += ['chip Rectangle', 'fold 0', 'chip Change plane', 'chip Top (horizontal)', f'frame -10 190 {float(w) + 10:g} {210 + float(d):g}', 'tapplane 0,200', f'tapplane {w},{200 + float(d):g}', 'wait 500', 'fold 0', 'chip New body', 'chip Height *', f'keys {h}', 'chip Extrude*', 'wait 700', 'hide', far, 'chip Select', 'wait 500']; made = home; continue
        if q[0] == 'paint2':
            out += [f'tapbody {q[2]} 2', 'wait 500', 'chip Material', f'chip {MAT[int(q[1])]}', 'wait 600', 'chip Done', 'still 0', l, 'still 1']; continue
        out.append(l)
        if q[0] == 'clay' and q[1] not in ('none',): out.append('wait 500')
        if late and l.startswith('clay at x'): out.append(late); late = None
        if q[0] == 'clay' and q[1] in ('size', 'at', 'turn'): out += ['hide', 'ui-panel 0', 'wait 900', 'ui-panel 1', 'wait 200']   # the shape without the menu over it
        if made and l.startswith('clay at y'): out.append(made); made = None
    cap = json.load(open(f'{HAND}s{n}.json')); cap['plain'] = True; open(f'{HAND}u{n}.txt', 'w').write('\n'.join(out)); json.dump(cap, open(f'{HAND}u{n}.json', 'w'), ensure_ascii=False, indent=0); return len(out)
if __name__ == '__main__':
    for n in sys.argv[1:]: print(n, use(int(n)), 'lines')
