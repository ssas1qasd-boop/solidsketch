from lib import *
from v_box_helpers import lerp
r=Rec(); C='c'; S=r.ev
r.key('r'); r.drag('rc', lerp([120,505],[300,470],8),dt=10); r.key('e'); r.key('x'); r.drag('rc', lerp([330,700],[330,380],14),dt=10); r.wait(800)
r.ev("__ss.view(0.75,0.42,15)"); r.wait(300); print('vis',S("__ss.faceVis()"))
m=S("__ss.boxScreen()"); r.key('c'); r.drag(C, lerp(m,[m[0]+150,m[1]+70],20),dt=10,hold=60)
c=S("__ss.copyScreen(0)"); r.drag(C, lerp(c,[c[0]-260,c[1]-110],30),dt=10); r.wait(200)
print(S("JSON.stringify(__ss.contact().C[0].att)"))
for ax,sg in S("__ss.faceVis()"):
    t=S(f"__ss.boxScreen({ax},{sg},-0.6,0.3)"); print("tap",ax,sg,S(f"__ss.copyIdx({t[0]},{t[1]})"))
    i=r.down(C,t[0],t[1]); r.wait(80); r.up(C,i,t[0],t[1]); r.wait(900)
    print(' ->', S("JSON.stringify(__ss.contact().C[0].att)"))
print(r.errs); r.close()
