import json, math, time
from lib import *
from v_box_helpers import lerp
r=Rec(); C='c'; S=r.ev
r.key('r'); r.drag('rc', lerp([120,505],[300,470],8),dt=10); r.key('e'); r.key('x'); r.drag('rc', lerp([330,700],[330,380],14),dt=10); r.wait(800)
r.ev("void(()=>{const s=__ss.getState();s.shell=0.2;s.keepCam=true;__ss.setState(s);})()")
r.ev("__ss.view(0.75,0.5,10)"); r.wait(300)
r.start('43_section')
r.cap('Section view','Hold a finger on empty space, draw one straight line across the bodies')
m=S("__ss.boxScreen()")
a0=[m[0]-130,m[1]+10]; b0=[m[0]+130,m[1]-10]
an=r.down(C,50,790); r.wait(500)
pts=lerp(a0,b0,30); i=r.down(C,*pts[0]); r.move(C,i,pts[1:],25); r.up(C,i,*pts[-1]); r.wait(200); r.up(C,an); r.wait(300)
t=time.time(); print('on', S("__ss.sectionOn()")); r.wait(1200)
r.cap('Section view','The near half is hidden, the cut is orange: you see the walls inside')
i=r.down(C,60,720); r.move(C,i,[[60+4*k,720+3*k] for k in range(1,16)],40); r.up(C,i); r.wait(1500)
r.cap('Section view','View only: the model and the STL are not changed. Same gesture again clears it')
m=S("__ss.boxScreen()"); an=r.down(C,50,790); r.wait(500)
pts=lerp([m[0]-110,m[1]+50],[m[0]+120,m[1]-40],30); i=r.down(C,*pts[0]); r.move(C,i,pts[1:],25); r.up(C,i,*pts[-1]); r.wait(200); r.up(C,an); r.wait(1500)
print('off', not S("__ss.sectionOn()"))
r.stop(); print(r.errs); r.close()
