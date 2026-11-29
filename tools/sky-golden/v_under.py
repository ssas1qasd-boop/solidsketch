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
r.ev("void(()=>{const s=__ss.getState();s.shell=0.18;s.keepCam=true;__ss.setState(s);})()")
r.ev("__ss.view(0.75,0.5,14)"); r.wait(300)

def slide3(w, n=30, dt=30):
    A,B,at=st(); c=[(B['a'][i]+B['b'][i])/2 for i in range(3)]
    sc=S(f"__ss.projW({json.dumps(c)})"); h=S(f"__ss.grabAt({sc[0]},{sc[1]})") or c
    pts=[S(f"__ss.projW({json.dumps([h[0]+w[0]*t/n, h[1]+w[1]*t/n, h[2]+w[2]*t/n])})")[:2] for t in range(n+1)]
    r.drag(C, pts, dt=dt); r.wait(400); return st()[2]
r.start('36_under')
r.cap('Two tubes','Copy (C), push it against the tube: it sticks')
r.W('C',ax=50,ay=790)
m=S("__ss.boxScreen()"); r.drag(C, lerp(m,[m[0]+150,m[1]+60],30),dt=24,hold=80); r.wait(400)
c=S("__ss.copyScreen(0)"); m=S("__ss.boxScreen()"); r.drag(C, lerp(c,[c[0]+1.5*(m[0]-c[0]),c[1]+1.5*(m[1]-c[1])],40),dt=24); r.wait(600)
print('stick', st()[2])
A,B,at=st(); H=A['b'][1]-A['a'][1]
r.cap('Turn the view','Look from lower down')
p0=S("__ss.view().pitch") if False else None
r.drag(C, [[60, 640-k*3] for k in range(31)], dt=25); r.wait(400)
r.cap('Slide down','Drag it down the face...'); print(slide(0,-H*0.6))
r.cap('Under the bottom','...past the bottom end: it goes right under the body')
print('under', slide(0,-H*0.6)); r.wait(500)
A,B,at=st(); print([round(v,2) for v in B['a']],[round(v,2) for v in B['b']])
r.cap('Under the bottom','Move it under the body')
Lx=A['b'][0]-A['a'][0]; Lz=A['b'][2]-A['a'][2]
print(slide3([-Lx*0.3,0,0])); print(slide3([0,0,Lz*0.3]))
r.cap('Back onto a side','Past an edge it goes over to that side, then slide it up')
print('edge', slide3([0,0,Lz*1.2]))
print('up', slide(0,H*0.5))
r.stop(); print(r.errs); r.close()
