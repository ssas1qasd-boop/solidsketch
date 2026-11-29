import math, json
from lib import *
from v_box_helpers import lerp
r=Rec(); C='c'; S=r.ev
def st():
    d=S("__ss.contact()"); return d['A'], d['C'][0]['B'], d['C'][0]['att']
def slide(dj, dy, n=30, dt=30):
    A,B,at=st(); c=[(B['a'][i]+B['b'][i])/2 for i in range(3)]
    sc=S(f"__ss.projW({json.dumps(c)})"); h=S(f"__ss.grabAt({sc[0]},{sc[1]})") or c
    j=2-at['ax']; w=[0,0,0]; w[j]=dj; w[1]=dy
    pts=[S(f"__ss.projW({json.dumps([h[0]+w[0]*t/n, h[1]+w[1]*t/n, h[2]+w[2]*t/n])})")[:2] for t in range(n+1)]
    r.drag(C, pts, dt=dt); r.wait(350)
    return st()[2]
def orbit(dx, n=30):
    r.drag(C, [[60+dx*k/n, 720] for k in range(n+1)], dt=25); r.wait(300)
r.key('r'); r.drag('rc', lerp([120,505],[300,470],8),dt=10); r.key('e'); r.key('x'); r.drag('rc', lerp([330,700],[330,380],14),dt=10); r.wait(800)
r.ev("__ss.view(0.75,0.5,14)"); r.wait(300)

def hinge(pin, deg, steps=30):
    a=r.down(C,*pin[:2]); r.wait(500)
    c=S("__ss.copyScreen(0)"); b=r.down(C,*c[:2]); r.wait(150)
    u=S("__ss.hingeU()"); print('hingeU',u)
    if not u: r.up(C,b); r.up(C,a); return
    L=u[2]*math.radians(deg)
    for k in range(1,steps+1): r.E(C,'pointermove',b,c[0]+u[0]*L*k/steps,c[1]+u[1]*L*k/steps); r.wait(45)
    r.wait(600); r.up(C,b); r.wait(150); r.up(C,a); r.wait(700)
def tap2():
    a=r.down(C,110,720); b=r.down(C,250,720); r.wait(90); r.up(C,a); r.up(C,b); r.wait(1200)
r.start('38_hinge')
r.cap('Hinge','Copy (C) and push it against the body: it sticks')
r.W('C',ax=50,ay=790)
m=S("__ss.boxScreen()"); r.drag(C, lerp(m,[m[0]+150,m[1]+90],30),dt=24,hold=80); r.wait(300)
c=S("__ss.copyScreen(0)"); m=S("__ss.boxScreen()"); r.drag(C, lerp(c,[c[0]+1.5*(m[0]-c[0]),c[1]+1.5*(m[1]-c[1])],40),dt=24); r.wait(600)
r.cap('Hinge on the top edge','Hold a finger on the top of the body, next to the copy...')
r.wait(600)
r.cap('Hinge on the top edge','...and drag the copy with another finger: it swings about that edge')
hinge(S("__ss.boxScreen(1,1,0.6,0)"), 90)
print('after1', S("document.getElementById('st').textContent.slice(-14)"))
r.wait(800)
r.cap('Undo','Two-finger tap = Undo: the copy is back on the face'); tap2()
print('att', S("JSON.stringify(__ss.contact().C[0].att)"))
r.cap('Hinge on a side edge','Turn the view, hold a finger on the side next to the copy')
i=r.down(C,60,720); r.move(C,i,[[60+5*k,720] for k in range(1,15)],30); r.up(C,i); r.wait(500)
print('vis', S("__ss.faceVis()"), S("__ss.copyIdx(*__ss.boxScreen(2,1,0.7,0).slice(0,2))") if False else '')
pin=S("__ss.boxScreen(2,1,0.7,0)"); print('pin on copy', S(f"__ss.copyIdx({pin[0]},{pin[1]})"))
r.cap('Hinge on a side edge','Drag the copy: it swings like a door')
hinge(pin, 90)
print('after2', S("document.getElementById('st').textContent.slice(-14)"))
r.wait(1200)
r.stop(); print(r.errs); r.close()
