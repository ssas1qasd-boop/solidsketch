import sys, math
from lib import *
from v_box_helpers import circle, lerp

r = Rec()
C = 'rc'
RA, RB = [130, 505], [285, 490]          # rectangle corners on screen

def setup(rect=True, a=None, b=None):
    r.load(); r.wait(200)
    if rect:
        r.key('r'); r.drag(C, lerp(a or RA, b or RB, 8), dt=10); r.wait(300)

def mid(): return [(RA[0]+RB[0])/2, (RA[1]+RB[1])/2]

def axis_line():
    a, b = [50, 645], [265, 532]
    r.W('L', ax=60, ay=770)
    r.drag(C, lerp(a, b, 30), dt=22); r.wait(300)
    m = [(a[0]+b[0])/2, (a[1]+b[1])/2]
    # find the axis on screen near the middle of the drawn line
    for dy in range(0, 40, 2):
        for s in (1, -1):
            q = [m[0], m[1]+s*dy]
            if r.ev(f"__rv.hitAt({q[0]},{q[1]})"): return q, a, b
    return m, a, b

def st(js): return r.ev(f"(()=>{{const s=__rv.getState();return {js}}})()")

def rect():
    setup(False); r.start('22_rectangle')
    r.cap('R = Rectangle', 'Hold one finger still, write R beside it')
    r.W('R', ax=60, ay=770)
    r.cap('R = Rectangle', 'Drag on the ground from corner to corner: size shows and snaps to the grid')
    r.drag(C, lerp(RA, RB, 30), dt=30); r.wait(600)
    print('rect', st("JSON.stringify(s.rect)"))
    r.stop()

def extrude():
    setup(); r.start('23_extrude')
    r.cap('Ex = Extrude', 'Write E then x')
    r.W('Ex', ax=60, ay=770, s=70)
    r.cap('Ex = Extrude', 'Touch the screen and drag up: the face rises into a body')
    r.drag(C, lerp([330, 640], [330, 470], 35), dt=28); r.wait(1300)
    r.cap('Ex = Extrude', 'It is now a Sky body: Spin, Twist, Bend... all work on it')
    B = r.ev("__ss.screenBox()")
    a = r.down('c', 50, 790); r.wait(500)
    pts = circle(B['cx'], B['cy'], B['r']*1.2, 1.0, a0=math.pi*0.6)
    i = r.down('c', *pts[0]); r.move('c', i, pts[1:], 22); r.wait(200); r.up('c', i); r.wait(200); r.up('c', a)
    print('spin', r.ev("__ss.getState().spin"))
    r.stop()

def revolve():
    setup(); r.start('24_revolve')
    r.cap('Revolve', 'Write L, draw the axis line on the ground beside the rectangle')
    q, a, b = axis_line()
    r.cap('Revolve', 'Hold a finger on the axis (turns blue), draw circles on empty space: a full circle = 360°')
    h = r.down(C, *q); r.wait(450)
    pts = circle(q[0], q[1], 140, 1.0, a0=-math.pi/2)
    i = r.down(C, *pts[0]); r.move(C, i, pts[1:], 22); r.wait(300); r.up(C, i); r.wait(150); r.up(C, h); r.wait(400)
    r.ev("__rv.fit()"); r.wait(800)
    print('alpha', st("s.alpha"))
    r.stop()

def helical():
    setup(); r.start('25_helical')
    r.cap('Helical', 'Draw the axis (L), hold it, circle with another finger...')
    q, a, b = axis_line()
    r.cap('Helical', '...and slide the blue finger along the axis while turning: spring / thread')
    h = r.down(C, *q); r.wait(450)
    pts = circle(q[0], q[1], 140, 3.0, a0=-math.pi/2, n=144)
    d = [(b[0]-a[0]), (b[1]-a[1])]; L = math.hypot(*d); d = [d[0]/L, d[1]/L]
    i = r.down(C, *pts[0])
    for k, p in enumerate(pts[1:], 1):
        r.E(C, 'pointermove', i, *p)
        if k > 30 and k % 3 == 0:
            s = (k-30)/(len(pts)-30)*200
            r.E(C, 'pointermove', h, q[0]+d[0]*s, q[1]+d[1]*s)
        r.wait(16)
    r.wait(300); r.up(C, i); r.wait(150); r.up(C, h); r.wait(400)
    r.ev("__rv.fit()"); r.wait(900)
    print('helical', st("JSON.stringify({a:s.alpha,h:s.hgt})"))
    r.stop()

def copyrect():
    setup(); r.start('26_copy_rectangle')
    r.cap('C = Copy', 'Write C, touch the rectangle and drag a copy out of it')
    r.W('C', ax=60, ay=770)
    m = mid(); r.drag(C, lerp(m, [m[0]+90, m[1]+80], 30), dt=26, hold=100); r.wait(600)
    print('extra', st("s.extra.length"))
    r.stop()

def mirror2d():
    setup(); r.start('27_mirror_2d')
    r.cap('Mirror: M then L', 'Write M, then L (a line for a 2D sketch)')
    r.W('M', ax=60, ay=770); r.W('L', ax=60, ay=770)
    r.cap('Mirror: M then L', 'Draw a line on the ground: the rectangle is mirrored across it')
    r.drag(C, lerp([110, 585], [310, 572], 30), dt=24); r.wait(700)
    print('extra', st("s.extra.length"))
    r.stop()

def sweep():
    setup(a=[185,505], b=[225,500]); r.start('28_sweep')
    r.cap('Sweep: W then L', 'Write W, then L for the path')
    r.W('W', ax=60, ay=770); r.W('L', ax=60, ay=770)
    r.cap('Sweep: W then L', 'Draw a path on the ground: the rectangle is carried along it')
    pts = [[60+k*11, 650-70*math.sin(k/5)] for k in range(30)]
    r.drag(C, pts, dt=26); r.wait(500)
    r.ev("__rv.fit()"); r.wait(900)
    print('sweep', len(st("s.sweep||[]")))
    r.stop()

def loft():
    setup(); r.start('29_loft')
    r.cap('Y = Loft', 'Copy the rectangle (C) and place it...')
    r.W('C', ax=60, ay=770)
    m = mid(); r.drag(C, lerp(m, [m[0]+60, m[1]+40], 25), dt=26, hold=100); r.wait(400)
    r.cap('Y = Loft', '...then write Y and drag up: a body from the rectangle to the lifted copy')
    r.W('Y', ax=60, ay=770)
    r.drag(C, lerp([330, 660], [330, 480], 35), dt=28); r.wait(500)
    r.ev("__rv.fit()"); r.wait(900)
    print('loft', st("JSON.stringify(s.loft)"))
    r.stop()

def save():
    setup(False); r.key('b'); r.wait(800); r.ev("__ss.view(0.7,0.35,11)")
    p = r.ev("__ss.P(0.3)"); top = r.ev("__ss.P(1)")
    a = r.down('c', *p); r.wait(400)
    pts = circle(top[0], top[1], 70, 1.0); i = r.down('c', *pts[0]); r.move('c', i, pts[1:], 5); r.up('c', i); r.up('c', a); r.wait(300)
    r.start('30_save_open_stl')
    r.cap('S = Save', 'Write S: the shape is saved to your account')
    r.W('S', ax=60, ay=770); r.wait(500)
    r.cap('N = New', 'Write N: start again on an empty screen')
    r.W('N', ax=60, ay=770); r.wait(500)
    r.cap('G = Open saved', 'Write G: pick a saved shape')
    r.W('G', ax=60, ay=770); r.wait(1200)
    bb = r.ev("(()=>{const e=[...document.querySelectorAll('#'+document.querySelector('.gh').parentElement.id+' *')].find(x=>x.children.length&&/Box/.test(x.textContent)&&x.getBoundingClientRect().width<200);const b=e.getBoundingClientRect();window._g=e;return [b.x+b.width/2,b.y+b.height/2-15]})()")
    r.cap('G = Open saved', 'Tap the shape to open it')
    i = r.down(C, *bb); r.wait(150); r.ev("_g.click()"); r.up(C, i, *bb); r.wait(1500)
    r.cap('P = STL', 'Write P: after 2 s an STL file for 3D printing goes to Downloads')
    r.W('P', ax=60, ay=770); r.wait(2600)
    r.stop()

ALL = [rect, extrude, revolve, helical, copyrect, mirror2d, sweep, loft, save]
sel = sys.argv[1:]
for f in ALL:
    if not sel or f.__name__ in sel: f()
r.close()
