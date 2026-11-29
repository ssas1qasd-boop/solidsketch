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
r.start('35_contact')
r.cap('Two tubes','Write C and drag a copy out of the tube')
r.W('C',ax=50,ay=790)
m=S("__ss.boxScreen()"); r.drag(C, lerp(m,[m[0]+150,m[1]+90],30),dt=24,hold=80); r.wait(500)
r.cap('Solid contact','Push it back: it stops at the face and sticks (green), no passing through')
c=S("__ss.copyScreen(0)"); m=S("__ss.boxScreen()"); r.drag(C, lerp(c,[c[0]+1.5*(m[0]-c[0]),c[1]+1.5*(m[1]-c[1])],45),dt=24); r.wait(700)
print('stick', st()[2])
A,B,at=st(); H=A['b'][1]-A['a'][1]
def face_demo(name):
    A,B,at=st(); j=2-at['ax']; L=A['b'][j]-A['a'][j]
    r.cap(name,'Up and down on this side'); print('  ud',slide(0, H*0.45), slide(0, -H*0.45))
    r.cap(name,'Left and right on this side'); print('  lr',slide(L*0.35, 0), slide(-L*0.7, 0), slide(L*0.35,0), [round(v,2) for v in st()[1]['a']])
face_demo('Side 1')
for k,name in enumerate(('Side 2','Side 3','Side 4')):
    A,B,at=st(); j=2-at['ax']; cj=(B['a'][j]+B['b'][j])/2; Bj=B['b'][j]-B['a'][j]
    r.cap('Round the corner','Drag it past the corner: it goes round onto the next side and stays there')
    sg = 1 if (at['ax'],at['sg']) in ((0,1),(2,-1)) else -1
    res=slide(((A['b'][j]-cj)+0.25*Bj) if sg>0 else ((A['a'][j]-cj)-0.25*Bj), 0, n=30); print(name, at, '->', res)
    vis=S("__ss.faceVis()")
    if [res['ax'],res['sg']] not in vis:
        r.cap('Turn the view','One finger on empty space orbits round to see it')
        for _ in range(8):
            orbit(70)
            if [res['ax'],res['sg']] in S("__ss.faceVis()") and len(S("__ss.faceVis()"))==3: break
        orbit(40); print('  vis after orbit', [res['ax'],res['sg']] in S("__ss.faceVis()"))
    face_demo(name)
r.cap('Rest on the top','Lift it past the top end: it rests on the top base')
slide(0, H*1.2, n=40); print('top', st()[2])
r.stop(); print(r.errs); r.close()
