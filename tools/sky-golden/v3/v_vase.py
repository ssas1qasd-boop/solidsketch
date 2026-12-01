import sys
sys.path.insert(0, '/home/claude/handoff/tools/sky-golden')
from lib import *
from v_box_helpers import lerp
r = Rec(); C = 'rc'
RA, RB = [150, 560], [250, 545]
r.load(); r.wait(200); r.key('r'); r.drag(C, lerp(RA, RB, 8), dt=10); r.wait(300)
r.start('48_move_sketch_loft')
r.cap('Two different sections', 'A square on the ground. Write O and draw a circle beside it')
r.W('O', ax=60, ay=770)
cc = [320, 640]
r.drag(C, [cc] + [[cc[0]+k*2.2, cc[1]+k*0.3] for k in range(1, 20)], dt=30, hold=120); r.wait(600)
def sec(): return r.ev("__rv.secScr()")
def cen(P): return [sum(p[0] for p in P)/len(P), sum(p[1] for p in P)/len(P)]
S = sec(); c0 = cen(S[-1]); c1 = cen(S[0])
r.cap('Move a sketch: M then V', 'Drag the circle: free on its level, over the square')
r.W('M', ax=60, ay=770); r.W('V', ax=60, ay=770)
mid = [(c0[0]+c1[0])/2 + 25, (c0[1]+c1[1])/2 - 35]
r.drag(C, lerp(c0, mid, 12) + lerp(mid, c1, 12), dt=40, hold=120); r.wait(700)
r.cap('Lift it: M then V', 'Drag straight up, along z: the circle rises (0.1 mm steps)')
r.W('M', ax=60, ay=770); r.W('V', ax=60, ay=770)
S = sec(); c0 = cen(S[-1])
r.drag(C, [c0] + [[c0[0], c0[1]-k*5] for k in range(1, 40)], dt=40, hold=120); r.wait(800)
r.ev("__rv.fit()"); r.wait(700)
r.cap('Y = Loft', 'Write Y: one body from the square up to the circle')
r.W('Y', ax=60, ay=770); r.wait(900)
r.ev("__rv.fit()"); r.wait(700)
q = r.down(C, 360, 300); r.move(C, q, [[360-k*6, 300+k*1.0] for k in range(1, 30)], dt=30); r.up(C, q, 186, 330); r.wait(1500)
r.stop(); r.close()
