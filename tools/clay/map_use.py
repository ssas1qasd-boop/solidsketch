"""One step for pictures of the program in use: every menu opened and every button touched by the finger, which rests there (Hand.still, log SSTAP); the points go to their places at once (they are in the film).
python3 map_use.py <step> ...   hand/s<step>.txt (map_touch.py ... step <n>) -> hand/u<step>.txt + .json   (emulator plan clay-hand-u<step>); p<part>: hand/<part>.txt -> hand/p<part>.txt"""
import sys, os, json, re
import numpy as np
HAND = os.path.dirname(os.path.abspath(__file__)) + '/hand/'
MAT = ['Chrome', 'Brushed steel', 'Gold', 'Matte black', 'Red plastic', 'White plastic', 'Glow', 'Graphite', 'Blue glass', 'Bright white']   # MatRules.NAMES
UP = np.array((-.5, -.72, .5)) / np.linalg.norm((-.5, -.72, .5))
def fly(c, w, ms=700):
    D = w / .3727; u = np.array((0, 0, 1)) - UP[2] * UP; c = np.array(c, float) + u / np.linalg.norm(u) * .0587 * D; f = lambda v: ' '.join(f'{x:.2f}' for x in v); return f'fly {f(c + D * UP)} {f(c)} 45 {ms}'
BIG = ('hull', 'canopy', 'nacelle', 'nacelle2'); SHIP = 'fly -292.51 -638.33 513.12 166.13 22.11 54.48 45 700'
def onto(top, box, on, at={}):
    """The view for what is projected from the Front (or Top) plane: the place on the ship where [box] = u0 v0 u1 v1 lands, close, above the menu."""
    if on not in at: at[on] = np.loadtxt(f'{HAND}../set/{on}.pts')
    P = at[on]; u, v = (box[0] + box[2]) / 2, (box[1] + box[3]) / 2; P = P[P[:, 2] > 0] if top else P[P[:, 1] < 0]; w = 1 if top else 2
    q = P[np.argsort((P[:, 0] - u) ** 2 + (P[:, w] - v) ** 2)[:3]].mean(0); c = np.array((u, v, q[2]) if top else (u, q[1], v)); r = np.array((-.35, -.55, .76) if top else (-.3, -.62, -.72) if v < -5 and u > 60 else (-.35, -.86, .36)); r /= np.linalg.norm(r)   # the belly is seen from below
    D = max(95, 4.4 * max(box[2] - box[0], 1.2 * (box[3] - box[1])), (92 - q[2]) / r[2] if top else 0);   # above the sketch plane (z = 80): Project goes onto the side that is seen
    up = np.array((0, 0, 1)) - r[2] * r; c = c - up / np.linalg.norm(up) * .055 * D; f = lambda v: ' '.join(f'{x:.2f}' for x in v); return f'cam {f(c + D * r)} {f(c)} 45'
STILL0, STILL1 = 'still 0', 'still 1'
def use(name):
    """name: 'u63' <- s63 (one step), 'p5' <- 5 (a whole part)."""
    src = HAND + ('s' if name[0] == 'u' else '') + name[1:]
    L = open(src + '.txt').read().split('\n'); k = L.index('mark m1'); out = L[:k]; home = made = late = box = None; top = False; c = sz = None
    for pos, l in enumerate(L[k:], k):
        q = l.split(' ')
        if l.startswith('chip Front') or l.startswith('chip Top'): top = l.startswith('chip Top')
        if q[0] == 'frame': box = [float(x) for x in q[1:5]]
        if q[0] == 'cam' and any(x.startswith('chip Project') for x in L[pos:][:40]) and not any(x.startswith('say') for x in L[pos:][:next(i for i, x in enumerate(L[pos:]) if x.startswith('chip Project'))]):
            out.append(onto(top, box, next(x.split()[1] for x in L[pos:] if x.startswith('tapbody')))); continue
        if q[0] == 'zone' or q[0] == 'wait' and float(q[1]) > 1000: out.append('wait 600'); continue
        if q[0] == 'flat' or q[:2] == ['clay', 'points'] and len(q) > 2: continue   # the section on the drawing: the film has it
        if q[0] == 'fly': home = l
        if q[0] == 'fly' and out[-1] == 'wait 500' and out[-2] == 'clay all':
            if made: made = l
            else: late = l
            continue   # the turns are seen where the part is, the way there after X
        if l == 'byhand 1 1': out += [l, STILL1]; continue
        if l == 'byhand 0': out += ['ui-panel 1', 'clay points', 'wait 500'] * ('clay points' in L[pos:][:6]) + [STILL0, l]; continue   # the points are next: Points by touch too
        if l.startswith('touch shape'): out.append('clay put ' + ' '.join(q[4:])); continue
        if q[0] == 'touch' and q[1] in ('on', 'off'): out.append(l); continue
        if q[0] == 'box':
            w, d, h = q[1:4]; far = fly((20, 220, 15), 150)
            out += ['chip Rectangle', 'fold 0', 'maybe Change plane', 'chip Top (horizontal)', f'frame -10 190 {float(w) + 10:g} {210 + float(d):g}', 'tapplane 0,200', f'tapplane {w},{200 + float(d):g}', 'wait 500', 'fold 0', 'chip New body', 'chip Height *', f'keys {h}', 'chip Extrude*', 'wait 700', 'hide', far, 'chip Select', 'wait 500']; made = home; c = [float(w) / 2, 200 + float(d) / 2, float(h) / 2]; sz = [float(w), float(d), float(h)]; continue
        if q[0] == 'paint2':
            out += (['hide', SHIP, 'wait 1000'] if q[2] in BIG else []) + [f'tapbody {q[2]} 2 else', 'wait 500', 'chip Material', f'chip {MAT[int(q[1])]}', 'wait 600', 'chip Done', STILL0, l, STILL1]; continue
        if q[:2] == ['views', 'add']:   # Android's own file window is another app: the finger shows the button, the file comes by its name
            out += ['chip Line', 'fold 0', 'maybe Change plane', 'chip Top (horizontal)', 'fold 0', 'chip Views*', 'wait 500', 'hover Add drawing', 'hide', f'views add plan {q[3]}', 'views open', 'wait 700', f'chip {q[2].capitalize()}', 'wait 900']; continue
        if q[:2] == ['views', 'set']:
            out += ['chip Width *', f'keys {q[3]}', 'chip Across *', f'keys {q[4]}', 'chip Up *', f'keys {q[5]}', 'wait 600', 'chip Done', 'chip Select', STILL0, l, STILL1, 'hide', home, 'wait 600']; continue
        if q[0] == 'views' and q[1] in ('hide', 'show'):
            i = int(q[2]); W = q[1].capitalize()
            out += (['chip Line', 'fold 0', 'maybe Change plane', 'chip Top (horizontal)', 'fold 0', 'chip Views*', 'wait 500'] if i == 0 else []) + [f'chip {i + 1} {("Plan", "Front", "Side")[i]}', 'fold 0', f'chip {W}'] + (['wait 400', 'chip Done', 'chip Select'] if i == 2 else []) + [STILL0, l, STILL1]; continue
        if q[0] == 'mirror2': out += [f'tapbody {q[2]} 2 else', 'wait 400', 'chip Mirror', 'wait 400', 'chip Y', 'wait 900', 'chip Done', 'wait 2500', f'name last {q[1]}', 'hide', home, 'wait 800']; continue
        if q[0] == 'bool': out += [f'tapbody {q[2]} 2 else', 'wait 400', f'chip {q[1].capitalize()}', 'wait 500', f'tapbody {q[3]} else', 'wait 600', 'chip Done', 'wait 4000', 'hide', home, 'wait 800']; continue
        if q[0] == 'save': out += ['chip ⋮', 'hide', 'wait 1500', STILL0, l, 'ui-close', STILL1]; continue
        out.append(l)
        if q[0] == 'clay' and q[1] not in ('none',): out.append('wait 500')
        if late and l.startswith('clay at x'): out.append(late); late = None
        if made and q[0] == 'clay' and q[1] in ('size', 'at'): (sz if q[1] == 'size' else c)['xyz'.index(q[2])] = float(q[3])
        if q[0] == 'clay' and q[1] in ('size', 'at') and made: out += [made if q[1:3] == ['at', 'z'] else fly(c, max(90, 2.2 * max(sz)), 350)]
        if made and l.startswith('clay at z'): made = None
        if q[0] == 'clay' and q[1] in ('size', 'at', 'turn'): out += ['hide', 'ui-panel 0', 'wait 900', 'ui-panel 1', 'wait 200']   # the shape without the menu over it
    cap = json.load(open(src + '.json')); cap['plain'] = True; open(f'{HAND}{name}.txt', 'w').write('\n'.join(out)); json.dump(cap, open(f'{HAND}{name}.json', 'w'), ensure_ascii=False, indent=0); return len(out)
if __name__ == '__main__':
    for n in sys.argv[1:]: print(n, use(n if n[0] in 'up' else 'u' + n), 'lines')
