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
r.drag(C, lerp([340, 660], [340, 520], 22), dt=12); r.wait(300)
r.ev("__rv.fit()"); r.wait(700)
def faces(): return r.ev("__rv.faceScr()")
def pick(kind):
    FF = faces(); F = [f for f in FF if f['front'] and f['kind'] == kind]
    if not F: print('PICK FAIL', kind, FF, r.ev("JSON.stringify(__rv.getState().loft)"))
    if kind == 'side': F.sort(key=lambda f: -f['c'][0])
    return F[0]['c']
def select(c):
    a = r.down(C, 60, 770); r.wait(500)
    for _ in range(2):
        i = r.down(C, *c); r.wait(60); r.up(C, i, c[0], c[1]); r.wait(120)
    r.wait(700); r.up(C, a, 60, 770); r.wait(500)
r.start('50_face_select')
r.cap('Select a face', 'Hold bottom-left as usual and double-tap a face: it turns blue')
c = pick('side'); select(c)
r.cap('Ex on the face', 'Write Ex and drag: the face moves out along its normal, the body follows')
r.W('Ex', ax=60, ay=770)
r.drag(C, lerp([330, 640], [330, 560], 26), dt=45); r.wait(800)
r.ev("__rv.fit()"); r.wait(600)
r.cap('Select another face', 'Double-tap the top face (finger held bottom-left)')
c = pick('top'); select(c)
r.cap('Move the face: M then V', 'Drag: the face slides in its own plane and pulls the shape with it')
r.W('M', ax=60, ay=770); r.W('V', ax=60, ay=770)
c = pick('top'); r.drag(C, [c] + [[c[0]-k*2.2, c[1]+k*0.3] for k in range(1, 30)], dt=45, hold=100); r.wait(800)
r.ev("__rv.fit()"); r.wait(600)
q = r.down(C, 360, 300); r.move(C, q, [[360-k*6, 300+k*1.0] for k in range(1, 30)], dt=30); r.up(C, q, 186, 330); r.wait(1500)
r.stop(); r.close()
