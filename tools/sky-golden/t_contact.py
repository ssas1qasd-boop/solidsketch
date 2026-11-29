import math, json
from lib import *
from v_box_helpers import lerp
r=Rec(); C='c'
def info():
    d=r.ev("__ss.contact()"); A=d['A']; out=[]
    for c in d['C']: out.append(([round(v,2) for v in c['B']['a']],[round(v,2) for v in c['B']['b']],c['att']))
    return [round(v,2) for v in A['a']],[round(v,2) for v in A['b']],out
r.key('r'); r.drag('rc', lerp([130,505],[285,490],8),dt=10); r.key('e'); r.key('x'); r.drag('rc', lerp([330,640],[330,470],12),dt=10); r.wait(800)
r.ev("__ss.view(0.7,0.45,14)"); r.wait(200)
print('A',info())
m=r.ev("__ss.boxScreen()"); r.key('c')
r.drag(C, lerp(m,[m[0]+170,m[1]+60],20),dt=10,hold=60); r.wait(200)
print('after pull',info())
c=r.ev("__ss.copyScreen(0)"); r.drag(C, lerp(c,[c[0]-200,c[1]-70],25),dt=10); r.wait(200)
print('after push back',info(), r.ev("document.getElementById('st').textContent"))
c=r.ev("__ss.copyScreen(0)"); r.drag(C, lerp(c,[c[0],c[1]-80],20),dt=10); r.wait(100)
print('slide up',info())
c=r.ev("__ss.copyScreen(0)"); r.drag(C, lerp(c,[c[0],c[1]-200],25),dt=10); r.wait(100)
print('to top',info())
c=r.ev("__ss.copyScreen(0)"); r.drag(C, lerp(c,[c[0]-40,c[1]+10],10),dt=10); r.wait(100)
print('move on top',info())
t=r.ev("__ss.boxScreen(2,1)"); print('tap +z at',t)
i=r.down(C,t[0],t[1]); r.wait(60); r.up(C,i,t[0],t[1]); r.wait(800)
print('after tap',info(), r.ev("document.getElementById('st').textContent")[-40:])
r.pg.screenshot(path=os.path.join(WORK,'ct.jpg'),type='jpeg',quality=70)
print(r.errs); r.close()
