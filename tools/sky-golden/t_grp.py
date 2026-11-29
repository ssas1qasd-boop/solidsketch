import json, math
from lib import *
from v_box_helpers import lerp
r=Rec(); C='c'; S=r.ev
r.key('r'); r.drag('rc', lerp([150,500],[250,490],8),dt=10); r.key('e'); r.key('x'); r.drag('rc', lerp([330,700],[330,520],14),dt=10); r.wait(800)
r.ev("__ss.view(0.75,0.55,22)"); r.wait(300)
m=S("__ss.boxScreen()"); r.key('c'); r.drag(C, lerp(m,[m[0]+80,m[1]+40],20),dt=10,hold=60); r.wait(200)
pin=S("__ss.boxScreen()"); print('pin copy?', S(f"__ss.copyIdx({pin[0]},{pin[1]})"), 'onBody', S(f"__ss.onBody({pin[0]},{pin[1]})"))
a=r.down(C,*pin[:2]); r.wait(500); c=S("__ss.copyScreen(0)"); print('c', c[:2], S(f"__ss.copyIdx({c[0]},{c[1]})"))
b=r.down(C,*c[:2]); r.wait(60); print('st', S("document.getElementById('st').textContent.slice(-30)")); r.up(C,b,*c[:2]); r.wait(300); r.up(C,a); r.wait(300)
print('grp', [cp.get('grp') for cp in S("__ss.getState()")['copies']], S("document.getElementById('st').textContent.slice(-30)"))
r.close()
