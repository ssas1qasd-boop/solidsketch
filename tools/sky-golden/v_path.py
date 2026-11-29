import json, math
from lib import *
from v_box_helpers import lerp
r=Rec(); C='c'; S=r.ev
r.key('r'); r.drag('rc', lerp([150,500],[230,490],8),dt=10); r.key('e'); r.key('x'); r.drag('rc', lerp([330,700],[330,560],14),dt=10); r.wait(800)
r.ev("__ss.view(0.75,0.75,30)"); r.wait(300)
r.start('41_follow_path')
r.cap('Follow path','Copy (C) and drag the copy out')
r.W('C',ax=50,ay=790)
m=S("__ss.boxScreen()"); r.drag(C, lerp(m,[m[0]-70,m[1]+50],30),dt=24,hold=80); r.wait(500)
c=S("__ss.copyScreen(0)"); print('copy at', c[:2])
r.cap('Follow path','Hold the copy still, draw a long path on the ground with another finger')
a=r.down(C,*c[:2]); r.wait(600)
pts=[[60+k*10, 600-70*math.sin(k/5.0)] for k in range(30)]
i=r.down(C,*pts[0]); r.move(C,i,pts[1:],35); r.up(C,i,*pts[-1]); r.wait(300); r.up(C,a,*c[:2]); r.wait(1500)
print('copies', len(S("__ss.getState()")['copies']))
r.cap('Follow path','Each copy turns to follow the path')
i=r.down(C,60,750); r.move(C,i,[[60+6*k,750-4*k] for k in range(1,15)],35); r.up(C,i); r.wait(1500)
r.stop(); print(r.errs); r.close()
