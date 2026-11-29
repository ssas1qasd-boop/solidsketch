import math
from lib import *
from v_box_helpers import lerp, circle
r=Rec(); C='rc'
def tap(x,y,gap=450):
    i=r.down(C,x,y); r.wait(150); r.up(C,i,x,y); r.wait(gap)
# circle
r.start('31_circle')
r.cap('O = Circle','Hold one finger still, write O beside it')
r.W('O',ax=60,ay=770)
r.cap('O = Circle','Touch the centre and drag out the radius: Ø shows and snaps to the grid')
c=[205,490]; i=r.down(C,*c); r.wait(250); r.move(C,i,lerp(c,[265,490],30)[1:],28); r.wait(200); r.up(C,i); r.wait(700)
r.cap('Ex = Extrude','Ex turns the circle into a round Sky body')
r.W('Ex',ax=60,ay=770,s=70); r.drag(C, lerp([330,640],[330,470],35), dt=28); r.wait(1300)
r.cap('Ex = Extrude','All Sky features work on it (Spin shown)')
B=r.ev("__ss.screenBox()"); a=r.down('c',50,790); r.wait(500)
pts=circle(B['cx'],B['cy'],B['r']*1.2,0.6,a0=math.pi*0.6); i=r.down('c',*pts[0]); r.move('c',i,pts[1:],24); r.up('c',i); r.wait(200); r.up('c',a)
r.stop()
# polyline
r.load(); r.start('32_polyline')
r.cap('PL = Polyline','Write P, then L')
r.W('P',ax=60,ay=770); r.W('L',ax=60,ay=770)
r.cap('PL = Polyline','Tap points on the ground')
for q in [[140,470],[230,450],[290,490],[250,520],[210,500],[170,530]]: tap(*q)
r.cap('PL = Polyline','Tap the first point again to close it into a profile')
tap(140,470,700)
r.cap('Ex = Extrude','A closed polyline extrudes, revolves, sweeps like the rectangle')
r.W('Ex',ax=60,ay=770,s=70); r.drag(C, lerp([330,640],[330,520],30), dt=28); r.wait(900)
r.cap('Open polyline','N for new, P then L, tap points, double-tap the last one to leave it open')
r.W('N',ax=60,ay=770); r.W('P',ax=60,ay=770); r.W('L',ax=60,ay=770)
for q in [[110,560],[180,470],[250,540],[320,450]]: tap(*q)
tap(320,450,100); tap(320,450,900)
r.stop()
print(r.errs); r.close()
