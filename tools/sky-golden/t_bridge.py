import json
from lib import *
from v_box_helpers import lerp
r=Rec(); C='c'; S=r.ev
r.key('r'); r.drag('rc', lerp([120,505],[300,470],8),dt=10); r.key('e'); r.key('x'); r.drag('rc', lerp([330,700],[330,380],14),dt=10); r.wait(800)
r.ev("__ss.view(0.75,0.5,16)"); r.wait(300)
m=S("__ss.boxScreen()"); r.key('c'); r.drag(C, lerp(m,[m[0]+150,m[1]+60],20),dt=10,hold=60); r.wait(300)
print(S("JSON.stringify(__ss.contact())"))
pin=S("__ss.boxScreen(0,1,0,0)"); print('pin copy?', S(f"__ss.copyIdx({pin[0]},{pin[1]})"))
c=S("__ss.copyScreen(0)")
a=r.down(C,*pin[:2]); r.wait(300); b=r.down(C,*c[:2]); r.wait(200)
print('st', S("document.getElementById('st').textContent.slice(-20)"))
for k in range(1,21):
    r.E(C,'pointermove',a,pin[0]-k*0.8,pin[1]-k*2); r.E(C,'pointermove',b,c[0]+k*0.8,c[1]-k*2); r.wait(20)
r.pg.screenshot(path=os.path.join(WORK,'b1.jpg'),type='jpeg',quality=65)
r.up(C,b); r.up(C,a); r.wait(300)
print('after', S("document.getElementById('st').textContent.slice(-24)"), len(S("__ss.getState().bridges")))
r.pg.screenshot(path=os.path.join(WORK,'b2.jpg'),type='jpeg',quality=65)
print(r.errs); r.close()
