import json
from lib import *
from v_box_helpers import lerp
r=Rec(); S=r.ev
r.key('r'); r.drag('rc', lerp([120,505],[300,470],8),dt=10); r.key('e'); r.key('x'); r.drag('rc', lerp([330,700],[330,380],14),dt=10); r.wait(800)
A=S("__ss.contact().A"); a,b=A['a'],A['b']; print(A)
def setp(pk):
    S(f"void(()=>{{const s=__ss.getState();s.pockets={json.dumps(pk)};s.keepCam=true;__ss.setState(s);}})()"); r.wait(300)
def box(a,b):
    V=lambda i,j,k:[b[0] if i else a[0], b[1] if j else a[1], b[2] if k else a[2]]
    return [{'q':[V(1,0,0),V(1,1,0),V(1,1,1),V(1,0,1)],'n':[1,0,0]},{'q':[V(0,0,0),V(0,0,1),V(0,1,1),V(0,1,0)],'n':[-1,0,0]},{'q':[V(0,1,0),V(0,1,1),V(1,1,1),V(1,1,0)],'n':[0,1,0]},{'q':[V(0,0,0),V(1,0,0),V(1,0,1),V(0,0,1)],'n':[0,-1,0]},{'q':[V(0,0,1),V(1,0,1),V(1,1,1),V(0,1,1)],'n':[0,0,1]},{'q':[V(0,0,0),V(0,1,0),V(1,1,0),V(1,0,0)],'n':[0,0,-1]}]
side=box([b[0]-0.4,b[1]*0.5,a[2]],[b[0]+0.5,b[1]+1,b[2]])
top=box([a[0]+0.2,b[1]-0.3,a[2]+0.2],[b[0]-0.2,b[1]+3,b[2]-0.2])
r.ev("__ss.view(0.75,0.7,9)")
for n,pk in (('none',[]),('side',[side]),('top',[top]),('both',[side,top])):
    setp(pk); print(n, S("__ss.faces().length")); r.pg.screenshot(path=os.path.join(WORK,f'k_{n}.jpg'),type='jpeg',quality=60)
print(r.errs); r.close()
