import sys, math
from lib import *

r = Rec()
C = 'c'
P = lambda t: r.ev(f"__ss.P({t})")
Wd = lambda: r.ev("__ss.W()")
S = lambda js: r.ev(f"(()=>{{const s=__ss.getState();return {js}}})()")

def setup(view=(0.7, 0.35, 9)):
    r.load(); r.key('b'); r.wait(900)
    r.ev(f"__ss.view({view[0]},{view[1]},{view[2]})"); r.wait(200)

def circle(cx, cy, rad, turns, a0=0, n=None, sign=1):
    n = n or int(48*turns)
    return [[cx+rad*math.cos(a0+sign*2*math.pi*turns*k/n), cy+rad*math.sin(a0+sign*2*math.pi*turns*k/n)] for k in range(n+1)]

def lerp(a, b, n): return [[a[0]+(b[0]-a[0])*k/n, a[1]+(b[1]-a[1])*k/n] for k in range(n+1)]

def multi(fs, steps, dt=18):
    """fs: list of (id, start, end); move all together"""
    for k in range(1, steps+1):
        for i, a, b in fs: r.E(C, 'pointermove', i, a[0]+(b[0]-a[0])*k/steps, a[1]+(b[1]-a[1])*k/steps)
        r.wait(dt)

def spin():
    setup(); r.start('02_spin')
    r.cap('Spin', 'Hold a finger on empty space, then circle around the body with another finger')
    B = r.ev("__ss.screenBox()")
    a = r.down(C, 60, 760); r.wait(500)
    pts = circle(B['cx'], B['cy'], B['r']*1.25, 1.0, a0=math.pi*0.6)
    i = r.down(C, *pts[0]); r.move(C, i, pts[1:], 22); r.wait(300); r.up(C, i); r.wait(200); r.up(C, a)
    r.wait(600)
    print('spin deg', S("Math.round(s.spin*180/Math.PI)"))
    r.stop()

def bulge():
    setup(); r.start('03_bulge_bend')
    r.cap('Bulge / Bend', 'Pin the top and bottom ends with two fingers, touch the side with a third and drag sideways')
    p0, p1, pm, w = P(0), P(1), P(0.5), Wd()
    a = r.down(C, p0[0], p0[1]-6); b = r.down(C, p1[0], p1[1]+6); r.wait(400)
    c = r.down(C, pm[0]+w*0.6, pm[1]); r.wait(200)
    r.move(C, c, lerp([pm[0]+w*0.6, pm[1]], [pm[0]+w*0.6+90, pm[1]], 30), 25); r.wait(400)
    r.up(C, c); r.up(C, b); r.up(C, a); r.wait(600)
    r.cap('Bend', 'One end pinned: the body turns about it')
    p0 = P(0); pm = P(0.6)
    a = r.down(C, p0[0], p0[1]-6); r.wait(300)
    c = r.down(C, pm[0], pm[1]); r.move(C, c, lerp(pm, [pm[0]-80, pm[1]], 25), 25); r.wait(300); r.up(C, c); r.up(C, a)
    print('bulge off', S("Math.max(...s.off.map(o=>Math.abs(o[0])+Math.abs(o[2]||0))).toFixed(2)"))
    r.stop()

def twist():
    setup(); r.start('04_twist')
    r.cap('Twist', 'Hold a finger on the body (turns blue), draw circles on empty space around the top end')
    p = P(0.3); top = P(1)
    a = r.down(C, *p); r.wait(500)
    pts = circle(top[0], top[1], 75, 2.0)
    i = r.down(C, *pts[0]); r.move(C, i, pts[1:], 18); r.up(C, i); r.wait(300); r.up(C, a)
    print('twist', S("s.twTotal"))
    r.stop()

def neck():
    setup(); r.start('05_neck')
    r.cap('Neck', 'Two fingers on both sides at the same height: pinch in = waist, spread = belly')
    pm, w = P(0.5), Wd()
    a = r.down(C, pm[0]-w*0.7, pm[1]); b = r.down(C, pm[0]+w*0.7, pm[1]); r.wait(300)
    multi([(a, [pm[0]-w*0.7, pm[1]], [pm[0]-w*0.7+10, pm[1]]), (b, [pm[0]+w*0.7, pm[1]], [pm[0]+w*0.7-10, pm[1]])], 20, 30)
    r.wait(300); r.up(C, a); r.up(C, b); r.wait(500)
    pm = P(0.75)
    a = r.down(C, pm[0]-w*0.7, pm[1]); b = r.down(C, pm[0]+w*0.7, pm[1]); r.wait(300)
    multi([(a, [pm[0]-w*0.7, pm[1]], [pm[0]-w*0.7-30, pm[1]]), (b, [pm[0]+w*0.7, pm[1]], [pm[0]+w*0.7+30, pm[1]])], 20, 30)
    r.wait(300); r.up(C, a); r.up(C, b)
    print('neck scl', S("[Math.min(...s.scl),Math.max(...s.scl)].map(v=>v.toFixed(2))"))
    r.stop()

def bendpt():
    setup(); r.start('06_bend_from_point')
    r.cap('Bend from a point', 'Blue finger on the body, grab the top end with another finger and drag sideways')
    p = P(0.35); top = P(1)
    a = r.down(C, *p); r.wait(500)
    b = r.down(C, top[0], top[1]+5); r.wait(150)
    r.move(C, b, lerp([top[0], top[1]+5], [top[0]+120, top[1]+40], 35), 25); r.wait(400); r.up(C, b); r.up(C, a)
    print('bend', S("s.bendTot"))
    r.stop()

def taper():
    setup(); r.start('07_taper')
    r.cap('Taper', 'With the blue finger on the body, put two fingers on the top face: pinch = narrower')
    p = P(0.3); top = P(1)
    a = r.down(C, *p); r.wait(500)
    b = r.down(C, top[0]-7, top[1]); c = r.down(C, top[0]+7, top[1]+2); r.wait(200)
    multi([(b, [top[0]-7, top[1]], [top[0]-2, top[1]]), (c, [top[0]+7, top[1]+2], [top[0]+2, top[1]+2])], 20, 30)
    r.wait(400); r.up(C, b); r.up(C, c); r.up(C, a)
    print('taper scl', S("[s.scl[0],s.scl[s.scl.length-1]].map(v=>v.toFixed(2))"))
    r.stop()

def stretch():
    setup(); r.start('08_stretch')
    r.cap('Stretch', 'One finger on each end: spread = longer, pinch = shorter')
    p0, p1 = P(0), P(1)
    a = r.down(C, p0[0], p0[1]-5); b = r.down(C, p1[0], p1[1]+5); r.wait(300)
    multi([(b, [p1[0], p1[1]+5], [p1[0], p1[1]-90])], 30, 25)
    r.wait(400); r.up(C, b); r.up(C, a)
    print('Lc', S("s.Lc"))
    r.stop()

def round_():
    setup(); r.start('09_round')
    r.cap('Round', 'Double-tap the side, keep the second tap down and drag right')
    pm, w = P(0.5), Wd(); x, y = pm[0]+w*0.5, pm[1]
    i = r.down(C, x, y); r.wait(70); r.up(C, i, x, y); r.wait(120)
    i = r.down(C, x, y); r.wait(100); r.move(C, i, lerp([x, y], [x+130, y], 35), 25); r.wait(300); r.up(C, i)
    print('round', S("s.round"))
    r.stop()

def shell():
    setup((0.7, 0.6, 9)); r.start('10_shell')
    r.cap('Shell', 'Double-tap the top end and drag down: the body is hollowed, open at the top')
    t = P(1); x, y = t[0], t[1]+4
    i = r.down(C, x, y); r.wait(70); r.up(C, i, x, y); r.wait(120)
    i = r.down(C, x, y); r.wait(100); r.move(C, i, lerp([x, y], [x, y+60], 25), 25); r.wait(300); r.up(C, i)
    print('shell', S("s.shell"))
    r.stop()

def array():
    setup((0.7, 0.35, 14)); r.start('11_array')
    r.cap('Array', 'Three fingers on empty space, swipe together: copies along the swipe')
    st = [[60, 680], [100, 700], [140, 690]]
    ids = [r.down(C, *q) for q in st]; r.wait(150)
    multi([(i, q, [q[0]+200, q[1]-40]) for i, q in zip(ids, st)], 30, 25)
    r.wait(300); [r.up(C, i) for i in ids]
    print('arr', S("JSON.stringify(s.arr)"))
    r.stop()

def slice_():
    setup(); r.start('12_slice')
    r.cap('Slice', 'A fast straight swipe from empty space across the body to empty space cuts it')
    pm = P(0.55)
    pts=lerp([pm[0]-130, pm[1]+30], [pm[0]+130, pm[1]-30], 4)
    i=r.down(C,*pts[0]); r.move(C,i,pts[1:],0); r.up(C,i,*pts[-1]); r.wait(1200)
    r.cap('Slice','The same swipe again removes the cut')
    i=r.down(C,*pts[0]); r.move(C,i,pts[1:],0); r.up(C,i,*pts[-1])
    r.wait(900)
    print('cut', S("JSON.stringify(s.cut)"))
    r.stop()

def copy():
    setup((0.7, 0.35, 14)); r.start('13_copy')
    r.cap('C = Copy', 'Write C, then touch the body and drag a copy out of it')
    r.W('C', ax=60, ay=720); pm = P(0.5)
    r.drag(C, lerp(pm, [pm[0]+85, pm[1]+30], 30), dt=25, hold=100)
    r.wait(600)
    print('copies', r.ev("__ss.faces().length"))
    r.stop()

def plan():
    setup(); r.start('14_plan2d')
    r.cap('T = Top view (Plan 2D)', 'Write T, or orbit until you look from straight above')
    r.W('T', ax=60, ay=720); r.wait(1500)
    print('plan', r.ev("__ss.plan()"))
    r.stop()

def mirror():
    setup((0.7, 0.45, 18)); r.start('15_mirror')
    r.cap('Mirror: M then R', 'Write M, then R (a plane for a solid)')
    r.W('M', ax=60, ay=720); r.W('R', ax=60, ay=720)
    r.cap('Mirror: M then R', 'Drag a line on the ground: a vertical plane stands on it, the mirrored twin appears')
    p0=P(0); r.drag(C, lerp([p0[0]+75, p0[1]+70], [p0[0]+45, p0[1]-40], 30), dt=25); r.wait(500)
    print('mirror', S("JSON.stringify(s.mirror)"))
    r.stop()

def polar():
    setup((0.7, 0.7, 30)); r.start('16_polar_array')
    r.cap('A = Polar array', 'Write A, hold a finger on the ground (the centre), sweep around it')
    r.W('A', ax=60, ay=760)
    p0 = P(0); cx, cy = p0[0]+45, p0[1]+25
    a = r.down(C, cx, cy); r.wait(400)
    pts = circle(cx, cy, 100, 1.0, a0=math.pi*0.8)
    i = r.down(C, *pts[0]); r.move(C, i, pts[1:], 25); r.wait(300); r.up(C, i); r.up(C, a)
    print('polar', S("JSON.stringify(s.polar)"))
    r.stop()

def hole():
    setup((0.7, 0.75, 9)); r.start('17_hole')
    r.cap('Q = Hole', 'Write Q, then drag down: a round hole goes through the body')
    r.W('Q', ax=60, ay=760); t = P(0.6)
    r.drag(C, lerp([t[0]+120, t[1]-80], [t[0]+120, t[1]+90], 40), dt=25); r.wait(300)
    print('hole', S("s.hole"))
    r.stop()

def emboss():
    setup((0.7, 1.25, 6)); r.start('18_emboss')
    r.cap('I = Emboss', 'Write I, then draw on the top face: raised lines follow your stroke')
    r.W('I', ax=60, ay=760); t = P(1); w = Wd()
    pts = [[t[0]-w*0.75+w*1.5*k/40, t[1]+w*0.55*math.sin(k/40*2*math.pi)] for k in range(41)]
    r.drag(C, pts, dt=30); r.wait(500)
    r.cap('I = Emboss', 'Write any letter to finish')
    r.W('L', ax=60, ay=760); r.ev("__ss.view(1.0,0.95,6.5)"); r.wait(1200)
    print('emb', S("s.emb.length"))
    r.stop()

def wave():
    setup((0.7, 0.35, 11)); r.start('19_wave')
    r.cap('V = Wave', 'Write V, then draw a zigzag: more zigzags = more waves, wider = deeper')
    r.W('V', ax=60, ay=760)
    pts = []
    for k in range(7): pts += lerp([320+(22 if k % 2 else -22), 260+k*45], [320+(-22 if k % 2 else 22), 260+(k+1)*45], 6)[:-1]
    r.drag(C, pts, dt=18)
    print('wave', S("JSON.stringify(s.wave)"))
    r.stop()

def measure():
    setup((0.7, 0.55, 14)); r.start('20_measure')
    r.cap('D = Measure', 'Write D, then tap two points on the ground: distance in mm')
    r.W('D', ax=60, ay=760)
    for q in ([110, 620], [320, 560]):
        i = r.down(C, *q); r.wait(90); r.up(C, i, *q); r.wait(500)
    r.wait(800)
    r.stop()

def undo():
    setup((0.7, 0.35, 11)); r.ev("__undo.snap&&__undo.snap()")
    r.start('21_undo_redo')
    pm, w = P(0.5), Wd(); x, y = pm[0]+w*0.5, pm[1]
    r.cap('Undo / Redo', 'Make a change (Round)...')
    i = r.down(C, x, y); r.wait(70); r.up(C, i, x, y); r.wait(120)
    i = r.down(C, x, y); r.wait(100); r.move(C, i, lerp([x, y], [x+130, y], 30), 20); r.up(C, i); r.wait(500)
    r.cap('Undo / Redo', 'Tap with two fingers = Undo (or write U)')
    a = r.down(C, 120, 700); b = r.down(C, 260, 700); r.wait(90); r.up(C, a); r.up(C, b); r.wait(1300)
    r.cap('Undo / Redo', 'Tap with three fingers = Redo')
    ids = [r.down(C, *q) for q in ([110, 700], [200, 720], [290, 700])]; r.wait(90); [r.up(C, i) for i in ids]; r.wait(1300)
    r.cap('Undo / Redo', 'Write U = Undo')
    r.W('U', ax=60, ay=760); r.wait(600)
    print('round after', S("s.round"))
    r.stop()

ALL = [spin, bulge, twist, neck, bendpt, taper, stretch, round_, shell, array, slice_, copy, plan, mirror, polar, hole, emboss, wave, measure, undo]
sel = sys.argv[1:]
for f in ALL:
    if not sel or f.__name__.strip('_') in sel: f()
r.close()
