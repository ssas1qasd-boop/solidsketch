import json
from lib import *
from v_box_helpers import lerp
r=Rec(); C='c'; S=r.ev
r.key('r'); r.drag('rc', lerp([120,505],[300,470],8),dt=10); r.key('e'); r.key('x'); r.drag('rc', lerp([330,700],[330,380],14),dt=10); r.wait(800)
r.ev("__ss.view(0.75,0.5,14)"); r.wait(300)
m=S("__ss.boxScreen()"); r.key('c'); r.drag(C, lerp(m,[m[0]+150,m[1]+90],20),dt=10,hold=60)
c=S("__ss.copyScreen(0)"); m=S("__ss.boxScreen()"); r.drag(C, lerp(c,[c[0]+1.5*(m[0]-c[0]),c[1]+1.5*(m[1]-c[1])],30),dt=10); r.wait(200)
print(S("JSON.stringify(__ss.contact())"))
for trial,(u,dx,dy) in enumerate([(1,0,-80),(1,0,80),(1,80,0),(1,-80,0)]):
    pin=S(f"__ss.boxScreen(1,1,0.6,0)")
    print('pin on copy?', S(f"__ss.copyIdx({pin[0]},{pin[1]})"))
    a=r.down(C,pin[0],pin[1]); r.wait(300)
    c=S("__ss.copyScreen(0)"); b=r.down(C,c[0],c[1]); r.wait(100)
    for k in range(1,21): r.E(C,'pointermove',b,c[0]+dx*k/20,c[1]+dy*k/20); r.wait(20)
    print(trial,'live', S("document.getElementById('st').textContent.slice(-25)"))
    r.pg.screenshot(path=os.path.join(WORK,f'h{trial}.jpg'),type='jpeg',quality=60)
    r.up(C,b); r.up(C,a); r.wait(300)
    print('  after', S("document.getElementById('st').textContent.slice(-25)"), S("JSON.stringify(__ss.contact().C[0].att)"))
print(r.errs); r.close()
