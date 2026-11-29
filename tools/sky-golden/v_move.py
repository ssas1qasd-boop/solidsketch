import math, json, sys
from lib import *
from v_box_helpers import lerp
REC = len(sys.argv) > 1
r=Rec(); C='c'; S=r.ev
def P(w): return S(f"__ss.projW({json.dumps(w)})")[:2]
def cbox(i=0):
    B=S("__ss.contact()")['C'][i]['B']; return B
def ccen(i=0):
    B=cbox(i); return [(B['a'][k]+B['b'][k])/2 for k in range(3)]
def mbox(): return S("__ss.contact()")['A']
def mcen():
    A=mbox(); return [(A['a'][k]+A['b'][k])/2 for k in range(3)]
def free_dir(o):
    p0=P(o); ds=[]
    for k in range(3):
        e=[0,0,0]; e[k]=1; p1=P([o[i]+e[i] for i in range(3)]); v=[p1[0]-p0[0],p1[1]-p0[1]]; l=math.hypot(*v) or 1; ds.append([v[0]/l,v[1]/l])
    best=None
    for a in range(0,360,5):
        d=[math.cos(math.radians(a)),math.sin(math.radians(a))]
        m=min(math.degrees(math.acos(min(1,abs(d[0]*v[0]+d[1]*v[1])))) for v in ds)
        if best is None or m>best[0]: best=(m,d)
    return best[1]
def drag_world(o, w, n=40, dt=24):
    pts=[P([o[i]+w[i]*t/n for i in range(3)]) for t in range(n+1)]; r.drag(C, pts, dt=dt, hold=40); r.wait(400)
def drag_screen(o, d, L, n=40, dt=24):
    s=P(o); pts=[[s[0]+d[0]*L*t/n, s[1]+d[1]*L*t/n] for t in range(n+1)]; r.drag(C, pts, dt=dt, hold=40); r.wait(400)
r.key('r'); r.drag('rc', lerp([150,505],[250,480],8),dt=10); r.key('e'); r.key('x'); r.drag('rc', lerp([330,700],[330,470],14),dt=10); r.wait(800)
r.ev("__ss.view(0.75,0.55,11)"); r.wait(300)
r.W('C',ax=50,ay=790)
m=S("__ss.boxScreen()"); r.drag(C, lerp(m,[m[0]+70,m[1]+40],30),dt=20,hold=80); r.wait(500)
if REC: r.start('45_move')
def show(t): print(t, 'copy', [round(v,2) for v in cbox()['a']], 'main', [round(v,2) for v in mbox()['a']], S("__ss.contact()")['C'][0]['att'])
show('start')
r.cap('Move a copy freely','Drag in any direction that is not along an axis: it moves on its level, parallel to the grid')
o=ccen(); d=free_dir(o); drag_screen(o,d,45); show('free')
r.cap('Along an axis','Drag parallel to an axis: it snaps to that axis (x here)')
o=ccen(); drag_world(o,[-0.8,0,0]); show('x')
r.cap('Lift','Drag along the up axis: it rises in steps of 0.01')
o=ccen(); drag_world(o,[0,1.27,0]); show('up')
r.cap('Free on the new level','Any other direction now moves it on that level')
o=ccen(); d=free_dir(o); drag_screen(o,[-d[0],-d[1]],40); show('free2')
r.cap('Move the body','Write M then V, then drag the body itself')
r.W('M',ax=50,ay=790); r.W('V',ax=50,ay=790)
o=mcen(); drag_world(o,[0,0,-0.8]); show('main z')
o=mcen(); d=free_dir(o); drag_screen(o,[-d[0],-d[1]],35); show('main free')
r.cap('It stops at the copy and sticks','Bodies never pass through each other')
cc=ccen(); mc=mcen(); drag_world(mc,[ (cc[0]-mc[0])*1.5, 0, (cc[2]-mc[2])*1.5 ], n=50); show('main hit')
if REC: r.stop()
print('errs', r.errs); r.close()
