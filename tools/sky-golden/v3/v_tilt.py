import sys, os, json
sys.path.insert(0, '/home/claude/handoff/tools/sky-golden')
from lib import *
from v_box_helpers import lerp
r = Rec(); C = 'rc'
RA, RB = [150, 520], [270, 505]
def setup():
    r.load(); r.wait(200); r.key('r'); r.drag(C, lerp(RA, RB, 8), dt=10); r.wait(300)
def top():
    return r.ev("""(()=>{const s=__rv.getState();const t=s.extra[0].p.map(q=>[q[0],s.loft,q[2]]);return t.map(q=>__rv.proj(q));})()""")
setup(); r.start('46_tilt_loft')
r.cap('Tilt a profile', 'Copy the rectangle (C) and write Y: a straight loft')
r.W('C', ax=60, ay=770)
m = [(RA[0]+RB[0])/2, (RA[1]+RB[1])/2]
r.drag(C, lerp(m, [m[0]+70, m[1]+50], 14) + lerp([m[0]+70, m[1]+50], m, 14), dt=24, hold=100); r.wait(300)
r.W('Y', ax=60, ay=770)
r.drag(C, lerp([340, 660], [340, 440], 35), dt=26); r.wait(400)
r.ev("__rv.fit()"); r.wait(900)
T = top(); K = len(T)
mids = [[(T[k][0]+T[(k+1)%K][0])/2, (T[k][1]+T[(k+1)%K][1])/2] for k in range(K)]
h = min(range(K), key=lambda k: mids[k][0]); o = (h+2) % K
r.cap('Lift the lid', 'Hold one edge of the top: it turns blue and becomes the hinge')
a = r.down(C, *mids[h]); r.wait(1300)
r.cap('Lift the lid', 'Drag the far side up with another finger: the top tilts')
b = r.down(C, *mids[o]); r.wait(200)
x0, y0 = mids[o]
r.move(C, b, [[x0, y0-k*3] for k in range(1, 34)], dt=40); r.wait(700)
r.move(C, b, [[x0, y0-99-k*3] for k in range(1, 16)], dt=45); r.wait(900)
r.up(C, b, x0, y0-144); r.wait(200); r.up(C, a, *mids[h]); r.wait(500)
r.cap('Lift the lid', 'Turn the view: the loft now ends on a tilted profile')
q = r.down(C, 360, 300); r.move(C, q, [[360-k*6, 300+k*1.2] for k in range(1, 30)], dt=30); r.up(C, q, 186, 335); r.wait(900)
r.cap('Lift the lid', 'Snaps at 15°, 30°, 45°. Hold the same edge again to change it')
r.wait(1500)
print('tilt state', r.ev("__rv.getState().loft"))
r.stop(); r.close()
