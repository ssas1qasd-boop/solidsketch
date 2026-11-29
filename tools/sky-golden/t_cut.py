import json, math, time
from lib import *
from v_box_helpers import lerp
r=Rec(); C='c'; S=r.ev
r.key('r'); r.drag('rc', lerp([120,505],[300,470],8),dt=10); r.key('e'); r.key('x'); r.drag('rc', lerp([330,700],[330,380],14),dt=10); r.wait(800)
r.ev("void(()=>{const s=__ss.getState();s.shell=0.18;s.keepCam=true;__ss.setState(s);})()")
r.ev("__ss.view(0.75,0.5,14)"); r.wait(300)
m=S("__ss.boxScreen()"); r.key('c'); r.drag(C, lerp(m,[m[0]+150,m[1]+90],20),dt=10,hold=60)
c=S("__ss.copyScreen(0)"); m=S("__ss.boxScreen()"); r.drag(C, lerp(c,[c[0]+1.5*(m[0]-c[0]),c[1]+1.5*(m[1]-c[1])],30),dt=10); r.wait(200)
print(S("JSON.stringify(__ss.contact().C[0].att)"), 'faces', S("__ss.faces().length"))
c=S("__ss.copyScreen(0)"); i=r.down(C,*c[:2]); r.wait(700)
print('state', S("document.getElementById('st').textContent.slice(-30)"))
m=S("__ss.boxScreen()")
for k in range(1,21): r.E(C,'pointermove',i,c[0]+(m[0]-c[0])*0.6*k/20,c[1]+(m[1]-c[1])*0.6*k/20); r.wait(20)
r.pg.screenshot(path=os.path.join(WORK,'cut1.jpg'),type='jpeg',quality=70)
t=time.time(); r.up(C,i,0,0); r.wait(300)
print('st', S("document.getElementById('st').textContent.slice(-40)"), 'faces', S("__ss.faces().length"), 'pockets', len(S("__ss.getState().pockets")))
print('build ms', S("(()=>{const t=performance.now();for(let i=0;i<5;i++)__ss.faces();return (performance.now()-t)/5})()"))
r.pg.screenshot(path=os.path.join(WORK,'cut2.jpg'),type='jpeg',quality=70)
# move the copy away to see the pocket
c=S("__ss.copyScreen(0)"); r.drag(C, lerp(c,[c[0],c[1]-200],20),dt=10); r.wait(300)
for i,(y,pt) in enumerate([(0.2,0.3),(1.2,0.3),(0.75,1.2)]):
    r.ev(f"__ss.view({y},{pt},9)"); r.wait(400); r.pg.screenshot(path=os.path.join(WORK,f'cv{i}.jpg'),type='jpeg',quality=70)
print(r.errs); r.close()
