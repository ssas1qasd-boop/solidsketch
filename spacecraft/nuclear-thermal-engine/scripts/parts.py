"""Nuclear thermal engine, model v2. Units: model mm at 1:40. Engine frame: X = thrust axis, x=0 at the gimbal, +X to the nozzle exit.
Only non-nuclear hardware is detailed here. The reactor core stays a plain envelope block (old part, unchanged)."""
import math, cadquery as cq
V=cq.Vector
from pathlib import Path
ROOT=Path(__file__).resolve().parent.parent          # the folder that holds scripts/ input/ output/
def old(n): return cq.importers.importStep(str(next((ROOT/'input'/'v1-step').glob(f'NT-{n}_*')))).val()   # part of the old model, unchanged
def rev(pts):      # revolve (x,r) polygon about X
    return cq.Workplane('XY').polyline(pts).close().revolve(360,(0,0,0),(1,0,0)).val()
def cyl(x0,x1,r,y=0,z=0): return cq.Solid.makeCylinder(r,x1-x0,V(x0,y,z),V(1,0,0))
def ring(x0,x1,ri,ro): return cyl(x0,x1,ro).cut(cyl(x0-1,x1+1,ri))
def torus(x,R,r): return cq.Solid.makeTorus(R,r,V(x,0,0),V(1,0,0))
def polar(n,R,ph=0): return [(R*math.cos(math.radians(ph+360*i/n)),R*math.sin(math.radians(ph+360*i/n))) for i in range(n)]
def rotx(s,a): return s.rotate(V(0,0,0),V(1,0,0),a)
def fuse(a,*b): 
    r=a.fuse(*b).clean(); return r
def solid(s):
    ss=s.Solids(); assert len(ss)==1,len(ss); return ss[0]
# ---------------------------------------------------------------- turbopump (local axis X, +Y = discharge)
def blade_arc(n,r0,r1,sweep,t,x0,x1):  # back-swept centrifugal blade, log-spiral centre line, extruded along X
    N=7; c=[];
    for i in range(N):
        f=i/(N-1); r=r0+(r1-r0)*f; a=math.radians(sweep)*f; c.append((r*math.cos(a),r*math.sin(a)))
    L=[];R=[]
    for i,(y,z) in enumerate(c):
        a,b=c[max(i-1,0)],c[min(i+1,N-1)]; d=math.hypot(b[0]-a[0],b[1]-a[1]); nx,ny=-(b[1]-a[1])/d,(b[0]-a[0])/d
        L.append((y+nx*t/2,z+ny*t/2)); R.append((y-nx*t/2,z-ny*t/2))
    w=cq.Workplane('YZ').workplane(offset=x0).spline(L).lineTo(*R[-1]).spline(R[::-1][1:],includeCurrent=True).close().extrude(x1-x0).val()
    return [rotx(w,360*i/n) for i in range(n)]
SH=.30
def shaft():
    return solid(fuse(cyl(8.58,21.30,SH),cyl(15.75,17.85,.38)))
def inducer():
    hub=rev([(8.85,SH),(8.85,.34),(9.0,.40),(10.15,.44),(10.15,SH)])
    bl=cq.Workplane('YZ').workplane(offset=8.95).center(.60,0).rect(.50,.05).extrude(.001)
    b=cq.Workplane('YZ').workplane(offset=8.95).moveTo(.36,-.03).lineTo(.855,-.02).lineTo(.855,.02).lineTo(.36,.03).close().twistExtrude(1.1,200).val()
    return solid(fuse(hub,*[rotx(b,120*i) for i in range(3)]).cut(cyl(8,11,SH)))
def impeller(x0):   # eye side at x0, exit width .22, outer radius 1.45 (116 mm real diameter)
    disc=rev([(x0,SH),(x0,.42),(x0+.45,.60),(x0+.72,1.0),(x0+.78,1.45),(x0+.92,1.45),(x0+.98,.6),(x0+1.05,.45),(x0+1.05,SH)])
    shroud=rev([(x0+.05,.90),(x0+.25,.98),(x0+.45,1.2),(x0+.50,1.45),(x0+.56,1.45),(x0+.52,1.16),(x0+.33,.92),(x0+.13,.84),(x0+.05,.84)])
    env=rev([(x0+.10,.40),(x0+.10,.86),(x0+.28,.95),(x0+.47,1.18),(x0+.53,1.449),(x0+.80,1.449),(x0+.75,1.0),(x0+.5,.58)])
    bl=[solid(b.intersect(env)) for b in blade_arc(7,.47,1.47,-65,.045,x0,x0+1)]
    return solid(fuse(disc,shroud,*bl).cut(cyl(x0-1,x0+2,SH)))
def diaphragm():     # interstage piece with return vanes
    d=rev([(11.50,1.48),(11.50,1.80),(12.30,1.80),(12.30,.50),(12.15,.50),(12.05,.60),(12.05,1.48)])
    # back plate with return channel vanes
    vanes=blade_arc(9,.72,1.58,40,.05,12.28,12.62)
    return d,vanes
def pump_casing():   # x 8.0 .. 15.3
    out=rev([(8,0),(8,1.30),(10,1.30),(10.6,1.75),(11.0,2.05),(13.0,2.4),(15.0,2.4),(15.0,2.75),(15.3,2.75),(15.3,0)])
    out=fuse(out,torus(14.0,2.30,.75),cq.Solid.makeCylinder(.80,1.25,V(14,1.85,0),V(0,1,0)),rev([(8,.95),(8,1.55),(8.3,1.55),(8.3,.95)]))
    bore=rev([(7.9,0),(7.9,.90),(10.15,.90),(10.25,.94),(10.45,1.03),(10.64,1.26),(10.68,1.60),(10.95,1.72),(11.45,1.72),(11.45,1.80),(13.35,1.80),(13.35,1.86),(14.15,1.86),(14.15,1.80),(15.4,1.80),(15.4,0)])
    vol=torus(14.0,2.30,.42); slot=rev([(13.30,1.7),(13.30,1.95),(13.85,2.3),(14.0,2.0),(13.72,1.7)])
    dis=cq.Solid.makeCylinder(.55,1.3,V(14,2.0,0),V(0,1,0))
    s=out.cut(bore).cut(vol).cut(slot).cut(dis)
    for y,z in polar(12,2.58,15): s=s.cut(cyl(14.7,15.4,.10,y,z))
    return solid(s.clean())
def interstage():    # one part, sits in the 1.80 bore between the two impellers
    body=rev([(11.47,.50),(11.47,1.50),(11.62,1.50),(11.62,1.56),(11.62,.50)])
    a=rev([(11.52,SH+.03),(11.52,1.50),(11.85,1.50),(11.85,SH+.03)])          # front wall behind impeller 1
    b=rev([(12.20,.95),(12.20,1.80),(13.18,1.80),(13.18,1.52),(13.06,1.50),(12.98,1.26),(12.80,1.04),(12.62,.95)]) # rear wall, shrouds impeller 2
    v=blade_arc(9,.95,1.49,35,.05,11.80,12.25)
    return solid(fuse(a,b,*v))
def backplate():     # closes the pump, carries the bearings, x 14.2 .. 18.0
    o=rev([(13.75,.55),(13.75,1.80),(15.3,1.80),(15.3,2.75),(15.6,2.75),(15.6,1.5),(17.7,1.5),(17.7,2.75),(18.0,2.75),(18.0,.50),(17.95,.50),(17.95,.42),(17.85,.42),(17.85,.72),(15.75,.72),(15.75,SH+.03),(14.1,SH+.03),(14.1,.55)])
    s=o
    for y,z in polar(12,2.58,15): s=s.cut(cyl(15.2,15.7,.10,y,z)).cut(cyl(17.6,18.1,.10,y,z))
    return solid(s.clean())
def brg_outer(): 
    return ring(0,.34,.62,.72).cut(torus(.17,.55,.0801))
def brg_inner():
    return ring(0,.34,.38,.48).cut(torus(.17,.55,.0801))
def ball(): return cq.Solid.makeSphere(.08,V(0,0,0),V(0,0,1),-90,90,360)
def sleeve():  # between the bearings
    return ring(16.24,17.36,.60,.72)
def turbine_casing():  # x 18.0 .. 23.2 inlet torus x=19.2 (+Z), exhaust torus x=21.7 (-Z)
    o=rev([(18,0),(18,2.75),(18.3,2.75),(18.3,2.4),(22.4,2.4),(22.7,1.6),(22.7,0)])
    o=fuse(o,torus(19.25,2.45,.72),torus(21.65,2.45,.75),cq.Solid.makeCylinder(.62,1.2,V(19.25,0,2.1),V(0,0,1)),cq.Solid.makeCylinder(.70,1.2,V(21.65,0,-2.1),V(0,0,-1)))
    c=rev([(17.9,0),(17.9,.50),(18.35,.50),(18.35,1.20),(18.75,1.20),(18.75,2.45),(19.55,2.45),(19.55,1.80),(21.25,1.80),(21.25,2.45),(22.05,2.45),(22.05,1.2),(22.35,1.0),(22.35,0)])
    s=o.cut(c).cut(torus(19.25,2.45,.52)).cut(torus(21.65,2.45,.55)).cut(cq.Solid.makeCylinder(.42,1.5,V(19.25,0,2.2),V(0,0,1))).cut(cq.Solid.makeCylinder(.50,1.5,V(21.65,0,-2.2),V(0,0,-1)))
    for y,z in polar(12,2.58,15): s=s.cut(cyl(17.9,18.4,.10,y,z))
    return solid(s.clean())
def vane(r0,r1,x0,x1,tilt,t):   # cambered blade profile in the (x, tangential) plane, extruded radially along +Y
    c=x1-x0; k=math.tan(math.radians(tilt))*c*.5
    up=[(x0,0),(x0+.35*c,k*.95+t/2),(x1,0)]; 
    w=cq.Workplane('XZ',origin=(0,-0,0)).workplane(offset=-r1).moveTo(x0,0).threePointArc((x0+.5*c,k+t),(x1,0)).threePointArc((x0+.5*c,k),(x0,0)).close().extrude(r1-r0)
    return w.val()
def stator(x0,x1,n,tilt,ri_plate):
    o=ring(x0,x1,1.72,1.80); i=ring(x0,x1,ri_plate,1.34)
    b=vane(1.30,1.76,x0+.03,x1-.03,tilt,.06)
    return solid(fuse(o,i,*[rotx(b,360*k/n) for k in range(n)]))
def rotor(x0,x1,n,tilt):
    d=rev([(x0-.02,SH),(x0-.02,.60),(x0+.05,.75),(x0+.05,1.15),(x0,1.22),(x0,1.33),(x1,1.33),(x1,1.22),(x1-.05,1.15),(x1-.05,.75),(x1+.02,.60),(x1+.02,SH)])
    b=vane(1.30,1.70,x0+.02,x1-.02,tilt,.06)
    return solid(fuse(d,*[rotx(b,360*k/n) for k in range(n)]))
def nutx(): return solid(ring(0,.25,SH,.48).intersect(cq.Workplane('YZ').polygon(6,.94).extrude(.25).val()).cut(cyl(-1,1,SH)))
def bolt(L,r,hr,hh):  # head at x<0, shank 0..L, hex socket
    h=cyl(-hh,0,hr).cut(cq.Workplane('YZ').workplane(offset=-hh).polygon(6,hr*1.1).extrude(hh*.55).val())
    return solid(fuse(h,cyl(0,L,r)))
# ---------------------------------------------------------------- nozzle
XT,RT,XE,RE,XJ=97.5,.95,170.0,16.5,128.0
def contour():
    tn=math.radians(36); te=math.radians(6.5); Rd=.5*RT; Ru=1.5*RT; tc=math.radians(47)
    pts=[]
    # convergent: cylinder tangent at 90 r7, cone 42 deg, throat arcs
    N=(XT+Rd*math.sin(tn),RT+Rd*(1-math.cos(tn)))
    Q=((RE-N[1]+math.tan(tn)*N[0]-math.tan(te)*XE)/(math.tan(tn)-math.tan(te)),); Q=(Q[0],N[1]+math.tan(tn)*(Q[0]-N[0]))
    A=(XT-Ru*math.sin(tc),RT+Ru*(1-math.cos(tc)))
    Rc=.8; yB=7.0-Rc*(1-math.cos(tc)); xB=A[0]-(yB-A[1])/math.tan(tc); xC=xB-Rc*math.sin(tc)
    return dict(N=N,Q=Q,A=A,B=(xB,yB),C=(xC,7.0),Rd=Rd,Ru=Ru,Rc=Rc,tn=tn,te=te,tc=tc)
K=contour()
def bez(t): 
    a,b,c=K['N'],K['Q'],(XE,RE); return tuple((1-t)**2*a[i]+2*t*(1-t)*b[i]+t*t*c[i] for i in(0,1))
def rad(x):
    if x<=K['C'][0]: return 7.0
    if x<K['B'][0]: return 7.0-K['Rc']+math.sqrt(K['Rc']**2-(x-K['C'][0])**2)
    if x<K['A'][0]: return K['B'][1]-(x-K['B'][0])*math.tan(K['tc'])
    if x<XT: return RT+K['Ru']-math.sqrt(K['Ru']**2-(x-XT)**2)
    if x<K['N'][0]: return RT+K['Rd']-math.sqrt(K['Rd']**2-(x-XT)**2)
    lo,hi=0,1
    for _ in range(60):
        m=(lo+hi)/2
        if bez(m)[0]<x: lo=m
        else: hi=m
    return bez(lo)[1]
def offs(d,xs):    # normal offset points of the contour
    P=[]
    for x in xs:
        s=(rad(x+1e-4)-rad(x-1e-4))/2e-4; n=math.hypot(1,s); P.append((x-d*s/n,rad(x)+d/n))
    return P
import numpy as np
def xs_to(x1):
    a=list(np.linspace(K['C'][0],K['B'][0],5))+list(np.linspace(K['B'][0],K['A'][0],4)[1:])+list(np.linspace(K['A'][0],XT,6)[1:])+list(np.linspace(XT,K['N'][0],5)[1:])
    b=[K['N'][0]+(x1-K['N'][0])*(i/14)**1.3 for i in range(1,15)]
    return a+b
def band(d0,d1,x1,x0=90.0):     # solid of revolution between two normal offsets, flat ends at x0 and x1
    xs=xs_to(x1+1.0); 
    def side(d):
        P=offs(d,xs); return [(x0,7.0+d)]+P
    A=side(d0);B=side(d1)
    w=cq.Workplane('XY').moveTo(*A[0]).lineTo(*A[1]).spline(A[2:],includeCurrent=True).lineTo(*B[-1]).spline(B[::-1][1:-1],includeCurrent=True).lineTo(*B[0]).close()
    return w.revolve(360,(0,0,0),(1,0,0)).val().intersect(cyl(x0,x1,30))
NC=60; WALL,CH,JK=.03,.15,.08; TOT=WALL+CH+JK   # inner wall 1.2 mm, channel 6 mm, jacket 3.2 mm at full size
from OCP.BRepAlgoAPI import BRepAlgoAPI_Fuse,BRepAlgoAPI_Cut
from OCP.TopTools import TopTools_ListOfShape
def boo(op,a,bs):
    A=TopTools_ListOfShape();A.Append(a.wrapped);B=TopTools_ListOfShape()
    for b in bs:B.Append(b.wrapped)
    o=op();o.SetArguments(A);o.SetTools(B);o.SetRunParallel(True);o.Build();return cq.Shape.cast(o.Shape())
def liner():       # inner wall, milled ribs and both flanges, one piece
    base=band(0,WALL,XJ)
    xs=xs_to(XJ-.6)
    a=offs(WALL-.02,xs); b=offs(WALL+CH-.003,xs)
    a=[(90.25,7.0+WALL-.02)]+a; b=[(90.25,7.0+WALL+CH-.003)]+b
    w=cq.Workplane('XY').workplane(offset=-.0175).moveTo(*a[0]).lineTo(*a[1]).spline(a[2:],includeCurrent=True).lineTo(*b[-1]).spline(b[::-1][1:-1],includeCurrent=True).lineTo(*b[0]).close().extrude(.035).val()
    f1=ring(90,90.8,7.0+TOT+.02,9.4)
    f2=rev([(127.4,rad(127.4)+.02),(127.4,12.293),(128,12.293),(128,rad(128)+.02)])
    f2=boo(BRepAlgoAPI_Cut,f2,[cyl(127,129,.14,y,z) for y,z in polar(36,11.75,5)])
    return solid(boo(BRepAlgoAPI_Fuse,base,[f2]+[rotx(w,360*i/NC) for i in range(NC)]))
def jacket():      # closes the channels, carries the front flange
    s=band(WALL+CH,TOT,127.4)
    fl=ring(90,90.8,7.0+WALL+CH+.02,9.4); s=solid(s.fuse(fl))
    t=[cyl(89,92,.16,y,z) for y,z in polar(24,8.55,7.5)]
    t+=[rotx(cq.Solid.makeCylinder(.10,1.0,V(125.5,rad(125.5)-.1,0),V(0,1,0)),360*(i+.5)/NC) for i in range(NC)]
    return solid(boo(BRepAlgoAPI_Cut,s,t))
def manifold():
    R=rad(125.5)+TOT+.56
    st=cq.Solid.makeCylinder(.75,.9,V(125.5,R+.15,0),V(0,1,0)); sb=cq.Solid.makeCylinder(.55,1.2,V(125.5,R+.1,0),V(0,1,0))
    p=offs(TOT,np.linspace(123.5,127.4,12)); core=cq.Workplane('XY').moveTo(p[0][0],0).lineTo(*p[0]).spline(p[1:],includeCurrent=True).lineTo(p[-1][0],0).close().revolve(360,(0,0,0),(1,0,0)).val()
    s=torus(125.5,R,.70).fuse(st,rotx(st,180)).cut(core)
    t=[torus(125.5,R,.47),sb,rotx(sb,180)]
    t+=[rotx(cq.Solid.makeCylinder(.10,.5,V(125.5,rad(125.5)+TOT-.15,0),V(0,1,0)),360*(k+.5)/NC) for k in range(NC)]
    ss=sorted(s.cut(*t).Solids(),key=lambda q:-q.Volume()); print('manifold lumps',[round(q.Volume(),4) for q in ss]); return ss[0]
MAN_TOP=rad(125.5)+TOT+.56+.15+.9
def extension():
    xs=[XJ+(XE-XJ)*i/14 for i in range(-1,16)]
    def crv(d): return offs(d,xs)
    A=crv(0);B=crv(.11)
    w=cq.Workplane('XY').moveTo(*A[0]).spline(A[1:],includeCurrent=True).lineTo(*B[-1]).spline(B[::-1][1:],includeCurrent=True).close().revolve(360,(0,0,0),(1,0,0)).val().intersect(cyl(XJ,XE,30))
    fl=rev([(XJ,rad(XJ)+.05),(XJ,12.293),(XJ+.5,12.293),(XJ+.5,rad(XJ+.5)+.05)])
    hoops=[rev([(x-.18,rad(x-.18)+.06),(x-.18,rad(x)+.45),(x+.18,rad(x)+.45),(x+.18,rad(x+.18)+.06)]) for x in (138,148.5,159.5)]
    lip=rev([(169.6,rad(169.6)+.05),(169.6,16.9),(170,16.9),(170,rad(170)+.05)])
    s=w.fuse(fl,lip,*hoops)
    for y,z in polar(36,11.75,5): s=s.cut(cyl(127,129,.14,y,z))
    return solid(s)
# ---------------------------------------------------------------- lines (hollow, swept)
def pipe(pts,bend,ro,ri,bell=None):
    P=[V(*p) for p in pts]; e=[]; cur=P[0]
    for i in range(1,len(P)-1):
        a=(P[i-1]-P[i]).normalized(); b=(P[i+1]-P[i]).normalized(); th=a.getAngle(b); t=bend/math.tan(th/2)
        s=P[i]+a*t; f=P[i]+b*t; bis=(a+b).normalized(); m=P[i]+bis*(bend/math.sin(th/2)-bend)
        e+= [cq.Edge.makeLine(cur,s),cq.Edge.makeThreePointArc(s,m,f)]; cur=f
    e.append(cq.Edge.makeLine(cur,P[-1])); w=cq.Wire.assembleEdges(e)
    d=P[1]-P[0]; pl=cq.Plane(origin=P[0].toTuple(),normal=d.toTuple())
    o=cq.Workplane(pl).circle(ro).sweep(cq.Workplane(obj=w)).val(); i=cq.Workplane(pl).circle(ri).sweep(cq.Workplane(obj=w)).val()
    return o,i
def discharge():
    o,i=pipe([(14,12.15,0),(14,18.6,0),(125.5,18.6,0),(125.5,MAN_TOP,0)],2.0,.75,.60); return solid(o.cut(i))
def drive():   # reactor head collector -> turbine inlet
    o,i=pipe([(19.25,9,3.35),(19.25,10,17.3),(52,10,17.3),(52,3.3,5.716)],1.5,.55,.42)
    return o,i
def ret():     # turbine exhaust -> core inlet plenum (inside the divider)
    o,i=pipe([(21.65,9,-3.35),(21.65,10,-17.3),(52,10,-17.3),(52,2.2,-3.811)],1.5,.55,.44)
    return o,i
def head():     # upper head, v2: bores for the four gas lines and bolt holes
    s=old('602')
    for f in (drive,ret):
        o,_=f()
        for a in (0,180): s=s.cut(rotx(o,a))
    for y,z in polar(36,11.60,5): s=s.cut(cyl(56.55,57.3,.12,y,z))
    return solid(s)
def divider():  # thin inner dome: outer gap = collector for the gas that cooled nozzle, vessel, reflector; inside = core inlet plenum
    # inner radius of the old head: x:r pairs measured from the file
    P=[(51.45,0),(51.62,2.6),(52.05,4.9),(52.6,6.4),(53.55,8.1),(54.5,9.15),(55.4,9.80),(56.3,10.0),(57.4,10.05)]
    Q=[(x+ .10*(1 if k<4 else .55),max(0,r-.0 -.10*(0 if k<2 else .6 if k<5 else 1))) for k,(x,r) in enumerate(P)]
    Q[0]=(51.57,0);Q[-1]=(57.4,9.93)
    w=cq.Workplane('XY').moveTo(*P[0]).spline(P[1:],tangents=[(0,1),(1,0)],includeCurrent=True).lineTo(*Q[-1]).spline(Q[::-1][1:],tangents=[(-1,0),(0,-1)],includeCurrent=True).close().revolve(360,(0,0,0),(1,0,0)).val()
    for a in (0,180): w=w.cut(rotx(ret()[0],a))
    for y,z in polar(12,9.0,15): w=w.cut(cyl(50,58,.31,y,z))
    return solid(w)
def vessel():
    s=old('603')
    for y,z in polar(36,11.60,5): s=s.cut(cyl(57,58.5,.12,y,z))
    for y,z in polar(24,8.55,7.5): s=s.cut(cyl(89,91,.16,y,z))
    for i in range(NC//2):
        y,z=polar(NC//2,7.105,6)[i]; s=s.cut(cyl(88.5,90.1,.06,y,z))
    return solid(s)

# ---------------------------------------------------------------- feed system in the stage frame (X from the craft), pump axis y=+-9
def splitter():
    b=cyl(706,709.2,1.4).fuse(cyl(709.2,709.45,1.4)); br=cq.Solid.makeCylinder(.95,3.0,V(707.9,0,0),V(0,1,0)); bi=cq.Solid.makeCylinder(.82,4.0,V(707.9,0,0),V(0,1,0))
    return solid(b.fuse(br,rotx(br,180)).cut(cyl(705,709.2,1.2),bi,rotx(bi,180)))
def feed():
    o,i=pipe([(707.9,3.0,0),(707.9,9,0),(728.6,9,0)],2.0,.95,.82); return solid(o.cut(i))
def bellows():   # local axis X, 0..5
    N=9;L=5.0;c=.5;p=(L-2*c)/N; top=[(0,.95),(c,.95)];bot=[(0,.86),(c,.86)]
    for k in range(N):
        x=c+k*p; top+=[(x+.15*p,1.28),(x+.55*p,1.28),(x+.75*p,.98)]; bot+=[(x+.24*p,1.20),(x+.46*p,1.20),(x+.66*p,.90)]
    top+=[(L-c,.95),(L,.95)];bot+=[(L-c,.86),(L,.86)]
    return solid(rev(top+bot[::-1]))
def inlet(): return solid(ring(733.6,738,.82,.95).translate(V(0,9,0)))
def thrustplate(): return rotx(old('302'),90)
