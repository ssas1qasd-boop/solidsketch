import json, math
from lib import *
from v_box_helpers import lerp
r=Rec(); C='c'; S=r.ev
r.key('r'); r.drag('rc', lerp([120,505],[300,470],8),dt=10); r.key('e'); r.key('x'); r.drag('rc', lerp([330,700],[330,380],14),dt=10); r.wait(800)
r.ev("__ss.view(0.75,0.45,17)"); r.wait(300)
def bridge(dy_up, spread, steps=30):
    pin=S("__ss.boxScreen(0,1,0,0.2)"); c=S("__ss.copyScreen(0)")
    a=r.down(C,*pin[:2]); r.wait(400); b=r.down(C,*c[:2]); r.wait(600)
    for k in range(1,steps+1):
        t=k/steps; r.E(C,'pointermove',a,pin[0]-spread*t/2,pin[1]+dy_up*t); r.E(C,'pointermove',b,c[0]+spread*t/2,c[1]+dy_up*t); r.wait(40)
    r.wait(700); r.up(C,b); r.wait(100); r.up(C,a); r.wait(900)
r.start('39_bridge')
r.cap('Bridge','Copy (C) and drag it out, leaving a gap')
r.W('C',ax=50,ay=790)
m=S("__ss.boxScreen()"); r.drag(C, lerp(m,[m[0]+95,m[1]+40],30),dt=24,hold=80); r.wait(500)
r.cap('Bridge','One finger on the body, one on the copy: a strut spans the gap')
r.cap('Bridge','Move both fingers up to raise it, apart to make it thicker; let go')
bridge(-45, 40)
print('b1', S("document.getElementById('st').textContent.slice(-18)"))
r.cap('Bridge','Again lower down, fingers closer = a thinner strut')
bridge(45, -30)
print('b2', S("document.getElementById('st').textContent.slice(-18)"), len(S("__ss.getState().bridges")))
r.cap('Bridge','Both struts are kept (and go into the STL)')
i=r.down(C,60,720); r.move(C,i,[[60+8*k,720-3*k] for k in range(1,15)],35); r.up(C,i); r.wait(1500)
r.stop(); print(r.errs); r.close()
