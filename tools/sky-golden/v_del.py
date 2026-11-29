import json, math
from lib import *
from v_box_helpers import lerp
r=Rec(); C='c'; S=r.ev
def empty(x,y): return x>10 and x<402 and y>90 and y<760 and not S(f"__ss.targetAt({x},{y})") and not S(f"__ss.hitAt({x},{y})")
def xdel(pt, size=56):
    spot=None
    for dx,dy in ((80,0),(-80-size,0),(0,90),(0,-90-size),(80,90),(-80-size,90),(80,-90-size),(-80-size,-90-size),(140,0),(-140-size,0)):
        ox,oy=pt[0]+dx,pt[1]+dy-(size/2 if dy==0 else 0)
        if all(empty(ox+u*size,oy+v*size) for u in (0,0.5,1) for v in (0,0.5,1)): spot=(ox,oy);break
    if not spot: print('no empty spot'); return
    ox,oy=spot
    a=r.down(C,*pt[:2]); r.wait(700)
    for st in ([[ox,oy],[ox+size,oy+size]],[[ox+size,oy],[ox,oy+size]]):
        pts=lerp(st[0],st[1],14); i=r.down(C,*pts[0]); r.move(C,i,pts[1:],22); r.up(C,i,*pts[-1]); r.wait(200)
    r.wait(300); r.up(C,a,*pt[:2]); r.wait(1300)
r.key('r'); r.drag('rc', lerp([120,505],[300,470],8),dt=10); r.key('e'); r.key('x'); r.drag('rc', lerp([330,700],[330,380],14),dt=10); r.wait(800)
r.ev("__ss.view(0.75,0.45,17)"); r.wait(300)
m=S("__ss.boxScreen()"); r.key('c'); r.drag(C, lerp(m,[m[0]+95,m[1]+40],20),dt=10,hold=60); r.wait(300)
pin=S("__ss.boxScreen(0,1,0,0.2)"); c=S("__ss.copyScreen(0)"); a=r.down(C,*pin[:2]); r.wait(300); b=r.down(C,*c[:2]); r.wait(200); r.up(C,b); r.up(C,a); r.wait(300)
r.start('40_delete')
r.cap('X = Delete','Hold a finger on the bridge, write X beside it')
bb=S("__ss.getState()")['bridges'][0]; mid=[(bb['a'][i]+bb['b'][i])/2 for i in range(3)]; bp=S(f"__ss.projW({json.dumps(mid)})")
xdel(bp)
r.cap('X = Delete','Same on the copy: hold it, write X')
xdel(S("__ss.copyScreen(0)"))
print('copies', len(S("__ss.getState()")['copies']))
r.cap('X = Delete','Delete the body itself: the copy takes its place')
r.W('C',ax=50,ay=790); m=S("__ss.boxScreen()"); r.drag(C, lerp(m,[m[0]+95,m[1]+40],30),dt=24,hold=80); r.wait(500)
xdel(S("__ss.boxScreen(0,1,0,0.1)"))
print('after', len(S("__ss.getState()")['copies']), S("__ss.contact().A"))
r.cap('X = Delete','Undo (two-finger tap) brings it back')
a=r.down(C,110,720); b=r.down(C,250,720); r.wait(90); r.up(C,a); r.up(C,b); r.wait(1500)
print('undo copies', len(S("__ss.getState()")['copies']))
r.stop(); print(r.errs); r.close()
