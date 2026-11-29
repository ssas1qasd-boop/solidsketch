import json, math
from lib import *
from v_box_helpers import lerp, circle
r=Rec(); C='c'; S=r.ev
r.key('b'); r.wait(600); r.ev("__ss.view(0.7,0.35,9)"); r.wait(200)
pm=S("__ss.P(0.5)"); w=S("__ss.W()"); x,y=pm[0]+w*0.4,pm[1]
def dtap_hold(x,y,hold=1200):
    i=r.down(C,x,y); r.wait(70); r.up(C,i,x,y); r.wait(120); i=r.down(C,x,y); r.wait(hold); r.up(C,i,x,y); r.wait(300)
dtap_hold(x,y); print('locked', S("__ss.locked()"), S("__ss.getState().round"))
# try round (double tap drag) -> should not change
i=r.down(C,x,y); r.wait(70); r.up(C,i,x,y); r.wait(120); i=r.down(C,x,y); r.wait(100); r.move(C,i,lerp([x,y],[x+120,y],20)[1:],10); r.up(C,i); r.wait(200)
print('round after drag', S("__ss.getState().round"), 'yaw changed?')
# twist attempt
p=S("__ss.P(0.3)"); top=S("__ss.P(1)"); a=r.down(C,*p); r.wait(450); pts=circle(top[0],top[1],75,1.5); i=r.down(C,*pts[0]); r.move(C,i,pts[1:],8); r.up(C,i); r.up(C,a); r.wait(300)
print('twist', S("__ss.getState().twTotal"))
r.key('q'); print('Q msg', S("document.getElementById('st').textContent.slice(-30)"))
r.pg.screenshot(path=os.path.join(WORK,'lk.jpg'),type='jpeg',quality=60)
r.ev("__ss.view(0.7,0.35,9)"); r.wait(200); pm=S("__ss.P(0.5)"); x,y=pm[0]+w*0.4,pm[1]
dtap_hold(x,y); print('unlocked', not S("__ss.locked()"))
i=r.down(C,x,y); r.wait(70); r.up(C,i,x,y); r.wait(120); i=r.down(C,x,y); r.wait(100); r.move(C,i,lerp([x,y],[x+120,y],20)[1:],10); r.up(C,i); r.wait(200)
print('round works again', S("__ss.getState().round"))
print(r.errs); r.close()
