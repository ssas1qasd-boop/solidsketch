from lib import *
from v_box_helpers import circle
r=Rec(); C='c'; S=r.ev
r.key('b'); r.wait(600); r.ev("__ss.view(0.7,0.35,9)"); r.wait(200)
r.ev("void(window.__log=[],(()=>{const cv=document.getElementById('c');['pointerdown','pointermove','pointerup'].forEach(t=>cv.addEventListener(t,e=>{if(__log.length<400)__log.push(t[7]+e.pointerId)}))})())")
p=S("__ss.P(0.3)"); top=S("__ss.P(1)"); a=r.down(C,*p); r.wait(450)
pts=circle(top[0],top[1],75,2.0); i=r.down(C,*pts[0]); r.move(C,i,pts[1:],8); r.up(C,i); r.up(C,a); r.wait(300)
print('twist', S("__ss.getState().twTotal")); print(S("__log.join(' ')")[:600])
r.close()
