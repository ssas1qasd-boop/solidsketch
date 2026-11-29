import json, math
from lib import *
from v_box_helpers import lerp, circle
r=Rec(); C='c'; S=r.ev
r.key('b'); r.wait(600); r.ev("__ss.view(0.7,0.35,11)"); r.wait(200)
def dtap_hold(x,y,hold=1300):
    i=r.down(C,x,y); r.wait(90); r.up(C,i,x,y); r.wait(140); i=r.down(C,x,y); r.wait(hold); r.up(C,i,x,y); r.wait(700)
r.start('42_lock')
r.cap('Lock','Double-tap the body and keep the finger still for a second')
pm=S("__ss.P(0.5)"); w=S("__ss.W()"); dtap_hold(pm[0]+w*0.4,pm[1])
print('locked', S("__ss.locked()"))
r.cap('Lock','Locked: a padlock shows. Round, Twist, Bend do nothing; touches only turn the view')
pm=S("__ss.P(0.5)"); x,y=pm[0]+w*0.4,pm[1]
i=r.down(C,x,y); r.wait(90); r.up(C,i,x,y); r.wait(140); i=r.down(C,x,y); r.wait(100); r.move(C,i,lerp([x,y],[x+110,y],25)[1:],25); r.up(C,i); r.wait(500)
p=S("__ss.P(0.3)"); top=S("__ss.P(1)"); a=r.down(C,*p); r.wait(450); pts=circle(top[0],top[1],80,1.2); i=r.down(C,*pts[0]); r.move(C,i,pts[1:],18); r.up(C,i); r.up(C,a); r.wait(600)
print('twist', S("__ss.getState().twTotal"), 'round', S("__ss.getState().round"))
r.cap('Lock','Letters that change it are refused too (Q = Hole)')
r.W('Q',ax=50,ay=790); r.wait(400)
r.cap('Unlock','Double-tap and hold again: unlocked')
r.ev("__ss.view(0.7,0.35,11)"); r.wait(300)
pm=S("__ss.P(0.5)"); dtap_hold(pm[0]+w*0.4,pm[1])
print('unlocked', not S("__ss.locked()"))
r.cap('Unlock','Round works again')
pm=S("__ss.P(0.5)"); x,y=pm[0]+w*0.4,pm[1]
i=r.down(C,x,y); r.wait(90); r.up(C,i,x,y); r.wait(140); i=r.down(C,x,y); r.wait(100); r.move(C,i,lerp([x,y],[x+110,y],25)[1:],25); r.up(C,i); r.wait(1200)
r.stop(); print(r.errs); r.close()
