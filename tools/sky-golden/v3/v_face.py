import sys
sys.path.insert(0, '/home/claude/handoff/tools/sky-golden')
from lib import *
from v_box_helpers import lerp
r = Rec(); C = 'rc'
RA, RB = [150, 520], [270, 505]
r.load(); r.wait(200); r.key('r'); r.drag(C, lerp(RA, RB, 8), dt=10); r.wait(300)
r.W('C', ax=60, ay=770)
m = [(RA[0]+RB[0])/2, (RA[1]+RB[1])/2]
r.drag(C, lerp(m, [m[0]+70, m[1]+50], 14) + lerp([m[0]+70, m[1]+50], m, 14), dt=10, hold=100); r.wait(200)
r.W('Y', ax=60, ay=770)
r.drag(C, lerp([340, 660], [340, 500], 25), dt=12); r.wait(300)
r.ev("__rv.fit()"); r.wait(600)
def top(): return r.ev("__rv.topScr()")
T = top(); K = len(T)
mids = [[(T[k][0]+T[(k+1)%K][0])/2, (T[k][1]+T[(k+1)%K][1])/2] for k in range(K)]
h = min(range(K), key=lambda k: mids[k][0]); o = (h+2) % K
a = r.down(C, *mids[h]); r.wait(300); b = r.down(C, *mids[o]); r.wait(100)
x0, y0 = mids[o]; r.move(C, b, [[x0, y0-k*3] for k in range(1, 32)], dt=12); r.wait(200)
r.up(C, b, x0, y0-93); r.up(C, a, *mids[h]); r.wait(400)
r.ev("__rv.fit()"); r.wait(700)
r.start('47_draw_on_face')
r.cap('Draw on a face', 'The top of this loft is tilted. Write O...')
r.W('O', ax=60, ay=770)
T = top(); cx = sum(p[0] for p in T)/len(T); cy = sum(p[1] for p in T)/len(T)
r.cap('Draw on a face', '...and drag on the tilted face: the circle lies in the plane of that face')
r.drag(C, [[cx, cy]] + [[cx+k*1.4, cy+k*0.2] for k in range(1, 28)], dt=45, hold=150); r.wait(900)
r.cap('Loft from the face', 'Write Y and drag up: a neck grows from the tilted face to the circle')
r.W('Y', ax=60, ay=770)
r.drag(C, lerp([340, 640], [340, 470], 34), dt=40); r.wait(700)
r.ev("__rv.fit()"); r.wait(700)
r.cap('Loft from the face', 'Turn the view: the bottle neck follows the face it was drawn on')
q = r.down(C, 360, 300); r.move(C, q, [[360-k*6, 300+k*1.0] for k in range(1, 30)], dt=30); r.up(C, q, 186, 330); r.wait(1800)
r.stop(); r.close()
