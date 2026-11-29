import math
from lib import *
from v_box_helpers import lerp, circle
r=Rec(); C='rc'
def tap(x,y,gap=420):
    i=r.down(C,x,y); r.wait(60); r.up(C,i,x,y); r.wait(gap)
F=lambda: r.ev("__rv.faces().length")
# rect regression: revolve + sweep + loft + mirror
r.key('r'); r.drag(C, lerp([130,505],[285,490],8),dt=10)
r.key('l'); r.drag(C, lerp([50,645],[265,532],20),dt=10); r.wait(200)
q=[157,588]
for dy in range(0,40,2):
    if r.ev(f"__rv.hitAt(157,{588+dy})"): q=[157,588+dy];break
    if r.ev(f"__rv.hitAt(157,{588-dy})"): q=[157,588-dy];break
h=r.down(C,*q); r.wait(300); pts=circle(*q,140,1.0); i=r.down(C,*pts[0]); r.move(C,i,pts[1:],5); r.up(C,i); r.up(C,h)
print('rect revolve alpha',round(r.ev("__rv.getState().alpha"),2),'faces',F())
# circle revolve
r.key('n'); r.key('o'); r.drag(C, lerp([200,480],[240,480],8),dt=10)
r.key('l'); r.drag(C, lerp([50,645],[265,532],20),dt=10); r.wait(200)
h=r.down(C,*q); r.wait(300); i=r.down(C,*pts[0]); r.move(C,i,pts[1:],5); r.up(C,i); r.up(C,h)
print('circle revolve alpha',round(r.ev("__rv.getState().alpha"),2),'faces',F())
r.pg.screenshot(path=os.path.join(WORK,'r1.jpg'),type='jpeg',quality=70)
# poly sweep
r.key('n'); r.key('p'); r.key('l')
for p in [[190,500],[215,490],[230,505],[205,515]]: tap(*p)
tap(190,500)
r.key('w'); r.key('l'); r.drag(C,[[60+k*11, 650-70*math.sin(k/5)] for k in range(30)],dt=5); r.wait(200); r.ev("__rv.fit()"); r.wait(300)
print('poly sweep faces',F(), r.ev("__rv.getState().prof.t"))
r.pg.screenshot(path=os.path.join(WORK,'r2.jpg'),type='jpeg',quality=70)
# circle copy + loft + mirror
r.key('n'); r.key('o'); r.drag(C, lerp([200,480],[240,480],8),dt=10)
r.key('c'); r.drag(C, lerp([205,485],[255,530],10),dt=10,hold=60)
r.key('y'); r.drag(C, lerp([330,660],[330,520],10),dt=10); r.wait(200); r.ev("__rv.fit()"); r.wait(300)
print('circle loft',r.ev("__rv.getState().loft"),'faces',F())
r.pg.screenshot(path=os.path.join(WORK,'r3.jpg'),type='jpeg',quality=70)
# undo/redo round trip of poly profile
r.key('n'); r.key('p'); r.key('l')
for p in [[190,500],[260,480],[240,540]]: tap(*p)
tap(190,500); r.wait(200); t0=r.ev("JSON.stringify(__rv.getState().prof)")
r.key('o'); r.drag(C, lerp([200,480],[240,480],8),dt=10); r.wait(200)
r.pg.keyboard.press('Control+z'); r.wait(200)
print('undo restores poly', r.ev("JSON.stringify(__rv.getState().prof)")==t0, r.ev("__rv.getState().prof.t"))
print(r.errs)
r.close()
