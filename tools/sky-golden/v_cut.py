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

def press(frac, hold=800, n=25):
    A,B,at=st(); c=[(B['a'][i]+B['b'][i])/2 for i in range(3)]
    sc=S(f"__ss.projW({json.dumps(c)})")[:2]; d=[0,0,0]; d[at['ax']]=-at['sg']*frac*(B['b'][at['ax']]-B['a'][at['ax']])
    tg=S(f"__ss.projW({json.dumps([c[i]+d[i] for i in range(3)])})")[:2]
    i=r.down(C,*sc); r.wait(hold)
    for k in range(1,n+1): r.E(C,'pointermove',i,sc[0]+(tg[0]-sc[0])*k/n,sc[1]+(tg[1]-sc[1])*k/n); r.wait(35)
    r.wait(500); r.up(C,i,*tg); r.wait(700)
def orbit2(dx,dy=0,n=16):
    i=r.down(C,60,720); r.move(C,i,[[60+dx*k/n, 720+dy*k/n] for k in range(1,n+1)],30); r.up(C,i); r.wait(300)
r.start('37_push_cut')
r.cap('Push to cut','Copy (C) and push it against the body: it sticks')
r.W('C',ax=50,ay=790)
m=S("__ss.boxScreen()"); r.drag(C, lerp(m,[m[0]+150,m[1]+90],30),dt=24,hold=80); r.wait(300)
c=S("__ss.copyScreen(0)"); m=S("__ss.boxScreen()"); r.drag(C, lerp(c,[c[0]+1.5*(m[0]-c[0]),c[1]+1.5*(m[1]-c[1])],40),dt=24); r.wait(500)
A,B,at=st(); H=A['b'][1]-A['a'][1]
r.cap('Push to cut','Slide it up a little'); slide(0,H*0.55)
r.cap('Push to cut','Hold it still: it turns red. Then push it in and let go')
press(0.45)
print('pockets', len(S("__ss.getState().pockets")))
r.cap('Push to cut','The notch is carved; drag the copy round the corner to see it')
A,B,at=st(); j=2-at['ax']; cj=(B['a'][j]+B['b'][j])/2; Bj=B['b'][j]-B['a'][j]
slide((A['b'][j]-cj)+0.25*Bj,0); slide(0,-H*0.6); r.wait(900)
r.cap('Push to cut','Another notch, lower on this side: hold, push, let go')
slide(0,-H*0.1); press(0.35)
print('pockets', len(S("__ss.getState().pockets")))
r.cap('Push to cut','Lift it onto the top and turn the view: both notches are carved')
slide(0,H*1.4,n=40); r.wait(400)
for _ in range(5): orbit2(-70); r.wait(250)
r.wait(900)
r.stop(); print(r.errs); r.close()
