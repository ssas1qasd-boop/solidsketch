import json, math
from lib import *
from v_box_helpers import lerp, circle
r=Rec(); C='c'; S=r.ev
r.key('r'); r.drag('rc', lerp([150,500],[250,490],8),dt=10); r.key('e'); r.key('x'); r.drag('rc', lerp([330,700],[330,520],14),dt=10); r.wait(800)
r.ev("__ss.view(0.75,0.55,22)"); r.wait(300)
m=S("__ss.boxScreen()"); r.key('c'); r.drag(C, lerp(m,[m[0]+80,m[1]+40],20),dt=10,hold=60); r.wait(200)
m=S("__ss.boxScreen()"); r.key('c'); r.drag(C, lerp(m,[m[0]-80,m[1]+50],20),dt=10,hold=60); r.wait(300)
r.start('44_group')
r.cap('Group','Hold the body, tap a copy with another finger: it joins the group')
pin=S("__ss.boxScreen(0,1,0,0.2)")
a=r.down(C,*pin[:2]); r.wait(500); c=S("__ss.copyScreen(0)"); b=r.down(C,*c[:2]); r.wait(120); r.up(C,b,*c[:2]); r.wait(700); r.up(C,a); r.wait(900)
print('grp', [cp.get('grp') for cp in S("__ss.getState()")['copies']])
r.cap('Group','Drag a copy of the group: the body and the copy move together; the other copy stays')
c=S("__ss.copyScreen(0)"); r.drag(C, lerp(c,[c[0]+60,c[1]+70],40),dt=30,hold=50); r.wait(700)
print('org moved', S("__ss.getState()")['org'])
r.cap('Group','Spin turns the whole group')
B=S("__ss.screenBox()"); an=r.down(C,40,800); r.wait(500)
pts=circle(B['cx'],B['cy'],B['r']*1.6,0.5,a0=math.pi*0.7); i=r.down(C,*pts[0]); r.move(C,i,pts[1:],30); r.up(C,i); r.wait(200); r.up(C,an); r.wait(800)
r.cap('Group','Hold the body and tap the copy again: it leaves the group')
pin=S("__ss.boxScreen(0,1,0,0.2)"); a=r.down(C,*pin[:2]); r.wait(500); c=S("__ss.copyScreen(0)"); b=r.down(C,*c[:2]); r.wait(120); r.up(C,b,*c[:2]); r.wait(700); r.up(C,a); r.wait(1200)
print('grp', [cp.get('grp') for cp in S("__ss.getState()")['copies']])
r.stop(); print(r.errs); r.close()
